# Settings reorganization and weekly report email

Date: 2026-12-06

## Goal

1. The account dropdown stops carrying settings; they all live in the Settings dialog, which gets a sidebar with
   three sections: UI, Controller, Other.
2. Players can opt in to the weekly report by email, sent through the Brevo SMTP relay Wanderer already uses.
3. Three small per-browser settings: phone buzz, auto-open dialogs, chat on screen.

## 1. Account dropdown (`UserMenu.svelte`)

- Keeps: who you are, Theme (Solrock/Lunatone), Play (on /admin), My profile, Settings, Admin, Sign out, version.
- Loses: "Pokédex on the sides" (moves to Settings › UI).
- The Settings item stops being hidden on tablets (`.keys-item` media query): Settings now always has something
  (UI and Other).

## 2. Controller colour (`ShellPicker`)

- The picker (colour + Solid/Atomic, `Shell`, localStorage `pppp.pad:{user}` / `pppp.padAtomic:{user}`) moves into
  Settings › UI as an inline component (no popover inside the dialog).
- Its current place on /play's gamepad (Gamepad.svelte and routes/play/+page.svelte) becomes a small button that opens
  Settings on the UI section. Settings is opened through a shared store (`settings.svelte.ts`: `openSettings(section?)`)
  instead of UserMenu's local `settingsOpen`, so both entry points use one dialog.

## 3. Settings dialog (`SettingsDialog.svelte`)

Layout: a left rail with the three sections on desktop; on upright phones a segmented control at the top. Fixed dialog
size so switching sections doesn't resize it. The section picked is kept for the page session (module state), opened
on UI by default.

