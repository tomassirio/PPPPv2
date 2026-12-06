package dev.pppp.config;

import dev.pppp.exception.NotFoundException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/**
 * Everything an operator may tune, under "pppp." (application.yml, env vars, or the chart's ConfigMap: values.yaml
 * `config`). Each default is today's behaviour; a missing section binds to its defaults.
 */
@ConfigurationProperties("pppp")
public record PpppProperties(List<String> admins, Path dataDir, @DefaultValue Consoles consoles,
                             @DefaultValue Link link, @DefaultValue Chat chat, @DefaultValue Weekly weekly,
                             @DefaultValue Days days, @DefaultValue People people,
                             @DefaultValue Cartridges cartridges, @DefaultValue Progress progress,
                             @DefaultValue Retention retention, @DefaultValue Map<Feature, Boolean> features,
                             @DefaultValue Gifts gifts, @DefaultValue Brand brand, @DefaultValue Wonder wonder,
                             @DefaultValue Nearby nearby, @DefaultValue Printer printer, @DefaultValue Rom rom,
                             @DefaultValue Konami konami, @DefaultValue Workers workers, @DefaultValue Mail mail) {
    @ConstructorBinding
    public PpppProperties {
        admins = admins == null ? List.of() : admins;
        dataDir = dataDir == null ? Path.of("./data") : dataDir;
        features = features == null ? Map.of() : Map.copyOf(features);
    }

    /** pppp.features: one true/false per Feature (kebab-case); one left out is on. */
    public Features flags() {
        Set<Feature> off = EnumSet.noneOf(Feature.class);
        features.forEach((f, on) -> {
            if (!on) off.add(f);
        });
        return new Features(off);
    }

    /** Every default, with these admins and data directory (tests, and code built outside Spring). */
    public static PpppProperties defaults(List<String> admins, Path dataDir) {
        PpppProperties d = new Binder().bindOrCreate("pppp", PpppProperties.class);
        return new PpppProperties(admins, dataDir, d.consoles, d.link, d.chat, d.weekly, d.days, d.people,
                d.cartridges, d.progress, d.retention, d.features, d.gifts, d.brand, d.wonder, d.nearby, d.printer, d.rom, d.konami, d.workers, d.mail);
    }

    /**
     * PlayerConsoles. inactivity: no button or activity ping for this long pauses a console; grace: paused this long
     * shuts it down; unwatched: no /play screen open this long pauses it; snapshotEvery: how often each awake, unlinked
     * console is parked and copied into its save history, which keeps the newest {@code history} copies; max: consoles
     * awake at once (0: no cap), another player's screen waits until one pauses; fast: the fast-forward speed (1, 2 or 4;
     * 4 is as fast as the server manages; 1 hides the Fast button).
     */
    public record Consoles(@DefaultValue("1h") Duration inactivity, @DefaultValue("1d") Duration grace,
                           @DefaultValue("2m") Duration unwatched, @DefaultValue("5m") Duration snapshotEvery,
                           @DefaultValue("36") int history, @DefaultValue("0") int max, @DefaultValue("4") double fast) {}

    /**
     * LinkService. challengeTtl: how long a challenge waits for an answer; awayLimit: a linked player with no tab open
     * this long leaves; strandedLimit: a console in a link room without a cable this long is reset; talkWithin: after
     * accepting, how long the dig may take before A is no longer pressed at the receptionist; leaveReadings: sweeps in a
     * row outside the link rooms (one a second) that end a session; diagnoseEvery: how often a session is logged.
     */
    public record Link(@DefaultValue("60s") Duration challengeTtl, @DefaultValue("60s") Duration awayLimit,
                       @DefaultValue("60s") Duration strandedLimit, @DefaultValue("20s") Duration talkWithin,
                       @DefaultValue("3") int leaveReadings, @DefaultValue("10s") Duration diagnoseEvery) {}

    /**
     * ChatService: the longest line and how often each player may speak, wave (per pair), pray and react; prayers
     * are 1 to prayerMaxLength characters, the last prayersKept kept for prayersFor (the admin player page).
     */
    public record Chat(@DefaultValue("300") int maxLength, @DefaultValue("1s") Duration messageEvery,
                       @DefaultValue("5s") Duration waveEvery, @DefaultValue("10m") Duration prayEvery,
                       @DefaultValue("250ms") Duration reactionEvery, @DefaultValue("200") int prayerMaxLength,
                       @DefaultValue("20") int prayersKept, @DefaultValue("7d") Duration prayersFor) {}

    /**
     * Mailer: the SMTP relay (Brevo) the weekly report goes out through. enabled false: mails are only logged (local
     * runs, tests). password: env PPPP_MAIL_PASSWORD (a Brevo SMTP key); unsubscribeSecret: env
     * PPPP_MAIL_UNSUBSCRIBE_SECRET, signs the unsubscribe links. baseUrl: where links in a mail point.
     */
    public record Mail(@DefaultValue("false") boolean enabled, @DefaultValue("smtp-relay.brevo.com") String host,
                       @DefaultValue("587") int port, @DefaultValue("") String username,
                       @DefaultValue("") String password, @DefaultValue("ppppv2@tomassir.io") String from,
                       @DefaultValue("PPPPv2") String fromName,
                       @DefaultValue("https://pppp-v2.tomassir.io") String baseUrl,
                       @DefaultValue("") String unsubscribeSecret) {}

    /** WeeklyReport: the snapshot is Sunday at this time in this zone, covering that week from Monday 00:00. */
    public record Weekly(@DefaultValue("Europe/Amsterdam") ZoneId zone, @DefaultValue("10:00") LocalTime at) {}

    /**
     * Where a day starts: days played and their rewards (DailyRewards), Wonder Trade's one a day, active players
     * (ActivityService, metrics) and the scoreboard's ▲/▼ since today (RankRepository).
     */
    public record Days(@DefaultValue("UTC") ZoneId zone) {}

    /**
     * nicknameMax: the longest nickname; accessRequests: pending requests kept at most (strangers can't fill Redis);
     * presenceTimeout: a /ws/events socket silent this long is dropped (a sleeping phone), longer than the browser's
     * 25 s "alive" and a background tab's once-a-minute timers.
     */
    public record People(@DefaultValue("24") int nicknameMax, @DefaultValue("200") int accessRequests,
                         @DefaultValue("90s") Duration presenceTimeout, @DefaultValue("requests") Access access) {}

    /**
     * Who may sign in with a Google account that is not on the allowlist: ALLOWLIST nobody (turned away), REQUESTS
     * keeps an access request for the admins (the default), OPEN lets them straight in as a player.
     */
    public enum Access { ALLOWLIST, REQUESTS, OPEN }

    /** ROM uploads: the smallest and largest accepted (spring.servlet.multipart caps the request as well). */
    public record Cartridges(@DefaultValue("32KB") DataSize minSize, @DefaultValue("8MB") DataSize maxSize) {}

    /**
     * The product's name and what its players are called: page titles, player-facing text, achievements, and the ROM
     * patches (the Cable Club receptionists, Oak's intro, AAAA; letters, digits and spaces only there). title: the full
     * name (image alt texts). logo, banner, signInTitle (the sign-in screen's top title line), favicon: image URLs
     * in place of the bundled art; empty keeps it.
     */
    public record Brand(@DefaultValue("PPPPv2") String name, @DefaultValue("Pib") String player,
                        @DefaultValue("Pibs") String players,
                        @DefaultValue("Pibs & Pibettes Play Pokémon V2") String title, @DefaultValue("") String logo,
                        @DefaultValue("") String banner, @DefaultValue("") String signInTitle,
                        @DefaultValue("") String favicon) {}

    /**
     * The personal touches the ROM patches write, each behind its Feature. names (NAMES): the ready-made player names,
     * at most 4 of 7 letters; rival (NAMES): the rival's name when left blank, at most 7; credits (CREDITS): the one name
     * in the end credits (capitals, spaces and Á, at most 17).
     */
    public record Rom(@DefaultValue Oak oak, @DefaultValue({"TOM", "PIB", "PIBETTE", "GANGBST"}) List<String> names,
                      @DefaultValue("LLOYD") String rival, @DefaultValue("TOMÁS SIRIO") String credits,
                      @DefaultValue Aaaa aaaa) {}

    /**
     * Oak's speech (INTRO): greeting (its first box), name ("My name is TOM."), nickname ("People call me the EGG."),
     * aside ("(not Riemann anymore)"); an empty one is left out. face (OAK_FACE): a 56x56 PNG file of 4 shades for his
     * picture; empty: the bundled one (TOM's head).
     */
    public record Oak(@DefaultValue("QUE HACES TITAN?") String greeting, @DefaultValue("TOM") String name,
                      @DefaultValue("EGG") String nickname, @DefaultValue("not Riemann anymore") String aside,
                      @DefaultValue("") String face) {}

    /**
     * AAAA (Feature.AAAA): his name (the caller, Red on Mt. Silver; at most 7), what each call says (call id -> text,
     * '\n' a new line, '~' a scrolling one, lines of 18; a call left out keeps its own) and his Mail's two lines of 16
     * ("Pib" is pppp.brand.player).
     */
    public record Aaaa(@DefaultValue("AAAA") String name, Map<String, String> calls,
                       @DefaultValue({"Thank you, Pib!", "Mt.Silver awaits"}) List<String> mail) {
        public Aaaa {
            calls = calls == null ? Map.of() : Map.copyOf(calls);
        }
    }

    /** The Konami opera's diva (KONAMI): her name in the surtitles and her face (an image URL; empty: the bundled one). */
    public record Konami(@DefaultValue("PIBSIGNO.") String diva, @DefaultValue("") String face) {}

    /** Where consoles run (docs/superpowers/specs/2026-12-01-console-workers-design.md). */
    public enum Role {
        ALL, BRAIN, WORKER;

        public boolean runsConsoles() {
            return this != BRAIN;
        }

        public boolean servesWeb() {
            return this != WORKER;
        }
    }

    /**
     * pppp.workers. role: all (one process, today), brain (the web side, no consoles) or worker (consoles, no browsers);
     * brain: the URL a worker dials; secret: shared by the brain and its workers; replyTimeout: how long the brain waits
     * for a worker's answer.
     */
    public record Workers(@DefaultValue("all") Role role,
                          @DefaultValue("ws://ppppv2-backend:8080/internal/worker") URI brain,
                          @DefaultValue("") String secret, @DefaultValue("5s") Duration replyTimeout) {}

    /** WonderTrade: trades a player may send a day (pppp.days.zone). */
    public record Wonder(@DefaultValue("1") int perDay) {}

    /** Ghosts' radar reach and how close another player must be to wave at them (B), in steps. */
    public record Nearby(@DefaultValue("20") int radarSteps, @DefaultValue("3") int waveSteps) {}

    /**
     * Printouts: a print job ends once the game has started no serial transfer for quiet, or maxWait after its last
     * image whatever the serial port does.
     */
    public record Printer(@DefaultValue("3s") Duration quiet, @DefaultValue("60s") Duration maxWait) {}

    /** MysteryGifts: a Pokémon waiting for room in a full party reminds its player this often. */
    public record Gifts(@DefaultValue("30m") Duration waitingReminder) {}

    /** ProgressTracker: how often the battery save is read back, and how often in Crystal's Battle Tower. */
    public record Progress(@DefaultValue("60s") Duration batteryEvery, @DefaultValue("5s") Duration batteryEveryInTower) {}

    /** The features switched off; none by default. */
    public record Features(Set<Feature> disabled) {
        public Features {
            disabled = Set.copyOf(disabled);
        }

        public boolean on(Feature f) {
            return !disabled.contains(f);
        }

        /** NotFoundException (404) when f is switched off. */
        public void require(Feature f) {
            if (!on(f)) throw new NotFoundException("That is switched off here (" + f.key() + ")");
        }
    }

    /** How much is kept, and for how long. */
    public record Retention(@DefaultValue("90d") Duration bloodstains, @DefaultValue("50") int bloodstainsPerPlayer,
                            @DefaultValue("40d") Duration blackouts, @DefaultValue("90d") Duration notes,
                            @DefaultValue("50") int notesPerPlayer,
                            @DefaultValue("20") int printouts, @DefaultValue("5s") Duration replay,
                            @DefaultValue("200") int linkHistory, @DefaultValue("30d") Duration feedReactions,
                            @DefaultValue("30d") Duration chatReactions, @DefaultValue("5000") int chatLines,
                            @DefaultValue("10000") int events, @DefaultValue("3d") Duration ranks,
                            @DefaultValue("40d") Duration activeDays, @DefaultValue("60d") Duration weeklyReports,
                            @DefaultValue("40d") Duration reigns) {}
}
