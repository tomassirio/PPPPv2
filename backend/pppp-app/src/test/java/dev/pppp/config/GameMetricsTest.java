package dev.pppp.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.pppp.TestRedis;
import dev.pppp.model.ChatMessage;
import dev.pppp.model.LiveEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.time.ZoneOffset;
import org.mockito.Answers;
import org.mockito.Mockito;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@AutoConfigureObservability
@Import(TestRedis.class)
class GameMetricsTest {
    @Autowired MockMvc mvc;
    @Autowired ApplicationEventPublisher events;
    @Autowired dev.pppp.service.ActivityService activity;

    @Test
    void prometheusListsTheGameWithoutSigningIn() throws Exception {
        activity.played("a@b.c");
        activity.played("a@b.c"); // once a day
        events.publishEvent(new LiveEvent("CHAT_MESSAGE", new ChatMessage("1", "a@b.c", "A", "hi", "USER", 0L, null)));
        String body = mvc.perform(get("/actuator/prometheus")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).contains("pppp_consoles{state=\"RUNNING\"} 0.0", "pppp_players_online 0.0",
                "pppp_websockets{endpoint=\"screen\"}", "pppp_link_sessions{kind=\"TRADE\"} 0.0", "pppp_players_reached{step=\"4 champion\"} 0.0",
                "pppp_players_by_badges{badges=\"16\"} 0.0", "pppp_pokemon_caught 0.0", "pppp_players_active{window=\"today\"} 1.0", "pppp_players_returned{after=\"1d\"} 0.0",
                "pppp_gifts{state=\"sent\"} 0.0", "pppp_access_requests 0.0", "pppp_shinies 0.0", "pppp_play_session_seconds_count",
                "pppp_events_total{detail=\"USER\",kind=\"\",type=\"CHAT_MESSAGE\"} 1.0", "jvm_memory_used_bytes",
                "pppp_bloodstains 0.0", "pppp_group_dex{state=\"caught\"} 0.0", "pppp_wonder_pool 0.0",
                "pppp_aaaa_calls{call=\"beaten\"} 0.0", "pppp_konami_gifts 0.0", "pppp_consoles_max 0.0");
    }

    @Test
    void aWorkerExposesOnlyItsConsoles() {
        PpppProperties props = Mockito.mock(PpppProperties.class, Answers.RETURNS_DEEP_STUBS);
        Mockito.when(props.workers().role()).thenReturn(PpppProperties.Role.WORKER);
        Mockito.when(props.consoles().max()).thenReturn(6);
        PpppProperties.Days days = Mockito.mock(PpppProperties.Days.class);
        Mockito.when(days.zone()).thenReturn(ZoneOffset.UTC);
        Mockito.when(props.days()).thenReturn(days);
        PpppProperties.Retention retention = Mockito.mock(PpppProperties.Retention.class);
        Mockito.when(retention.bloodstains()).thenReturn(Duration.ofHours(48));
        Mockito.when(props.retention()).thenReturn(retention);
        SimpleMeterRegistry r = new SimpleMeterRegistry();
        GameMetrics metrics = new GameMetrics(null, null, null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, props);
        metrics.bindTo(r);
        metrics.count(new LiveEvent("CHAT_MESSAGE", new ChatMessage("1", "a@b.c", "A", "hi", "USER", 0L, null)));
        assertThat(r.getMeters()).extracting(m -> m.getId().getName())
                .contains("pppp_consoles", "pppp_console_speed_min", "pppp_emulator_cpu_cores", "pppp_consoles_max")
                .doesNotContain("pppp_players_online", "pppp_pokemon_caught", "pppp_link_sessions", "pppp_events_total");
        assertThat(r.get("pppp_consoles_max").gauge().value()).isEqualTo(6);
    }

    @Test
    void cartridgesFoldIntoGames() {
        assertThat(GameMetrics.game("pokemon-crystal-version-usa-europe-rev-1")).isEqualTo("crystal");
        assertThat(GameMetrics.game("pokemon-red-patched")).isEqualTo("red");
        assertThat(GameMetrics.game("tetris")).isEqualTo("other");
        assertThat(GameMetrics.hours("12:30")).isEqualTo(12.5);
        assertThat(GameMetrics.hours(null)).isZero();
    }
}
