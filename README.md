<p align="center">
  <img src="frontend/src/lib/assets/banner-v2.png" alt="Pibs&amp;PibettesPlayPokemon V2" width="720">
</p>

<p align="center">
  <img src="frontend/src/lib/assets/ppppv2-logo.png" alt="PPPP V2" width="160">
</p>

A Game Boy for every Pib. Each player picks Pokémon Gold, Silver or Crystal once and plays their own private game in
the browser. Progress is read from the game, scored and shown on a shared scoreboard, and any two players can plug in
a link cable to trade or battle.

The sequel to Pibs&PibettesPlayPokemon, where everyone shared one Game Boy.

<p align="center">
  <img src="docs/screenshots/game/intro.png" alt="Professor TOM: QUE HACES TITAN?" width="200">
  <img src="docs/screenshots/game/egg.png" alt="People call me the EGG." width="200">
  <img src="docs/screenshots/game/gender.png" alt="Boy, Girl or Apache Helicopter" width="200">
</p>
<p align="center">
  <img src="docs/screenshots/game/nurse.png" alt="The nurse asks: Heal?" width="200">
  <img src="docs/screenshots/game/save.png" alt="Saving..." width="200">
  <img src="docs/screenshots/game/cable-club.png" alt="Welcome to the PPPPv2 TRADE CENTER." width="200">
  <img src="docs/screenshots/game/aaaa-call.png" alt="A call from ???" width="200">
</p>

## What it does

