package dev.pppp.service.mail;

import dev.pppp.config.PpppProperties;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.io.UnsupportedEncodingException;
import java.util.Map;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Sends one HTML mail through the SMTP relay in pppp.mail (Brevo, STARTTLS on 587, as Wanderer does). With mail off it
 * only logs the subject and recipient. The images are inline parts the HTML names as cid:{id}.
 */
@Service
public class Mailer {
    private static final Logger log = LoggerFactory.getLogger(Mailer.class);

    private final PpppProperties.Mail cfg;
    private final boolean brain;
    private final JavaMailSenderImpl sender = new JavaMailSenderImpl();

    public Mailer(PpppProperties props) {
        this.cfg = props.mail();
        this.brain = props.workers().role().servesWeb();
        sender.setHost(cfg.host());
        sender.setPort(cfg.port());
        sender.setUsername(cfg.username());
        sender.setPassword(cfg.password());
        sender.setDefaultEncoding("UTF-8");
        Properties p = sender.getJavaMailProperties();
        p.put("mail.smtp.auth", "true");
        p.put("mail.smtp.starttls.enable", "true");
        p.put("mail.smtp.starttls.required", "true");
        p.put("mail.smtp.connectiontimeout", "10000");
        p.put("mail.smtp.timeout", "10000");
        p.put("mail.smtp.writetimeout", "10000");
    }

    public boolean enabled() {
        return cfg.enabled();
    }

    /** A wrong key shows in the start-up log rather than on Sunday; never stops start-up. */
    @EventListener(ApplicationReadyEvent.class)
    void check() {
        if (!brain) return;
        if (!cfg.enabled()) {
            log.info("Mail off (pppp.mail.enabled=false): mails are only logged");
            return;
        }
        if (cfg.password().isBlank()) {
            log.warn("PPPP_MAIL_PASSWORD is empty: the SMTP relay will refuse every mail");
            return;
        }
        try {
            sender.testConnection();
            log.info("SMTP {}:{} as {}: connected", cfg.host(), cfg.port(), cfg.username());
        } catch (MessagingException e) {
            log.error("SMTP {}:{} as {} failed: {}. For Brevo the password is an SMTP key, not the account password",
                    cfg.host(), cfg.port(), cfg.username(), e.getMessage());
        }
    }

    /** True when sent, false when mail is off (logged only). Throws when the relay refuses it. */
    public boolean send(String to, String subject, String html, Map<String, byte[]> images, Map<String, String> headers)
            throws MessagingException {
        MimeMessage m = message(to, subject, html, images, headers);
        if (!cfg.enabled()) {
            log.info("Mail off: would send \"{}\" to {}", subject, to);
            return false;
        }
        sender.send(m);
        return true;
    }

    MimeMessage message(String to, String subject, String html, Map<String, byte[]> images, Map<String, String> headers)
            throws MessagingException {
        MimeMessage m = sender.createMimeMessage();
        MimeMessageHelper h = new MimeMessageHelper(m, MimeMessageHelper.MULTIPART_MODE_RELATED, "UTF-8");
        try {
            h.setFrom(cfg.from(), cfg.fromName());
        } catch (UnsupportedEncodingException e) {
            throw new MessagingException("From name " + cfg.fromName(), e);
        }
        h.setTo(to);
        h.setSubject(subject);
        h.setText(html, true); // before the inline parts, as MimeMessageHelper wants
        for (Map.Entry<String, byte[]> e : images.entrySet())
            h.addInline(e.getKey(), new ByteArrayResource(e.getValue()), "image/png");
        for (Map.Entry<String, String> e : headers.entrySet()) m.setHeader(e.getKey(), e.getValue());
        return m;
    }
}
