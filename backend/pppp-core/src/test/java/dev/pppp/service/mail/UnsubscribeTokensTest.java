package dev.pppp.service.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pppp.config.PpppProperties;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class UnsubscribeTokensTest {
    final UnsubscribeTokens tokens = new UnsubscribeTokens(PpppProperties.defaults(List.of(), Path.of(".")));

    @Test
    void aTokenIsGoodOnlyForItsUser() {
        String t = tokens.token("pib@x.y");
        assertTrue(tokens.valid("pib@x.y", t));
        assertFalse(tokens.valid("other@x.y", t));
        assertFalse(tokens.valid("pib@x.y", t + "x"));
        assertFalse(tokens.valid("pib@x.y", null));
    }

    @Test
    void theLinkCarriesUserAndToken() {
        assertEquals("https://pppp-v2.tomassir.io/api/v1/public/unsubscribe?u=pib%40x.y&t=" + tokens.token("pib@x.y"),
                tokens.link("pib@x.y"));
    }
}
