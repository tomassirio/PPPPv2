# Settings sidebar and weekly report email: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Settings moves out of the account dropdown into a sidebar dialog (UI / Controller / Other); players can opt in
to the weekly report by email (Brevo SMTP); three small per-browser settings (phone buzz, auto-open dialogs, chat on
screen).

**Architecture:** Backend: a `Mailer` (core, Spring's `JavaMailSenderImpl` built from `pppp.mail`), a
`WeeklyMailRepository` (Redis sets), `WeeklyStory` (Java port of `frontend/src/lib/weekly.ts`), `WeeklyMail` (the
email-safe HTML of the full report), `WeeklyMailer` (hourly Sunday job, brain only), `NotificationController`
(opt-in + signed unsubscribe). Frontend: a shared `settings` store opens one `SettingsDialog` mounted in the root
layout; the dialog becomes a rail + three section components.

**Tech Stack:** Spring Boot 3.5.16 / Java 25 / Maven (`spring-boot-starter-mail`), Redis (StringRedisTemplate),
SvelteKit + Svelte 5 runes, Vitest.

Spec: `docs/superpowers/specs/2026-12-06-settings-and-weekly-email-design.md`.

## Global Constraints

- Java: import classes, never write `java.util.List` etc. inline (memory "no qualified names"). New code only; don't
  rewrite existing qualified names.
- No interfaces with one implementation; no speculative config.
- Errors: services throw domain exceptions; `ApiExceptionHandler` maps IllegalArgumentException 400,
  ForbiddenException 403, NotFoundException 404, IllegalStateException 409.
- User id = lower-cased email = the address mails go to.
- A new setting goes in three places: `PpppProperties`, `backend/chart/templates/configmap.yaml`,
  `backend/chart/values.yaml` `application`. Secrets come from env (Secret `ppppv2-backend-env`), never the ConfigMap:
  `PPPP_MAIL_PASSWORD` -> `pppp.mail.password`, `PPPP_MAIL_UNSUBSCRIBE_SECRET` -> `pppp.mail.unsubscribe-secret`
  (Spring relaxed binding, as `PPPP_WORKERS_SECRET` already does).
- Mail defaults: `enabled false`, host `smtp-relay.brevo.com`, port 587, from `ppppv2@tomassir.io`, from-name
  `PPPPv2`, base-url `https://pppp-v2.tomassir.io`. values.yaml username `a39a49001@smtp-brevo.com` (wanderer's Brevo
  SMTP login).
- Redis keys (new): set `pibs:weekly:subscribers` (user ids opted in; NOT removed by a player reset: the
  `pibs:player:{userId}` hash is deleted on reset, which is why opt-in lives here, not as a hash field as the spec first
  said); set `pibs:weekly:mailed:{sunday yyyy-MM-dd}` (60-day TTL = `pppp.retention.weekly-reports`).
- Feature flag `weekly-email` (`Feature.WEEKLY_EMAIL`), on by default, in values.yaml as `weeklyEmail: true`.
- Frontend: backend calls only via `#lib/api.ts`; imports with the emitted extension (`#lib/x.svelte.ts` style as the
  files around use); tokens not hex on page backgrounds; real buttons/labels; respect reduced motion.
- Commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Build/test: backend `cd backend && mvn -q test` (Docker needed for pppp-app tests); frontend
  `cd frontend && npm run check && npm test && npm run build`.

---

## File structure

Backend (`backend/`):
- Modify `pppp-core/pom.xml`: add `spring-boot-starter-mail`.
- Modify `pppp-core/src/main/java/dev/pppp/config/PpppProperties.java`: `Mail` record + component.
- Modify `pppp-core/src/main/java/dev/pppp/config/Feature.java`: `WEEKLY_EMAIL`.
- Create `pppp-core/src/main/java/dev/pppp/service/mail/Mailer.java`: sends one MIME mail (or logs it when off).
- Create `pppp-core/src/main/java/dev/pppp/service/mail/UnsubscribeTokens.java`: HMAC token for a user id.
- Create `pppp-core/src/main/java/dev/pppp/repository/WeeklyMailRepository.java`: the two Redis sets.
- Create `pppp-core/src/main/java/dev/pppp/service/game/WeeklyStory.java`: port of weekly.ts.
- Create `pppp-core/src/main/java/dev/pppp/service/game/WeeklyMail.java`: report -> subject + HTML + images.
- Create `pppp-core/src/main/java/dev/pppp/service/game/WeeklyMailer.java`: the Sunday job.
- Create `pppp-app/src/main/java/dev/pppp/controller/NotificationController.java`: `/me/notifications`,
  `/public/unsubscribe`.
- Modify `pppp-app/src/main/java/dev/pppp/config/FeatureGate.java`, `.../controller/ConfigController.java`.
- Modify `chart/values.yaml`, `chart/templates/configmap.yaml`.
- Tests: `pppp-core/src/test/java/dev/pppp/service/mail/MailerTest.java`, `.../mail/UnsubscribeTokensTest.java`,
  `.../service/game/WeeklyStoryTest.java`, `.../service/game/WeeklyMailTest.java`,
  `pppp-app/src/test/java/dev/pppp/controller/NotificationApiTest.java`.

Frontend (`frontend/src/`):
- Create `lib/settings.svelte.ts` (dialog open/section), `lib/buzz.svelte.ts` (+ `lib/buzz.test.ts`),
  `lib/autoOpen.svelte.ts`.
- Create `lib/components/settings/UiSettings.svelte`, `KeysSettings.svelte`, `OtherSettings.svelte`.
- Modify `lib/components/SettingsDialog.svelte` (rail + sections only), `ShellPicker.svelte` (inline mode; the
  swatch opens Settings), `UserMenu.svelte`, `routes/+layout.svelte`, `routes/play/+page.svelte`, `daily.svelte.ts`,
  `WeeklyReport.svelte`, and the six `navigator.vibrate` call sites.
- Modify `lib/changelog.svelte.ts`, `CLAUDE.md`.

---

### Task 1: Mail config and `Mailer`

**Files:**
- Modify: `backend/pppp-core/pom.xml`
- Modify: `backend/pppp-core/src/main/java/dev/pppp/config/PpppProperties.java`
- Modify: `backend/pppp-core/src/main/java/dev/pppp/config/Feature.java`
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/mail/Mailer.java`
- Modify: `backend/chart/values.yaml`, `backend/chart/templates/configmap.yaml`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/mail/MailerTest.java`

**Interfaces:**
- Produces: `PpppProperties.mail()` -> `PpppProperties.Mail(boolean enabled, String host, int port, String username,
  String password, String from, String fromName, String baseUrl, String unsubscribeSecret)`;
  `Feature.WEEKLY_EMAIL` (key `weekly-email`);
  `Mailer(PpppProperties props)`, `boolean Mailer.enabled()`,
  `boolean Mailer.send(String to, String subject, String html, Map<String, byte[]> images, Map<String, String> headers) throws MessagingException`
  (false = mail off, only logged), package-private `MimeMessage Mailer.message(...)` same params.

- [ ] **Step 1: Add the dependency**

In `backend/pppp-core/pom.xml`, after the `spring-boot-starter-validation` dependency:

```xml
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-mail</artifactId>
        </dependency>
```

(No `spring.mail.host` is set anywhere, so Boot's MailSenderAutoConfiguration stays off; `Mailer` builds its own
sender.)

- [ ] **Step 2: Add the `Mail` record and component**

In `PpppProperties.java` add `@DefaultValue Mail mail` as the last record component (after `@DefaultValue Workers workers`),
and pass `d.mail` last in `defaults(...)`:

```java
                             @DefaultValue Konami konami, @DefaultValue Workers workers, @DefaultValue Mail mail) {
```

```java
                d.cartridges, d.progress, d.retention, d.features, d.gifts, d.brand, d.wonder, d.nearby, d.printer, d.rom, d.konami, d.workers, d.mail);
```

Next to the `Weekly` record add:

```java
    /**
     * Mailer: the SMTP relay (Brevo) the weekly report goes out through. enabled false: mails are only logged (local
     * runs, tests). password: env PPPP_MAIL_PASSWORD (a Brevo SMTP key); unsubscribeSecret: env
     * PPPP_MAIL_UNSUBSCRIBE_SECRET, signs the unsubscribe links. baseUrl: where links in a mail point.
     */
    public record Mail(@DefaultValue("false") boolean enabled, @DefaultValue("smtp-relay.brevo.com") String host,
                       @DefaultValue("587") int port, @DefaultValue("") String username,
                       @DefaultValue("") String password, @DefaultValue("ppppv2@tomassir.io") String from,
                       @DefaultValue("PPPPv2") String fromName,
                       @DefaultValue("https://pppp-v2.tomassir.io") String baseUrl,
                       @DefaultValue("") String unsubscribeSecret) {}
```

Check for other `new PpppProperties(` calls: `grep -rn "new PpppProperties(" backend --include=*.java`. Add `d.mail()`
or `props.mail()` as the last argument to each one found.

- [ ] **Step 3: Add the feature**

In `Feature.java`, after `WEEKLY_REPORT,`:

```java
    /** The weekly report by email for those who opt in (Settings › Other). */
    WEEKLY_EMAIL,
```

- [ ] **Step 4: Write the failing test**

`backend/pppp-core/src/test/java/dev/pppp/service/mail/MailerTest.java`:

```java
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
        MimeMultipart related = (MimeMultipart) ((MimeMultipart) m.getContent()).getBodyPart(0).getContent();
        assertEquals(2, related.getCount()); // the HTML and one image
        assertTrue(related.getBodyPart(1).getHeader("Content-ID")[0].contains("mon-25"));
    }
}
```

Note: with `MULTIPART_MODE_RELATED`, `MimeMessageHelper` makes the root multipart the "related" one directly. If the
second assertion block fails because `m.getContent()` is already the related multipart, change it to
`MimeMultipart related = (MimeMultipart) m.getContent();` (the assertion on 2 parts and the Content-ID stay).

- [ ] **Step 5: Run it to see it fail**

Run: `cd backend && mvn -q -pl pppp-core -am test -Dtest=MailerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure, `Mailer` not found.

- [ ] **Step 6: Write `Mailer`**

`backend/pppp-core/src/main/java/dev/pppp/service/mail/Mailer.java`:

```java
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
```

- [ ] **Step 7: Run the test**

Run: `cd backend && mvn -q -pl pppp-core -am test -Dtest=MailerTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS (adjust the multipart line as noted in Step 4 if needed).

- [ ] **Step 8: Chart: values and ConfigMap**

`backend/chart/values.yaml`, after the `weekly:` block (zone/at):

```yaml
  mail:                   # the weekly report by email (Brevo SMTP relay); password: PPPP_MAIL_PASSWORD in the secret
    enabled: true
    host: smtp-relay.brevo.com
    port: 587
    username: a39a49001@smtp-brevo.com   # Brevo SMTP login (as Wanderer's)
    from: ppppv2@tomassir.io             # tomassir.io verified in Brevo
    fromName: PPPPv2
    baseUrl: https://pppp-v2.tomassir.io # links in the mail
```

In the `features:` list after `weeklyReport: true`: `    weeklyEmail: true`.

Change the secrets comment above `secretName:` to:
`# The backend's secrets (GOOGLE_CLIENT_SECRET, PPPP_WORKERS_SECRET, PPPP_MAIL_PASSWORD, PPPP_MAIL_UNSUBSCRIBE_SECRET), made by turing-pi-server's cluster-secrets`

`backend/chart/templates/configmap.yaml`, after the `weekly:` block:

```yaml
      mail:
        enabled: {{ .Values.application.mail.enabled }}
        host: {{ .Values.application.mail.host | quote }}
        port: {{ .Values.application.mail.port }}
        username: {{ .Values.application.mail.username | quote }}
        from: {{ .Values.application.mail.from | quote }}
        from-name: {{ .Values.application.mail.fromName | quote }}
        base-url: {{ .Values.application.mail.baseUrl | quote }}
```

and after `weekly-report: ...` in `features:`:
`        weekly-email: {{ .Values.application.features.weeklyEmail }}`

Run: `helm template backend/chart | grep -A8 "      mail:"` (if helm is installed). Expected: the block with the values.

- [ ] **Step 9: Whole backend still builds**

Run: `cd backend && mvn -q -DskipTests package`
Expected: BUILD SUCCESS (no output from -q).

- [ ] **Step 10: Commit**

```bash
git add backend/pppp-core/pom.xml backend/pppp-core/src/main/java/dev/pppp/config backend/pppp-core/src/main/java/dev/pppp/service/mail backend/pppp-core/src/test/java/dev/pppp/service/mail backend/chart
git commit -m "Mail: Mailer over the Brevo SMTP relay (pppp.mail, off by default)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 2: Opt-in, unsubscribe, config flag

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/repository/WeeklyMailRepository.java`
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/mail/UnsubscribeTokens.java`
- Create: `backend/pppp-app/src/main/java/dev/pppp/controller/NotificationController.java`
- Modify: `backend/pppp-app/src/main/java/dev/pppp/config/FeatureGate.java`
- Modify: `backend/pppp-app/src/main/java/dev/pppp/controller/ConfigController.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/mail/UnsubscribeTokensTest.java`,
  `backend/pppp-app/src/test/java/dev/pppp/controller/NotificationApiTest.java`

**Interfaces:**
- Consumes: `PpppProperties.mail()`, `Feature.WEEKLY_EMAIL`, `Mailer.enabled()` (Task 1).
- Produces:
  - `WeeklyMailRepository`: `boolean subscribed(String userId)`, `void subscribe(String userId, boolean on)`,
    `Set<String> subscribers()`, `boolean claim(LocalDate sunday, String userId)` (true = not mailed yet, now marked),
    `void unclaim(LocalDate sunday, String userId)`.
  - `UnsubscribeTokens(PpppProperties props)` (Spring `@Service`): `String token(String userId)`,
    `boolean valid(String userId, String token)`, `String link(String userId)` (absolute URL).
  - REST: `GET /api/v1/me/notifications` -> `{weeklyEmail: boolean, email: string}`;
    `PUT /api/v1/me/notifications` body `{weeklyEmail: boolean}` -> same shape;
    `GET|POST /api/v1/public/unsubscribe?u=&t=` -> HTML page (403 on a bad token).
  - `/api/v1/public/config` gains `mail: boolean` (= `pppp.mail.enabled`).

- [ ] **Step 1: Failing token test**

`backend/pppp-core/src/test/java/dev/pppp/service/mail/UnsubscribeTokensTest.java`:

```java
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
```

- [ ] **Step 2: Run it to see it fail**

Run: `cd backend && mvn -q -pl pppp-core -am test -Dtest=UnsubscribeTokensTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure, `UnsubscribeTokens` not found.

- [ ] **Step 3: Write `UnsubscribeTokens`**

```java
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
import org.springframework.stereotype.Service;

/**
 * The unsubscribe link in each mail: HMAC-SHA256 of the user id, keyed by pppp.mail.unsubscribe-secret, so the link
 * works without signing in and only for that user. With no secret set (local runs) a random key per start: links from
 * before a restart stop working, which is fine there.
 */
@Service
public class UnsubscribeTokens {
    private final byte[] key;
    private final String base;

    public UnsubscribeTokens(PpppProperties props) {
        String secret = props.mail().unsubscribeSecret();
        if (secret.isBlank()) {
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
```

- [ ] **Step 4: Run the token test**

Run: same as Step 2. Expected: PASS.

- [ ] **Step 5: Write `WeeklyMailRepository`**

```java
package dev.pppp.repository;

import dev.pppp.config.PpppProperties;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/**
 * The weekly report by email. "pibs:weekly:subscribers": the players who opted in (a set of user ids; kept across a
 * player reset, like key bindings). "pibs:weekly:mailed:{sunday}": who that Sunday's mail already went to, so a
 * restart or the next hourly run never mails anyone twice (kept as long as the reports).
 */
@Repository
public class WeeklyMailRepository {
    private static final String SUBSCRIBERS = "pibs:weekly:subscribers";

    private final StringRedisTemplate redis;
    private final Duration keep;

    public WeeklyMailRepository(StringRedisTemplate redis, PpppProperties props) {
        this.redis = redis;
        this.keep = props.retention().weeklyReports();
    }

    public boolean subscribed(String userId) {
        return Boolean.TRUE.equals(redis.opsForSet().isMember(SUBSCRIBERS, userId));
    }

    public void subscribe(String userId, boolean on) {
        if (on) redis.opsForSet().add(SUBSCRIBERS, userId);
        else redis.opsForSet().remove(SUBSCRIBERS, userId);
    }

    public Set<String> subscribers() {
        Set<String> s = redis.opsForSet().members(SUBSCRIBERS);
        return s == null ? Set.of() : s;
    }

    /** True when this Sunday's mail has not gone to them yet; marks it as gone. */
    public boolean claim(LocalDate sunday, String userId) {
        String key = mailed(sunday);
        Long added = redis.opsForSet().add(key, userId);
        redis.expire(key, keep);
        return added != null && added > 0;
    }

    /** A send that failed: the next run tries again. */
    public void unclaim(LocalDate sunday, String userId) {
        redis.opsForSet().remove(mailed(sunday), userId);
    }

    private static String mailed(LocalDate sunday) {
        return "pibs:weekly:mailed:" + sunday;
    }
}
```

(Check the annotation the other repositories use: `grep -n "^@" backend/pppp-core/src/main/java/dev/pppp/repository/PlayerRepository.java`;
use the same one, `@Repository` or `@Component`.)

- [ ] **Step 6: Failing API test**

`backend/pppp-app/src/test/java/dev/pppp/controller/NotificationApiTest.java`:

```java
package dev.pppp.controller;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.pppp.TestRedis;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.service.mail.UnsubscribeTokens;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@DirtiesContext
@AutoConfigureMockMvc
@Import(TestRedis.class)
class NotificationApiTest {
    static final RequestPostProcessor PIB = user("pib@x.y").roles("PLAYER");

    @Autowired MockMvc mvc;
    @Autowired WeeklyMailRepository repo;
    @Autowired UnsubscribeTokens tokens;

    @Test
    void optsInAndOut() throws Exception {
        mvc.perform(get("/api/v1/me/notifications").with(PIB)).andExpect(status().isOk())
                .andExpect(jsonPath("$.weeklyEmail").value(false)).andExpect(jsonPath("$.email").value("pib@x.y"));
        mvc.perform(put("/api/v1/me/notifications").with(PIB).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"weeklyEmail\":true}")).andExpect(jsonPath("$.weeklyEmail").value(true));
        assertTrue(repo.subscribed("pib@x.y"));
        mvc.perform(put("/api/v1/me/notifications").with(PIB).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"weeklyEmail\":false}")).andExpect(jsonPath("$.weeklyEmail").value(false));
        assertFalse(repo.subscribed("pib@x.y"));
    }

    @Test
    void theUnsubscribeLinkWorksSignedOutWithItsToken() throws Exception {
        repo.subscribe("link@x.y", true);
        mvc.perform(get("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", "nope"))
                .andExpect(status().isForbidden());
        assertTrue(repo.subscribed("link@x.y"));
        mvc.perform(get("/api/v1/public/unsubscribe").param("u", "link@x.y").param("t", tokens.token("link@x.y")))
                .andExpect(status().isOk()).andExpect(content().string(Matchers.containsString("weekly report")));
        assertFalse(repo.subscribed("link@x.y"));
    }

    @Test
    void oneClickPostNeedsNoCsrf() throws Exception {
        repo.subscribe("post@x.y", true);
        mvc.perform(post("/api/v1/public/unsubscribe").param("u", "post@x.y").param("t", tokens.token("post@x.y")))
                .andExpect(status().isOk());
        assertFalse(repo.subscribed("post@x.y"));
    }

    @Test
    void configSaysWhetherMailIsOn() throws Exception {
        mvc.perform(get("/api/v1/public/config")).andExpect(jsonPath("$.mail").value(false));
    }
}
```

- [ ] **Step 7: Run it to see it fail**

Run: `cd backend && mvn -q -pl pppp-app -am test -Dtest=NotificationApiTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: FAIL (404s / missing `$.mail`).

- [ ] **Step 8: Write `NotificationController`**

```java
package dev.pppp.controller;

import dev.pppp.exception.ForbiddenException;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.security.CurrentUser;
import dev.pppp.service.mail.UnsubscribeTokens;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

/**
 * The player's email settings (Settings › Other): the weekly report, sent to their sign-in address (the user id).
 * The unsubscribe link in each mail works signed out, with the token the mail carries (GET from the footer, POST from
 * a mail client's one-click List-Unsubscribe).
 */
@RestController
class NotificationController {
    record Notifications(boolean weeklyEmail, String email) {}

    record Change(boolean weeklyEmail) {}

    private final WeeklyMailRepository repo;
    private final UnsubscribeTokens tokens;

    NotificationController(WeeklyMailRepository repo, UnsubscribeTokens tokens) {
        this.repo = repo;
        this.tokens = tokens;
    }

    @GetMapping("/api/v1/me/notifications")
    Notifications get(Authentication auth) {
        String id = CurrentUser.id(auth);
        return new Notifications(repo.subscribed(id), id);
    }

    @PutMapping("/api/v1/me/notifications")
    Notifications put(@RequestBody Change change, Authentication auth) {
        String id = CurrentUser.id(auth);
        repo.subscribe(id, change.weeklyEmail());
        return new Notifications(change.weeklyEmail(), id);
    }

    @RequestMapping(path = "/api/v1/public/unsubscribe", method = {RequestMethod.GET, RequestMethod.POST},
            produces = MediaType.TEXT_HTML_VALUE)
    String unsubscribe(@RequestParam("u") String user, @RequestParam("t") String token) {
        if (!tokens.valid(user, token)) throw new ForbiddenException("That unsubscribe link is not valid");
        repo.subscribe(user, false);
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width\">"
                + "<title>Unsubscribed</title></head><body style=\"font-family:Helvetica,Arial,sans-serif;max-width:480px;"
                + "margin:48px auto;padding:0 16px;\"><h1>Done</h1><p>You won't get the weekly report at "
                + HtmlUtils.htmlEscape(user) + " any more.</p><p>Changed your mind? Turn it back on in "
                + "<a href=\"/play\">Settings › Other</a>.</p></body></html>";
    }
}
```

Check the names: `grep -rn "class CurrentUser\|class ForbiddenException" backend --include=*.java` and fix the two
imports to where they live.

- [ ] **Step 9: CSRF for the one-click POST**

Mail clients POST without a CSRF token. In `backend/pppp-app/src/main/java/dev/pppp/security/SecurityConfig.java`,
find the `.csrf(...)` configuration (`grep -n "csrf" SecurityConfig.java`) and add
`"/api/v1/public/unsubscribe"` to its ignored paths: if it uses `csrf.ignoringRequestMatchers(...)` add the path to
that list; if there is no ignore list, add `.ignoringRequestMatchers("/api/v1/public/unsubscribe")` to the csrf
configurer chain. `/api/v1/public/**` is already `permitAll()`.

- [ ] **Step 10: Feature gate and config**

`FeatureGate.java` `PATHS`, after the `/api/v1/weekly` entry:

```java
            Map.entry("/api/v1/me/notifications", Feature.WEEKLY_EMAIL),
```

(The unsubscribe link stays reachable when the feature is off: a mail already sent must still work.)

`ConfigController.java`: add `boolean mail` as the record's last component, document it in the javadoc
("mail: whether mails go out (pppp.mail.enabled): the email settings hide when off"), and pass
`props.mail().enabled()` last in the constructor call.

- [ ] **Step 11: Run the API test**

Run: same as Step 7. Expected: PASS (4 tests).

- [ ] **Step 12: Commit**

```bash
git add backend
git commit -m "Weekly email opt-in: /me/notifications, signed unsubscribe link, config.mail

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 3: `WeeklyStory`, the port of weekly.ts

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/game/WeeklyStory.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/game/WeeklyStoryTest.java`

**Interfaces:**
- Consumes: `WeeklyReport.Move(String user, int from, int to)`, `dev.pppp.model.Reign(String user, long from, long to, boolean current)`,
  `dev.pppp.model.ScoreEvent(String user, String type, String detail, int points, long at)`.
- Produces (all `public static` on `final class WeeklyStory`):
  - `List<String> TIER_ORDER`
  - `int dexOf(String species, List<String> names)` (names by dex number - 1; 0 = unknown)
  - `record Catch(String species, int dex, String tier, List<String> users)`;
    `List<Catch> bestCatches(Map<String, List<String>> catches, List<String> names, List<String> tiers, String worst)`
    (tiers indexed by dex number, index 0 unused)
  - `enum Kind { HOF, LEGENDARY, EPIC, BADGE }`; `record Moment(long at, Kind kind, String title, List<String> users, String badge)`;
    `List<Moment> moments(List<ScoreEvent> events, int max)`
  - `record Movers(List<WeeklyReport.Move> up, List<WeeklyReport.Move> down)`; `Movers climbers(List<WeeklyReport.Move> moves, int n)`
  - `record Held(String user, long ms)`; `List<Held> timeOnTop(List<Reign> reigns)`
  - `String duration(long ms)` (same text as play.ts `duration`)
  - `int hue(String user)` (play's `nameColor` hash, 0-359)

- [ ] **Step 1: Failing test (same cases as `frontend/src/lib/weekly.test.ts`)**

```java
package dev.pppp.service.game;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeeklyStoryTest {
    static ScoreEvent ev(String user, String type, String detail, int points, long at) {
        return new ScoreEvent(user, type, detail, points, at);
    }

    @Test
    void picksTheBigMomentsRarestFirstShownInTimeOrder() {
        List<WeeklyStory.Moment> m = WeeklyStory.moments(List.of(
                ev("a", "BADGE", "Plain", 50, 5),
                ev("b", "BADGE", "Plain", 50, 6),
                ev("a", "ACHIEVEMENT", "Champion", 25, 7),
                ev("c", "HALL_OF_FAME", "", 100, 9),
                ev("c", "BADGE", "Zephyr", 50, 1),
                ev("a", "ACHIEVEMENT", "Champion", 25, 8)), 3);
        assertEquals(List.of(
                List.of("BADGE", "Plain Badge", List.of("a", "b")),
                List.of("EPIC", "Champion", List.of("a")),
                List.of("HOF", "entered the Hall of Fame", List.of("c"))),
                m.stream().map(x -> List.<Object>of(x.kind().name(), x.title(), x.users())).toList());
    }

    @Test
    void ranksCatchesByTier() {
        List<String> names = List.of("Bulbasaur", "Mewtwo", "Pidgey");
        List<String> tiers = Arrays.asList(null, "C", "S+", "F");
        Map<String, List<String>> catches = new LinkedHashMap<>();
        catches.put("Pidgey", List.of("a"));
        catches.put("Mewtwo", List.of("b"));
        catches.put("Bulbasaur", List.of("a", "b"));
        assertEquals(List.of("Mewtwo", "Bulbasaur"),
                WeeklyStory.bestCatches(catches, names, tiers, "C").stream().map(WeeklyStory.Catch::species).toList());
    }

    @Test
    void findsClimbersFallersAndTimeOnTop() {
        WeeklyStory.Movers c = WeeklyStory.climbers(List.of(
                new WeeklyReport.Move("a", 10, 2), new WeeklyReport.Move("b", 2, 3), new WeeklyReport.Move("c", 5, 4)), 3);
        assertEquals(List.of("a", "c"), c.up().stream().map(WeeklyReport.Move::user).toList());
        assertEquals(List.of("b"), c.down().stream().map(WeeklyReport.Move::user).toList());
        assertEquals(List.of(new WeeklyStory.Held("a", 7), new WeeklyStory.Held("b", 2)),
                WeeklyStory.timeOnTop(List.of(new Reign("a", 0, 5, false), new Reign("b", 5, 7, false), new Reign("a", 7, 9, false))));
    }

    @Test
    void writesDurationsAsThePageDoes() {
        assertEquals("under a minute", WeeklyStory.duration(59_000));
        assertEquals("5m", WeeklyStory.duration(5 * 60_000));
        assertEquals("2h", WeeklyStory.duration(2 * 3_600_000));
        assertEquals("2h 5m", WeeklyStory.duration(2 * 3_600_000 + 5 * 60_000));
        assertEquals("1d 3h", WeeklyStory.duration(27 * 3_600_000L));
        assertEquals("3d", WeeklyStory.duration(3 * 86_400_000L));
    }

    @Test
    void hueMatchesTheBrowsersNameColor() {
        // FNV-1a over UTF-16 units, as nameColor in chat/messages.ts: same user, same colour everywhere.
        int h = 0x811c9dc5;
        for (char ch : "pib@x.y".toCharArray()) h = (h ^ ch) * 0x01000193;
        assertEquals((int) (Integer.toUnsignedLong(h) % 360), WeeklyStory.hue("pib@x.y"));
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `cd backend && mvn -q -pl pppp-core -am test -Dtest=WeeklyStoryTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure, `WeeklyStory` not found.

- [ ] **Step 3: Write `WeeklyStory`**

```java
package dev.pppp.service.game;

import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The weekly report's story bits, as frontend/src/lib/weekly.ts tells them (the mail and the dialog must say the
 * same): big moments, best catches, climbers, time at #1; plus play.ts's duration text and nameColor's hue. Change one
 * side, change the other (WeeklyStoryTest mirrors weekly.test.ts).
 */
public final class WeeklyStory {
    private WeeklyStory() {}

    /** Power Rating letters, best first: the order catches are ranked in. */
    public static final List<String> TIER_ORDER = List.of("S+", "S", "M", "A", "B", "C", "D", "E", "F");

    private static int rank(String tier) {
        return tier == null ? 99 : TIER_ORDER.indexOf(tier);
    }

    /** A species' dex number from its name (names: by dex number - 1), 0 when unknown. */
    public static int dexOf(String species, List<String> names) {
        for (int i = 0; i < names.size(); i++) if (species.equalsIgnoreCase(names.get(i))) return i + 1;
        return 0;
    }

    public record Catch(String species, int dex, String tier, List<String> users) {}

    /** The week's catches, best tier first (then most catchers, then dex number), only tiers up to {@code worst}. */
    public static List<Catch> bestCatches(Map<String, List<String>> catches, List<String> names, List<String> tiers,
                                          String worst) {
        return catches.entrySet().stream()
                .map(e -> {
                    int dex = dexOf(e.getKey(), names);
                    return new Catch(e.getKey(), dex, dex > 0 && dex < tiers.size() ? tiers.get(dex) : null, e.getValue());
                })
                .filter(c -> rank(c.tier()) <= rank(worst))
                .sorted(Comparator.comparingInt((Catch c) -> rank(c.tier()))
                        .thenComparingInt(c -> -c.users().size())
                        .thenComparingInt(Catch::dex))
                .toList();
    }

    /** In the order rarer kinds win the places. */
    public enum Kind { HOF, LEGENDARY, EPIC, BADGE }

    /** badge: the badge's name for BADGE moments, else null. */
    public record Moment(long at, Kind kind, String title, List<String> users, String badge) {}

    /**
     * The week's big moments, at most {@code max}, in time order: Hall of Fame entries, legendary (50 pts) and epic
     * achievements, then badges; one per thing, with everyone who got it (from the first time).
     */
    public static List<Moment> moments(List<ScoreEvent> events, int max) {
        Map<String, Moment> by = new LinkedHashMap<>();
        events.stream().sorted(Comparator.comparingLong(ScoreEvent::at)).forEach(e -> {
            List<String> who = new ArrayList<>(List.of(e.user()));
            Moment m = switch (e.type()) {
                case "HALL_OF_FAME" -> new Moment(e.at(), Kind.HOF, "entered the Hall of Fame", who, null);
                case "ACHIEVEMENT" -> new Moment(e.at(), e.points() >= 50 ? Kind.LEGENDARY : Kind.EPIC, e.detail(), who, null);
                case "BADGE" -> new Moment(e.at(), Kind.BADGE, e.detail() + " Badge", who, e.detail());
                default -> null;
            };
            if (m == null) return;
            Moment was = by.putIfAbsent(m.kind() + "|" + m.title(), m);
            if (was != null && !was.users().contains(e.user())) was.users().add(e.user());
        });
        return by.values().stream()
                .sorted(Comparator.comparingInt((Moment m) -> m.kind().ordinal())
                        .thenComparingInt(m -> -m.users().size())
                        .thenComparingLong(Moment::at))
                .limit(max)
                .sorted(Comparator.comparingLong(Moment::at))
                .toList();
    }

    public record Movers(List<WeeklyReport.Move> up, List<WeeklyReport.Move> down) {}

    /** Biggest climbers and fallers, at most n each (places gained: from - to). */
    public static Movers climbers(List<WeeklyReport.Move> moves, int n) {
        return new Movers(by(moves, 1, n), by(moves, -1, n));
    }

    private static List<WeeklyReport.Move> by(List<WeeklyReport.Move> moves, int dir, int n) {
        return moves.stream()
                .filter(m -> dir * (m.from() - m.to()) > 0)
                .sorted(Comparator.comparingInt((WeeklyReport.Move m) -> -dir * (m.from() - m.to()))
                        .thenComparingInt(WeeklyReport.Move::to))
                .limit(n)
                .toList();
    }

    public record Held(String user, long ms) {}

    /** Each Pib's time at #1 in these runs, longest first. */
    public static List<Held> timeOnTop(List<Reign> reigns) {
        Map<String, Long> t = new LinkedHashMap<>();
        for (Reign r : reigns) t.merge(r.user(), r.to() - r.from(), Long::sum);
        return t.entrySet().stream().map(e -> new Held(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingLong((Held h) -> -h.ms())).toList();
    }

    /** "1d 3h", "2h 5m", "5m", "under a minute" (play.ts duration). */
    public static String duration(long ms) {
        long m = ms / 60_000, d = m / 1440, h = (m % 1440) / 60, min = m % 60;
        if (d > 0) return h > 0 ? d + "d " + h + "h" : d + "d";
        if (h > 0) return min > 0 ? h + "h " + min + "m" : h + "h";
        return m > 0 ? m + "m" : "under a minute";
    }

    /** nameColor's hue (chat/messages.ts): FNV-1a over the id's UTF-16 units, mod 360. */
    public static int hue(String user) {
        int h = 0x811c9dc5;
        for (int i = 0; i < user.length(); i++) h = (h ^ user.charAt(i)) * 0x01000193;
        return (int) (Integer.toUnsignedLong(h) % 360);
    }
}
```

- [ ] **Step 4: Run the test**

Run: same as Step 2. Expected: PASS (5 tests).

- [ ] **Step 5: Commit**

```bash
git add backend/pppp-core/src/main/java/dev/pppp/service/game/WeeklyStory.java backend/pppp-core/src/test/java/dev/pppp/service/game/WeeklyStoryTest.java
git commit -m "WeeklyStory: the weekly report's story bits in Java (weekly.ts port)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 4: `WeeklyMail`, the full report as email HTML

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/game/WeeklyMail.java`
- Test: `backend/pppp-core/src/test/java/dev/pppp/service/game/WeeklyMailTest.java`

**Interfaces:**
- Consumes: `WeeklyReport.Report` and its records (`Top`, `Move`, `First`, `Rivalry`, `Highlight`, `Count`),
  `WeeklyStory` (Task 3), `PpppProperties.Brand(name, player, players, ...)`.
- Produces:
  - `record WeeklyMail.Sources(Function<String, String> name, Function<String, String> picture, List<String> species, List<String> tiers, IntFunction<byte[]> icon, IntFunction<byte[]> badge)`
    (name: display name; picture: avatar URL or null; species: names by dex - 1; tiers: by dex, index 0 unused;
    icon: dex -> PNG or null; badge: Johto index 0-7 -> PNG or null)
  - `record WeeklyMail.Mail(String subject, String html, Map<String, byte[]> images)`
  - `new WeeklyMail(PpppProperties.Brand brand, ZoneId zone, String baseUrl)`;
    `Mail build(WeeklyReport.Report r, String reader, Sources s, String unsubscribeUrl)`

Sections and wording follow `frontend/src/lib/components/WeeklyReport.svelte` (lines 170-450). Email-safe: tables,
inline styles, fixed light palette, width 600, no CSS classes/animation/JS. Every user-written string (names,
achievement names, species) goes through `esc`. Kanto badges have no ROM art (the page uses bundled files): their
moments show ⭐ instead of a picture.

- [ ] **Step 1: Failing test**

```java
package dev.pppp.service.game;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Reign;
import dev.pppp.model.ScoreEvent;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class WeeklyMailTest {
    static final long DAY = 86_400_000L;
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};

    static WeeklyReport.Top top(String user, int points, int days) {
        return new WeeklyReport.Top(user, points, 2, 1, 1, 3, 0, 0, "Champion", 25, days);
    }

    static WeeklyReport.Report report() {
        long from = 0, to = 6 * DAY + 10 * 3_600_000L;
        List<String> tiersByDex = new ArrayList<>();
        return new WeeklyReport.Report(3, from, to,
                List.of(top("a@x.y", 300, 7), top("b@x.y", 200, 5), top("c@x.y", 100, 2)),
                Map.of("caught", 9, "seen", 20, "badges", 2, "achievements", 4, "linkWins", 1, "hallOfFame", 0, "blackouts", 3),
                5, new WeeklyReport.Highlight("a@x.y", "Champion", 25),
                new WeeklyReport.Count("b@x.y", 2), new WeeklyReport.Count("Leader Whitney's Miltank", 2),
                List.of(top("a@x.y", 300, 7), top("b@x.y", 200, 5), top("c@x.y", 100, 2), top("<script>@x.y", 0, 1)),
                List.of(10, 0, 50, 300, 20, 120, 100),
                List.of(new Reign("a@x.y", 0, 3 * DAY, false), new Reign("b@x.y", 3 * DAY, to, true)),
                Map.of("caught", 4), 4, Map.of("a@x.y", 200),
                List.of(new WeeklyReport.Move("c@x.y", 5, 3), new WeeklyReport.Move("b@x.y", 1, 2)),
                List.of(new ScoreEvent("a@x.y", "BADGE", "Zephyr", 50, DAY), new ScoreEvent("b@x.y", "BADGE", "Boulder", 50, 2 * DAY)),
                Map.of("Pikachu", List.of("a@x.y"), "Mewtwo", List.of("b@x.y")),
                List.of(new WeeklyReport.First("Pikachu", "a@x.y", DAY)),
                List.of(new WeeklyReport.Rivalry("a@x.y", "b@x.y", 2, 1, 1)));
    }

    static WeeklyMail.Sources sources() {
        List<String> species = new ArrayList<>();
        for (int i = 1; i <= 251; i++) species.add("Mon" + i);
        species.set(24, "Pikachu");
        species.set(149, "Mewtwo");
        List<String> tiers = new ArrayList<>(Arrays.asList(new String[252]));
        tiers.set(25, "B");
        tiers.set(150, "S+");
        return new WeeklyMail.Sources(u -> u.equals("a@x.y") ? "Ash & Co" : u.substring(0, u.indexOf('@')),
                u -> null, species, tiers, dex -> PNG, i -> PNG);
    }

    final WeeklyMail mail = new WeeklyMail(PpppProperties.defaults(List.of(), Path.of(".")).brand(),
            ZoneId.of("Europe/Amsterdam"), "https://pppp-v2.tomassir.io/");

    @Test
    void tellsTheWholeWeek() {
        WeeklyMail.Mail m = mail.build(report(), "c@x.y", sources(), "https://u/x");
        for (String heading : List.of("Pibs of the week", "King of the hill", "Your week", "Climbers &amp; fallers",
                "Big moments", "Best catches", "for the Pibs' Pokédex", "Rivalries", "Busiest: Thursday", "3 blackouts"))
            assertTrue(m.html().contains(heading), heading);
        assertTrue(m.subject().startsWith("PPPPv2 weekly: "), m.subject());
        assertTrue(m.html().contains("#3 of 3 this week"), "the reader's place");
        assertTrue(m.html().contains("▲2 from #5"), "the reader's move");
        assertTrue(m.html().contains("https://pppp-v2.tomassir.io/play?weekly"));
        assertTrue(m.html().contains("https://u/x"));
    }

    @Test
    void escapesWhatPlayersWrote() {
        String html = mail.build(report(), "a@x.y", sources(), "https://u/x").html();
        assertTrue(html.contains("Ash &amp; Co"));
        assertFalse(html.contains("<script>"));
    }

    @Test
    void everyPictureIsAttached() {
        WeeklyMail.Mail m = mail.build(report(), "a@x.y", sources(), "https://u/x");
        Matcher cid = Pattern.compile("cid:([a-z0-9-]+)").matcher(m.html());
        int n = 0;
        while (cid.find()) {
            assertTrue(m.images().containsKey(cid.group(1)), cid.group(1));
            n++;
        }
        assertTrue(n > 0);
        assertTrue(m.images().containsKey("badge-0"), "Zephyr from the ROM");
        assertFalse(m.images().keySet().stream().anyMatch(k -> k.startsWith("badge-") && !k.equals("badge-0")),
                "Kanto badges have no ROM art");
    }

    @Test
    void aQuietWeekStillMakesAMail() {
        WeeklyReport.Report quiet = new WeeklyReport.Report(3, 0, DAY, List.of(), Map.of(), 0, null, null, null,
                List.of(), List.of(0, 0, 0, 0, 0, 0, 0), List.of(), null, null, null, List.of(), List.of(), Map.of(),
                List.of(), List.of());
        WeeklyMail.Mail m = mail.build(quiet, "a@x.y", sources(), "https://u/x");
        assertTrue(m.html().contains("A quiet week"));
        assertTrue(m.html().contains("Nobody blacked out"));
        assertEquals(Map.of(), m.images());
    }
}
```

- [ ] **Step 2: Run it to see it fail**

Run: `cd backend && mvn -q -pl pppp-core -am test -Dtest=WeeklyMailTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure, `WeeklyMail` not found.

- [ ] **Step 3: Write `WeeklyMail`**

```java
package dev.pppp.service.game;

import dev.pppp.config.PpppProperties;
import dev.pppp.model.Reign;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * The weekly report as one email (WeeklyMailer): every part of WeeklyReport.svelte, in its order and words, drawn with
 * tables and inline styles in fixed light colours so mail clients show it. Pictures (Pokémon, Johto badges) are inline
 * parts named cid:mon-{dex} / cid:badge-{i}; avatars are their own URLs (Google photos are public). Not a Spring bean:
 * WeeklyMailer makes one.
 */
public final class WeeklyMail {
    /**
     * name: display name; picture: avatar URL or null; species: Pokémon names by dex number - 1; tiers: Power Rating
     * letters by dex number (index 0 unused); icon: dex number -> PNG or null; badge: Johto badge index (0-7) -> PNG.
     */
    public record Sources(Function<String, String> name, Function<String, String> picture, List<String> species,
                          List<String> tiers, IntFunction<byte[]> icon, IntFunction<byte[]> badge) {}

    public record Mail(String subject, String html, Map<String, byte[]> images) {}

    private static final String[] DAYS = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
    private static final List<String> JOHTO = List.of("Zephyr", "Hive", "Plain", "Fog", "Storm", "Mineral", "Glacier", "Rising");
    private static final long DAY = 86_400_000L;
    private static final String MUTED = "#6b7280", TEXT = "#1d232a", LINE = "#e5e1d8", GOLD = "#f5c542", UP = "#15803d",
            DOWN = "#b91c1c";

    private final PpppProperties.Brand brand;
    private final ZoneId zone;
    private final String base;

    public WeeklyMail(PpppProperties.Brand brand, ZoneId zone, String baseUrl) {
        this.brand = brand;
        this.zone = zone;
        this.base = baseUrl.replaceAll("/+$", "");
    }

    /** One reader's mail: the same report, with their own week. */
    public Mail build(WeeklyReport.Report r, String reader, Sources s, String unsubscribeUrl) {
        Map<String, byte[]> images = new LinkedHashMap<>();
        Draw d = new Draw(s, images);
        List<Reign> reigns = r.reigns() == null ? List.of() : r.reigns();
        Reign longest = reigns.stream().max(Comparator.comparingLong(Reign::ms)).orElse(null);
        List<WeeklyStory.Held> holders = WeeklyStory.timeOnTop(reigns);
        WeeklyStory.Movers moves = WeeklyStory.climbers(r.moves() == null ? List.of() : r.moves(), 3);
        boolean dex = !s.species().isEmpty() && r.catches() != null;
        List<WeeklyStory.Catch> catches = dex
                ? WeeklyStory.bestCatches(r.catches(), s.species(), s.tiers(), "A").stream().limit(8).toList() : List.of();
        long legendaries = catches.stream().filter(c -> Set.of("S+", "S", "M").contains(c.tier())).count();
        long span = Math.max(1, r.to() - r.from());
        List<String[]> headline = headline(r, longest, span, moves, legendaries, s);
        String week = day(r.from()) + " – " + day(r.to());

        StringBuilder b = new StringBuilder(32_000);
        b.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>").append(esc(brand.name())).append(" weekly</title></head>")
                .append("<body style=\"margin:0;padding:0;background:#f2efe8;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f2efe8;\">")
                .append("<tr><td align=\"center\" style=\"padding:24px 8px;\">")
                .append("<table role=\"presentation\" width=\"600\" cellpadding=\"0\" cellspacing=\"0\" style=\"width:600px;max-width:100%;")
                .append("font-family:Helvetica,Arial,sans-serif;color:").append(TEXT).append(";font-size:14px;line-height:1.4;\">");

        // Hero: the week, the title, the story lines, the totals.
        b.append("<tr><td style=\"background:#1d232a;color:#ffffff;border-radius:16px 16px 0 0;padding:24px;\">")
                .append("<div style=\"font-size:12px;letter-spacing:.08em;text-transform:uppercase;color:").append(GOLD).append(";\">Weekly report · ")
                .append(esc(week)).append("</div>")
                .append("<h1 style=\"margin:6px 0 12px;font-size:26px;line-height:1.2;\">").append(esc(brand.players())).append(" of the week</h1>");
        for (String[] h : headline)
            b.append("<div style=\"font-size:15px;margin:4px 0;\">").append(h[0]).append(" ").append(esc(h[1])).append("</div>");
        b.append("<div style=\"font-size:13px;color:#c9d1d9;margin-top:12px;\">").append(esc(rangeLine(r))).append("</div></td></tr>");

        b.append("<tr><td style=\"background:#ffffff;padding:8px 24px 24px;border-radius:0 0 16px 16px;\">");
        podium(b, r, d);
        if (longest != null) king(b, r, reigns, longest, holders, span, d);
        you(b, r, reader, holders, dex ? r.catches() : null, s, d);
        if (!moves.up().isEmpty() || !moves.down().isEmpty()) movers(b, moves, d);
        List<WeeklyStory.Moment> moments = WeeklyStory.moments(r.moments() == null ? List.of() : r.moments(), 8);
        if (!moments.isEmpty()) moments(b, moments, d);
        if (!catches.isEmpty()) catches(b, catches, legendaries, d);
        if (r.dexFirsts() != null && !r.dexFirsts().isEmpty()) firsts(b, r.dexFirsts(), s, d);
        if (r.rivalries() != null && !r.rivalries().isEmpty()) rivals(b, r.rivalries(), d);
        if (r.days() != null && r.days().stream().anyMatch(x -> x > 0)) rhythm(b, r.days());
        blackouts(b, r, d);
        b.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:24px;\"><tr><td align=\"center\">")
                .append("<a href=\"").append(esc(base + "/play?weekly")).append("\" style=\"display:inline-block;background:").append(GOLD)
                .append(";color:#1d232a;font-weight:bold;text-decoration:none;padding:12px 24px;border-radius:999px;\">Open the report</a>")
                .append("</td></tr></table></td></tr>");

        b.append("<tr><td style=\"padding:16px 24px;font-size:12px;color:").append(MUTED).append(";text-align:center;\">")
                .append("You get this because you turned on the weekly report in ").append(esc(brand.name()))
                .append("'s Settings. <a href=\"").append(esc(unsubscribeUrl)).append("\" style=\"color:").append(MUTED)
                .append(";\">Stop these emails</a></td></tr>")
                .append("</table></td></tr></table></body></html>");

        String subject = brand.name() + " weekly: " + (headline.isEmpty() ? week : headline.get(0)[1]);
        return new Mail(subject, b.toString(), images);
    }

    /** Up to three [emoji, text] lines, as the dialog's headline. */
    private List<String[]> headline(WeeklyReport.Report r, Reign longest, long span, WeeklyStory.Movers moves,
                                    long legendaries, Sources s) {
        List<String[]> out = new ArrayList<>();
        if (longest != null) {
            boolean all = longest.ms() >= span * 0.95;
            out.add(new String[] {"👑", s.name().apply(longest.user()) + (all ? " held #1 all week"
                    : " held #1 the longest: " + WeeklyStory.duration(longest.ms()))});
        }
        if (!r.top().isEmpty()) {
            WeeklyReport.Top w = r.top().get(0);
            out.add(new String[] {"⭐", s.name().apply(w.user()) + " scored the most: " + num(w.points()) + " pts"});
        }
        if (!moves.up().isEmpty()) {
            WeeklyReport.Move up = moves.up().get(0);
            out.add(new String[] {"🚀", s.name().apply(up.user()) + " climbed " + plural(up.from() - up.to(), "place", "places") + " to #" + up.to()});
        } else if (legendaries > 0) {
            out.add(new String[] {"🐉", plural((int) legendaries, "legendary", "legendaries") + " caught"});
        }
        return out.size() > 3 ? out.subList(0, 3) : out;
    }

    private String rangeLine(WeeklyReport.Report r) {
        StringBuilder t = new StringBuilder(plural(r.players(), brand.player(), brand.players())).append(" played");
        if (r.lastPlayers() != null && r.lastPlayers() != r.players())
            t.append(" (").append(r.players() > r.lastPlayers() ? "▲" : "▼").append(Math.abs(r.players() - r.lastPlayers())).append(" on last week)");
        Map<String, Integer> tot = r.totals();
        return t.append(" · ").append(plural(tot.getOrDefault("caught", 0), "catch", "catches"))
                .append(" · ").append(plural(tot.getOrDefault("badges", 0), "badge", "badges"))
                .append(" · ").append(plural(tot.getOrDefault("achievements", 0), "achievement", "achievements")).toString();
    }

    private void podium(StringBuilder b, WeeklyReport.Report r, Draw d) {
        if (r.top().isEmpty()) {
            b.append("<p style=\"text-align:center;color:").append(MUTED).append(";margin:24px 0;\">A quiet week: nobody scored. Next week is yours!</p>");
            return;
        }
        b.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:16px;\" aria-label=\"Top 3 by points this week\"><tr valign=\"bottom\">");
        for (int i : new int[] {1, 0, 2}) {
            if (i >= r.top().size()) continue;
            WeeklyReport.Top t = r.top().get(i);
            int h = i == 0 ? 90 : i == 1 ? 64 : 44;
            String step = i == 0 ? GOLD : i == 1 ? "#c0c7d0" : "#d9a066";
            b.append("<td align=\"center\" width=\"33%\" style=\"padding:0 4px;\">")
                    .append(i == 0 ? "<div style=\"font-size:22px;\">🏆</div>" : "")
                    .append(d.avatar(t.user(), i == 0 ? 56 : 44))
                    .append("<div style=\"font-weight:bold;margin-top:6px;\">").append(esc(d.name(t.user()))).append("</div>")
                    .append("<div>").append(num(t.points())).append(" pts</div>")
                    .append("<div style=\"font-size:11px;color:").append(MUTED).append(";\">").append(esc(detail(t))).append("</div>")
                    .append("<div style=\"margin-top:8px;background:").append(step).append(";height:").append(h)
                    .append("px;line-height:").append(h).append("px;border-radius:8px 8px 0 0;font-size:22px;font-weight:bold;\">")
                    .append(i + 1).append("</div></td>");
        }
        b.append("</tr></table>");
    }

    private void king(StringBuilder b, WeeklyReport.Report r, List<Reign> reigns, Reign longest,
                      List<WeeklyStory.Held> holders, long span, Draw d) {
        StringBuilder c = new StringBuilder();
        c.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr><td style=\"padding-right:12px;\">")
                .append(d.avatar(longest.user(), 52)).append("</td><td>")
                .append("<div style=\"font-size:12px;color:").append(MUTED).append(";\">Longest run at #1</div>")
                .append("<div style=\"font-weight:bold;font-size:16px;\">").append(esc(d.name(longest.user()))).append("</div>")
                .append("<div><b>").append(WeeklyStory.duration(longest.ms())).append("</b> <span style=\"font-size:12px;color:").append(MUTED)
                .append(";\">").append(moment(longest.from())).append(" – ").append(longest.current() ? "still on top" : moment(longest.to()))
                .append("</span></div></td></tr></table>");
        // The runs as one strip through the week: a cell per run (or gap), as wide as it lasted.
        c.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:12px;table-layout:fixed;\"><tr>");
        long at = r.from();
        for (Reign x : reigns.stream().sorted(Comparator.comparingLong(Reign::from)).toList()) {
            if (x.from() > at) c.append(strip(x.from() - at, span, "#e5e7eb", null));
            c.append(strip(x.to() - Math.max(x.from(), at), span, color(x.user(), x == longest ? 50 : 62),
                    d.name(x.user()) + ": " + WeeklyStory.duration(x.ms())));
            at = Math.max(at, x.to());
        }
        if (r.to() > at) c.append(strip(r.to() - at, span, "#e5e7eb", null));
        c.append("</tr></table>");
        c.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"table-layout:fixed;font-size:11px;color:")
                .append(MUTED).append(";\"><tr>");
        for (int i = 0; i < 7; i++) {
            long len = Math.min(DAY, r.to() - r.from() - i * DAY);
            if (len <= 0) break;
            c.append("<td width=\"").append(pct(len, span)).append("%\">").append(DAYS[i], 0, 3).append("</td>");
        }
        c.append("</tr></table>");
        if (holders.size() > 1) {
            c.append("<div style=\"margin-top:10px;font-size:13px;\">");
            for (WeeklyStory.Held h : holders.subList(0, Math.min(4, holders.size())))
                c.append("<span style=\"display:inline-block;margin-right:14px;\"><span style=\"display:inline-block;width:10px;height:10px;border-radius:50%;background:")
                        .append(color(h.user(), 62)).append(";\"></span> ").append(esc(d.name(h.user()))).append(" <span style=\"color:").append(MUTED)
                        .append(";\">").append(WeeklyStory.duration(h.ms())).append("</span></span>");
            c.append("</div>");
        }
        card(b, "👑", "King of the hill", plural(Math.max(0, reigns.size() - 1), "lead change", "lead changes"), c);
    }

    private static String strip(long ms, long span, String bg, String title) {
        String w = pct(ms, span);
        if (Double.parseDouble(w) < 0.3) return "";
        return "<td width=\"" + w + "%\" style=\"background:" + bg + ";height:14px;font-size:0;line-height:0;\""
                + (title == null ? "" : " title=\"" + esc(title) + "\"") + ">&nbsp;</td>";
    }

    private void you(StringBuilder b, WeeklyReport.Report r, String me, List<WeeklyStory.Held> holders,
                     Map<String, List<String>> catches, Sources s, Draw d) {
        if (r.everyone() == null) return;
        List<WeeklyReport.Top> scorers = r.everyone().stream().filter(t -> t.points() > 0).toList();
        WeeklyReport.Top mine = r.everyone().stream().filter(t -> t.user().equals(me)).findFirst().orElse(null);
        int place = mine != null && mine.points() > 0 ? scorers.indexOf(mine) + 1 : 0;
        Integer last = r.lastPoints() == null ? null : r.lastPoints().get(me);
        WeeklyReport.Move move = r.moves() == null ? null : r.moves().stream().filter(m -> m.user().equals(me)).findFirst().orElse(null);
        long top = holders.stream().filter(h -> h.user().equals(me)).mapToLong(WeeklyStory.Held::ms).sum();
        StringBuilder c = new StringBuilder();
        if (mine == null || (mine.points() <= 0 && top == 0 && move == null)) {
            c.append("<p style=\"color:").append(MUTED).append(";margin:0;\">You didn't score this week. Next week is yours!</p>");
        } else {
            List<String> tiles = new ArrayList<>();
            String vs = last != null && last != mine.points()
                    ? arrow(mine.points() > last, num(Math.abs(mine.points() - last)) + " on last week") : "";
            tiles.add(tile("Points", "<b style=\"font-size:20px;\">" + num(mine.points()) + "</b>", vs));
            tiles.add(move != null
                    ? tile("Scoreboard", "<b style=\"font-size:20px;\">#" + move.to() + "</b>",
                            arrow(move.to() < move.from(), Math.abs(move.from() - move.to()) + " from #" + move.from()))
                    : tile("Scoreboard", "<b style=\"font-size:20px;\">Held on</b>", small("same place as Monday")));
            StringBuilder dots = new StringBuilder();
            for (int i = 0; i < 7; i++)
                dots.append("<span style=\"display:inline-block;width:10px;height:10px;margin-right:3px;border-radius:50%;background:")
                        .append(i < mine.days() ? GOLD : LINE).append(";\"></span>");
            tiles.add(tile("Days played", dots.toString(), small(mine.days() + " of 7")));
            if (catches != null) {
                WeeklyStory.bestCatches(catches, s.species(), s.tiers(), "F").stream()
                        .filter(x -> x.users().contains(me)).findFirst()
                        .ifPresent(x -> tiles.add(tile("Best catch", d.mon(x.dex(), 32, x.species()) + " " + esc(x.species()),
                                x.tier() == null ? "" : small("Tier " + x.tier()))));
            }
            if (mine.rarest() != null)
                tiles.add(tile("Best unlock", "<b>" + esc(mine.rarest()) + "</b>", small(mine.rarestPoints() + " pts")));
            if (top > 0) tiles.add(tile("At #1", "<b style=\"font-size:20px;\">" + WeeklyStory.duration(top) + "</b>", ""));
            c.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
            for (int i = 0; i < tiles.size(); i += 3) {
                c.append("<tr valign=\"top\">");
                for (int j = i; j < i + 3; j++) c.append("<td width=\"33%\" style=\"padding:4px;\">").append(j < tiles.size() ? tiles.get(j) : "").append("</td>");
                c.append("</tr>");
            }
            c.append("</table>");
        }
        card(b, d.avatar(me, 26), "Your week", place > 0 ? "#" + place + " of " + scorers.size() + " this week" : null, c);
    }

    private void movers(StringBuilder b, WeeklyStory.Movers moves, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\"><tr valign=\"top\">");
        for (List<WeeklyReport.Move> side : List.of(moves.up(), moves.down())) {
            c.append("<td width=\"50%\">");
            for (WeeklyReport.Move m : side) {
                boolean up = m.to() < m.from();
                c.append("<div style=\"margin:4px 0;\"><b style=\"color:").append(up ? UP : DOWN).append(";\">").append(up ? "▲" : "▼")
                        .append(Math.abs(m.from() - m.to())).append("</b> ").append(d.avatar(m.user(), 22)).append(" ")
                        .append(esc(d.name(m.user()))).append(" ").append(small("#" + m.from() + " → #" + m.to())).append("</div>");
            }
            c.append("</td>");
        }
        card(b, "📊", "Climbers &amp; fallers", null, c.append("</tr></table>"));
    }

    private void moments(StringBuilder b, List<WeeklyStory.Moment> moments, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (WeeklyStory.Moment m : moments) {
            int j = m.badge() == null ? -1 : JOHTO.indexOf(m.badge());
            String pic = j >= 0 ? d.badge(j, m.badge() + " Badge") : "";
            if (pic.isEmpty()) pic = m.kind() == WeeklyStory.Kind.HOF ? "👑" : m.kind() == WeeklyStory.Kind.LEGENDARY ? "🌟" : "⭐";
            String what = switch (m.kind()) {
                case HOF -> "<b>Hall of Fame</b> · " + plural(m.users().size(), brand.player(), brand.players());
                case BADGE -> "<b>" + esc(m.title()) + "</b> · " + plural(m.users().size(), brand.player(), brand.players());
                default -> "<b>" + esc(m.title()) + "</b> <span style=\"font-size:11px;text-transform:uppercase;color:"
                        + (m.kind() == WeeklyStory.Kind.LEGENDARY ? "#b45309" : "#7c3aed") + ";\">" + m.kind().name().toLowerCase(Locale.ROOT) + "</span>";
            };
            c.append("<tr valign=\"middle\"><td width=\"44\" style=\"font-size:12px;color:").append(MUTED).append(";\">").append(weekday(m.at()))
                    .append("</td><td width=\"32\" style=\"font-size:20px;\">").append(pic).append("</td><td style=\"padding:4px 0;\">")
                    .append(what).append("<br>").append(small(esc(who(m.users(), d)))).append("</td></tr>");
        }
        card(b, "✨", "Big moments", null, c.append("</table>"));
    }

    private void catches(StringBuilder b, List<WeeklyStory.Catch> catches, long legendaries, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (int i = 0; i < catches.size(); i += 4) {
            c.append("<tr valign=\"top\">");
            for (int j = i; j < i + 4; j++) {
                c.append("<td width=\"25%\" align=\"center\" style=\"padding:6px 2px;\">");
                if (j < catches.size()) {
                    WeeklyStory.Catch x = catches.get(j);
                    c.append(x.tier() == null ? "" : "<div style=\"font-size:11px;font-weight:bold;color:" + tierColor(x.tier()) + ";\">" + esc(x.tier()) + "</div>")
                            .append(d.mon(x.dex(), 48, x.species()))
                            .append("<div style=\"font-weight:bold;font-size:13px;\">").append(esc(x.species())).append("</div>")
                            .append(small(esc(x.users().size() == 1 ? d.name(x.users().get(0)) : plural(x.users().size(), brand.player(), brand.players()))));
                }
                c.append("</td>");
            }
            c.append("</tr>");
        }
        card(b, "🎯", "Best catches", legendaries > 0 ? plural((int) legendaries, "legendary", "legendaries") : null, c.append("</table>"));
    }

    private void firsts(StringBuilder b, List<WeeklyReport.First> firsts, Sources s, Draw d) {
        StringBuilder c = new StringBuilder();
        List<WeeklyReport.First> shown = s.species().isEmpty() ? List.of() : firsts.stream()
                .filter(f -> WeeklyStory.dexOf(f.species(), s.species()) > 0)
                .sorted(Comparator.comparingInt(f -> tierRank(s, WeeklyStory.dexOf(f.species(), s.species()))))
                .limit(14).toList();
        if (!shown.isEmpty()) {
            c.append("<div>");
            for (WeeklyReport.First f : shown) c.append(d.mon(WeeklyStory.dexOf(f.species(), s.species()), 36, f.species()));
            if (firsts.size() > shown.size()) c.append(small(" +" + (firsts.size() - shown.size())));
            c.append("</div>");
        }
        Map<String, Integer> by = new HashMap<>();
        firsts.forEach(f -> by.merge(f.user(), 1, Integer::sum));
        by.entrySet().stream().max(Map.Entry.comparingByValue()).ifPresent(e -> c.append("<p style=\"font-size:13px;color:")
                .append(MUTED).append(";margin:8px 0 0;\">Most found by <b>").append(esc(d.name(e.getKey()))).append("</b> · ")
                .append(e.getValue()).append(" first</p>"));
        card(b, "📕", plural(firsts.size(), "new species", "new species") + " for the " + esc(brand.players()) + "' Pokédex", null, c);
    }

    private static int tierRank(Sources s, int dex) {
        String t = dex < s.tiers().size() ? s.tiers().get(dex) : null;
        int i = WeeklyStory.TIER_ORDER.indexOf(t == null ? "F" : t);
        return i < 0 ? WeeklyStory.TIER_ORDER.size() : i;
    }

    private void rivals(StringBuilder b, List<WeeklyReport.Rivalry> rivalries, Draw d) {
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (WeeklyReport.Rivalry x : rivalries) {
            c.append("<tr valign=\"middle\"><td width=\"40%\" style=\"padding:4px 0;").append(x.aWins() > x.bWins() ? "font-weight:bold;" : "")
                    .append("\">").append(d.avatar(x.a(), 24)).append(" ").append(esc(d.name(x.a())))
                    .append("</td><td width=\"20%\" align=\"center\" style=\"font-size:18px;font-weight:bold;\">").append(x.aWins()).append("–").append(x.bWins())
                    .append("</td><td width=\"40%\" align=\"right\" style=\"").append(x.bWins() > x.aWins() ? "font-weight:bold;" : "").append("\">")
                    .append(esc(d.name(x.b()))).append(" ").append(d.avatar(x.b(), 24)).append("</td></tr>");
            if (x.trades() > 0)
                c.append("<tr><td colspan=\"3\" align=\"center\">").append(small("🔁 " + plural(x.trades(), "trade", "trades"))).append("</td></tr>");
        }
        card(b, "⚔️", "Rivalries", null, c.append("</table>"));
    }

    private void rhythm(StringBuilder b, List<Integer> days) {
        int peak = 0, max = 1;
        for (int i = 0; i < days.size(); i++) {
            if (days.get(i) > days.get(peak)) peak = i;
            max = Math.max(max, days.get(i));
        }
        StringBuilder c = new StringBuilder("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
        for (int i = 0; i < days.size() && i < 7; i++) {
            int w = Math.max(1, days.get(i) * 100 / max);
            c.append("<tr><td width=\"36\" style=\"font-size:12px;color:").append(MUTED).append(";\">").append(DAYS[i], 0, 3)
                    .append("</td><td><table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\"><tr><td width=\"").append(w)
                    .append("%\" style=\"background:").append(i == peak ? GOLD : "#cbd5e1").append(";height:12px;font-size:0;line-height:0;\">&nbsp;</td>")
                    .append(w < 100 ? "<td style=\"font-size:0;line-height:0;\">&nbsp;</td>" : "")
                    .append("</tr></table></td><td width=\"60\" align=\"right\" style=\"font-size:12px;\">").append(num(days.get(i)))
                    .append("</td></tr>");
        }
        card(b, "📈", "Busiest: " + DAYS[peak], null, c.append("</table>"));
    }

    private void blackouts(StringBuilder b, WeeklyReport.Report r, Draw d) {
        StringBuilder c = new StringBuilder();
        if (r.mostBlackouts() != null) {
            c.append("<p style=\"margin:0;\"><b>").append(esc(d.name(r.mostBlackouts().name()))).append("</b> fell ")
                    .append(plural(r.mostBlackouts().count(), "time", "times")).append("</p>");
            if (r.deadliest() != null)
                c.append("<p style=\"margin:4px 0 0;color:").append(MUTED).append(";\">Deadliest: <b>").append(esc(r.deadliest().name()))
                        .append("</b> (").append(r.deadliest().count()).append(")</p>");
        } else {
            c.append("<p style=\"margin:0;color:").append(MUTED).append(";\">Nobody blacked out. Brave week!</p>");
        }
        card(b, "💀", plural(r.totals().getOrDefault("blackouts", 0), "blackout", "blackouts"), null, c);
    }

    /** One card: icon (emoji or an avatar), title (already escaped), an optional badge, the body. */
    private static void card(StringBuilder b, String icon, String title, String badge, CharSequence body) {
        b.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-top:16px;border:1px solid ")
                .append(LINE).append(";border-radius:12px;\"><tr><td style=\"padding:14px 16px;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin-bottom:10px;\"><tr valign=\"middle\">")
                .append("<td width=\"32\" style=\"font-size:18px;\">").append(icon).append("</td>")
                .append("<td><h2 style=\"margin:0;font-size:16px;\">").append(title).append("</h2></td>");
        if (badge != null)
            b.append("<td align=\"right\"><span style=\"font-size:12px;background:#f3f0e8;border-radius:999px;padding:3px 10px;\">")
                    .append(esc(badge)).append("</span></td>");
        b.append("</tr></table>").append(body).append("</td></tr></table>");
    }

    private static String tile(String label, String value, String sub) {
        return "<div style=\"background:#faf8f3;border-radius:10px;padding:10px;\"><div style=\"font-size:11px;text-transform:uppercase;color:"
                + MUTED + ";\">" + label + "</div><div style=\"margin:4px 0;\">" + value + "</div>" + sub + "</div>";
    }

    private static String arrow(boolean up, String text) {
        return "<div style=\"font-size:12px;color:" + (up ? UP : DOWN) + ";\">" + (up ? "▲" : "▼") + esc(text) + "</div>";
    }

    private static String small(String escaped) {
        return "<span style=\"font-size:12px;color:" + MUTED + ";\">" + escaped + "</span>";
    }

    private static String detail(WeeklyReport.Top t) {
        List<String> p = new ArrayList<>();
        if (t.caught() > 0) p.add(plural(t.caught(), "caught", "caught"));
        if (t.badges() > 0) p.add(plural(t.badges(), "badge", "badges"));
        if (t.achievements() > 0) p.add(plural(t.achievements(), "achievement", "achievements"));
        return String.join(" · ", p);
    }

    private static String who(List<String> users, Draw d) {
        if (users.size() == 1) return d.name(users.get(0));
        if (users.size() <= 3) return String.join(", ", users.stream().map(d::name).toList());
        return d.name(users.get(0)) + " and " + (users.size() - 1) + " more";
    }

    private static String tierColor(String tier) {
        return switch (tier) {
            case "S+" -> "#6d28d9";
            case "S" -> "#dc2626";
            case "M" -> "#db2777";
            case "A" -> "#b45309";
            default -> MUTED;
        };
    }

    /** nameColor's hue at a lightness that reads on white. */
    private static String color(String user, int lightness) {
        return "hsl(" + WeeklyStory.hue(user) + ",60%," + lightness + "%)";
    }

    private static String pct(long part, long whole) {
        return String.format(Locale.ROOT, "%.2f", part * 100.0 / whole);
    }

    private String day(long ms) {
        return DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH).withZone(zone).format(Instant.ofEpochMilli(ms));
    }

    private String weekday(long ms) {
        return DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH).withZone(zone).format(Instant.ofEpochMilli(ms));
    }

    private String moment(long ms) {
        return DateTimeFormatter.ofPattern("EEE HH:mm", Locale.ENGLISH).withZone(zone).format(Instant.ofEpochMilli(ms));
    }

    private static String num(int n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static String plural(int n, String one, String many) {
        return num(n) + " " + (n == 1 ? one : many);
    }

    static String esc(String s) {
        if (s == null) return "";
        StringBuilder o = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            switch (ch) {
                case '&' -> o.append("&amp;");
                case '<' -> o.append("&lt;");
                case '>' -> o.append("&gt;");
                case '"' -> o.append("&quot;");
                case '\'' -> o.append("&#39;");
                default -> o.append(ch);
            }
        }
        return o.toString();
    }

    /** Names, avatars and pictures for one mail; each picture attached once. */
    private record Draw(Sources s, Map<String, byte[]> images) {
        String name(String user) {
            String n = s.name().apply(user);
            return n == null || n.isBlank() ? user : n;
        }

        String avatar(String user, int size) {
            String url = s.picture().apply(user);
            if (url != null && url.startsWith("https://"))
                return "<img src=\"" + esc(url) + "\" width=\"" + size + "\" height=\"" + size + "\" alt=\"\" style=\"border-radius:50%;vertical-align:middle;\">";
            String n = name(user);
            String initial = n.isEmpty() ? "?" : n.substring(0, n.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
            return "<span style=\"display:inline-block;width:" + size + "px;height:" + size + "px;line-height:" + size
                    + "px;border-radius:50%;background:" + color(user, 62) + ";color:#1d232a;font-weight:bold;text-align:center;font-size:"
                    + Math.max(10, size / 2) + "px;vertical-align:middle;\">" + esc(initial) + "</span>";
        }

        String mon(int dex, int size, String alt) {
            return picture("mon-" + dex, dex > 0 ? s.icon().apply(dex) : null, size, alt);
        }

        String badge(int index, String alt) {
            return picture("badge-" + index, s.badge().apply(index), 28, alt);
        }

        private String picture(String cid, byte[] png, int size, String alt) {
            if (png == null) return "";
            images.putIfAbsent(cid, png);
            return "<img src=\"cid:" + cid + "\" width=\"" + size + "\" height=\"" + size + "\" alt=\"" + esc(alt)
                    + "\" style=\"vertical-align:middle;image-rendering:pixelated;\">";
        }
    }
}
```

- [ ] **Step 4: Run the test**

Run: same as Step 2. Expected: PASS (4 tests). If "Busiest: Thursday" fails, check `days` in the fixture: index 3 = 300
is the peak = Thursday.

- [ ] **Step 5: Look at it**

Add to `WeeklyMailTest` temporarily (do not commit):

```java
    @Test
    void writeForEyes() throws Exception {
        java.nio.file.Files.writeString(java.nio.file.Path.of("/private/tmp/claude-501/s/499879846665/scratchpad/weekly.html"),
                mail.build(report(), "c@x.y", sources(), "https://u/x").html());
    }
```

Run it, open the file in a browser (images show broken: cid only works in mail; layout must hold). Remove the test.

- [ ] **Step 6: Commit**

```bash
git add backend/pppp-core/src/main/java/dev/pppp/service/game/WeeklyMail.java backend/pppp-core/src/test/java/dev/pppp/service/game/WeeklyMailTest.java
git commit -m "WeeklyMail: the full weekly report as email-safe HTML

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 5: `WeeklyMailer`, the Sunday job

**Files:**
- Create: `backend/pppp-core/src/main/java/dev/pppp/service/game/WeeklyMailer.java`
- Modify: `backend/pppp-core/src/main/java/dev/pppp/service/game/WeeklyReport.java` (expose the Sunday)
- Test: `backend/pppp-app/src/test/java/dev/pppp/controller/NotificationApiTest.java` (add one test)

**Interfaces:**
- Consumes: `Mailer.send(...)`, `Mailer.enabled()` (Task 1); `WeeklyMailRepository`, `UnsubscribeTokens.link(...)`
  (Task 2); `WeeklyMail` (Task 4); `WeeklyReport.report()`; `AllowlistService.displayName(String)`,
  `AllowlistService.pictures()` (`Map<String, String>` user -> URL); `NoteService.words().lists().get("Pokémon")`;
  `PowerRating.tier(int)`; `ProgressTracker.icon(String userId, int id)`, `ProgressTracker.badge(String userId, int index)`.
- Produces: `WeeklyMailer.run()` (`@Scheduled`, public, for tests), `int WeeklyMailer.send(LocalDate sunday)` (mails
  sent or logged), `static LocalDate WeeklyReport.lastSunday(ZonedDateTime now, LocalTime at)` made `public`.

- [ ] **Step 1: Check the names**

Run:
`grep -n "public .*displayName\|public .*pictures\|record Words\|public Words words" backend/pppp-core/src/main/java/dev/pppp/service/AllowlistService.java backend/pppp-core/src/main/java/dev/pppp/service/game/NoteService.java`
and `grep -n "public static String tier" backend/pppp-core/src/main/java/dev/pppp/service/game/PowerRating.java`.
Use the accessors shown (e.g. `Words(List<String> phrases, Map<String, List<String>> lists)` -> `.lists()`). Make
`WeeklyReport.lastSunday` `public static`.

- [ ] **Step 2: Failing test** (add to `NotificationApiTest`)

```java
    @Autowired dev.pppp.service.game.WeeklyMailer weeklyMailer;

    @Test
    void mailsEachSubscriberOncePerSunday() throws Exception {
        repo.subscribe("one@x.y", true);
        repo.subscribe("two@x.y", true);
        java.time.LocalDate sunday = java.time.LocalDate.of(2026, 12, 6);
        assertTrue(weeklyMailer.send(sunday) >= 2);
        assertEquals(0, weeklyMailer.send(sunday)); // a restart or the next hourly run mails nobody twice
    }
```

(add `import static org.junit.jupiter.api.Assertions.assertEquals;`; import `WeeklyMailer` and `LocalDate` properly
at the top instead of the qualified names above, per the no-qualified-names rule.)

Mail is off in tests, so `send` logs; the count still says how many mails were made.

- [ ] **Step 3: Run it to see it fail**

Run: `cd backend && mvn -q -pl pppp-app -am test -Dtest=NotificationApiTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: compilation failure, `WeeklyMailer` not found.

- [ ] **Step 4: Write `WeeklyMailer`**

```java
package dev.pppp.service.game;

import dev.pppp.config.Feature;
import dev.pppp.config.PpppProperties;
import dev.pppp.repository.WeeklyMailRepository;
import dev.pppp.service.AllowlistService;
import dev.pppp.service.mail.Mailer;
import dev.pppp.service.mail.UnsubscribeTokens;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * The weekly report by email (brain only): every hour on Sundays from five past the report's time (pppp.weekly: 10:05,
 * 11:05 ... in Amsterdam), each player who opted in (Settings › Other) gets that Sunday's report, once
 * (pibs:weekly:mailed:{sunday}); a send that fails is tried again the next hour. Off with the weekly-email or
 * weekly-report feature.
 */
@Service
public class WeeklyMailer {
    private static final Logger log = LoggerFactory.getLogger(WeeklyMailer.class);

    private final WeeklyReport reports;
    private final WeeklyMailRepository repo;
    private final Mailer mailer;
    private final UnsubscribeTokens tokens;
    private final AllowlistService people;
    private final NoteService notes;
    private final ProgressTracker tracker;
    private final WeeklyMail mail;
    private final PpppProperties.Features features;
    private final boolean brain;
    private final ZoneId zone;
    private final LocalTime at;

    public WeeklyMailer(WeeklyReport reports, WeeklyMailRepository repo, Mailer mailer, UnsubscribeTokens tokens,
                        AllowlistService people, NoteService notes, ProgressTracker tracker, PpppProperties props) {
        this.reports = reports;
        this.repo = repo;
        this.mailer = mailer;
        this.tokens = tokens;
        this.people = people;
        this.notes = notes;
        this.tracker = tracker;
        this.features = props.flags();
        this.brain = props.workers().role().servesWeb();
        this.zone = props.weekly().zone();
        this.at = props.weekly().at();
        this.mail = new WeeklyMail(props.brand(), zone, props.mail().baseUrl());
    }

    /** Hourly; does something only on a Sunday after the report's time. */
    @Scheduled(cron = "0 5 * * * *", zone = "${pppp.weekly.zone:Europe/Amsterdam}")
    public void run() {
        if (!brain || !features.on(Feature.WEEKLY_EMAIL) || !features.on(Feature.WEEKLY_REPORT)) return;
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (now.getDayOfWeek() != DayOfWeek.SUNDAY || now.toLocalTime().isBefore(at)) return;
        send(WeeklyReport.lastSunday(now, at));
    }

    /** Mails that Sunday's report to each subscriber not mailed yet; how many were made. */
    public int send(LocalDate sunday) {
        List<String> to = new ArrayList<>(repo.subscribers());
        if (to.isEmpty()) return 0;
        WeeklyReport.Report report = reports.report();
        List<String> species = notes.words().lists().getOrDefault("Pokémon", List.of());
        List<String> tiers = new ArrayList<>();
        for (int dex = 0; dex <= 251; dex++) tiers.add(PowerRating.tier(dex));
        Map<String, String> pictures = people.pictures();
        int made = 0;
        for (String user : to) {
            if (!repo.claim(sunday, user)) continue;
            try {
                WeeklyMail.Sources s = new WeeklyMail.Sources(people::displayName, pictures::get, species, tiers,
                        dex -> tracker.icon(user, dex), i -> tracker.badge(user, i));
                String unsubscribe = tokens.link(user);
                WeeklyMail.Mail m = mail.build(report, user, s, unsubscribe);
                mailer.send(user, m.subject(), m.html(), m.images(), Map.of(
                        "List-Unsubscribe", "<" + unsubscribe + ">",
                        "List-Unsubscribe-Post", "List-Unsubscribe=One-Click"));
                made++;
            } catch (Exception e) {
                repo.unclaim(sunday, user);
                log.warn("Weekly mail to {} failed, trying again next hour: {}", user, e.getMessage());
            }
        }
        if (made > 0) log.info("Weekly report {} mailed to {} {}", sunday, made, mailer.enabled() ? "players" : "players (mail off: logged)");
        return made;
    }
}
```

Badge index: `ProgressTracker.badge(userId, index)` takes the summary's badge index. Check
`PokemonGen2.badge(int n)` (`sed -n 1200,1215p backend/pppp-core/src/main/java/dev/pppp/service/game/PokemonGen2.java`):
if Johto badges are 0-7 there, `i -> tracker.badge(user, i)` is right; if not, map accordingly.

- [ ] **Step 5: Run the tests**

Run: `cd backend && mvn -q -pl pppp-app -am test -Dtest=NotificationApiTest -Dsurefire.failIfNoSpecifiedTests=false`
Expected: PASS (5 tests).

- [ ] **Step 6: Whole backend suite**

Run: `cd backend && mvn -q test`
Expected: BUILD SUCCESS (tests needing data/'s ROMs skip as before).

- [ ] **Step 7: Commit**

```bash
git add backend
git commit -m "WeeklyMailer: Sunday's report to each opted-in player, once

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 6: Frontend stores: settings, buzz, auto-open

**Files:**
- Create: `frontend/src/lib/settings.svelte.ts`, `frontend/src/lib/buzz.svelte.ts`, `frontend/src/lib/autoOpen.svelte.ts`
- Test: `frontend/src/lib/buzz.test.ts`
- Modify: `frontend/src/lib/config.svelte.ts` (the `mail` field)

**Interfaces:**
- Produces:
  - `settings.svelte.ts`: `type SettingsSection = 'ui' | 'controller' | 'other'`;
    `settings: { open: boolean; section: SettingsSection }`; `openSettings(section?: SettingsSection): void`.
  - `buzz.svelte.ts`: `buzzing: { on: boolean }`; `setBuzz(on: boolean): void`; `buzz(pattern: number | number[]): void`.
  - `autoOpen.svelte.ts`: `autoOpen: { daily: boolean; weekly: boolean }`; `setAutoOpen(which: 'daily' | 'weekly', on: boolean): void`.
  - `config.mail: boolean` (from `/public/config`, default false).

- [ ] **Step 1: Failing test**

`frontend/src/lib/buzz.test.ts`:

```ts
import { afterEach, describe, expect, it, vi } from 'vitest';
import { buzz, buzzing, setBuzz } from './buzz.svelte';

describe('buzz', () => {
	afterEach(() => setBuzz(true));
	it('vibrates while on, stays still when off', () => {
		const vibrate = vi.fn();
		Object.defineProperty(navigator, 'vibrate', { value: vibrate, configurable: true });
		buzz([20, 30]);
		expect(vibrate).toHaveBeenCalledWith([20, 30]);
		setBuzz(false);
		expect(buzzing.on).toBe(false);
		buzz(12);
		expect(vibrate).toHaveBeenCalledTimes(1);
		expect(localStorage.getItem('pppp.buzz')).toBe('off');
	});
});
```

- [ ] **Step 2: Run it to see it fail**

Run: `cd frontend && npx vitest run src/lib/buzz.test.ts`
Expected: FAIL, cannot resolve `./buzz.svelte`. (If the test environment has no `navigator`/`localStorage`, look at
how `frontend/src/lib/pictures.test.ts` or `vite.config.ts` set the environment and follow it.)

- [ ] **Step 3: Write the three stores**

`frontend/src/lib/buzz.svelte.ts`:

```ts
// Phone buzzes (radar arrivals, @mentions, progress cards, the pad's tap): on unless the player turned them off in
// Settings › Other (per browser). Every navigator.vibrate goes through buzz().
const KEY = 'pppp.buzz';

function saved(): boolean {
	try {
		return localStorage.getItem(KEY) !== 'off';
	} catch {
		return true;
	}
}

export const buzzing = $state({ on: saved() });

export function setBuzz(on: boolean) {
	buzzing.on = on;
	try {
		localStorage.setItem(KEY, on ? 'on' : 'off');
	} catch {
		/* private mode: not remembered */
	}
}

export function buzz(pattern: number | number[]) {
	if (buzzing.on) navigator.vibrate?.(pattern);
}
```

`frontend/src/lib/autoOpen.svelte.ts`:

```ts
// Whether the daily reward and the weekly report open by themselves (Settings › UI; per browser, both on by default).
// Asked for (Your run's "Day N", /play?weekly, the daily dialog's link) they open either way.
const KEY = 'pppp.autoOpen';
type Which = 'daily' | 'weekly';

function saved(): Record<Which, boolean> {
	try {
		const v = JSON.parse(localStorage.getItem(KEY) ?? '{}');
		return { daily: v.daily !== false, weekly: v.weekly !== false };
	} catch {
		return { daily: true, weekly: true };
	}
}

export const autoOpen = $state(saved());

export function setAutoOpen(which: Which, on: boolean) {
	autoOpen[which] = on;
	try {
		localStorage.setItem(KEY, JSON.stringify(autoOpen));
	} catch {
		/* private mode: not remembered */
	}
}
```

`frontend/src/lib/settings.svelte.ts`:

```ts
// The one Settings dialog (SettingsDialog, mounted by the root layout): the account menu and the controller's colour
// swatch open it, the swatch on the UI section. The section picked is kept while the page lives.
export type SettingsSection = 'ui' | 'controller' | 'other';

export const settings = $state<{ open: boolean; section: SettingsSection }>({ open: false, section: 'ui' });

export function openSettings(section?: SettingsSection) {
	if (section) settings.section = section;
	settings.open = true;
}
```

- [ ] **Step 4: `config.mail`**

In `frontend/src/lib/config.svelte.ts` find the config type and its defaults
(`grep -n "wonderPerDay" frontend/src/lib/config.svelte.ts`) and add `mail: boolean` beside `wonderPerDay` in the
type, `mail: false` in the defaults, with the comment `// mails go out (pppp.mail.enabled): the email setting hides when off`.
If `config.test.ts` checks the defaults' shape, add `mail: false` there.

- [ ] **Step 5: Run the tests**

Run: `cd frontend && npx vitest run src/lib/buzz.test.ts && npm run check`
Expected: PASS, 0 errors.

- [ ] **Step 6: Commit**

```bash
git add frontend/src/lib/settings.svelte.ts frontend/src/lib/buzz.svelte.ts frontend/src/lib/buzz.test.ts frontend/src/lib/autoOpen.svelte.ts frontend/src/lib/config.svelte.ts frontend/src/lib/config.test.ts
git commit -m "Settings stores: open/section, phone buzz, auto-open

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 7: Settings dialog with a sidebar; dropdown and colour picker move in

**Files:**
- Create: `frontend/src/lib/components/settings/UiSettings.svelte`, `KeysSettings.svelte`, `OtherSettings.svelte`
- Modify: `frontend/src/lib/components/SettingsDialog.svelte`, `ShellPicker.svelte`, `UserMenu.svelte`,
  `frontend/src/routes/+layout.svelte`, `frontend/src/routes/play/+page.svelte`

**Interfaces:**
- Consumes: `settings`, `openSettings` (Task 6); `buzzing`/`setBuzz`, `autoOpen`/`setAutoOpen`, `config.mail`;
  `dexBanners`/`setDexBanners` (`#lib/dex.svelte.ts`); `chatOverlay`/`toggleChatOverlay` (`#lib/chatOverlay.svelte.ts`);
  `feature()` (`#lib/config.svelte.ts`); `api()`; REST `GET/PUT /me/notifications` (Task 2).
- Produces: `<SettingsDialog />` with no props (reads/writes `settings`); `<ShellPicker inline />` (the grid in place);
  `<ShellPicker />` (a swatch button that calls `openSettings('ui')`).

- [ ] **Step 1: Split the keyboard part out as is**

Create `frontend/src/lib/components/settings/KeysSettings.svelte` holding today's Keyboard / Controller part of
`SettingsDialog.svelte`, moved without behaviour changes:
- script: the imports it uses (`KEY_BINDINGS, keyName, PRESETS, rebind, RESERVED_KEYS, Bindings, KeyBinding` from
  `#lib/play.ts`; `keys, loadKeys, setBindings` from `#lib/keys.svelte.ts`; `ControllerSettings`), `LABELS`, `LAYOUTS`,
  `TAGS`, `Cap`, `k`, `ROWS`, `ARROWS`, `byKey`, `drawn`, `offKeyboard`, `custom`, `inputTab`, `listening`, `note`,
  `same`, `preset`, `layout`, `usePreset`, `listen`, `onkeydown`;
- props: `let { open }: { open: boolean } = $props();` and an effect: `$effect(() => { if (open) void loadKeys(); else { listening = null; note = ''; custom = false; } });`
- markup: from `<div class="input-tabs" ...>` to the end of the `keys-section` `</section>`, plus a
  `<svelte:window {onkeydown} />` (today the dialog's `onkeydown` handles listening: check how SettingsDialog wires
  `onkeydown` and keep the same element-level handling if it is on the `<dialog>`; then expose it with
  `export function handleKey(e: KeyboardEvent)` instead and call it from SettingsDialog's dialog `onkeydown`);
- styles: every rule those elements use (`.input-tabs`, `.pad-settings`, `.keys-section`, `.layouts`, keyboard drawing
  rules, `.tab-off`, `.sr` ...). Move them; delete them from SettingsDialog.
- On touch screens (`(hover: none) and (pointer: coarse)`) show only the gamepad part: start `inputTab` as `'pad'` there
  and hide the tab bar (today's CSS that hides the keyboard on touch screens moves along).

Run: `cd frontend && npm run check` — 0 errors before going on.

- [ ] **Step 2: `ShellPicker` gets two modes**

In `ShellPicker.svelte`:
- props: `let { inline = false }: { inline?: boolean } = $props();` (drop `up`; remove `up` from `routes/play/+page.svelte`
  line 499: `<ShellPicker />`).
- `inline`: render only the `<fieldset>` (legend "Controller colour", Solid/Atomic, grid, current name), no popover,
  no trigger; picking a colour does not close anything.
- not inline: render only the trigger swatch button; `onclick={() => openSettings('ui')}`;
  `aria-label="Controller colour: {shell.name}. Opens Settings"`; remove `popovertarget`, `place()`, the window
  resize listener and the popover panel.
- Keep the swatch and grid styles; remove `.panel` popover positioning styles.
- Update the comment at the top: "The controller colour: inline, the grid of shells (Settings › UI); otherwise the
  swatch in the controller's corner, which opens Settings on UI."

- [ ] **Step 3: `UiSettings.svelte`**

Create `frontend/src/lib/components/settings/UiSettings.svelte`. It takes today's strips/corner/tour sections from
`SettingsDialog.svelte` unchanged (their script: `limit`, `stripRows`, `toggleStrip`, `moveStrip`, `dragging`, `grab`,
`drag`, `dragShift`, `SIDEWAYS`/`sideways`, `corner`, `pickCorner`; their markup and styles) and adds, above them:

```svelte
<script lang="ts">
	import { dexBanners, setDexBanners } from '#lib/dex.svelte.ts';
	import { chatOverlay, toggleChatOverlay } from '#lib/chatOverlay.svelte.ts';
	import { autoOpen, setAutoOpen } from '#lib/autoOpen.svelte.ts';
	import { feature } from '#lib/config.svelte.ts';
	import { replayTour } from '#lib/tour.svelte.ts';
	import ShellPicker from '../ShellPicker.svelte';
	// ...the strips code moved from SettingsDialog...
	let { close }: { close: () => void } = $props();
</script>

<section class="group" aria-labelledby="ui-look-h">
	<h3 id="ui-look-h">Look</h3>
	<label class="row dex-row">
		<span>Pokédex on the sides</span>
		<input type="checkbox" checked={dexBanners.on} onchange={(e) => setDexBanners(e.currentTarget.checked)} />
	</label>
	{#if feature('chat')}
		<label class="row">
			<span>Chat on the screen</span>
			<input type="checkbox" checked={chatOverlay.on} onchange={() => toggleChatOverlay()} />
		</label>
	{/if}
	<ShellPicker inline />
</section>

<section class="group" aria-labelledby="ui-open-h">
	<h3 id="ui-open-h">Open by themselves</h3>
	{#if feature('daily-rewards')}
		<label class="row">
			<span>Daily reward</span>
			<input type="checkbox" checked={autoOpen.daily} onchange={(e) => setAutoOpen('daily', e.currentTarget.checked)} />
		</label>
	{/if}
	{#if feature('weekly-report')}
		<label class="row">
			<span>Weekly report on Sundays</span>
			<input type="checkbox" checked={autoOpen.weekly} onchange={(e) => setAutoOpen('weekly', e.currentTarget.checked)} />
		</label>
	{/if}
</section>

<!-- ...the strips / corner sections moved from SettingsDialog (phones only, as today)... -->
<!-- ...the "Show the tour again" section, its button calling close() then replayTour()... -->

<style>
	.group { display: grid; gap: 8px; margin-bottom: 18px; }
	.group h3 { margin: 0 0 2px; font-size: 13px; text-transform: uppercase; letter-spacing: 0.06em; color: var(--muted); }
	.row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 8px 10px; border: 1px solid var(--border); border-radius: 10px; cursor: pointer; }
	.row input { width: 16px; height: 16px; margin: 0; accent-color: var(--accent-text); cursor: pointer; }
	/* Only where /play shows the banners (its wide media query). */
	.dex-row { display: none; }
	@media (min-width: 1520px) and (min-height: 600px) { .dex-row { display: flex; } }
	/* ...the moved strips styles... */
</style>
```

Check the feature keys exist: `grep -n "'chat'\|'daily-rewards'\|'weekly-report'" frontend/src/lib/config.svelte.ts frontend/src/lib/components/*.svelte | head`.

- [ ] **Step 4: `OtherSettings.svelte`**

```svelte
<!-- Settings › Other: phone buzz (touch screens) and the weekly report by email (GET/PUT /me/notifications, sent to
     the sign-in address; hidden while mail is off on the server or the weekly-email feature is). -->
<script lang="ts">
	import { api } from '#lib/api.ts';
	import { config, feature } from '#lib/config.svelte.ts';
	import { buzzing, setBuzz } from '#lib/buzz.svelte.ts';

	let { open }: { open: boolean } = $props();
	type Notifications = { weeklyEmail: boolean; email: string };
	let mine = $state<Notifications | null>(null);
	let saving = $state(false);
	let error = $state('');
	const email = $derived(config.mail && feature('weekly-email') && feature('weekly-report'));

	$effect(() => {
		if (open && email) api<Notifications>('GET', '/me/notifications').then((n) => (mine = n), () => (error = "Couldn't load your email settings."));
	});

	async function setWeekly(on: boolean) {
		saving = true;
		error = '';
		try {
			mine = await api<Notifications>('PUT', '/me/notifications', { weeklyEmail: on });
		} catch {
			error = "Couldn't save that. Try again.";
		} finally {
			saving = false;
		}
	}
	const touch = typeof matchMedia !== 'undefined' && matchMedia('(hover: none) and (pointer: coarse)').matches;
</script>

{#if touch}
	<section class="group" aria-labelledby="other-phone-h">
		<h3 id="other-phone-h">Phone</h3>
		<label class="row">
			<span>Buzz <small>when someone is near, tags you, or something happens in your game</small></span>
			<input type="checkbox" checked={buzzing.on} onchange={(e) => setBuzz(e.currentTarget.checked)} />
		</label>
	</section>
{/if}

{#if email}
	<section class="group" aria-labelledby="other-email-h">
		<h3 id="other-email-h">Email</h3>
		<label class="row">
			<span>Send me the weekly report every Sunday{#if mine}<small>to {mine.email}</small>{/if}</span>
			<input type="checkbox" checked={mine?.weeklyEmail ?? false} disabled={!mine || saving} onchange={(e) => setWeekly(e.currentTarget.checked)} />
		</label>
		{#if error}<p class="error" role="alert">{error}</p>{/if}
	</section>
{/if}

{#if !touch && !email}
	<p class="empty">Nothing to set here yet.</p>
{/if}

<style>
	.group { display: grid; gap: 8px; margin-bottom: 18px; }
	.group h3 { margin: 0 0 2px; font-size: 13px; text-transform: uppercase; letter-spacing: 0.06em; color: var(--muted); }
	.row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 8px 10px; border: 1px solid var(--border); border-radius: 10px; cursor: pointer; }
	.row span { display: grid; gap: 2px; }
	.row small { color: var(--muted); font-size: 12px; }
	.row input { width: 16px; height: 16px; margin: 0; flex: none; accent-color: var(--accent-text); cursor: pointer; }
	.error { margin: 0; color: var(--danger, #c0392b); font-size: 13px; }
	.empty { color: var(--muted); }
</style>
```

(If `var(--danger)` is not a token in `src/app.css`, use the error token it defines: `grep -n "danger\|error" frontend/src/app.css | head`.)

- [ ] **Step 5: `SettingsDialog.svelte`: rail + sections**

Replace the whole file with the dialog shell (the moved code is gone from it now):

```svelte
<!-- Settings (the account menu, the controller's colour swatch): one dialog for the page, mounted by the root layout,
     opened through the settings store. A rail picks the section (a segmented row on upright phones): UI (look, the
     controller's colour, what opens by itself, the strips under the controller on phones, the tour), Controller
     (keyboard bindings on computers, gamepads everywhere: KeysSettings), Other (phone buzz, email). Fixed size, so
     switching sections never resizes it. -->
<script lang="ts">
	import { settings, type SettingsSection } from '#lib/settings.svelte.ts';
	import UiSettings from './settings/UiSettings.svelte';
	import KeysSettings from './settings/KeysSettings.svelte';
	import OtherSettings from './settings/OtherSettings.svelte';

	const SECTIONS: { id: SettingsSection; label: string; d: string }[] = [
		{ id: 'ui', label: 'UI', d: 'M3 5h18v12H3zM8 21h8M12 17v4' },
		{ id: 'controller', label: 'Controller', d: 'M6 11h4M8 9v4M15 12h.01M18 10h.01M17.3 5H6.7a4 4 0 0 0-4 3.6l-.7 6.2A3 3 0 0 0 5 18c1 0 1.5-.5 2-1l1.4-1.4A2 2 0 0 1 9.8 15h4.4a2 2 0 0 1 1.4.6L17 17c.5.5 1 1 2 1a3 3 0 0 0 3-3.2l-.7-6.2A4 4 0 0 0 17.3 5z' },
		{ id: 'other', label: 'Other', d: 'M4 6h16M4 12h16M4 18h10' }
	];

	let dialog = $state<HTMLDialogElement>();
	let keys = $state<ReturnType<typeof KeysSettings>>();
	// A backdrop click closes it, only when the press began there too (a touch that opened it ends on the backdrop).
	let downOnBackdrop = false;

	$effect(() => {
		if (settings.open && !dialog?.open) dialog?.showModal();
		if (!settings.open && dialog?.open) dialog.close();
	});
	const close = () => dialog?.close();
</script>

<dialog
	bind:this={dialog}
	aria-labelledby="settings-dialog-h"
	onclose={() => (settings.open = false)}
	onkeydown={(e) => keys?.handleKey?.(e)}
	onpointerdown={(e) => (downOnBackdrop = e.target === dialog)}
	onclick={(e) => e.target === dialog && downOnBackdrop && close()}
>
	<div class="frame">
		<header>
			<h2 id="settings-dialog-h">Settings</h2>
			<button type="button" class="close" aria-label="Close settings" onclick={close}>
				<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"
					><path d="M6 6l12 12M18 6L6 18" /></svg
				>
			</button>
		</header>
		<nav class="rail" role="tablist" aria-label="Settings sections" aria-orientation="vertical">
			{#each SECTIONS as s (s.id)}
				<button type="button" role="tab" id="settings-tab-{s.id}" aria-selected={settings.section === s.id} aria-controls="settings-panel" onclick={() => (settings.section = s.id)}>
					<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d={s.d} /></svg>
					{s.label}
				</button>
			{/each}
		</nav>
		<div class="panel" id="settings-panel" role="tabpanel" aria-labelledby="settings-tab-{settings.section}">
			{#if settings.section === 'ui'}
				<UiSettings {close} />
			{:else if settings.section === 'controller'}
				<KeysSettings bind:this={keys} open={settings.open} />
			{:else}
				<OtherSettings open={settings.open} />
			{/if}
		</div>
	</div>
</dialog>

<style>
	dialog {
		width: min(820px, calc(100vw - 24px));
		height: min(640px, calc(100dvh - 32px));
		padding: 0;
		border: 1px solid var(--border);
		border-radius: 16px;
		background: var(--panel);
		color: var(--text);
		box-shadow: 0 20px 60px rgb(0 0 0 / 0.45);
	}
	dialog::backdrop { background: rgb(8 11 13 / 0.6); }
	.frame {
		display: grid;
		grid-template: 'head head' auto 'rail panel' 1fr / 180px 1fr;
		height: 100%;
	}
	header { grid-area: head; display: flex; align-items: center; justify-content: space-between; padding: 14px 18px; border-bottom: 1px solid var(--border); }
	header h2 { margin: 0; font-size: 18px; }
	.close { display: grid; place-items: center; width: 32px; height: 32px; border: none; border-radius: 8px; background: none; color: inherit; cursor: pointer; }
	.close:hover { background: var(--hover, rgb(127 127 127 / 0.15)); }
	.rail { grid-area: rail; display: flex; flex-direction: column; gap: 4px; padding: 12px 10px; border-right: 1px solid var(--border); }
	.rail button { display: flex; align-items: center; gap: 10px; padding: 9px 12px; border: none; border-radius: 10px; background: none; color: var(--muted); font: inherit; font-weight: 600; text-align: left; cursor: pointer; }
	.rail button:hover { color: var(--text); }
	.rail button[aria-selected='true'] { background: color-mix(in srgb, var(--accent) 22%, transparent); color: var(--text); }
	.rail button:focus-visible, .close:focus-visible { outline: 2px solid var(--accent-text); outline-offset: 2px; }
	.panel { grid-area: panel; overflow-y: auto; padding: 18px 20px; }
	/* Upright phones: the sections as a row above the panel. */
	@media (max-width: 760px) {
		dialog { width: 100vw; height: 100dvh; max-width: none; max-height: none; border-radius: 0; }
		.frame { grid-template: 'head' auto 'rail' auto 'panel' 1fr / 1fr; }
		.rail { flex-direction: row; border-right: none; border-bottom: 1px solid var(--border); padding: 8px 10px; }
		.rail button { flex: 1; justify-content: center; padding: 8px; }
	}
</style>
```

Copy any token names from today's SettingsDialog styles if `--hover` / `--panel` / `--accent` differ there
(`grep -n "var(--" frontend/src/lib/components/SettingsDialog.svelte | head` before replacing, via `git show HEAD:...`).
If `aria-orientation` on a `nav` makes `npm run check` warn, move `role="tablist"` + `aria-orientation` to a `div`
inside the `nav`.

- [ ] **Step 6: Mount it once; the dropdown opens it**

`frontend/src/routes/+layout.svelte`: import `SettingsDialog` and `session`, and after `{@render children()}`:

```svelte
{#if session.me}<SettingsDialog />{/if}
```

(`import { session } from '#lib/session.svelte.ts';`, `import SettingsDialog from '#lib/components/SettingsDialog.svelte';`)

`frontend/src/lib/components/UserMenu.svelte`:
- remove the `dexBanners`/`setDexBanners` import, the whole `<label class="row dex-row">…</label>` block and the
  `.dex-row` styles;
- remove `SettingsDialog` import, `let settingsOpen`, `<SettingsDialog bind:open={settingsOpen} />`;
- import `openSettings` from `#lib/settings.svelte.ts`; the Settings button does `close(); openSettings();`;
- delete the media query that hides `.item.keys-item` on tablets (Settings always has UI and Other now);
- top comment: drop "Pokédex banners (wide desktops)", and say "Settings (UI, Controller, Other)".

- [ ] **Step 7: Check and look**

Run: `cd frontend && npm run check && npm test && npm run build`
Expected: 0 errors, tests pass, build succeeds.

Then run the app (CLAUDE.md "Local run") and check by hand at desktop width and at 390x844:
- dropdown: no Pokédex row; Settings opens on UI;
- controller corner swatch on /play opens Settings on UI; picking a colour there changes the pad;
- Controller section: keyboard rebinding works (Escape cancels a change, then closes), gamepad tab works;
- Other: weekly email toggle hidden locally (mail off) — set `PPPP_MAIL_ENABLED=true` on the local backend to see it,
  toggle it, reload, still on;
- switching sections never changes the dialog's size.

- [ ] **Step 8: Commit**

```bash
git add frontend/src
git commit -m "Settings: sidebar dialog (UI, Controller, Other); Pokédex and colour picker move in

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 8: Buzz and auto-open at their call sites

**Files:**
- Modify: `frontend/src/lib/components/GameToasts.svelte` (lines ~46, 56, 73, 98), `MentionPing.svelte` (~23),
  `Gamepad.svelte` (~132), `WonderTrade.svelte` (~63), `GameScreen.svelte` (~125), `admin/PrayerAlerts.svelte` (~23)
- Modify: `frontend/src/lib/daily.svelte.ts` (`maybeShow`), `frontend/src/lib/components/WeeklyReport.svelte` (the
  auto-open effect)

**Interfaces:**
- Consumes: `buzz` (Task 6), `autoOpen` (Task 6).

- [ ] **Step 1: Every vibrate through `buzz`**

In each file listed, add `import { buzz } from '#lib/buzz.svelte.ts';` and replace `navigator.vibrate?.(X)` with
`buzz(X)`, keeping any guard in front (e.g. `if (mine) buzz([20, 30, 20, 30, 60]);`).
Then: `grep -rn "navigator.vibrate" frontend/src --include=*.svelte --include=*.ts | grep -v buzz.svelte.ts | grep -v test`
Expected: no output.

- [ ] **Step 2: Auto-open respected**

`frontend/src/lib/daily.svelte.ts`, `maybeShow`, first line of the body:

```ts
	if (!autoOpen.daily) return;
```

with `import { autoOpen } from '#lib/autoOpen.svelte.ts';` at the top. (Your run's "Day N" sets `daily.open` directly,
so it still opens.)

`frontend/src/lib/components/WeeklyReport.svelte`, in the first `$effect`, change
`if (!forced && !reportTime()) return;` to:

```ts
		if (!forced && (!reportTime() || !autoOpen.weekly)) return;
```

with `import { autoOpen } from '#lib/autoOpen.svelte.ts';`. (`/play?weekly` and `weekly.open` still open it.)
Add to the file's top comment: "Not by itself when the player turned that off (Settings › UI, autoOpen.weekly)."

- [ ] **Step 3: Check**

Run: `cd frontend && npm run check && npm test`
Expected: 0 errors, all pass.

- [ ] **Step 4: Commit**

```bash
git add frontend/src
git commit -m "Phone buzz and auto-open settings take effect

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 9: Docs, changelog, secrets note

**Files:**
- Modify: `CLAUDE.md`, `frontend/src/lib/changelog.svelte.ts`
- Modify: the design doc's Redis key table (artifact https://claude.ai/artifact/W6kDXEHSaUafTTw8GUa4Fs)

- [ ] **Step 1: Changelog entry**

`frontend/src/lib/changelog.svelte.ts`: read the newest entry's shape and version
(`sed -n 1,40p frontend/src/lib/changelog.svelte.ts`; latest tag: `git tag --list 'v*' --sort=-v:refname | head -1`),
add a new first entry for the next patch version with, in players' words:
- "Settings has a sidebar now: UI, Controller and Other. The Pokédex on the sides and your controller's colour live
  there (the colour swatch on the controller opens it)."
- "Get the weekly report by email every Sunday: turn it on in Settings › Other. Every mail has a link to stop them."
- "New in Settings: turn off phone buzzes, the chat floating over the screen, or the daily reward and weekly report
  opening by themselves."

- [ ] **Step 2: CLAUDE.md**

Add a "Done:" bullet after the weekly report bullet:

```
- Done: settings and the weekly email. Settings (`SettingsDialog`, mounted once by the root layout, opened via
  `openSettings(section)` in settings.svelte.ts) has a rail: UI (`settings/UiSettings`: Pokédex on the sides, chat on
  screen, controller colour (`ShellPicker inline`; the pad's swatch opens Settings on UI), auto-open of the daily
  reward / weekly report (`autoOpen.svelte.ts`, localStorage `pppp.autoOpen`), phone strips, the tour), Controller
  (`settings/KeysSettings`: keyboard + `ControllerSettings`), Other (`settings/OtherSettings`: phone buzz (`buzz()` in
  buzz.svelte.ts, every navigator.vibrate goes through it, localStorage `pppp.buzz`), weekly email). The account menu
  keeps Theme and links only. Weekly email: `GET/PUT /api/v1/me/notifications` {weeklyEmail, email}, Redis set
  `pibs:weekly:subscribers` (kept across a reset); `WeeklyMailer` (brain, hourly on Sundays from 10:05 Amsterdam) mails
  `WeeklyMail` (the full report as table HTML, pictures as cid: parts from the reader's ROM, story bits in
  `WeeklyStory` = weekly.ts's, keep both in step) once per Sunday (`pibs:weekly:mailed:{sunday}`, a failure is retried
  next hour). `Mailer` (pppp.mail: Brevo `smtp-relay.brevo.com:587` as Wanderer, from `ppppv2@tomassir.io`; off = only
  logged; `PPPP_MAIL_PASSWORD` and `PPPP_MAIL_UNSUBSCRIBE_SECRET` in sops `apps.ppppv2`). Unsubscribe:
  `GET|POST /api/v1/public/unsubscribe?u=&t=` (HMAC, `UnsubscribeTokens`; CSRF-exempt for one-click) + List-Unsubscribe
  headers. Feature `weekly-email`; `/public/config` `mail`.
```

Also in the "Done: feature flags" bullet change "all 21 spelled out" to the new count
(`grep -c "^    [A-Z_]*,\?$\|^    [A-Z_]*;$" backend/pppp-core/src/main/java/dev/pppp/config/Feature.java` or count by
hand), and in the configuration bullet add `mail` {enabled, host, port, username, from, from-name, base-url} to the
list of `PpppProperties` sections.

- [ ] **Step 3: Design doc key table**

Load the docs guide (`mcp__claude_ai_Claude_Docs__guide` with `["topic.index"]`), read the design doc's Redis key
layout table (`read` on W6kDXEHSaUafTTw8GUa4Fs), and add rows for `pibs:weekly:subscribers` (set of user ids opted in
to the weekly email; kept across a player reset) and `pibs:weekly:mailed:{sunday}` (set of user ids mailed that
Sunday; 60 days). Match the table's existing column format exactly.

- [ ] **Step 4: Final verification**

Run: `cd backend && mvn -q test` and `cd frontend && npm run check && npm test && npm run build`
Expected: all green.

- [ ] **Step 5: Commit**

```bash
git add CLAUDE.md frontend/src/lib/changelog.svelte.ts
git commit -m "Docs and changelog: settings sidebar, weekly email

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

- [ ] **Step 6: Hand-off notes for the user (not code)**

Report back that before mail goes out in prod:
1. In Brevo, verify `tomassir.io` as a sending domain (or `ppppv2@tomassir.io` as a sender).
2. In turing-pi-server `config/secrets/secrets.yaml` `apps.ppppv2` (sops), add `PPPP_MAIL_PASSWORD` (a Brevo SMTP
   key; wanderer's `EMAIL_PASSWORD` value works, or make a new key) and `PPPP_MAIL_UNSUBSCRIBE_SECRET`
   (`openssl rand -base64 32`), then apply its cluster-secrets chart.
3. The deploy restarts the backend; its start-up log says "SMTP smtp-relay.brevo.com:587 ... connected" or why not.