**Your Game Boy**
- **One console per player.** The server runs one [SameBoy](https://sameboy.github.io) emulator per player and streams
  its screen and sound only to them. Close the tab and it keeps running; untouched for an hour (or unwatched for two
  minutes) it pauses and parks its state, and the next visit picks up where you were.
- **Pick a game, once.** Gold, Silver or Crystal, each shown as its cartridge, with its title screen and legendary's cry.
- **Play anywhere.** Keyboard (your own bindings), a game controller, or touch on phones. Fast forward, full screen,
  Reset on the bezel, controller shells in solid or atomic plastic, light and dark themes. Phones get their own
  layout: swipe between panels, pick the strips under the screen (location, party, badges, Pokédex, rank...), upright
  or sideways, with a first-time tour.
- **A few changes to the cartridge.** Patched as it is inserted: a new intro (Oak is TOM, the EGG), ready-made names,
  "Apache Helicopter" in Crystal's gender menu, the credits, a short nurse ("Heal?", "Healing...") and a short save
  ("Save?", "Saving..."), and your trainer colour and picture.

**Together**
- **Link cable.** Offer a trade or a battle to any Pib; accepting Digs both of you up to the Cable Club and links the
  consoles until one of you leaves. Others watch live on `/watch` and react. Wins, losses, trades and partners are kept
  in each player's link history.
- **Wonder Trade.** Once a day, send a party Pokémon into the pool and get another Pib's back, for good.
- **Notes and bloodstains.** Leave a note on a tile for others to rate, Dark Souls style. Blacking out leaves a red
  stain where it happened, with a replay of the last seconds that others can react to.
- **Chat, presence and profiles.** Who is online or idle, chat with formats and emotes, each Pib's run, party,
  badges, achievements and link record.

**Progress**
- **Scoreboard.** The server reads each game's memory and battery save. Players rank by a Trainer Score out of 1000
  (title and grade S+ to F) plus achievement points; sort by points, Pokédex or link record. Live activity feed, daily
  rank changes, and the Pibs' shared Pokédex (`/dex`: who saw and caught each species first).
- **Achievements.** 87 in eight categories (story, Pokédex, legends, training, items, side quests, challenges, link),
  in five rarity tiers; locked legendaries stay hidden. All are told from the game itself.
- **Rewards.** Daily rewards over 90 days, Mystery Gifts from admins (items and event Pokémon: Celebi, Mew, the Odd
  Egg...), a Sunday weekly report, phone calls and mail from AAAA (the first version's player, waiting on Mt. Silver),
  and a secret behind the Konami code.

**Running it**
- **Who gets in.** Google sign-in for emails on the allowlist; anyone else becomes an access request for an admin.
- **Admin.** Upload cartridges, manage people (roles, mutes, bans, resets), watch every console at once, open any
  player's Game Boy (state, saves, live screen), send Mystery Gifts or a message across someone's screen, and open or
  lock their Cable Club.
- **Metrics.** `/actuator/prometheus` (inside the cluster only): consoles, speed, players, events and game progress.

## Screenshots

**In the browser**: your Game Boy with the link cable, your run and the scoreboard beside it; a Pib's profile; the
Pibs' shared Pokédex; the Sunday weekly report.

<p align="center">
  <img src="docs/screenshots/web/play.png" alt="The /play page: the Game Boy, link cable, your run and the scoreboard" width="820">
</p>
<p align="center">
  <img src="docs/screenshots/web/profile.png" alt="A profile: party, Trainer Score and link record" width="270">
  <img src="docs/screenshots/web/dex.png" alt="Pibs' Pokédex: who saw and caught each species first" width="270">
  <img src="docs/screenshots/web/weekly.png" alt="The weekly report: Pibs of the week, totals and blackouts" width="270">
</p>

**On a phone**: the Game Boy on top, a controller under it; the menu; the Link cable panel; daily rewards.

<p align="center">
  <img src="docs/screenshots/phone/play.png" alt="Playing on a phone" width="190">
  <img src="docs/screenshots/phone/menu.png" alt="The phone menu" width="190">
  <img src="docs/screenshots/phone/link.png" alt="The Link cable panel on a phone" width="190">
  <img src="docs/screenshots/phone/daily.png" alt="Daily rewards on a phone" width="190">
</p>

**Link cable**: an offer to trade pops up wherever the other Pib is; accepting Digs both to the Cable Club, linked; and
anyone can watch both screens live on `/watch` and react.

<p align="center">
  <img src="docs/screenshots/link/challenge.png" alt="A trade offer: Accept or Decline" width="410">
  <img src="docs/screenshots/link/linked.png" alt="Linked in the Trade Center, with the trade panel" width="410">
</p>
<p align="center">
  <img src="docs/screenshots/link/watch.png" alt="Watching a link trade live: both screens, both parties, reactions" width="820">
</p>

## How it's built

```
browser ──HTTP/WS───▶ nginx ──▶ Spring Boot ──▶ Redis   (players, lobby, scoreboard, achievements, chat, notes, sessions)
   ▲                              │
   └──── screen + audio (WS) ─────┘ one SameBoy per player (JNI); ROMs, battery saves, parked states and replays on disk
```

| Part | Stack |
| --- | --- |
| `backend/` | Java 25, Spring Boot 3.5, Maven modules: `pppp-emulator` (SameBoy through JNI, link cable, no Spring), `pppp-core` (services, Redis repositories, game reading, ROM patches, scoring), `pppp-app` (controllers, security, WebSockets) |
| `frontend/` | SvelteKit + Svelte 5 runes, TypeScript, Vite, static SPA served by nginx |
| Auth | Google sign-in (OIDC), only for emails on the allowlist. Sessions in Redis |
| Live updates | WebSockets: `/ws/events` (one per tab) for scoreboard, chat, presence, lobby, link sessions and progress; `/ws/screen`, `/ws/audio` and `/ws/input` for each player's own console; `/ws/watch/{id}` for spectators and admins |

Not included: ROMs. Bring your own legally dumped cartridges and upload them from the admin page (or drop them in
`data/roms/`).

## Running it

You need Java 25, Maven, Node 22+, Docker (for Redis and the integration tests), git, make, a C compiler and
[RGBDS](https://rgbds.gbdev.io) (for SameBoy's boot ROM), and a Google OAuth client with
`http://localhost:5173/login/oauth2/code/google` as a redirect URI.

```sh
cp .env.example .env            # fill in GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET, PPPP_ADMINS (your email)
docker compose up -d redis

# SameBoy for this machine, once (BOOT_ROM=<file> skips RGBDS)
backend/pppp-emulator/native/build.sh

# backend on :8080
cd backend
mvn -q clean package -DskipTests
set -a; . ../.env; set +a
java -jar pppp-app/target/pppp-app-*.jar

# frontend on :5173 (proxies /api, /ws, /oauth2 to :8080)
cd frontend
npm install
npm run dev
```

Open http://localhost:5173 and sign in. The emails in `PPPP_ADMINS` become the first admins; add everyone else from
`/admin`. For local testing without Google, start the backend with `PPPP_DEV_LOGIN=true` and open
`/dev/login?email=someone@example.com` (never on a reachable host). Use two browsers to try the link cable.

## Deploying

Every push to `main` is a release (`.github/workflows/deploy.yml`): the next version (patch bump of the latest `v*`
tag; `#minor` or `#major` in the commit message), arm64 images `ghcr.io/<owner>/ppppv2-{backend,frontend}`, both Helm
charts as OCI packages, a GitHub Release, and, once approved in the `prod` environment, the Helm releases
`ppppv2-backend` and `ppppv2-frontend`. They expect a `ppppv2-data-pvc` volume, so they run next to the first
version on the same cluster.

## Tests

```sh
cd backend && mvn -q test                                  # unit + integration (Testcontainers Redis)
cd frontend && npm run check && npm test && npm run build
```

Tests that run the real games (link cable, Dig, nurse, intro, Wonder Trade...) use the ROMs and parked states in
`data/` and are skipped without them.

## Configuration

| Variable | Default | |
| --- | --- | --- |
| `GOOGLE_CLIENT_ID` / `GOOGLE_CLIENT_SECRET` | | Google OAuth client |
| `PPPP_ADMINS` | | Comma-separated emails seeded as admins when the allowlist is empty |
| `REDIS_HOST` / `REDIS_PORT` | `localhost` / `6379` | |
| `PPPP_DATA_DIR` | `./data` | ROMs, battery saves, parked console states, replays |
| `PPPP_DEV_LOGIN` | `false` | Local only: password-less sign-in at `/dev/login` |

## Not affiliated

Fan project for friends. Not affiliated with Nintendo, Game Freak or The Pokémon Company. Pokémon is their trademark.