- **UI**
  - Pokédex on the sides (`dexBanners`; shown only where /play shows the banners: min-width 1520px, min-height 600px).
  - Controller colour (ShellPicker, inline).
  - Under the controller / In the corner (today's strips sections, phones only as today).
  - Chat on screen (the existing `chatOverlay` store from `chatOverlay.svelte.ts`; the bezel toggle stays).
  - Open by themselves: daily reward, weekly report (two checkboxes; see section 6).
  - Show the tour again (phones, as today).
- **Controller**: today's Keyboard / Controller tabs unchanged. On touch screens only the Controller (gamepad) tab.
- **Other**
  - Phone buzz (touch screens only).
  - Email: "Send me the weekly report every Sunday" toggle, with the address it goes to (the sign-in email) beneath.
    Hidden when the `weekly-email` feature is off (`feature('weekly-email')`) or mail is off on the server
    (`/public/config` `mail: false`).

The file is already 753 lines: each section becomes its own component (`settings/UiSettings.svelte`,
`settings/KeysSettings.svelte` (today's keyboard code moved as is), `settings/OtherSettings.svelte`; ControllerSettings
stays). SettingsDialog keeps only the dialog, the rail and the switching.

## 4. Mail sending (backend)

Brought over from wanderer-auth's `SmtpEmailServiceImpl`, cut down:

- `spring-boot-starter-mail` in pppp-core's pom.
- `Mailer` (core, `service/mail`), no interface: `send(to, subject, html, inline images, headers)`. Builds the
  `JavaMailSenderImpl` itself from `PpppProperties.mail` (host, port, username, password, STARTTLS + auth), so no
  `spring.mail.*` autoconfig. With `enabled: false` it logs subject + recipient and sends nothing (local dev, tests).
  At start-up with mail on it runs `testConnection()` and logs a clear error on failure (as wanderer does: "For Brevo,
  use your SMTP key"), without stopping start-up.
- `PpppProperties.mail` {enabled false, host `smtp-relay.brevo.com`, port 587, username, password, from
  `ppppv2@tomassir.io`, from-name (= `brand.name`), base-url `https://pppp-v2.tomassir.io`}. Following the repo rule:
  the record, the backend ConfigMap template, values.yaml `application.mail`. The password comes from env
  `PPPP_MAIL_PASSWORD` (Secret `ppppv2-backend-env`, sops `apps.ppppv2` in turing-pi-server); the username is the
  Brevo SMTP login wanderer uses.
- Brevo: `tomassir.io` must be a verified domain (or `ppppv2@tomassir.io` a verified sender) before it can send.
- New feature flag `weekly-email` (22nd; values.yaml `application.features.weeklyEmail: true`).

## 5. Weekly report email

### Opt-in

- Redis set `pibs:weekly:subscribers` (user ids opted in). Not a `pibs:player:{userId}` field: a player reset deletes
  that hash, and the opt-in should survive a reset, like key bindings. Added to the design doc's key table.
- `GET /api/v1/me/notifications` → {weeklyEmail, email}; `PUT` {weeklyEmail}. 404 when `weekly-email` is off
  (FeatureGate path table).
- The address is the user id (the lower-cased sign-in email); nothing else is stored.

### Sending

- `WeeklyMailer` (core `service/game`, beside `Reigns`; brain/all only), `@Scheduled(cron)` every hour on Sundays from `pppp.weekly.at` + 5 min
  in `pppp.weekly.zone` (10:05, 11:05 ... 23:05 Europe/Amsterdam). It gets that Sunday's report through `WeeklyReport` (made if no
  request made it yet), then for each player with `weeklyEmail` sends one mail.
- Once per player per week: Redis set `pibs:weekly:mailed:{sunday}` (SADD before sending; 60-day TTL as the report).
  A restart mid-run sends only to those not yet in the set. A failed send is logged and removed from the set, so the
  next hourly run retries it; a restart in between loses nothing.
- Subject: "{brand} weekly: {headline}".

### Unsubscribe

- Link in the footer: `GET /api/v1/public/unsubscribe?u={userId}&t={token}`, token = HMAC-SHA256(userId) keyed by
  `pppp.mail.unsubscribe-secret` (env `PPPP_MAIL_UNSUBSCRIBE_SECRET`, sops). GET changes nothing (mail scanners open
  links): a valid token gets a confirm page with a "Stop these emails" form that POSTs the same u and t. `POST` on the
  same URL clears `weeklyEmail` and answers a plain HTML page "You won't get the weekly report any more" with a link
  to Settings (also RFC 8058 one-click). A bad token is 403 on both.
- Headers `List-Unsubscribe: <url>` and `List-Unsubscribe-Post: List-Unsubscribe=One-Click`.
- Permitted without login in the security config.

### Content: the full report (`WeeklyMail`, core)

Built server side from the same `WeeklyReport.Report` the page shows, with the reader's own "Your week". Email-safe
HTML only: table layout, inline styles, fixed light colours, 600px wide, no CSS animation, no JS, no web fonts. The
story bits of `frontend/src/lib/weekly.ts` (`moments`, `climbers`, `bestCatches`, `timeOnTop`, `TIER_ORDER`) are
ported to Java (`WeeklyStory`), with the same thresholds.

Sections in WeeklyReport.svelte's order:

1. Headline (the week's dates and the story line).
2. Podium: top 3 with points and party icons.
3. Your week: the reader's points, rank start → end, days played, rarest achievement.
4. King of the hill: longest run at #1, and the timeline as a row of coloured cells (one per 6 hours).
5. The week's rhythm: points Monday..Sunday as horizontal bars (table cells with a width).
6. Totals with ▲/▼ against last week.
7. Awards (moments, best catches, Pokédex firsts, rivalries, climbers).
8. Blackouts: count, most blacked out, deadliest foe.
9. Rarest achievement.
10. Footer: "Open the report" button (`{base-url}/play?weekly`), why you got this, unsubscribe link.

Images go in as inline CID attachments (mail clients can't send the session cookie the image endpoints need): Pokémon
pics and badges from `Gen2Pic` on the reader's cartridge (the Kanto badges from the bundled art), deduplicated per
mail. A reader with no cartridge gets the text without pictures.

## 6. The three small settings (frontend, per browser)

- **Phone buzz**: `lib/buzz.svelte.ts`: `buzz(pattern)` calls `navigator.vibrate` unless off (localStorage
  `pppp.buzz`, default on). Every `navigator.vibrate?.(...)` call (GameToasts, MentionPing, Gamepad, WonderTrade,
  GameScreen, PrayerAlerts) goes through it.
- **Open by themselves**: localStorage `pppp.autoOpen` {daily, weekly}, both default on. `daily.svelte.ts` and
  `WeeklyReport.svelte` check it before opening by themselves; Your run's "Day N", `/play?weekly` and the daily
  dialog's link still open them.
- **Chat on screen**: the existing `chatOverlay` store, shown as a checkbox.

## Testing

- Backend: `WeeklyMailTest` builds the mail from a stored report and checks each section's heading and the reader's
  own numbers are in it, and that every `cid:` has an attachment; `WeeklyStoryTest` gives `WeeklyStory` the same inputs as
  `weekly.test.ts` and expects the same outputs; an integration test (`@SpringBootTest`, TestRedis, mail off) for `GET/PUT /me/notifications`, the
  unsubscribe link (good token clears it, bad token 403), and the mailer's once-per-week set.
- Frontend: `npm run check && npm test`; a test for `buzz` off/on.
- By hand: send one to myself from a local backend with mail on and the Brevo key, check Gmail and Apple Mail.

## Not doing

- More email kinds (gift waiting, reign lost): only if asked.
- Email address other than the sign-in one; double opt-in (they are signed-in Google accounts).
- Moving the weekly story logic to the backend for the page too.
