package dev.pppp.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.PathContainer;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * 404 for the endpoints of a switched-off feature (pppp.features.<name>: false), all listed here. Features reached another
 * way (a chat command, a socket, a job) are refused by their service.
 */
@Configuration
class FeatureGate implements WebMvcConfigurer, HandlerInterceptor {
    private static final Map<String, Feature> PATHS = Map.ofEntries(
            Map.entry("/api/v1/chat/**", Feature.CHAT),
            Map.entry("/api/v1/admin/chat/**", Feature.CHAT),
            Map.entry("/api/v1/me/prayers", Feature.PRAYERS),
            Map.entry("/api/v1/admin/players/*/prayers", Feature.PRAYERS),
            Map.entry("/api/v1/admin/players/*/god-message", Feature.GOD_MESSAGES),
            Map.entry("/api/v1/wave/**", Feature.WAVES),
            Map.entry("/api/v1/notes/**", Feature.NOTES),
            Map.entry("/api/v1/bloodstains/**", Feature.BLOODSTAINS),
            Map.entry("/api/v1/watch/**", Feature.SPECTATING),
            Map.entry("/api/v1/activity/reactions", Feature.FEED_REACTIONS),
            Map.entry("/api/v1/link/**", Feature.LINK_CABLE),
            Map.entry("/api/v1/admin/players/*/cable-club", Feature.LINK_CABLE),
            Map.entry("/api/v1/wonder-trade", Feature.WONDER_TRADE),
            Map.entry("/api/v1/me/days", Feature.DAILY_REWARDS),
            Map.entry("/api/v1/admin/gifts", Feature.MYSTERY_GIFTS),
            Map.entry("/api/v1/dex/group", Feature.GROUP_DEX),
            Map.entry("/api/v1/weekly", Feature.WEEKLY_REPORT),
            Map.entry("/api/v1/me/notifications", Feature.WEEKLY_EMAIL),
            Map.entry("/api/v1/me/konami", Feature.KONAMI));
    private static final Map<PathPattern, Feature> PATTERNS = PATHS.entrySet().stream().collect(java.util.stream.Collectors
            .toMap(e -> PathPatternParser.defaultInstance.parse(e.getKey()), Map.Entry::getValue));

    private final PpppProperties.Features features;

    FeatureGate(PpppProperties props) {
        this.features = props.flags();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!features.disabled().isEmpty()) registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        PathContainer path = PathContainer.parsePath(request.getRequestURI().substring(request.getContextPath().length()));
        PATTERNS.forEach((pattern, feature) -> {
            if (pattern.matches(path)) features.require(feature);
        });
        return true;
    }
}
