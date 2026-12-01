package dev.pppp.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.util.unit.DataSize;

class PpppPropertiesTest {
    @Test
    void defaultsAreTodaysValues() {
        var p = PpppProperties.defaults(List.of(), null);
        assertThat(p.consoles().inactivity()).isEqualTo(Duration.ofHours(1));
        assertThat(p.consoles().history()).isEqualTo(36);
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
        assertThat(p.retention().bloodstainsPerPlayer()).isEqualTo(5);
        assertThat(p.days().zone()).isEqualTo(ZoneId.of("America/New_York"));
    }
}
