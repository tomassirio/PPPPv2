package dev.pppp.service.game;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.mail.Mailer;
import dev.pppp.service.mail.UnsubscribeTokens;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The weekly report by email (brain only): every hour on Sundays from five past the report's time (pppp.weekly: 10:05,
 * 11:05 ... in Amsterdam), each player who opted in (Settings › Other) gets that Sunday's report, once
 * (pibs:weekly:mailed:{sunday}); a send that fails is tried again the next hour. Off with the weekly-email or
 * weekly-report feature.
 */
@Service
public class WeeklyMailer {
    private static final Logger log = LoggerFactory.getLogger(WeeklyMailer.class);

    private final WeeklyReport reports;
    private final WeeklyMailRepository repo;
    private final Mailer mailer;
    private final UnsubscribeTokens tokens;
    private final AllowlistService people;
    private final NoteService notes;
    private final ProgressTracker tracker;
    private final WeeklyMail mail;
    private final PpppProperties.Features features;
    private final boolean brain;
    private final ZoneId zone;
    private final LocalTime at;
    private final AtomicBoolean sending = new AtomicBoolean();

    public WeeklyMailer(WeeklyReport reports, WeeklyMailRepository repo, Mailer mailer, UnsubscribeTokens tokens,
                        AllowlistService people, NoteService notes, ProgressTracker tracker, PpppProperties props) {
        this.reports = reports;
        this.repo = repo;
        this.mailer = mailer;
        this.tokens = tokens;
        this.people = people;
        this.notes = notes;
        this.tracker = tracker;
        this.features = props.flags();
        this.brain = props.workers().role().servesWeb();
        this.zone = props.weekly().zone();
        this.at = props.weekly().at();
        this.mail = new WeeklyMail(props.brand(), zone, props.mail().baseUrl());
    }

    /** Hourly; does something only on a Sunday after the report's time. */
    @Scheduled(cron = "0 5 * * * *", zone = "${pppp.weekly.zone:Europe/Amsterdam}")
    public void run() {
        if (!brain || !features.on(Feature.WEEKLY_EMAIL) || !features.on(Feature.WEEKLY_REPORT)) return;
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (now.getDayOfWeek() != DayOfWeek.SUNDAY || now.toLocalTime().isBefore(at)) return;
        LocalDate sunday = WeeklyReport.lastSunday(now, at);
        // Off the shared scheduler thread: a hanging SMTP relay must not freeze the other jobs; never two at once.
        if (!sending.compareAndSet(false, true)) return;
        Thread.ofVirtual().name("weekly-mail").start(() -> {
            try {
                send(sunday);
            } catch (Exception e) {
                log.warn("Weekly mail run failed: {}", e.getMessage());
            } finally {
                sending.set(false);
            }
        });
    }

    /** Mails that Sunday's report to each subscriber not mailed yet; how many were made. */
    public int send(LocalDate sunday) {
        if (!mailer.enabled()) return 0; // nobody is claimed while mail is off
        List<String> to = new ArrayList<>(repo.subscribers());
        if (to.isEmpty()) return 0;
        WeeklyReport.Report report = reports.report();
        List<String> species = notes.words().words().getOrDefault("Pokémon", List.of());
        List<String> tiers = new ArrayList<>();
        for (int dex = 0; dex <= 251; dex++) tiers.add(PowerRating.tier(dex));
        Map<String, String> pictures = people.pictures();
        int made = 0;
        for (String user : to) {
            if (people.role(user) == null || people.isBanned(user)) continue; // revoked or banned: no mail
            if (!repo.claim(sunday, user)) continue;
            try {
                WeeklyMail.Sources s = new WeeklyMail.Sources(people::displayName, pictures::get, species, tiers,
                        dex -> tracker.icon(user, dex), i -> tracker.badge(user, i));
                String unsubscribe = tokens.link(user);
                WeeklyMail.Mail m = mail.build(report, user, s, unsubscribe);
                mailer.send(user, m.subject(), m.html(), m.images(), Map.of(
                        "List-Unsubscribe", "<" + unsubscribe + ">",
                        "List-Unsubscribe-Post", "List-Unsubscribe=One-Click"));
                made++;
            } catch (Exception e) {
                repo.unclaim(sunday, user);
                log.warn("Weekly mail to {} failed, trying again next hour: {}", user, e.getMessage());
            }
        }
        if (made > 0) log.info("Weekly report {} mailed to {} players", sunday, made);
        return made;
    }
}
