package dev.pppp.service;

import dev.pppp.config.PpppProperties;

import dev.pppp.repository.StatsRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

/** Who played which day (daily active / returning players): each player at most one Redis write a day. */
@Service
public class ActivityService {
    private final StatsRepository stats;
    private final Map<String, LocalDate> marked = new ConcurrentHashMap<>();

    /** pppp.days.zone: where a day starts. */
    private final ZoneId zone;

    public ActivityService(PlayerConsoles consoles, StatsRepository stats, PpppProperties props) {
        this.zone = props.days().zone();
        this.stats = stats;
        consoles.onActive(this::played);
    }

    public void played(String userId) {
        LocalDate today = LocalDate.now(zone);
        if (today.equals(marked.put(userId, today))) return;
        stats.active(userId, today);
    }
}
