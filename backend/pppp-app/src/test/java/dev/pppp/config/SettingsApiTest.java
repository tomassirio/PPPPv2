package dev.pppp.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import dev.pppp.TestRedis;
import dev.pppp.repository.WonderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/** Brand, fast speed, Wonder Trades a day and wave reach reach the browser; job intervals take duration strings. */
@SpringBootTest(properties = {"pppp.brand.name=Pokeparty", "pppp.brand.player=Trainer", "pppp.brand.players=Trainers",
        "pppp.consoles.fast=2", "pppp.wonder.per-day=2", "pppp.nearby.wave-steps=5", "pppp.jobs.bloodstains=750ms",
        "pppp.jobs.sweep=10s"})
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class SettingsApiTest {
    @Autowired MockMvc mvc;
    @Autowired WonderRepository wonder;
    @Autowired StringRedisTemplate redis;

    @Test
    void theBrowserGetsTheSettings() throws Exception {
        mvc.perform(get("/api/v1/public/config"))
                .andExpect(jsonPath("$.brand.name").value("Pokeparty"))
                .andExpect(jsonPath("$.brand.players").value("Trainers"))
                .andExpect(jsonPath("$.brand.title").value("Pibs & Pibettes Play Pokémon V2"))
                .andExpect(jsonPath("$.brand.logo").value(""))
                .andExpect(jsonPath("$.fast").value(2.0))
                .andExpect(jsonPath("$.wonderPerDay").value(2))
                .andExpect(jsonPath("$.waveSteps").value(5));
    }

    @Test
    void wonderTradesAreCountedPerDay() {
        redis.opsForValue().set("pibs:wonder:day:old@x.y", "2026-12-01"); // written before the count: one trade
        assertThat(wonder.tradesOn("old@x.y", "2026-12-01")).isEqualTo(1);
        assertThat(wonder.tradesOn("old@x.y", "2026-12-02")).isZero();
        wonder.traded("old@x.y", "2026-12-01");
        assertThat(wonder.tradesOn("old@x.y", "2026-12-01")).isEqualTo(2);
        wonder.traded("old@x.y", "2026-12-02");
        assertThat(wonder.tradesOn("old@x.y", "2026-12-02")).isEqualTo(1);
    }
}
