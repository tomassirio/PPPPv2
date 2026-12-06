package dev.pppp.service.mail;

import dev.pppp.config.PpppProperties;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * The unsubscribe link in each mail: HMAC-SHA256 of the user id, keyed by pppp.mail.unsubscribe-secret, so the link
 * works without signing in and only for that user. With no secret set (local runs) a random key per start: links from
 * before a restart stop working, which is fine there.
 */
@Service
public class UnsubscribeTokens {
    private static final Logger log = LoggerFactory.getLogger(UnsubscribeTokens.class);

    private final byte[] key;
    private final String base;

    public UnsubscribeTokens(PpppProperties props) {
        String secret = props.mail().unsubscribeSecret();
        if (secret.isBlank()) {
            if (props.mail().enabled())
                log.error("PPPP_MAIL_UNSUBSCRIBE_SECRET is empty with mail on: unsubscribe links in every mail already "
                        + "sent break on each restart. Set it (pppp.mail.unsubscribe-secret).");
            key = new byte[32];
            new SecureRandom().nextBytes(key);
        } else {
            key = secret.getBytes(StandardCharsets.UTF_8);
        }
        base = props.mail().baseUrl().replaceAll("/+$", "");
    }

    public String token(String userId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] sig = mac.doFinal(userId.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256", e);
        }
    }

    public boolean valid(String userId, String token) {
        if (userId == null || token == null) return false;
        return MessageDigest.isEqual(token(userId).getBytes(StandardCharsets.UTF_8),
                token.getBytes(StandardCharsets.UTF_8));
    }

    public String link(String userId) {
        return base + "/api/v1/public/unsubscribe?u=" + URLEncoder.encode(userId, StandardCharsets.UTF_8) + "&t="
                + token(userId);
    }
}
