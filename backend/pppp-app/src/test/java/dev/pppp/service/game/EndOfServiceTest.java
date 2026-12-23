package dev.pppp.service.game;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pppp.TestRedis;
import dev.pppp.model.ScoreRow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
@DirtiesContext
@Import(TestRedis.class)
class EndOfServiceTest {
    static final Path DATA;
    static {
        try {
            DATA = Files.createTempDirectory("ppp-eol-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("pppp.data-dir", DATA::toString);
        r.add("pppp.jobs.end-of-service", () -> "1h"); // snapshots by hand below
    }

    @Autowired EndOfService eol;
    @Autowired StringRedisTemplate redis;
    @Autowired ObjectMapper json;

    @Test
    void copiesRedisOnceAtTheEnd() throws IOException {
        redis.opsForValue().set("pibs:weekly:2026-12-27", "{}");
        redis.opsForHash().putAll("pibs:player:a@b.c", Map.of("game", "pokemon-crystal"));
        redis.opsForZSet().add("pibs:scoreboard", "a@b.c", 120_000);
        redis.opsForSet().add("pibs:days:a@b.c", "2026-12-30", "2026-12-31");
        redis.opsForList().rightPush("pibs:gifts:a@b.c", "rare-candy:1");
        redis.opsForStream().add("pibs:events", Map.of("user", "a@b.c", "points", "5"));
        redis.opsForValue().set("pibs:terminal:token:x", "a@b.c");

        assertThat(eol.snapshot(EndOfService.AT.minusSeconds(1))).isFalse();
        assertThat(eol.snapshot(EndOfService.AT)).isTrue();
        assertThat(eol.snapshot(EndOfService.AT.plusSeconds(60))).isFalse(); // taken once

        JsonNode d = json.readTree(DATA.resolve("eol/snapshot.json").toFile());
        assertThat(d.has("pibs:terminal:token:x")).isFalse();
        assertThat(d.at("/pibs:weekly:2026-12-27/value").asText()).isEqualTo("{}");
        assertThat(d.at("/pibs:player:a@b.c/type").asText()).isEqualTo("hash");
        assertThat(d.at("/pibs:player:a@b.c/value/game").asText()).isEqualTo("pokemon-crystal");
        assertThat(d.at("/pibs:scoreboard/value/0/0").asText()).isEqualTo("a@b.c");
        assertThat(d.at("/pibs:scoreboard/value/0/1").asDouble()).isEqualTo(120_000);
        assertThat(d.at("/pibs:days:a@b.c/value").toString()).isEqualTo("[\"2026-12-30\",\"2026-12-31\"]");
        assertThat(d.at("/pibs:gifts:a@b.c/value/0").asText()).isEqualTo("rare-candy:1");
        assertThat(d.at("/pibs:events/type").asText()).isEqualTo("stream");
        assertThat(d.at("/pibs:events/value/0/1/points").asText()).isEqualTo("5");
    }

    @Test
    void keepsTheStandingsAsTheyWereAtTheEnd() {
        redis.opsForZSet().add("pibs:scoreboard", "final@b.c", 200_000);
        redis.opsForSet().add("pibs:days:final@b.c", "2026-12-30", "2026-12-31");
        redis.opsForHash().put("pibs:reign:best", "final@b.c", "1000|61000");

        assertThat(eol.keepStandings(EndOfService.AT.minusSeconds(1))).isFalse();
        assertThat(eol.standings()).isNull();
        assertThat(eol.keepStandings(EndOfService.AT)).isTrue();

        redis.opsForSet().add("pibs:days:final@b.c", "2027-01-01"); // played on: no longer counts
        assertThat(eol.keepStandings(EndOfService.AT.plusSeconds(60))).isFalse(); // kept once
        assertThat(eol.standings().rows()).extracting(ScoreRow::userId).contains("final@b.c");
        assertThat(eol.standings().days()).containsEntry("final@b.c", 2);
        assertThat(eol.standings().reigns()).containsEntry("final@b.c", 60_000L);
    }
}
