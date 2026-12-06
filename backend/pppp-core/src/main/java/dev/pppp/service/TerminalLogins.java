package dev.pppp.service;

import dev.pppp.exception.NotFoundException;
import dev.pppp.repository.TerminalLoginRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Signing in the terminal client (tui/), like the GitHub CLI's device flow: the terminal asks for a code (start),
 * the player types it on /terminal in a browser where they are signed in (approve), and the terminal, polling with
 * the code and its secret (claim), gets a token it sends as "Authorization: Bearer". Only a hash of the token is kept.
 */
@Service
public class TerminalLogins {
    static final Duration CODE_TTL = Duration.ofMinutes(10);
    static final Duration TOKEN_TTL = Duration.ofDays(180);
    /** No 0/O, 1/I, vowels (no words), easy to read out. */
    private static final String ALPHABET = "BCDFGHJKLMNPQRSTVWXZ23456789";

    public record Start(String code, String secret, long expiresIn) {}

    private final TerminalLoginRepository repo;
    private final SecureRandom random = new SecureRandom();

    public TerminalLogins(TerminalLoginRepository repo) {
        this.repo = repo;
    }

    public Start start() {
        String secret = randomToken();
        while (true) {
            StringBuilder code = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                if (i == 4) code.append('-');
                code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
            }
            if (repo.saveCode(code.toString(), secret, CODE_TTL)) return new Start(code.toString(), secret, CODE_TTL.toSeconds());
        }
    }

    /** 404 for a code that is unknown, expired or already approved. */
    public void approve(String userId, String code) {
        String c = normalize(code);
        Map<Object, Object> entry = repo.code(c);
        if (entry.isEmpty() || entry.containsKey("user")) throw new NotFoundException("That code has expired. Run pppp login again.");
        repo.approve(c, userId);
    }

    /** The token once the code is approved (only once), null while it waits; 404 when unknown, expired or not theirs. */
    public String claim(String code, String secret) {
        String c = normalize(code);
        Map<Object, Object> entry = repo.code(c);
        Object saved = entry.get("secret");
        if (saved == null || secret == null || !MessageDigest.isEqual(
                saved.toString().getBytes(StandardCharsets.UTF_8), secret.getBytes(StandardCharsets.UTF_8))) {
            throw new NotFoundException("That code has expired. Run pppp login again.");
        }
        Object user = entry.get("user");
        if (user == null) return null;
        repo.deleteCode(c);
        String token = randomToken();
        repo.saveToken(hash(token), user.toString(), TOKEN_TTL);
        return token;
    }

    /** The user a token signs in, or null. */
    public String userOf(String token) {
        return token == null || token.isBlank() ? null : repo.user(hash(token));
    }

    public void revoke(String token) {
        repo.deleteToken(hash(token));
    }

    static String normalize(String code) {
        String c = code == null ? "" : code.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        return c.length() == 8 ? c.substring(0, 4) + "-" + c.substring(4) : c;
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
