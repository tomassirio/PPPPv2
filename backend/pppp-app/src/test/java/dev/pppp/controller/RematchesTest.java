package dev.pppp.controller;

import static org.assertj.core.api.Assertions.assertThat;

import dev.pppp.TestRedis;
import dev.pppp.model.Progress;
import dev.pppp.model.ScoreEvent;
import dev.pppp.repository.ProgressRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;

/** Taking back the points of link battle rematches, on a real Redis (the rewrite is a script). */
@SpringBootTest
@DirtiesContext
@Import(TestRedis.class)
class RematchesTest {
    static final String ASH = "ash@x.y", MISTY = "misty@x.y";
    static final long DAY1 = Instant.parse("2026-12-29T23:00:00Z").toEpochMilli(), HOUR = 3_600_000L;

    @Autowired ProgressRepository repo;
    @Autowired StringRedisTemplate redis;

    @Test
    void onlyTheFirstWinOverAPibEachDayKeepsItsPoints() {
        repo.award(ASH, Progress.EMPTY, List.of(
                win(ASH, MISTY, DAY1), win(ASH, MISTY, DAY1 + 1), // the second: a rematch
                new ScoreEvent(ASH, "CAUGHT", "Pidgey", 10, DAY1 + 2),
                win(ASH, "brock@x.y", DAY1 + 3), win(MISTY, ASH, DAY1 + 4), // another Pib; the other way round
                win(ASH, "", DAY1 + 5), win(ASH, "", DAY1 + 6), // nobody knows against whom
                win(ASH, MISTY, DAY1 + 2 * HOUR), win(ASH, MISTY, DAY1 + 3 * HOUR))); // the next day, then a rematch
        List<RecordId> ids = ids();

        assertThat(repo.unpayRematches(ZoneOffset.UTC)).isEqualTo(2);
        assertThat(repo.oldestFirst()).extracting(ScoreEvent::points).containsExactly(25, 0, 10, 25, 25, 25, 25, 25, 0);
        assertThat(ids()).isEqualTo(ids);
        assertThat(repo.rematches()).isEqualTo(Map.of(ASH, 2));

        assertThat(repo.unpayRematches(ZoneOffset.UTC)).isZero(); // again: nothing left to take
        assertThat(repo.rematches()).isEqualTo(Map.of(ASH, 2));

        repo.award(ASH, Progress.EMPTY, List.of(new ScoreEvent(ASH, "LINK_WIN", MISTY, 0, DAY1 + 4 * HOUR))); // one that never paid
        assertThat(repo.rematches()).isEqualTo(Map.of(ASH, 3));
        assertThat(repo.oldestFirst()).hasSize(10);

        repo.delete(ASH);
        assertThat(repo.rematches()).isEmpty();
    }

    private static ScoreEvent win(String user, String loser, long at) {
        return new ScoreEvent(user, "LINK_WIN", loser, 25, at);
    }

    private List<RecordId> ids() {
        return redis.opsForStream().range("pibs:events", Range.unbounded()).stream().map(MapRecord::getId).toList();
    }
}
