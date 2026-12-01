package dev.pppp.controller;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The settings the browser needs (anonymous, like the rest of /public): read once at start-up by config.svelte.ts, so
 * a ConfigMap change reaches the page without a frontend rebuild. Never put a secret here.
 */
@RestController
class ConfigController {
    /**
     * challengeSeconds: how long a link challenge waits (the countdown bar); chatMaxLength: the longest chat line;
     * weeklyZone, weeklyAt ("HH:mm"): the weekly report shows from Sunday at that time in that zone; nicknameMaxLength:
     * the longest nickname; daysZone: where a day starts (daily rewards, Wonder Trade, the scoreboard's moves);
     * disabled: the features switched off (Feature.key: "wonder-trade"), for the page to hide.
     */
    record Config(long challengeSeconds, int chatMaxLength, String weeklyZone, String weeklyAt, int nicknameMaxLength,
                  String daysZone, List<String> disabled) {}

    private final Config config;

    ConfigController(PpppProperties props) {
        this.config = new Config(props.link().challengeTtl().toSeconds(), props.chat().maxLength(),
                props.weekly().zone().getId(), props.weekly().at().toString(), props.people().nicknameMax(),
                props.days().zone().getId(), props.features().disabled().stream().map(Feature::key).sorted().toList());
    }

    @GetMapping("/api/v1/public/config")
    Config config() {
        return config;
    }
}
