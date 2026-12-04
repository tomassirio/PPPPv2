package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import dev.pppp.model.ScoreRow;
import dev.pppp.repository.ProgressRepository;
import dev.pppp.repository.ReignRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Watches who is #1 on the scoreboard (brain only): each change of leader ends one run and starts the next
 * (ReignRepository). The longest run of all earns the "longest-reign" medal; when it changes hands the scoreboard goes
 * out again. Nobody is first while the leader has 0 points. The first time, the runs from before tracking began are
 * worked out from the activity stream (as the weekly report does) and filled in, from the day the Pibs began playing.
 */
@Service
public class Reigns {
    private final ProgressTracker tracker;
    private final ReignRepository repo;
    private final ProgressRepository progress;
    /** The backfill's start: the Pibs began playing on Friday 27 November 2026 (the weekly report's zone). */
    private final long began;
    private final ApplicationEventPublisher events;
    private final boolean brain;

    public Reigns(ProgressTracker tracker, ReignRepository repo, ProgressRepository progress,
                  ApplicationEventPublisher events, PpppProperties props) {
        this.tracker = tracker;
        this.repo = repo;
        this.progress = progress;
        this.began = LocalDate.of(2026, 11, 27).atStartOfDay(props.weekly().zone()).toInstant().toEpochMilli();
        this.events = events;
        this.brain = props.workers().role().servesWeb();
    }

    @Scheduled(fixedDelayString = "${pppp.jobs.reigns:10s}")
    public void watch() {
        if (!brain) return;
        List<ScoreRow> rows = tracker.scoreboard();
        if (rows.isEmpty() || rows.get(0).points() + rows.get(0).achievementPoints() <= 0) return;
        long now = System.currentTimeMillis();
        String before = repo.holder(now);
        repo.crown(rows.get(0).userId(), now);
        if (!repo.filled()) backfill(rows, now);
        if (!Objects.equals(before, repo.holder(now))) events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", tracker.scoreboard()));
    }

    /** Each Pib's total when play began (now less what they scored since), replayed up to the current run. */
    private void backfill(List<ScoreRow> rows, long now) {
        List<ScoreEvent> since = progress.oldestFirst().stream().filter(e -> e.at() >= began).toList();
        Map<String, Integer> start = new LinkedHashMap<>();
        for (ScoreRow r : rows) start.put(r.userId(), r.points() + r.achievementPoints());
        for (ScoreEvent e : since) start.computeIfPresent(e.user(), (u, t) -> t - e.points());
        Reign c = repo.current(now);
        repo.backfill(WeeklyReport.replay(start, since, Math.min(began, now), c == null ? now : c.from()));
    }
}
