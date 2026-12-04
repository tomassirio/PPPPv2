package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.LiveEvent;
import dev.pppp.model.ScoreRow;
import dev.pppp.repository.ReignRepository;
import java.util.List;
import java.util.Objects;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Watches who is #1 on the scoreboard (brain only): each change of leader ends one run and starts the next
 * (ReignRepository). The longest run of all earns the "longest-reign" medal; when it changes hands the scoreboard goes
 * out again. Nobody is first while the leader has 0 points.
 */
@Service
public class Reigns {
    private final ProgressTracker tracker;
    private final ReignRepository repo;
    private final ApplicationEventPublisher events;
    private final boolean brain;

    public Reigns(ProgressTracker tracker, ReignRepository repo, ApplicationEventPublisher events, PpppProperties props) {
        this.tracker = tracker;
        this.repo = repo;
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
        if (!Objects.equals(before, repo.holder(now))) events.publishEvent(new LiveEvent("SCOREBOARD_CHANGED", tracker.scoreboard()));
    }
}
