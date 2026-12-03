package dev.pppp.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.pppp.exception.NotFoundException;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.util.unit.DataSize;

class PpppPropertiesTest {
    @Test
    void defaultsAreTodaysValues() {
        var p = PpppProperties.defaults(List.of(), null);
        assertThat(p.consoles().inactivity()).isEqualTo(Duration.ofHours(1));
        assertThat(p.consoles().history()).isEqualTo(36);
        assertThat(p.consoles().max()).isZero();
        assertThat(p.gifts().waitingReminder()).isEqualTo(Duration.ofMinutes(30));
        assertThat(p.consoles().fast()).isEqualTo(4);
        assertThat(p.workers().role()).isEqualTo(PpppProperties.Role.ALL);
        assertThat(p.workers().role().runsConsoles()).isTrue();
        assertThat(p.workers().role().servesWeb()).isTrue();
        assertThat(p.workers().replyTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(p.workers().brain()).hasToString("ws://ppppv2-backend:8080/internal/worker");
        assertThat(p.brand().name()).isEqualTo("PPPPv2");
        assertThat(p.brand().players()).isEqualTo("Pibs");
        assertThat(p.wonder().perDay()).isEqualTo(1);
        assertThat(p.nearby().radarSteps()).isEqualTo(20);
        assertThat(p.nearby().waveSteps()).isEqualTo(3);
        assertThat(p.printer().maxWait()).isEqualTo(Duration.ofSeconds(60));
        assertThat(p.link().talkWithin()).isEqualTo(Duration.ofSeconds(20));
        assertThat(p.link().leaveReadings()).isEqualTo(3);
        assertThat(p.people().access()).isEqualTo(PpppProperties.Access.REQUESTS);
        assertThat(p.link().challengeTtl()).isEqualTo(Duration.ofSeconds(60));
        assertThat(p.chat().reactionEvery()).isEqualTo(Duration.ofMillis(250));
        assertThat(p.weekly().zone()).isEqualTo(ZoneId.of("Europe/Amsterdam"));
        assertThat(p.days().zone()).isEqualTo(ZoneId.of("UTC"));
        assertThat(p.cartridges().maxSize()).isEqualTo(DataSize.ofMegabytes(8));
        assertThat(p.retention().blackouts()).isEqualTo(Duration.ofDays(40));
        assertThat(p.retention().events()).isEqualTo(10_000);
    }

    @Test
    void aConfigMapValueOverridesOnlyItself() {
        var source = new MapConfigurationPropertySource(Map.of("pppp.retention.bloodstains", "12h", "pppp.days.zone", "America/New_York"));
        var p = new Binder(source).bindOrCreate("pppp", PpppProperties.class);
        assertThat(p.retention().bloodstains()).isEqualTo(Duration.ofHours(12));
        assertThat(p.retention().bloodstainsPerPlayer()).isEqualTo(50);
        assertThat(p.days().zone()).isEqualTo(ZoneId.of("America/New_York"));
    }

    @Test
    void everyFeatureIsOnUnlessSwitchedOff() {
        assertThat(PpppProperties.defaults(List.of(), null).flags().disabled()).isEmpty();
        var source = new MapConfigurationPropertySource(Map.of("pppp.features.wonder-trade", "false",
                "pppp.features.aaaa", "false", "pppp.features.chat", "true"));
        var f = new Binder(source).bindOrCreate("pppp", PpppProperties.class).flags();
        assertThat(f.disabled()).containsExactlyInAnyOrder(Feature.WONDER_TRADE, Feature.AAAA);
        assertThat(f.on(Feature.CHAT)).isTrue();
        assertThatThrownBy(() -> f.require(Feature.AAAA)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void aMistypedFeatureStopsStartUp() {
        var source = new MapConfigurationPropertySource(Map.of("pppp.features.wondertrades", "false"));
        assertThatThrownBy(() -> new Binder(source).bindOrCreate("pppp", PpppProperties.class))
                .isInstanceOf(BindException.class);
    }
}
