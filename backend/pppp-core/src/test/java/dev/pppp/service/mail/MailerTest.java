package dev.pppp.service.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pppp.config.PpppProperties;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MailerTest {
    final Mailer mailer = new Mailer(PpppProperties.defaults(List.of(), Path.of(".")));

    @Test
    void offByDefaultSoNothingIsSent() throws Exception {
        assertFalse(mailer.enabled());
        assertFalse(mailer.send("pib@x.y", "Hi", "<p>Hi</p>", Map.of(), Map.of()));
    }

    @Test
    void buildsAnHtmlMailWithInlineImagesAndHeaders() throws Exception {
        MimeMessage m = mailer.message("pib@x.y", "PPPPv2 weekly", "<img src=\"cid:mon-25\">",
                Map.of("mon-25", new byte[] {(byte) 0x89, 'P', 'N', 'G'}),
                Map.of("List-Unsubscribe", "<https://x/u>"));
        m.saveChanges();
        assertEquals("PPPPv2 weekly", m.getSubject());
        assertEquals("pib@x.y", m.getAllRecipients()[0].toString());
        assertTrue(m.getFrom()[0].toString().contains("ppppv2@tomassir.io"));
        assertEquals("<https://x/u>", m.getHeader("List-Unsubscribe")[0]);
        MimeMultipart related = (MimeMultipart) m.getContent();
        assertEquals(2, related.getCount()); // the HTML and one image
        assertTrue(related.getBodyPart(1).getHeader("Content-ID")[0].contains("mon-25"));
    }
}
