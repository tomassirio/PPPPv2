# Pibs&PibettesPlayPokemonV2 (PPPPv2)

The sequel to PPPP: every Pib gets a private Game Boy (Pokémon Gold, Silver or Crystal, picked once), a shared
scoreboard fed by RAM-read progress events, and a link cable between any two players.
Started as a copy of PPPP v1 (commit 420d8c2). Java package `dev.pppp`, the Maven modules and the `PPPP_*` env vars
keep the v1 names on purpose; the product, Docker images, Helm releases (`ppppv2-backend`, `ppppv2-frontend`) and the
data volume (`ppppv2-data-pvc`) are named for v2, so both can run on the same cluster.

Design doc: https://claude.ai/artifact/W6kDXEHSaUafTTw8GUa4Fs (read with the Claude Docs tools, not web fetch).
Screen mock-ups: https://claude.ai/artifact/BJrZcj9MsEe7sN9m6odiMa.

## Status
- Done: link cable in `EmulatorHost` (`link`, `unlink`, `isLinked`); `LinkCableTest` swaps bytes between two consoles.
  Linked consoles run in lockstep with b `DRIFT_PPM` (1000) slower (sameboy_jni.c `runLinkedFrame`, counted from the
  plug): Gen 2's WaitForLinkedFriend only connects when one side's per-frame send lands in the other's few-microsecond
  listening window, which real Game Boys reach because their crystals drift; in perfect lockstep the phase never moved
  and "Please wait" could last forever (`LinkWaitTest.crystalWithCrystal`, identical saves, reaches both rooms).
- Done: one private console per player. `PlayerConsoles` (core) boots it when `/ws/screen` connects; pausing parks
  its state in `saves/{user}/{cartridge}.state` (see the lifecycle below). The game is picked once
  (`PUT /api/v1/me/game`, Redis hash `pibs:player:{userId}`); buttons go to `POST /api/v1/me/inputs`. Key bindings per user: `GET/PUT /api/v1/me/keys`, Redis hash `pibs:keys:{userId}` (kept across a reset).
  `/ws/screen` and `/ws/audio` carry only the caller's own console. /play shows `GamePicker` until a game is picked.
- Done: console lifecycle. The player's last /play tab closing only `leave`s (out of the lobby, buttons released,
  name tag off other screens): the console keeps running. `PlayerConsoles.sweep` (every 5 s) pauses one untouched for
  an hour (`inactivity`: no button and no browser activity ping, `"active"` on /ws/input at most once a minute; tab
  open or not; `idle`: paused, battery flushed, state parked, still in memory so Continue resumes at once) and shuts
  down one paused for a day (`grace`); one with no /play screen open for 2 minutes (`unwatched`,
  `ScreenWebSocketHandler.watching`) is paused the same way, so unwatched consoles cost no CPU; linked consoles are left to LinkService. `onAway` (fired once a console
  is paused and parked) closes its screens with 4408 ("Paused while you were away" + Continue) and admin watchers
  with 4410. The next open boots from the parked state. Admin: People's Manage opens `/admin/players/{id}`: their
  Game Boy (`GET /api/v1/admin/sessions/{userId}`: RUNNING / IDLE / PAUSED-not-saved / CLOSED, last action, pause or
  shutdown time, .sav and .state info; `POST /{userId}/close`; `GET /{userId}/save` downloads the .sav), its screen live
  while it runs (admins may watch any running console on /ws/watch/{id}) or powered off, stats, Reset run. Opened from /admin/watch (`?from=watch`) its breadcrumb leads back there. Overview shows the party as the profile's cards
  (`PartyCards`, shared with /pib). Laid out as a
  control room: one bar with who they are and every action (Profile, Gift in a dialog, Download save, Close Game Boy,
  Reset under ⋯; Game Boy state, last action and pause/shutdown time as chips); on desktop the page never scrolls:
  the right column (God message above a card with tabs Overview (score + six stat tiles), Party (`PartyCards fill`, two
  columns of three, compacted by `fitDrops` until it fits), Recent, Link cable, Game Boy (cartridge with save and
  resume point, then the newest save-history copies with Restore, as many as fit, All ›)) takes its natural height,
  capped at the window (`fillWindow max`); the screen on the left is sized from that height, and the other tabs keep
  Overview's height so switching never resizes it. /admin/watch: your own screen has Manage beside Play.
- Done: crash safety (after the 2026-11-30 JVM crash, SIGSEGV, lost every running console's play since its last park).
  A .state carries the cartridge RAM, so `PlayerConsoles.start` resumes it only through `EmulatorHost.loadStateIfCurrent`:
  its cart RAM (`SameBoy.cartRam`) must equal the one just loaded from the .sav, else the console boots from the .sav
  (the state predates the game's last save; resuming it would flush the older save over the newer). `PlayerConsoles.snapshot`
  (every 5 min) flushes and parks each awake, unlinked console and copies both files to `saves/{user}/history/`
  (`CartridgeRepository.keepHistory`, `{id}-{UTC yyyyMMdd-HHmmss.SSS}.sav/.state`, newest 36 = 3 h). Admin player page, Game Boy tab: "Save history" lists them (`GET /api/v1/admin/sessions/{id}/history`
  {stamp, at}); Save now (`POST .../snapshot`, `PlayerConsoles.snapshot(user)`:
  flush + park + a history copy; 404 when not in memory, 409 while linked); Restore (`POST .../history/{stamp}/restore`, `PlayerSessionsService.restore`) closes the console, copies
  the current files into the history (undo), then puts that copy back (no .state in it: theirs is removed).
- Done: god messages. `POST /api/v1/admin/players/{userId}/god-message` {text} (1-200 chars; 409 when they have no
  tab open; not stored; admin chat logs it) sends `GOD_MESSAGE` {text, at} to that player's /ws/events sockets only
  (`EventPublisher.publishTo`), with a copy to admins ({user}) so the admin player page shows it on that player's
  screen. `GodMessage.svelte user=` writes it across that screen in glowing purple text, fading in and out, one at a
  time. The admin player page shows everything the player sees: /ws/watch carries the same name tags + notes text
  message as /ws/screen, plus their notification cards (`GameToasts user=`) and the chat overlay.
- Done: prayers, the god message's way back. `/pray <text>` in chat (or Chat's 🙏 button, which types it) ->
  `POST /api/v1/me/prayers` {text} (`ChatService.pray`: 1-200 chars, chat's mute, one per 10 min `ratelimit:pray:{user}`;
  the last 20 kept a week in list `pibs:prayers:{userId}` as "at|text"; an ADMIN chat line "🙏 X prays: ...") sends
  `PRAYER` {user, text, at} to the player's tabs and to admins; `Prayer.svelte user=` (GameScreen) floats it up off that
  screen in gold. Too soon: the 429 says "God is listening… try again in N min" (`ChatRepository.prayWait`), shown on
  their own screen as a gold card (`prayerWait` in chat/prayer.svelte.ts, Prayer.svelte). Admins get every prayer on any page
  (`PrayerAlerts`, in the root layout): a gold card top right until dismissed, a chime (sound on) and a buzz, Answer
  sends a god message from the card, Open goes to their admin page. Admin player page: the God message box lists their last 5 (`GET /api/v1/admin/players/{id}/prayers`,
  live from PRAYER), Answer focuses the reply box. Not answering is fine.
- Done: chat commands. Text starting with "/" (Chat, the M box) goes to `POST /api/v1/chat/commands` {text} -> {reply}
  (`ChatCommandController`; `GET` lists the caller's for the Aa panel). Players: /dance (`Dance`, core: turns the trainer
  down, left, up, right three rounds through wPlayerDirection's facing bits, 140 ms a step, back to where they looked;
  only while free in the overworld, `PokecenterDig.busy`; others see it through Ghosts; `DanceTest` on data/'s games) and
  /pray (its own `POST /api/v1/me/prayers`, `runCommand` in chat/commands.ts). Admins: /god (`GodMessages`, shared
  with the admin player page), /gift @name|everyone <gift> [n] (no confirm for everyone), /mute @name [10m|1h|1d],
  /unmute, /announce (stored as the admin's own line "/announce x": plain chat refuses "/" lines, so only the server
  writes them; drawn highlighted, `commandLine` / `spoken` in chat/bubble.ts; every screen's GameToasts shows it as an
  "Announcement" card for 8 s). /help: the commands as a clickable list (a HELP line in Chat, a list in the M box; the
  server answers it in plain text too). @name = username or shown name without spaces. The M box suggests @names as Chat does (`suggest` in chat/suggest.ts).
- Done: lobby and link sessions. `LinkService` (core): ready to TRADE/BATTLE in Redis hash `pibs:lobby`, challenges
  (60 s) and sessions (no time cap; a player with no tab open for 60 s leaves, via `LinkService.presence` = EventPublisher.isOnline) in memory, `PlayerConsoles.link/unlink`. REST under `/api/v1/link`; events
  `LOBBY_CHANGED`, `LINK_CHALLENGE`, `LINK_SESSION` (to everyone, with user ids). Panel: `LinkPanel.svelte`.
- Done: accepting a link Digs both players up to the Cable Club, onto the tile below the receptionist for the
  kind (trade left, battle middle), facing her (`PokecenterDig`, core `service/game`). `accept` refuses (409,
  challenge kept) while either Gold/Silver/Crystal player is in a battle, a menu, a dialog or event, mid-step, in the
  Bug-Catching Contest, or indoors where neither Fly nor Dig works (a Pokémon Center is fine). `PokecenterDig.patch`
  writes two scripts into the free tail of ROM bank 3 at insert (from the Dig script's bytes + loadmem of map/tile +
  newloadmap MAPSETUP_TELEPORT); `queue` arms one through wMapReentryScriptQueueFlag and sets wBackupWarp* so the 2F
  stairs lead into that Center (the current one, or wLastSpawnMap's). The link sweep reads each linked player's room;
  a link room that does not fit the kind sends LINK_SESSION status ROOM and `Session.wrongRoom/peerWrongRoom`.
  After accepting, arrow keys are locked (`PlayerConsoles.pin`) until the player is inside the right link room or the
  session ends, and the sweep presses A once `PokecenterDig.atReceptionist` (dig done, facing her).
  Spectators: `/ws/watch/{userId}` (`WatchWebSocketHandler`) streams a linked player's screen, read only, closing 4404
  when they are not linked; `/watch/{id}` shows both ends, linked from the Link cable card's "Live now".
  Spectator reactions: under each live screen on /watch (`LiveStage`) the chat's six Pikachu faces; a click
  (`POST /api/v1/watch/{userId}/reactions` {reaction}, `ChatService.cheer`: chat's mute + 250 ms reaction limit, not
  stored) sends `WATCH_REACTION` {user, from, reaction} to everyone; `ReactionFloats` (in GameScreen) floats it up that
  player's screen with the sender's name: on /watch, on their own /play and on the admin player page.
  Reset button on the bezel (`ResetControl`, `POST /api/v1/me/reset`, `PlayerConsoles.reset`): ends a link session,
  boots the cartridge again from its battery save. A console left in a link room without a cable for 60 s is reset by
  the link sweep (a chat line says so).
  The dig's destination (`PokecenterDig.destination`: this Center, else wLastSpawnMap's door, and its 2F stairs) is part
  of `check`, so accept refuses (409 "no Pokémon Center to go to yet") instead of linking someone it cannot dig.
  `PokemonGen2.pokecenter`: Crystal tilesets $07 and $15 (TILESET_POKECOM_CENTER; 15 = $0F is the gyms' and Elite
  Four's, which once made Violet Gym a "Center" and stranded the player).
  Admin Cable Club setting (`pibs:player:{userId}` field `cableClub`: OPEN / LOCKED, absent = their game decides;
  `ProgressTracker.cableClubMode`, cached): LOCKED refuses links and shows the club closed; OPEN allows them and, when
  the console is free, sets the game's EVENT_GAVE_MYSTERY_EGG_TO_ELM (`PokecenterDig.openCableClub`; they save to keep
  it). Admin player page "Link cable" card: game step, session/lobby, Auto/Open/Locked (`GET/PUT
  /api/v1/admin/players/{id}/cable-club`). Dev only: `GET /dev/warp?user=&map=&x=&y=` teleports a free console.
  `PokecenterDig.patientReceptionist` (a frame hook per console) stretches the receptionist's "Please wait" from 8.5 s
  to about a minute while linked (`LinkWaitTest`).
  Trainer colour: Default (the sprite's own) or red/blue/green/brown/pink/silver (`PlayerSprites.COLORS`, Redis
  `spriteColor` in pibs:player): Crystal's SpawnPlayer palette byte, Gold/Silver's PlayerObjectTemplate palette
  nibble (bank 2); previews `?color=`; Ghosts draw each player in the palette their game uses (OBJECT_PALETTE).
  Trainer picture (`PlayerPic`): a picked trainer that has a trainer class shows its class pic and palette from the front:
  Crystal's ChrisPic/KrisPic (intro, Hall of Fame), ChrisCardPic/KrisCardPic (card) and PlayerPalette; Gold/Silver's CAL entries (intro, HoF) and
  the 5x7 card pic. Link battles draw the opponent as CAL: `PlayerPic.linkOpponent` points it at the peer's class while
  linked (restored on unlink). No back sprites exist for trainer classes, so battle backs stay Chris/Kris.
  A girl in Crystal keeps her look: `PokecenterDig.keepLook` makes both "We need to change the look here..." checks
  (Cable Club, Time Capsule) fall through, so she walks in as herself; her partner sees Kris when she picked no sprite
  (`PlayerConsoles.cableSprite`, wPlayerGender). Link sessions end only after 3 readings in a row outside the link
  rooms (`pppp.link.leave-readings`), and `Bus.wramBank` tells WRAM bank 7 (SVBK reads FF) from DMG mode.
  New rooms (Crystal only, `CableClubRooms.patch`, last in the insert chain): the Trade Center looks like Crystal's
  unused MOBILE_TRADE_ROOM (its Mobile Adapter emblem carpeted over) and the Colosseum like BATTLE_TOWER_BATTLE_ROOM,
  each keeping the Cable Club's chairs and table (steps 3-6 of row 4, collision included). Each gets its own tileset in
  a slot no map uses (0 trade, 32 battle): the borrowed tileset with the furniture tiles in ids its blocks leave free,
  its 64 blocks plus the new ones, PalMap in bank $13, the rest in bank $76; no LoadSpecialMapPalette case knows those
  ids, so they take the indoor colours. The Battle Tower room is 4 blocks wide: the Colosseum's warps, table and
  chairs move a step left (chairs x 2 and 5, `CableClubRooms.chairs`); Ghosts adds 16 px to a Crystal player's x
  there, so ghosts sit right across games. Gold and Silver keep the old rooms (`CableClubRoomsTest` on data/'s Crystal).
: "Welcome to the PPPPv2 TRADE/BATTLE CENTER." with no
  "Would you like to ...?" (the intro's yesorno + iffalse become an sjump); Text_MustSaveGame's writetext + yesorno + iffalse
  become an sjump (it saves for the link without asking), and "Please come in." + waitbutton jump to closetext.
  Short nurse (`PokecenterDig.shortNurse`, all three games): no greeting, "Heal?" (Yes/No), "Healing...", no "fully
  healed" line, then her goodbye (`NurseTest` on data/'s ROMs). Short field moves (`PokecenterDig.shortFieldMoves`): "Surf?", "Cut?",
  "Strength?", "Whirlpool?", "Headbutt?", "Rock Smash?", "Waterfall?" (Yes/No kept); the "<MON> used X!" lines and
  "can move boulders" say nothing (text_ram -> text_end), Surf's/Waterfall's waitbutton jumped past. Bill's PC:
  changing box asks nothing (`shortBoxChange`: "Changing to Box n…" via text_decimal wMenuSelection, YesNoBox -> `and a`,
  the save silent: SaveGameData in place of the save texts). Box full after a wild catch: Dr. Egg calls instead of Bill
  (`AaaaCalls.boxFull`, with the AAAA flag: Script_SpecialBillCall loads contact 9, "DR.EGG", whose caller script runs GB
  code in bank 3 that picks the next box with room, wrapping 14 -> 1, then AskOverwriteSaveFile, SaveBox, LoadBox,
  SaveGameData; every box full: "Chimwenwencha tenes todas las cajas chenas"; `drEggChangesAFullBox` on data/'s games). Short save (`PokecenterDig.shortSave`): the Start
  menu's "Save?" (Yes/No) and "Saving..."; "<PLAYER> saved the game." stays; saving over their own file skips "There is already a save file. Is it OK to overwrite?" (`ownSaveAsk`: AskOverwriteSaveFile's .yoursavefile becomes jr .ok; another player's file still asks).
  Pictures: sameboy_jni.c copies the frame at vblank (`frame`) and hands out only that; linked consoles run past their
  vblank while the peer catches up and draw every frame (half-drawn frames showed as torn or doubled screens).
  The friend object in TradeCenter/Colosseum is invisible (`PokecenterDig.invisibleFriend`, a frame hook setting
  INVISIBLE_F on every object struct but the player's while in a link room; it still blocks its chair): the partner shows
  as their live ghost (`Ghosts.peers` = `linkedWith` / on the brain `LinkService.partner`; a link room shows only the
  partner's ghost, no radar, notes or stains); on the frame it spawns, its sprites are also taken out of the shadow OAM
  (the page in rDMA), and the hook switches SVBK to bank 1 for a look when another bank is in, so it never shows. Your own
  chair (`Ghosts.seat`: the kept friend's map object index, 1 = (3,4), 2 = (6,4), says the other is yours) gets gold
  corner brackets (`Ghosts.bracket`, 18x18 round the chair) drawn into the frame while you are not on it. Its sprite bytes are still patched: `PlayerConsoles.link` patches both friend
  objects' sprite and palette bytes in each running ROM (`PlayerSprites.cableFriend`, `EmulatorHost.patchRom`); unlink puts Chris back.
  A linked player's console keeps running when they leave /play (ScreenWebSocketHandler). `PokecenterDigTest` runs
  the real ROMs and parked states in `data/` (skipped without them).
- Done: progress + scoreboard. `ProgressTracker` (core, `service/game`) samples every running console once a second
  and scores badges, Pokédex, level milestones. Redis: `pibs:events` stream, `pibs:scoreboard` sorted set (also the
  list of players), `pibs:progress:{userId}` hash. `GET /api/v1/scoreboard`, `GET /api/v1/activity`; events `PROGRESS`,
  `SCOREBOARD_CHANGED`. Profiles: `PokemonRed`, `PokemonGen2` (Gold/Silver/Crystal, addresses from the pret symbol
  files, never run against a real ROM). Panel: `Scoreboard.svelte`.
- Done: v1's shared console is gone (crowd input, modes, votes, admin console/save states/launch/reset/autosave,
  rate limiter, `GET /state`, the public screenshot). The game-status endpoints serve the caller's own console:
  `GET /api/v1/game/state` (their `GameSummary`, 204 without a game or a profile) and `/api/v1/game/icons/{id}.png`
  come from `ProgressTracker.summary/icon(userId)`, the same confirmed reading it scores; a change goes out as
  `GAME_STATE {user, state}` to everyone and the browser keeps its own (`game.svelte.ts`). Panels: `GameStatus.svelte`,
  `PokedexBanner.svelte`; `GameToasts.svelte` shows the player's own `PROGRESS` events. Only `PokemonRed` has a party
  box; `PokemonGen2`'s summary has counters, the 16 badges and the 251-entry Pokédex (no party). `/api/v1/public/teaser` is `{online, players}`. Admin has a
  read-only Players table (from the scoreboard).
- Done: achievements and Trainer Score (design: https://claude.ai/artifact/GTd7t2WnQNqZzdwLdxngtJ). `PokemonGen2`
  reads a `Gen2Save` (party DVs/OT/types, bag + PC items, HMs, event flags, coins, Unown Dex, phone list, play time;
  every address/flag cited from pret in comments). `ProgressTracker.record` unlocks `Achievements` (55 in 8 categories,
  see below; Hall of Fame / Red ones only on the observed moment) into
  `pibs:achievements:{userId}` (id -> unlockedAt, never re-awarded) and rates the save with `TrainerScoring`
  (0-1000, title, grade; each part keeps its best, `TrainerScoring.best`: never drops) into `pibs:trainer:{userId}`. `PowerRating`: tiers by base stat total (`bst`, BaseData's in the ROMs, checked by `Gen2PicTest`): S+ box legends (Mewtwo, Lugia, Ho-Oh), S the legendary birds and beasts, M Mew/Celebi, A 525+, B 480-524, C 420-479, D 340-419, E 300-339, F below; `RAISED` hand picks (Steelix, Scizor, Heracross A; Skarmory B).
  `pibs:scoreboard` now ranks by trainerScore x 10,000 + achievement points; `ScoreRow.points` is the older per-step
  tally, computed from `pibs:progress`. Feed types ACHIEVEMENT and TITLE; live `ACHIEVEMENT_UNLOCKED`
  {user, id, name, points, at}. `GET /api/v1/achievements`, `GET /api/v1/players/{userId}/achievements`.
  `EmulatorHost.readBytes` returns null for D000-DFFF while a CGB game has another WRAM bank in. No UI yet.
- Done: the rest of the achievements. Rarity from points (1-3 common, 5 uncommon, 10 rare, 25 epic, 50 legendary);
  a locked legendary is served `hidden: true` with name, description and note null (`Achievement.seenBy`) in
  `/achievements`, `/players/{id}/achievements` and the profile (whose entries carry category, rarity, hidden). Progress for the 33 that count up (`Achievements.progress`/`goal`:
  Pokédex counts, species sets, levels, items, money, coins, Unown, phone, eggs, trades, link wins) is stored per
  confirmed reading as JSON field `counts` of `pibs:trainer:{userId}` and served as the profile entries' progress/goal (a conic ring round
  the locked ball, a bar + "n to go" in its card). Wider than 760px every category row shows all its balls (no
  collapsing; the one picked opens its card under the row); "Next up" above lists the 4 locked ones closest to done. Profile tabs swipe sideways on phones (no loop, the ends give a little).
  Removed as untellable: Johto Complete (the New Pokédex lists all 251, so it would be 250 Club), Bug Champion, No
  Shopping. Moments between two confirmed readings: Breeder (egg -> hatched in the same slot), Odd One (that, shiny,
  knowing Dizzy Punch), Untouchable (Will's room to the Hall of Fame with no party member at 0 HP), trades (a new
  OT+DVs in the party in TRADE_CENTER / TIME_CAPSULE). Kept in `pibs:history:{userId}` (JSON `TrainerLog`: phone
  contacts ever seen, eggs hatched, link partners, trades, cross-version, the Elite Four run, link battle record);
  `ProgressRepository.delete` (player reset) removes it. Battery save: `PlayerConsoles.batterySave` flushes the
  emulator's cartridge RAM to `saves/{user}/{cartridge}.sav` (it is otherwise written only on power off/reset, so the file
  is stale while the console runs) and reads it back, once a minute (every 5 s in the Battle Tower); a read counts
  when two in a row agree. `PokemonGen2.sram` reads the PC boxes (sBox is the box wCurBox names; its own sBoxN is
  stale; Gen 2 has no box in WRAM), sLinkBattleWins/Losses and Crystal's sBattleTowerChallengeState: Living History,
  Link Champion, Tower Climber. Link achievements (category "Link"): Plugged In, First Trade, Trade Evolution,
  Cross-Version, Link Champion, Social Butterfly; partners come from `PlayerConsoles.linkedWith` at each reading.
  Profile `stats` adds {trades, linkWins, linkLosses}. Location: `ScoreRow.location` is "Landmark · Room" inside
  (room from pret's map constants in `pokegold-maps.txt` / `pokecrystal-maps.txt`, keyed by game, group, number;
  the map header's environment byte tells inside from out), the landmark outdoors, the room alone in the link rooms
  and Pokémon Center 2F. `ScoreRow.trainerName` / `TrainerCard.trainerName` = wPlayerName.
- Done: Gen 2 art from the player's ROM (`Gen2Pic`: pret's LZ, front pics padded to 56x56 as PadFrontpic, normal
  palette; Unown as A). `/api/v1/game/icons/{1-251}.png` (253 = EGG: the Egg's own pic; party cards and icons show it for eggs) and `/api/v1/game/badges/{index}.png` (the 8 Johto badges
  from the trainer card's BadgeGFX + PREDEFPAL_CGB_BADGE; the ROM has no Kanto badge art, so those use v1's
  `assets/badges/*.png`). Every ROM address in `PokemonGen2.Layout`, cited from pret's .sym/.map files. "Your run"
  shows badge sprites (greyed out until earned); `PokedexBanner half={1|2}` splits the dex in two (1-126 / 127-251)
  and picks its column count to fit; the banners show on every desktop size (the zoom gives >= 1728px of room).
- Done: party detail, location, play time (Gen 2). `PokemonGen2` reads every party member (eggs too) into
  `PartyMon` (nickname, HP, status, held item, moves, shiny, types; item/move/species names from the ROM's
  ItemNames/MoveNames/PokemonNames), the landmark via wMapGroup/wMapNumber -> MapGroupPointers map header -> Landmarks
  (Crystal's list has BATTLE_TOWER, so ids differ from Gold's), and "H:MM" play time. Each member's `PartyMon.Detail` (not eggs): six stats, Stat Exp and DVs (HP, Atk, Def, Spd, Special), happiness, Pokérus (infected/cured), quality 0-100 (DVs 60 + Stat Exp 40, level left out) and stars 0-3 (35/55/75); the profile's party card shows tier + stars, ✦ shiny, PKRS / ☺, ♥ friendship, and opens `MonDetail`: one sheet framed and banded like the Pokédex card in the tier's colours ("No.151 Mew", tier + stars), the species' Pokédex facts and entry beside the picture (`loadDex`, the viewer's own Pokédex), tier and quality boxes, the stats with DVs and Stat Exp, friendship; a click outside closes it. `Detail.moves` (`MoveInfo`: category physical/special by type or status, power, accuracy %, PP left/max with PP Ups, the ROM's description from MoveDescriptions, found from Pound's text) shows as a card over each move on hover or tap (one at a time; the species hover card is mouse-only there). Tier S+ ("Titan") is drawn obsidian-violet with a gold flare turning round it (CSS `.tier-S\+`), S in phoenix colours (red-orange-gold), A plain gold. Dev only: `GET /dev/pokerus?user=&slot=&state=infected|cured|none`, `GET /dev/mon?user=&species=Suicune&level=40&moves=Surf,Gust&shiny=` (into the party, `PokecenterDig.give`). A card stored without details gets them from the player's battery save (`PokemonGen2.savedParty`, sPokemonData; `ProgressTracker.withDetail`, per slot with the same species and level, stored back) when their profile opens. Kept as JSON field `card`
  (`TrainerCard`) of `pibs:trainer:{userId}` (replaces the old `party` field). `ScoreRow` has party (`Member`:
  species, level, hpPercent, status, shiny, egg), location, playTime, johtoBadges, kantoBadges; SCOREBOARD_CHANGED goes
  out when a confirmed reading changes them (play time alone is stored, not pushed). `GET /api/v1/players/{userId}/profile`
  = `PlayerProfile` {row, party, achievements (progress/goal only for the caught/Kanto-badge counts), stats {caught,
  seen, playTime}, recent (their 10 newest feed entries)}. No trade or link battle counters exist.
- Done: phones. Upright, the header's burger (`AppHeader`, a `<dialog>` drawer) replaces the nav and, on /play, the
  tabs. One list with icons on every page: the /play panels under the screen (Play, Link cable, Your run, Scoreboard,
  Activity, Chat; in place on /play, `/play?panel=<id>` elsewhere; Scoreboard's panel links the full page), then a
  divider and Live; on top the logo and the player's trainer card (game, rank, Trainer Score, link status; opens
  their profile), Sign out at its bottom. /scoreboard on phones: the game as a full-width
  segmented control, the sorts as chips scrolling sideways; each table row a small card (no sideways scroll). Profiles on phones: the header a centred stack, the tabs
  share the width ("Stats"). Sign-in on phones: the handheld with the full banner on its bezel (tapping its screen is START),
  the numbers on a pill and the Google button, sized to fit one screen. `GET /api/v1/me` is open: 204 when signed out.
  Tab titles: "<page> · PPPPv2". `FrameEncoder.Last` reuses the PNG while the pixels are unchanged and /ws/screen and /ws/watch send a picture only when it changed. `FrameEncoder` writes palette PNGs by hand (BEST_SPEED,
  RGB past 256 colours): ~15x cheaper than ImageIO, which at 120 frames/s took the CPU a 4x console needed on the
  Pi (it measured 0.9x; `GET /api/v1/me/speed`). GameScreen coalesces /ws/screen: messages only store the
  newest picture and name tags, one draw per animation frame (handling each of 120/s at 4x queued up on phones). Game picker on phones: the three cartridges in one row. A sideways drag on /play's panel moves it with the next/previous one beside it (menu order, looping; a third
  of the width or a flick switches, else it springs back; not
  from the screen, the pad's buttons, text fields or sideways scrollers). The Link cable card fills its panel on
  phones (record as stat tiles, Trade/Battle tiles with a hint); "Nobody is waiting" is an empty state on every size.
  Chat bubbles show any of the 251 Pokémon names as its sprite (names from `/notes/words`). @mentions (`handlesOf`:
  username or nickname without spaces): the chat list colours each @name (`nameColor`) and marks lines that tag you
  (`.tagged`); while one is unread every chat badge (tabs, burger, the pad's bubble) shows "@" instead of the count;
  the one tagged gets `MentionPing` (a quiet line at the top of their screen, "X tagged you", 5 s; the chat overlay skips those lines; phones buzz), not a card. Chat: only admins see system lines and emotes (the lone swaps: ok, gg, <3, :youlost: ...) in the list (and the
  System / Emotes switches); formatted lines show with their markers taken out (`plainText`). The "Aa" button by the
  message box opens the formats and emotes (`FORMATS`, `EMOTES` in chat/bubble.ts; :youlost: kept a secret), click to insert.
  New chat from others while Chat is closed: a small bubble with the count in the controller's bottom-left corner
  (Gamepad `unread`, shell-coloured; opens Chat; own messages, system lines and emotes don't count).
  `FindButton` is the one "Find someone online" button (Link cable card, /watch, profiles).
  On phones Link cable and Your run are exactly the height left under the screen (size containers) and drop parts
  (`fitDrops` in lib/fit.ts: measured, by `data-drop`/`data-squeeze` priority; also Your run on desktop) instead of scrolling; Scoreboard, Activity and Chat scroll their lists.
  The Play panel on phones (`play-panel`, one swipe unit): the controller and the strips the player picked (`PlayStrips`;
  Settings on phones, as many as the measured room fits (48px each, at most 3; `controls.room`, `stripsThatFit`) of
  Location, Party, Latest activity, Badges, Pokédex, Rank, dragged into order;
  `controls.svelte.ts`, per browser). Strips give way before the screen when height runs out, the last first, and hide
  when cut short; the triangle in the controller's corner puts them under the screen and the controller at the bottom. A sideways drag on /play's panel moves it with the next/previous one beside it (menu order, looping; a third
  of the width or a flick switches, else it springs back; not
  from the screen, the pad's buttons, text fields or sideways scrollers). The Link cable card fills its panel on
  phones: the record as stat tiles, Trade/Battle tiles with a hint, "Nobody is waiting" as an empty state. Held
  sideways the icon rail stays. Settings (key bindings) is hidden on touch screens. A player's picked speed survives
  their console rebooting (`PlayerConsoles.speeds`, memory only; plugging a cable clears it).
- Done: the end credits name only "TOMÁS SIRIO" (`Credits.patch` at insert: every CreditsStringsPointers entry before
  .End, 70 Crystal / 50 Gold-Silver, points at one string over SATOSHI TAJIRI's bytes; the font's unused Ä tile is
  redrawn as Á). Controller colours: the picker is a popover (never clipped); a Solid / Atomic switch picks the
  see-through plastic for colours that have one (`Shell.atomic`, `variant`, localStorage `pppp.padAtomic:{user}`, colour `pppp.pad:{user}`; none picked: the version's, `VERSION_SHELL`); atomic
  shells show the board inside (Gamepad `::before`, membranes via `--guts`).
- Done: the Konami code on /play (↑↑↓↓←→←→ B A, `konami.svelte.ts`) plays `KonamiOpera`: a ~35 s opera of PIBSIGNO.'s
  face (Act I aria, Act II can-can kick line + internet acronyms, Act III deep fried), music from `teaser.ts` `aria()`
  (square-wave melody, triangle bass, drums, a deep-fry distortion from a given time); curtains close, then open back
  onto the page. Skip/Esc/click ends it; reduced motion holds it still. The first time (with a game picked),
  `POST /api/v1/me/konami` ({gift}) queues the prima donna (`MysteryGifts` "prima-donna": shiny Jigglypuff Lv 15, Sing,
  Defense Curl, Pound, Disable; also in the admin catalog), once per run (`pibs:player` field `konamiGift`).
- Done: Mystery Gifts. Admins send one of `MysteryGifts.CATALOG` (19 fair items, each with a cap: Rare Candy 3,
  stones 1, Max Repel 10, ...; names resolved per ROM by `PokemonGen2.itemId`) to one player (admin player page) or
  everyone who picked a game (admin page, confirm; a chat line says so): `GET/POST /api/v1/admin/gifts`
  {gift, quantity, to}. Queued in Redis list `pibs:gifts:{userId}` ("id:qty"); every 10 s a running, free (PokecenterDig.busy)
  console gets the oldest into its PC item list in WRAM (`PokemonGen2.pcItems`, stacks to 99, 50 entries), then
  `MYSTERY_GIFT {user, name, quantity}` shows a "Mystery Gift!" card (GameToasts). The player saves to keep it.
  Event Pokémon too (`MysteryGifts.EVENTS`, `GiftMon`): GS Ball Celebi Lv30, Crystal's Odd Egg (odds and moves from
  data/events/odd_eggs.asm, shinies included), event Mew Lv5, Surfing Pikachu Lv5; built as a party_struct (stats,
  exp by growth rate, PP, OT AAAA ID 1 so they obey by badges) into the party once it has room, Pokédex marked.
  With a full party it goes to the first PC box with room (`GiftMon.box`: SRAM, sBoxN and sBox when in use, so a Reset
  keeps it; MYSTERY_GIFT `box` 1-14). With no room there either it doesn't block the queue: `deliver` takes the oldest
  gift that fits (`GiftRepository.all/drop`) and sends `MYSTERY_GIFT_WAITING` {user, name} (a "Mystery Gift waiting"
  card: leave one in a PC box) every 30 minutes (`pppp.gifts.waiting-reminder`). Admin panel: chips (Items / Event Pokémon) + a quantity stepper. No decorations yet.
- Done: key bindings include Fast forward (`KeyBindings.fast`, Redis field `fast`, "" = none; Space by default, and
  for older saved layouts unless a button has Space): Settings lists it as a 9th row and on the keyboard drawing;
  `SpeedControl` toggles on it (`isFastKey`). Chat key (`chat`, Redis field `chat`, M by default and for older saved layouts unless taken; keyboard only):
  on /play it opens Chat with the cursor in the box (`isChatKey`); Enter sends / Esc leaves and the box blurs so the
  keys play again. Since then the chat key opens `QuickChat` (a box for one
  message or /pray, whatever panel is open) instead; Scoreboard, Activity and Chat keys (`scores` / `activity` / `chatTab`,
  Redis fields of the same name, 1, 2 and 3 by default and for older saved layouts unless taken; keyboard only) switch
  /play to that panel (`isChatKey(e, b, which)`). The chat box shows no key hint. While M is the chat key, M no longer toggles the sound (`SoundControl`). Notification cards (`GameToasts`) swipe away (sideways or up, finger or
  mouse; × for keyboards), are see-through, and catches/sightings take the Pokémon's tier (`GET /api/v1/game/tiers`,
  PowerRating letters by dex number: S/M legendary, A epic, B rare, C uncommon, D-F common).
- Done: the new-game intro (`Intro.patch` at insert, last in the chain, all three games): Oak's speech rewritten
  ("QUE HACES TITAN?", "My name is TOM. People call me the EGG.", "Wait, which Pib are you again?", ...; each new
  text in its bank's free tail, its text_far repointed); Oak's pic is `oak-face.png` (his body, TOM's head hand-drawn,
  one LZ literal in a free Pics bank; his olive made brown); ready-made names TOM/PIB/PIBETTE/GANGBST; a rival left
  unnamed is LLOYD (bank 3 $7AF0). Crystal's gender menu adds "Apache Helicopter" ("Are you a boy, a girl, or
  something else?"): it leaves wPlayerGender 2, which `Intro.helicopter` (frame hook) makes a boy and walks as the
  Sailor (`pickSprite`). `IntroTest` uses data/'s ROMs.
- Done: Gym Leaders. `PokemonGen2.leaders()`: the 16 badges' leaders (class, gym, type) and their first battle's team
  from TrainerGroups (type byte: moves bit 0, item bit 1), `trainerPic` via `PlayerPic.png`; `GET
  /api/v1/players/{id}/leaders` and `/leaders/{class}.png` (that Pib's cartridge); a leader whose badge they have not
  earned (`Progress.badges`) comes back with only badge, region and gym, and their picture 404s (the profile shows "???"). Profile Badges & stats: a badge
  clicked shows its leader card; stats as tiles. Profile `stats.partners` adds the link history's partners.
- Done: Game Boy Printer. sameboy_jni.c plugs SameBoy's printer (`GB_connect_printer`) into every console without a
  link cable (link swaps in the cable's bit callbacks, unlink puts the printer back on both); each print command's
  rows (margins as white rows) pile up as the console's paper, `EmulatorHost.takePaper`. `Printouts` (core, every 1 s)
  takes each awake console's paper; a job (the Photo Studio's is two print commands, the next sent once the printer
  finished the last: SameBoy's done callback, `SameBoy.printing`) ends once the printer is idle and the game has started
  no serial transfer for 3 s (`SameBoy.transfers`: SC writes with bit 7, a write callback only while the printer is in;
  60 s after the last image at most), written 3x to data/prints/{user}/{id}.png (newest 20); `PRINTED`
  {user, id, at}. `GET /api/v1/me/prints/{id}.png` (own only; ?download=true as a file). `Printout.svelte` on /play:
  the paper sliding out, Download PNG, Print or PDF (the browser's print dialog).
- Done: the release number at the foot of the account menu (`UserMenu`, desktop and phones): `__APP_VERSION__`, baked in
  by Vite from `PPPP_VERSION` (deploy.yml passes it as a build-arg to the frontend image; "dev" locally).
- Done: notes on the ground (Dark Souls style). Holding A ~0.7 s while free in the overworld (Gamepad, nobody nearby)
  opens `NoteComposer`: a phrase + one word (from the ROM: the 251 Pokémon, every item, the 251 moves; or `NoteService.THINGS`;
  `GET /api/v1/notes/words`), left on the tile the player stands still on (`GET /api/v1/notes/spot` 409 otherwise,
  `POST /api/v1/notes`). Keyed by pret map constant + tile, so all three games share them; 50 newest per player and 90 days (`pppp.retention.notes`), one
  per tile. Redis hash `pibs:notes` (id -> JSON), raters in set `pibs:notes:good:{id}`. `/ws/screen`'s text message
  carries `notes` in view (`NoteService.visible`, via `Ghosts.where`): orange glows on the screen; standing on one shows
  it with Good (`POST /{id}/good`) or Remove (`DELETE /{id}`, author or admin).
- Done: first-time help on upright phones (`lib/tour.svelte.ts`, `Coach.svelte` coach marks, seen ids in localStorage
  `pppp.tour`): the /play tour (screen, burger, swipe, strips, triangle, Fast/Reset) once, then single tips the first
  time the Link cable / Your run panel opens, someone is nearby, a progress card or @mention arrives, or the console
  was paused away. Settings (phones) has "Show the tour again".
- Done: AAAA's Mail. `AaaaMail` (core, every 10 s) puts a Portrait Mail (Articuno; "Thank you, Pib! / Mt.Silver awaits") from AAAA (v1's player, who
  waits on Mt. Silver as Red: `V1Red`) into each Gen 2 player's PC mailbox and its backup, once (`aaaaMail` in
  `pibs:player:{userId}`), after their first save, while they are free in the overworld (`PokecenterDig.busy`),
  opening and closing save RAM as the game does. `AaaaMailTest` runs it on the real ROMs and parked games in data/.
- Done: bloodstains, daily rewards, group Pokédex, Wonder Trade.
  `Bloodstains` (every 500 ms, wBattleMode/wBattleResult LOSE, foe from wEnemyMon*, wOTClassName + `PokemonGen2.trainerName`
  via TrainerGroups; link battles none) leaves a red mark on the tile the battle began on (`Ghosts.lastStood`), Redis hash
  `pibs:bloodstains`, 90 days, 50 per player; `/ws/screen` and `/ws/watch` carry `stains`, GameScreen draws them and
  "X blacked out here / to Leader Whitney's Miltank Lv 20". Replays (`Replays`): every running console's last 5 s of
  game time at 15 fps in memory (a picture that doesn't change counts 1 s at most), written on a loss as a GIF played once
  to `data/replays/{stainId}.gif` (deleted with the stain); `GET /api/v1/bloodstains/{id}/replay.gif`; `Shown.replayMs`.
  Standing on the stain plays it once by itself (not with reduced motion), centred, red-tinted, rising out of and
  dissolving into a red haze; "▶ Replay" in its box plays it again. Reactions: others pick one of the chat's six faces
  in the stain's box (`POST /api/v1/bloodstains/{id}/reaction` {reaction}, again = take back; not your own), Redis hash
  `pibs:bloodstains:reactions:{stainId}` (user -> face, gone with the stain), `Shown.reactions`/`reacted`; the owner
  sees the counts and a "Bloodstain" card (`STAIN_REACTION` {user, from, reaction, foe}, first reaction per person). Dev only: `GET /dev/faint?user=` puts the party
  at 1 HP to lose the next battle. `DailyRewards`: days played (not in a row, UTC) in set
  `pibs:days:{userId}`; the first activity of a day (onActive) queues that day's reward as Mystery Gifts (90-day calendar;
  day 1 only welcomes, Poké Balls on day 2; milestones, random stone on 10/35, Surfing Pikachu 25, Odd Egg 45, Mew 60, Celebi 90; small things between) and sends
  `DAY_PLAYED`; `GET /api/v1/me/days`; `DailyRewards.svelte` opens once a day (localStorage `pppp.daily:{user}`), Your
  run's "Day N" reopens it. `GroupDex`: first to see / catch each species, hashes `pibs:dex:seen` / `pibs:dex:caught`
  (name -> "user|epoch ms", from PROGRESS; first use fills from the `pibs:events` stream, then stored progress at time 0);
  `DEX_FIRST` on a first catch; `GET /api/v1/dex/group`; page `/dex` (seen/caught cells framed by
  their Power Rating tier, `.tier-card`, from `GET /api/v1/game/tiers`; the picked one's card too, with its letter). `WonderTrade`: `POST /api/v1/wonder-trade`
  {slot, species}, once a day (`pibs:wonder:day:{userId}`), swaps a party member for the oldest other Pib's one in list
  `pibs:wonder` in one console step, theirs delivered to them (`pibs:wonder:incoming:{userId}`, every 10 s, WONDER_ARRIVED);
  with none waiting it waits in the pool (WONDER_POOL); `GET /api/v1/wonder-trade` = {waiting, mine, tradedToday, incoming}
  (`GiftMon.read/remove/put`; `GiftMon.arrive` evolves trade evolutions and drops items the ROM lacks); no eggs, never the
  last fighter, a Pokémon once per player (`pibs:wonder:given:{userId}`); `WONDER_TRADE` tells whoever sent the one
  taken. Only with the Cable Club open (`ProgressTracker.cableClubOpen`, as link trades; the
  `WonderTile` on the Link cable card takes the card's own `clubClosed` as `locked`). Dialog `WonderTrade.svelte`: pick,
  confirm (the warning: gone for good, the swap is a surprise), send. A player reset also wipes their days, waiting gifts and
  Wonder Trade keys. Each trade (and each arrival) is also made to the saved party (`TradeSave.save(bus, game, edit)`: the same
  GiftMon remove/put on sPokemonData and sBackupPokemonData, checksums moved by the change; never WRAM's party copied
  over it, which once glued unsaved play onto an older save and lost a Pokémon on Reset), so Reset cannot undo it; a
  full saved party refuses the trade and makes an arrival wait; the game must have been saved once, and no Pokémon holding Mail. Achievements `wonder-sent` (2) and `wonder-received` (5),
  category Link, unlocked as it happens (`ProgressTracker.unlockNow`).
- Done: link win points. Only the first win over each Pib a day (`pppp.days.zone`) pays its 25 (`ProgressTracker.battles`);
  rematches go to the feed at 0 points and count in hash `pibs:rematches` (user -> n), which `scoreboard()` takes off
  the save's wins; the link record and `colosseum-regular` still count every win. `ProgressRepository.unpayRematches`
  (brain, at start and every 10 min) rewrites older paid rematches in `pibs:events` to 0 with one script, ids kept.
- Done: link history. `LinkHistoryRepository` (Redis list `pibs:linklog:{userId}`, newest first, 200): BATTLE (WIN/LOSS
  from the save's link record, both teams as last read), TRADE (a new OT+DVs in a trade room, and what left), WONDER
  (sent / received / arrived); battles from before it are filled in once from the stream's LINK_WIN (`pibs:linklog:filled:`).
  `GET /api/v1/players/{id}/link-history`; profile Link cable card's "Link history" (`LinkHistory.svelte`, pages of 5).
  Profile achievements: one row per category (count, bar), opening to a grid of balls with a fixed card slot; the Link
  card's balls show a floating card. /play Scoreboard tab: status on its own line, only real party icons, offline
  dimmed, ▲/▼ since today began (`RankRepository`, hash `pibs:ranks:{date}`, `GET /api/v1/scoreboard/baseline`),
  "n to #k" on your row, "Near you", your row always in sight (`fitItems` keep). Sign-in cry silent while muted. `WonderTradeTest`/`BloodstainsTest` use data/'s ROMs.
- Done: AAAA's phone calls (`AaaaCalls`, core). Real Pokégear calls in Gold/Silver/Crystal: "???" (static on the line)
  at the Zephyr Badge (and gets into the phone), Rocket bust, first blackout, Ho-Oh/Lugia caught, Champion, all Kanto
  badges; "AAAA" when he wins on Mt. Silver ("AY LMAOCHAMP") and when beaten ("GG champ! Thanks for playing PPPPv2!").
  Once per player, only at the moment (ACHIEVEMENT_UNLOCKED, or `AaaaCalls.battles`, a frame hook reading
  wBattleResult as each battle ends: Red's class won/lost, else a loss that blacks out). Queued in `pibs:player:{userId}`
  fields `call:{id}` ("pending", then when it rang); every 5 s an awake, free console rings the oldest: wCurCaller = 8,
  wCallerContact's caller script, then the map re-entry queue runs `pause 30; farsjump Script_ReceivePhoneCall`.
  ROM at insert: PhoneContacts entry 8 (unused) is the caller; NonTrainerCallerNames copied with "???" (6) and "AAAA" (7)
  to $24:7fc0; texts and scripts in bank 3 $7b00-$7eff. Calling him: ??? answers dots twice, then "so many commands at
  once" (event flags 2046/2047, unused), AAAA "AY LMAOCHAMP" until beaten, then the thanks (stage from the calls that
  rang, patched at insert and when an AAAA call rings). Dev only: `GET /dev/call?user=&call=<id>|forget`.
  `AaaaCallsTest` rings them on the parked games in data/.
- Done: weekly report (`WeeklyReport`, `GET /api/v1/weekly`: a snapshot at Sunday 10:00 Amsterdam, served until the
  next one (string `pibs:weekly:{sunday}`, JSON, 60 days, made by the first request), of Monday 00:00 to then in `pibs:events`,
  top 3 by points, totals, active players from `pibs:active:*`, rarest achievement, blackouts: count, most blacked out,
  deadliest foe from sorted set `pibs:blackouts` (stain JSON by time, 40 days; `BloodstainRepository.save` logs each));
  `WeeklyReport.svelte` (podium, stat tiles, blackouts and rarest cards) opens on /play on Sundays from 10:00 Amsterdam
  time, that day only, after the daily reward, once per browser (`pppp.weekly:{user}`; `/play?weekly` any time; the daily rewards dialog has "This week's report", `weekly.open` in daily.svelte.ts).
  Admin page: the actions (Watch everyone, Mystery Gift in a dialog, Clear system messages) stacked under Cartridges, People as compact rows
  (online = presence, then points; Manage + a ⋯ menu: role, mute 10 min / 1 h / 1 day, ban, reset, remove), Access
  requests only while someone waits, Cartridges compact beside it. `/admin/watch`: the admin's own screen (/ws/screen)
  and every other running console via /ws/watch, with the chat (its "−" hides it, Show chat in the header brings it back; localStorage `pppp.watchChat`); every screen there and on the admin player page floats new chat lines (`ChatOverlay always`, otherwise phones only). Presence: the browser sends "alive" every 25 s on
  /ws/events; `EventPublisher` drops a socket silent 90 s (a sleeping phone). Online but console paused is "Idle" (a yellow dot, `--idle`) in the top bar list, admin People and every
  scoreboard status (`playerStatus(..., present)`, `presence.svelte.ts`: GET /presence + PRESENCE, shared); /admin/watch
  shows "N online" too. With workers, the brain sets `online` in a worker's SCOREBOARD_CHANGED from every worker's
  awake consoles (`WorkerHub`; a worker knows only its own). Controllers: Gamepad API read per frame in `Gamepad.svelte` (`padButtons` in play.ts; default right/top face = A, bottom/left = B, Back/Start, d-pad, left stick, RB = Fast); Settings' Controller section (`ControllerSettings`) rebinds by pressing, per browser (`pad.svelte.ts`, localStorage `pppp.padmap`). Konami: a click within 800 ms of the code
  doesn't skip (a phone's A tap clicked the curtains).
- Done: settings and the weekly email. Settings (`SettingsDialog`, mounted once by the root layout, opened via
  `openSettings(section)` in settings.svelte.ts; remembers the last section for the page session, UI at first) has a
  rail: UI (`settings/UiSettings`: Pokédex on the sides, chat on
  screen, controller colour (`ShellPicker inline`; the pad's swatch opens Settings on UI), auto-open of the daily
  reward / weekly report (`autoOpen.svelte.ts`, localStorage `pppp.autoOpen`), phone strips, the tour), Controller
  (`settings/KeysSettings`: keyboard, hidden only on touch screens, + `ControllerSettings`), Other (`settings/OtherSettings`: phone buzz (`buzz()` in
  buzz.svelte.ts, every navigator.vibrate goes through it, localStorage `pppp.buzz`), weekly email). The account menu
  keeps Theme and links only (its Settings item shows on tablets too). Weekly email: `GET/PUT /api/v1/me/notifications` {weeklyEmail, email}, Redis set
  `pibs:weekly:subscribers` (kept across a reset); `WeeklyMailer` (core `service/game`, brain only, cron "0 5 * * * *" in
  `pppp.weekly.zone`, acts only on Sunday after `pppp.weekly.at`, needs features weekly-email and weekly-report) mails
  `WeeklyMail` (the full report as table HTML with hex colours for Outlook, pictures as cid: parts from the reader's ROM, subject CR/LF-free; story bits in
  `WeeklyStory` = weekly.ts's, keep both in step; `WeeklyStory.hue` matches the browser's nameColor over code points) once per Sunday (`pibs:weekly:mailed:{sunday}`, a failure is retried
  next hour). `Mailer` (pppp.mail: Brevo `smtp-relay.brevo.com:587` as Wanderer, from `ppppv2@tomassir.io`; off = only
  logged; `PPPP_MAIL_PASSWORD` and `PPPP_MAIL_UNSUBSCRIBE_SECRET` in sops `apps.ppppv2`). Unsubscribe:
  `/api/v1/public/unsubscribe?u=&t=` (HMAC, `UnsubscribeTokens`; GET shows a confirm page and changes nothing, POST unsubscribes, CSRF-exempt for one-click) + List-Unsubscribe
  headers. Feature `weekly-email`; `/public/config` `mail`.
- Done: radar and waves. `Ghosts.radar`: the players on your map off screen but within 20 steps (screen pixels past
  the edge), sent as `radar` beside `ghosts` on /ws/screen and /ws/watch; GameScreen grows a faint cyan ring out of
  each every 2.4 s until it passes you, so its arc comes in from their side, and an edge marker (name, arrow toward them, steps away)
  sits on the screen's edge on the line to them. A Pib newly on the radar or screen buzzes a phone
  (`navigator.vibrate`, own screen only, once per Pib per 5 min). B within 3 steps of other Pibs
  (`GameScreen.waveable`, Gamepad `wave`; B still reaches the game) waves at them: `POST /api/v1/wave/{userId}`
  (`ChatService.wave`: 409 unless they are on the sender's screen, `Ghosts.onScreen`; chat's mute; once per 5 s
  per pair, `ratelimit:wave:{from}:{to}`; not stored) sends `WAVE` {user, from} to everyone; every screen with the
  sender in view or on its radar (and anyone watching one) draws three rings and a 👋 out of the sender. Rings take
  the Pib's `nameColor`. The B key also closes LinkFinder's nearby list (keys inside dialogs never reach the pad).
- Done: a fresher activity feed. `Activity` folds one Pib's catches or sightings in a row (10 min) into one row
  (`groupFeed`, `listNames`), tiers each row (`entryRarity`: catches the Pokémon's Power Rating from the shared
  `tiers` in game.svelte.ts, else `tierOf`; rare+ get an edge and wash, legendary a sparkle), shows points as a chip;
  with `full` (the Activity panel) filter chips (`FEED_FILTERS`), day breaks (`dayLabel`) and reactions: the chat's
  six faces, `POST /api/v1/activity/reactions` {id, reaction} (`FeedReactions`: id = "at|user|type|detail",
  `feedId` in the browser; only the newest 100 entries; not your own; the same again takes it back; chat's mute and
  250 ms slot, `ChatService.reactionSlot`), Redis hash `pibs:feed:reactions:{id}` (user -> face, 30 days),
  `GET /api/v1/activity/reactions` (id -> face -> users), live `FEED_REACTION` {id, reactions}. The Scoreboard tab
  lost its Latest list; on phones Activity, Scoreboard and Chat are cards with headings. `fitItems` marks the kept
  row `after-gap` (a "⋮") when the row shown above it is not the place above (`data-rank`).
- Done: changelog. `CHANGELOG` in `frontend/src/lib/changelog.svelte.ts` (hand-written, players' words, newest first,
  keyed by the release number the deploy will give: next patch of the latest `v*` tag). The account menu's version
  line opens `Changelog.svelte` and shows "New" until this browser saw the newest entry (localStorage
  `pppp.changelog`). Add an entry with every release that changes something players see.
- Speed: one Fast toggle (`SpeedControl`; on = the server's 4x: as fast as it manages, ~3x on the Pi since SameBoy; `GET /api/v1/me/speed` still reports the measured rate); a Pi 4
  core ran a Gen 2 console at about 1.2x on Coffee GB (`GET /api/v1/me/speed` timing: all of it in the emulator);
  hence SameBoy (2.1.0): ~2.7x cheaper per frame on a Mac, Pi numbers still to measure.
- Done: metrics. `/actuator/prometheus` (cluster-only: the frontend's nginx never proxies /actuator; permitted without
  login) adds `GameMetrics` (pppp-app config) to the JVM/HTTP ones: gauges read per scrape, aggregates only (no user ids):
  pppp_consoles{state}, pppp_consoles_by_game{game}, pppp_consoles_fast, pppp_console_speed_avg/min, pppp_consoles_lagging
  (1x below 0.9), pppp_emulator_{cpu,listeners,hooks}_cores (EmulatorHost.Timing summed), pppp_players_online,
  pppp_scoreboard_players, pppp_websockets{endpoint}, pppp_link_sessions, pppp_lobby_ready, pppp_notes; counter
  pppp_events_total{type, detail} from LiveEvents (PROGRESS, ACHIEVEMENT_UNLOCKED, MYSTERY_GIFT, CHAT_MESSAGE+kind,
  LINK_CHALLENGE+status, LINK_SESSION+status, PLAYER_RESET; `kind` TRADE/BATTLE on link ones). Business gauges from
  `ProgressTracker.scoreboard()` (cached 10 s): pppp_pokemon_caught/seen, pppp_badges{region} (bit counts of the masks),
  pppp_players_by_badges{badges 0-16}, pppp_players_by_game, pppp_players_reached{step} (story funnel via
  `ProgressTracker.unlockedBy(achievement)`), pppp_pokemon_traded, pppp_link_battle_wins, pppp_achievements_unlocked,
  pppp_trainer_score_avg, pppp_play_hours; pppp_link_sessions / pppp_lobby_ready by kind.
  Engagement: `ActivityService` (PlayerConsoles.onActive: open / activity ping) adds the player to Redis set
  `pibs:active:{yyyy-mm-dd}` (UTC, 40-day TTL) once a day -> pppp_players_active{window today|yesterday|7d|30d},
  pppp_players_returned{after 1d|7d}, pppp_players_active_prev_week. `pibs:milestones:{userId}` (achievement id -> play
  minutes at unlock; ProgressTracker.rate) -> pppp_hours_to_avg/_players{step}. TrainerLog.shinies ("OT:DVs" ever in the
  party) -> pppp_shinies; pppp_eggs_hatched. `pibs:stats` hash (StatsRepository; giftsSent/giftsDelivered from
  GiftRepository, accessAccepted/accessWaitSeconds/accessRejected from AccessRequestRepository.counted) ->
  pppp_gifts{state sent|delivered|waiting}, pppp_access_*; pppp_notes_rated, pppp_note_goods. Later features: pppp_bloodstains (those kept),
  pppp_group_dex{state seen|caught}, pppp_wonder_pool, pppp_aaaa_calls{call} (players it rang for), pppp_konami_gifts;
  pppp_events_total also counts WATCH_REACTION, WONDER_TRADE/ARRIVED/POOL, DEX_FIRST, DAY_PLAYED (the dashboard's Community row). Timer pppp_play_session
  (a /ws/screen socket open to close, SLO buckets 1m-4h); timer pppp_console_call{op} (brain only: each call to a worker, reply included, 2 ms-1 s buckets; op="hold" is a button press, `ConsoleRouter.onCallTime`). The Redis-heavy gauges are built at most once a minute. Scraped by turing-pi-server's Prometheus (job
  `ppppv2-backend-prod`, labels project=ppppv2 ...); Grafana dashboard `services/grafana/dashboards/ppppv2.json` there.
  With workers the brain's console gauges add up every worker (ConsoleRouter sessions/status); each worker pod is
  also scraped (job `ppppv2-workers-prod`, project=ppppv2-workers, labels worker + node) and exposes only its own
  consoles' gauges plus `pppp_consoles_max` (its cap) and the JVM; the brain alone has players, Redis, links, events.
- Done: configuration. `PpppProperties` (`pppp.*`, every default today's value via `@DefaultValue`): `consoles`
  {inactivity, grace, unwatched}, `link` {challenge-ttl, away-limit, stranded-limit}, `chat` {max-length,
  message-every, wave-every, pray-every, reaction-every, prayer-max-length, prayers-kept, prayers-for}, `weekly` {zone,
  at}, `mail` {enabled, host, port, username, from, from-name, base-url}, `days` {zone: where a day starts for daily rewards, Wonder Trade, active players and rank moves; UTC},
  `people` {nickname-max, access-requests, presence-timeout}, `cartridges` {min-size, max-size}, `progress`
  {battery-every, battery-every-in-tower}, `consoles` also {snapshot-every, history}, `gifts` {waiting-reminder}, `retention` {bloodstains,
  bloodstains-per-player, blackouts, notes, notes-per-player, printouts, replay, link-history, feed-reactions, chat-reactions,
  chat-lines, events, ranks, active-days, weekly-reports}; values.yaml holds them all. Code built outside Spring
  (tests) uses `PpppProperties.defaults(admins, dataDir)`. The backend chart's ConfigMap (`ppppv2-backend-config`, at /config,
  `SPRING_CONFIG_ADDITIONAL_LOCATION`) spells out every setting (pppp.*, Redis host, session length) as an application.yml
  over the jar's; the values live in values.yaml `application` (camelCase), secrets in Secret `ppppv2-backend-env` (below). A new setting goes
  in all three: the record, the template, values.yaml. A change restarts the pod. The browser reads what it needs from `GET /api/v1/public/config` (`ConfigController`: link challenge, chat and nickname
  limits, weekly and day zones; `config.svelte.ts`, loaded by the root layout; defaults until then), never a build-time value. The frontend chart's
  nginx `resolver` is a value.
  `pppp.consoles.max` (0 = no cap): consoles awake at once; `PlayerConsoles.open` throws `ConsolesFullException` when
  booting or waking one would pass it, /ws/screen closes 4429 and GameScreen says "All Game Boys are in use" and keeps
  retrying. `pppp.people.access`: who may sign in off the allowlist: `allowlist` (turned away), `requests` (default:
  an access request), `open` (`AllowlistService.letIn` adds them as a player).
  More settings: `pppp.brand` {name PPPPv2, player Pib, players Pibs}: page titles (`title()` in config.svelte.ts),
  player-facing text (`players(n)`, `config.brand`; the backend's chat lines, the daily welcome, the teaser's nameless
  trainer), achievement descriptions and notes (`Achievement.worded`, ProgressTracker's catalogue), the Konami opera's
  acts, and the ROM: the Cable Club receptionists (`PokecenterDig.patch(rom, shortTexts, name)`, 11 at most), Oak's
  intro ({NAME}/{PLAYER}/{PLAYERS}/{players} in `Intro`'s texts) and AAAA's calls and Mail (`AaaaCalls.build(rom,
  brand)`, used by the patch and the ringing alike; `AaaaMail.thanks` shortens to fit 16). `RomText` keeps letters,
  digits and spaces (12 at most) and wraps a paragraph again only when a line passes 18 tiles, so the defaults are
  byte for byte as before. `brand.title` (alt texts) and image URLs `logo`, `banner`, `signInTitle`, `favicon` ("" =
  the bundled art). Link previews: the frontend chart's `brand` {name, title, description, url, image, touchIcon}
  rewrites index.html's meta tags in nginx (`sub_filter` on app.html's exact text, `brand.html` escapes the value).
  Personal touches, each behind a flag and set in `pppp.rom` (defaults: today's): `intro` Oak's speech (`rom.oak`
  {greeting, name, nickname, aside}; an empty one is left out), `oak-face` his picture (`rom.oak.face`: a 56x56 PNG
  relative to the data dir, read at start-up, a bad one stops it; "" = TOM's head), `names` the ready-made names
  (`rom.names`, up to 4 of 7) and the rival (`rom.rival`), `helicopter` Crystal's Apache Helicopter, `credits`
  (`rom.credits`, capitals/spaces/Á, `Credits.line`), `aaaa` (`rom.aaaa` {name: the caller, Red's trainer name
  (`new V1Red(name)`) and the Mail's author; calls: id -> text, parsed by `AaaaCalls.parts`; mail: two lines}).
  `pppp.konami` {diva, face}: the opera's (and the sign-in page's egg's) name and face; `/public/config` carries it. `pppp.consoles.fast` (4; 1, 2 or 4; 1 hides the Fast button),
  `pppp.wonder.per-day` (1; Redis `pibs:wonder:day:{userId}` = "date|count", a bare date counts 1), `pppp.nearby`
  {radar-steps 20, wave-steps 3 (browser only)}, `pppp.printer` {quiet 3s, max-wait 60s}, `pppp.link` also
  {talk-within 20s, leave-readings 3, diagnose-every 10s}, `pppp.jobs.*` (`@Scheduled(fixedDelayString =
  "${pppp.jobs.x:default}")`, not in PpppProperties): sweep 5s, progress 1s, link 1s, gifts 10s, wonder-arrivals 10s,
  aaaa-mail 10s, aaaa-calls 5s, bloodstains 500ms, printouts 1s.
- Done: feature flags. `pppp.features.<kebab-case Feature>: true|false`, all 25 spelled out in the ConfigMap
  (values.yaml `application.features.<camelCase>`, all true: every feature stays on while the friends play; one left
  out is on; a misspelt name stops start-up). `PpppProperties.flags()` gives the `Features` (on, require, disabled). Off means:
  `FeatureGate` (pppp-app config) answers 404 for that feature's endpoints (one path table; only registered when
  something is off); services refuse what comes another way (`Features.require`: /dance, /god, /gift) or go quiet
  (radar, notes and stains in /ws/screen and /ws/watch come back empty, jobs return: Bloodstains, Replays, AaaaCalls,
  AaaaMail, DailyRewards.checkIn); non-admins can't open /ws/watch while spectating is off; the chat command list
  drops them. ROM patches by flag at boot in `PlayerConsoles.start`: aaaa (AaaaCalls + V1Red + their frame hooks),
  credits, intro (+ helicopter hook), short-texts (`PokecenterDig.patch(rom, shortTexts)`; the receptionists and
  the dig always). Browser: `/public/config` `disabled`, `feature('x')` in config.svelte.ts hides the UI (menus,
  panels: chat / link show a note in their slot, dialogs, admin tools). Queued gifts and Wonder Trade arrivals are
  still delivered while their feature is off.
- Done (phase 1 of console workers; spec docs/superpowers/specs/2026-12-01-console-workers-design.md, plan
  docs/superpowers/plans/2026-12-02-console-workers.md): `pppp.workers.role` all (default, one process as before) |
  brain | worker, same jar. Brain code reaches consoles only through `ConsoleRouter` (core `service/worker`: placement
  user -> worker, least loaded on open; with role all it runs `WorkerOps` in-process). Workers dial the brain's
  `/internal/worker` (header X-Worker-Secret = `pppp.workers.secret`; `WorkerHub` brain side, `WorkerClient` worker
  side): JSON calls/replies/notes (`Wire`), binary FRAME/AUDIO only for consoles someone watches (`Screens`, "play" /
  "watch" / "audio" wants). Worker notes: event (republished as LiveEvent; one naming a user makes the brain and other
  workers re-read their stored progress, GAME_STATE fills the brain's summary), away, idle, awake (scoreboard
  "online"), spots (`Ghosts.Mark`, forwarded to the other workers), cut. LinkService is brain-only. Placement
  (`ConsoleRouter.choose`): workers with fewer awake than their cap (their `pppp.consoles.max`), fewest awake first;
  all full -> ConsolesFullException (4429). A worker back still running someone placed elsewhere discards that copy.
  A worker going away: its players' screens close 4503 ("Game Boy restarting…", GameScreen retries and the console
  boots elsewhere from its parked files), their link sessions end (`ConsoleRouter.onLost`).
  Links: consoles on one worker get the lockstep cable; on two, a network cable each (sameboy_jni.c "Network cable",
  BGB's model: the sender stalls until the REPLY; the receiver answers from its serial history at t0; a listener
  never runs past the sender's last TIME), `EmulatorHost.plugNetwork/cableReceive` (1x; 5 s of silence while waiting
  cuts it), `PlayerConsoles.cableEnd/plugNetwork` (the friend sprite as the lockstep cable patches it), bytes as binary
  CABLE frames relayed by the brain (`ConsoleRouter.peerOf`; the worker sends them before anything queued). A cut
  ends the link session ("CUT"). `NetworkCableTest` (data/'s games, real threads): trades Crystal x Crystal 0/5 ms,
  x Silver and Gold x Silver 2 ms, battles; `CrossWorkerLinkTest`: brain + two workers to the Trade Center.
  Chart `workers.enabled` (off) adds StatefulSet `ppppv2-backend-worker` (3 replicas, on by repo variable PPPP_WORKERS; one per node by required
  anti-affinity, `workers.consolesEach` 6 as their PPPP_CONSOLES_MAX) and makes the backend pod the brain; needs
  PPPP_WORKERS_SECRET in `ppppv2-backend-env`; on in prod by repo variable PPPP_WORKERS=true. Metric `pppp_workers`.
- Done: medals beside a Pib's name (`Medals.svelte`, pixel art): bronze for the Elite Four (`champion-of-johto`), silver
  for AAAA on Mt. Silver (`the-silent-summit`), gold for AAAA+ (`aaaa-plus`), a glitched one for AAAA++ (`aaaa-plus-plus`;
  both labelled "??? on Mt. Silver" to viewers who don't hold them), only once earned; the End of Life Report draws the same (build.py). `ScoreRow.medals` (`ScoreRow.MEDALS` they hold);
  shown on the profile, Your run, the /play Scoreboard tab and /scoreboard (podium and table).
- Done: reigns at #1 (`Reigns`, brain only, every 10 s `pppp.jobs.reigns`: the scoreboard's first row with points; `ReignRepository`:
  hash `pibs:reign` {user, since}, sorted set `pibs:reigns` "user|from|to" by end, `pppp.retention.reigns` 40d, hash
  `pibs:reign:best` user -> "from|to" for good; the first run fills in the runs from before tracking began, from 27 Nov 2026 (when play began), replayed from `pibs:events` as the weekly report does (`ReignRepository.backfill`, once: `pibs:reign:filled`); a player reset forgets theirs). The longest run of anyone is a third medal
  (`ScoreRow.LONGEST_REIGN` "longest-reign", violet with a gold crown; SCOREBOARD_CHANGED when it changes hands);
  Achievement entries carry `share` (% of scoreboard players holding it, `ProgressTracker.shares`), shown in each achievement card. `PlayerProfile.reign` (their longest, the live one included) shows as a "Longest run at #1" tile on the profile.
  Weekly report version 3 (`WeeklyReport.VERSION`; a kept older one is made again; v3 adds `moves` (ranks at week start vs end, the start replayed as today's total minus the stream's later points), `moments`, `catches`, `dexFirsts`, `rivalries` (link history), per-Pib rarest/days; story bits in frontend `lib/weekly.ts`): `everyone` (each Pib's week), `days`
  (points Monday..Sunday), `reigns` (runs at #1 cut to the week), `lastTotals` / `lastPlayers` / `lastPoints` (last
  week's kept report). `WeeklyReport.svelte`: headline, podium, Your week, King of the hill (longest run + a timeline),
  the week's rhythm, totals with ▲/▼, Awards, blackouts, rarest.
- Done: move learning card (`MoveLearning`, core `service/game`). Every way a Gen 2 Pokémon learns a move runs pret's
  LearnMove (bank 1). `MoveLearning.patch` (in the insert chain, before CableClubRooms) puts two stubs at bank 1's
  $7FC0/$7FE0 (zeros in all three games): LearnMove's `call ForgetMove` goes through one that marks wUnusedMapBuffer
  ("PM") and zeroes wListMoves_MoveIndicesBuffer (filled = the "Which move should be forgotten?" menu, cursor in
  wMenuCursorY), and .learn's `ld a, [wPutativeTMHMMove]` through one that counts moves learned in the byte after.
  `MoveLearning.hook` (a frame hook) reads them; `MOVE_LEARNING` {user, state asking|choosing|closed|learned, species,
  mon, level, move, moves, cursor} (cards from `PokemonGen2.moveInfo/moveName/moveType`). `MoveLearning.svelte` on /play:
  `docked` in the Link cable card's slot on desktop/tablets (the Link cable card hides meanwhile), else over the top of
  the Game Boy screen on phones (2x2 grid, Hide); the one under the cursor shows its description and ▲/▼ vs the new
  move. Only the player's own /play, no feature flag yet. `MoveLearningTest` on data/'s ROMs + a fake bus. HMs can be forgotten (`MoveLearning.forgetHms`, after `patch`: ForgetMove's `jr c, .hmmove` after IsHMMove becomes two nops, so no "HM moves can't be forgotten now.").
- Done: battle card (`BattleFoe`, core `service/game`, no ROM patch). A frame hook reads wEnemyMon (battle_struct)
  while wBattleMode is set and wLinkMode is 0 (never link battles) and sends `BATTLE_FOE` {user, state battle|closed,
  wild (wOtherTrainerClass 0), species, name, level, tier, types, item, hp, maxHp, status, shiny, stats, dvs (hidden HP
  DV first), dvTotal, stars (DV total: 35/55/75%), hiddenPower {type, power}, moves} whenever the struct changes.
  `battle.svelte.ts` keeps it; `BattleFoe.svelte` modes: `docked` in the Link cable card's slot on desktop/tablets
  (`.takeover`, shared with MoveLearning: /play hides the Link cable card while one shows), `chip` in the bezel strip on
  phones (in LIVE's place), `window` a centred card on phones (outside the page, no scrim; Minimize). `BattleFoeTest`.
- Done: terminal client (`tui/`, Go + Bubble Tea v2, binary `pppp`; mock-up https://claude.ai/artifact/NCdDaF9LVSqDxLdS3eU6rw).
  Sign-in like the GitHub CLI (`TerminalLogins`, core): `pppp login` gets a code + secret (`POST
  /api/v1/public/terminal/codes`, Redis hash `pibs:terminal:code:{code}` {secret, user}, 10 min), the player approves it
  on `/terminal?code=` in a signed-in browser (`POST /api/v1/terminal/approve`), the terminal polls `POST
  /api/v1/public/terminal/token` {code, secret} (202 waiting, 200 {token} once, 404 expired) and keeps the token in
  `~/Library/Application Support/pppp/config.json` (os.UserConfigDir, 0600). Only its SHA-256 is stored
  (`pibs:terminal:token:{sha256}` = user id, 180 days); `pppp logout` = `DELETE /api/v1/terminal/token`.
  `BearerTokenFilter` (security, added in SecurityConfig, not a bean) signs in a request carrying `Authorization:
  Bearer` for that request only, reading the allowlist each time (bans and role changes apply at once); CSRF is
  skipped for bearer requests and /api/v1/public/terminal/**. The client uses the browser's sockets and REST: /ws/screen
  PNGs drawn as half blocks (`halfBlocks`, 160x72 cells, names over Pibs from the ghosts message, radar on the edge),
  /ws/input down/up ("active" once a minute), /ws/events ("alive" every 25 s) for panels Run / Scores / Activity /
  Chat (/pray, /commands) / Link (ready, challenge, accept/decline modal, unplug), close codes 4408 (Continue), 4409
  (game picker), others retry. Key releases come from the Kitty keyboard protocol when the terminal has it; elsewhere
  `holds` keeps a tapped button down for `-hold` (300 ms) plus 120 ms per key repeat. The screen fits the window (`model.size`): half blocks at full size when 76 rows fit, else
  `sextants` (U+1FB00, 2x3 pixels a cell in the cell's two commonest colours) from a nearest-pixel `resize` (averaged
  colours turned into speckle), 48 rows when there is room (borderless when only that fits), down to 28; its width keeps
  the Game Boy's shape for the terminal's cell shape (TIOCGWINSZ pixels, `term.go`; `-aspect`), snapped to 1/1.25/1.5/2
  pixels a column (an uneven scale made moiré); `-pixels half|sextant|auto`. Frames coalesce (`Live.frame` + `pending`:
  only the newest is drawn) and the drawn picture is cached; the renderer runs at `-fps` (30): a scrolling map rewrites
  every cell and tmux fell behind at 60. deploy.yml's `terminal` job runs go vet/test and attaches
  pppp-{darwin,linux}-{arm64,amd64} to each GitHub Release; `tui/install.sh` (curl | sh) puts the newest one in
  ~/.local/bin (`PPPP_INSTALL_DIR`, `PPPP_VERSION`; from a checkout it builds with Go when there is no binary, `--source`).
- Done: Hall of Fame (`/hall-of-fame`, header tab and burger item; `GET /api/v1/hall-of-fame` {rival, entries}). Two
  tabs, each a scene with its trainer's picture from the viewer's ROM (`GET /api/v1/hall-of-fame/{lance|red}.png`,
  classes $10 / $3F) and a palette per theme (custom properties, light under data-theme or Auto): Hall of Fame (the
  hall in gold with a red carpet and rising sparkles; one row per Pib in induction order, latest team up front, every
  entry under a fold) and Mt. Silver (the summit with falling snow; every win, newest first; the tab is
  "Mt. Silver" until the viewer knows `rival`'s name, then that name, beside AAAA+ and AAAA++; seeing one implies those before it).
  Elite Four teams come from each champion's battery save (`PokemonGen2.hallOfFame`: sHallOfFame, Crystal $1:B2C0,
  Gold/Silver $1:B21A, 30 entries of 98 bytes, newest first, keyed by the entry's win number), dated by Redis hash
  `pibs:halloffame:{userId}` "e4:{n}" (seen happen on the HALL_OF_FAME map; #1 falls back to champion-of-johto's unlock).
  The game keeps nothing of a win over Red, so `ProgressTracker` stores the party as he falls
  ("red:{epoch ms}" -> JSON `HallOfFameEntry.Mon` list) when `AaaaCalls.battles` reports "beaten" (needs feature aaaa;
  the save's flag flips just before the credits swap WRAM out, so a reading in his room rarely saw it); every win is its own entry (Camilo beat him twice). Wins before this were seeded by hand
  from the save history copies. Spoiler: `rival` is "Red" unless the viewer holds the-silent-summit, then
  `pppp.rom.aaaa.name`. A player reset removes the hash.
- Done: end of service (`EndOfService`, core `service/game`, brain only, every 10 s `pppp.jobs.end-of-service`): at `AT`,
  31 Dec 2026 17:00 Argentina (20:00 UTC), Redis is copied once to `{data}/eol/snapshot.json` (`SnapshotRepository.dump`,
  tools/eol-report/dump.py's shape; written to a .tmp and moved); play goes on, but the End of Life Report
  and PPPPv3's rewards come from that copy: `.github/workflows/eol-report.yml` (31 Dec 20:15 UTC, or by hand: mode
  test/everyone, source snapshot/live; environment `eol`, no reviewer) waits for it, builds the report with a backend on
  the runner (ROMs read off the volume) and mails it (`tools/eol-report/mail.py`, pages as inline pictures + the PDF;
  `/data/eol/mailed.txt` so a rerun only retries failures). Public log: no addresses printed, no artifacts. /play shows `EndOfService.svelte` once
  per player per browser (`lib/eol.svelte.ts`, localStorage `pppp.eol:{user}`, `EOL_AT`), before the daily reward
  (`maybeShow` waits while it is open; closing it calls it) and the weekly report.
- Done: season countdown (`SeasonCountdown.svelte`, `countdown` in `lib/eol.svelte.ts`, sums in `lib/countdown.ts`): the
  first /play of each day (browser's calendar, localStorage `pppp.countdown:{user}`) until `EOL_AT`, after the end of
  service and stirs notices, before the daily reward: time left, a ball per season day, the Pibs around you, the 3
  achievements closest to done. The last three days (`dawnOf`) are full screen, after Majora's Mask: a "Dawn of the
  First / Second / Final Day" title card ("3 Days Remain"; the final day in hours) with a bell, then Mt. Silver
  (`lib/nightsky.ts`, a canvas in whole pixels: clear dawn, rain, New Year's Eve fireworks) under a glaring moon closer
  each day, everyone's lead Pokémon, the race for #1 and your season. Open at zero, the moon bursts,
  a "Dawn of A New Day" card, then the end (`GET /api/v1/scoreboard/final`: `EndOfService.keepStandings`, `{data}/eol/final.json` {rows, days,
  reigns}, 204 before): `SeasonEnd.svelte`, a screen of
  the games in one pixel size: text boxes, the top three with their picked trainers (`GET /api/v1/players/{id}/sprite.png`) and
  lead Pokémon, your season, everyone else walking past. It opens once for
  everyone (key value "end"), the first /play after the end, however late.
  `/play?countdown` opens it any time. Dev only: `GET /dev/countdown?days=&hours=&minutes=&seconds=` (time left; needs `npm run dev`).
- Done: AAAA+ (spec docs/superpowers/specs/2026-12-21-aaaa-plus-design.md). For a player whose `pibs:player` has
  `call:beaten` (beat AAAA once), `PlayerConsoles.start` applies `V1Red.plus` last in the insert chain: the AAAA+ team
  (`V1Red.PLUS_RECORD`: Lv 100 Articuno, Dragonite, Charizard, Zapdos, Hypno, Golem, competitive moves; Gen 2 has no
  abilities) and `AaaaPlus.patch` (Red's TrainerClassDVs $FA $AA: all shiny; his TrainerPalettes entry inverted;
  "The pibgrimage" / "is not over......" in the script bank's tail, writetext repointed; the script's `disappear` -> `pause 1`
  (he stays); his object on PAL_NPC_ROCK). Others get it at their first win (`AaaaPlus.firstWin` -> `EmulatorHost.patchRom`: all but the `disappear`, whose flag
  EVENT_RED_IN_MT_SILVER the win is also read from; the-silent-summit unlocks on "beaten" too). That flag hides him until
  the next Hall of Fame: `AaaaPlus.hook` clears it in Silver Cave Room 2, on the way up.
  `AaaaPlus.hook` (Silver Cave Room 3 only): OBJ palette 7 = inverted palette 0 (wOBPals1/2 + hardware); while a
  script runs outside battle his eye pixels in VRAM take colour 2 and colour 2 is pure red. A win over AAAA+ is outcome
  "beaten-plus": `ProgressTracker` stores `plus:{ms}` in `pibs:halloffame:{userId}` (apart from `red:`), queues Mystery
  Gift `aaaa-plus-{n}` (`AaaaPlus.REWARDS`: the 11 first forms no Pib had caught on 2026-12-21, Lv 10, random DVs) and
  sends `AAAA_PLUS_WIN` {user, number, total, reward, dex} (`AaaaPlusWin.svelte` on /play: full-screen card, fanfare).
  Hall of Fame tab "AAAA+" (entries kind AAAA_PLUS with reward/rewardDex; `/hall-of-fame/aaaa-plus.png` = Red's pic,
  middle colours inverted). Dev only: `GET /dev/aaaa?user=` (call:beaten, AAAA+ on now, warp below Red).
  `AaaaPlusTest` on data/'s ROMs. His name is "AAAA+": the font's Ö ($C1, European mail only) drawn as + in every copy
  (`AaaaPlus.plusGlyph`). Secret (legendary, hidden until earned) achievements: `aaaa-plus` (first win) and
  `aaaa-plus-all` (11th), both `unlockNow` on "beaten-plus"; `gotta-catch-em-all` (all 251 caught, progress counted).
  After a win over AAAA+ the credits roll inverted and name "OIRIS SAMOT" (`AaaaPlus.credits`: CreditsPalettes ^ 0x7FFF,
  Crystal 4x3 palettes / Gold-Silver 4x1, and the credits line; patched into the running ROM on "beaten-plus", put back
  when the next battle starts, `AaaaPlus.untilNextBattle`). `AaaaCalls.battles` takes the link/Tower flag from a battle's
  last frame (ORed over all of them, power-on noise in a console resumed mid-battle once dropped a win). /play shows
  `StirsNotice` once per player per browser (`stirs` in eol.svelte.ts, localStorage `pppp.stirs.v2:{user}`, v2 shows the final one again) after the end
  of service notice, before the daily reward (`/play?stirs` opens it any time); it and the changelog never name AAAA+:
  two red eyes, no catchphrase (the AAAA+ tab's scene says "The pibgrimage is not over............"). No spoilers: the Hall of Fame's AAAA+ tab, his wins and
  /hall-of-fame/aaaa-plus.png (404) only for a viewer who has seen him (`pibs:player` field `aaaaPlusSeen`, set the first
  frame their console is in his room with AAAA+ on, `AaaaPlus.hook`'s seen; or holding `aaaa-plus`), response field
  `plus`. Achievement `aaaa-plus` is named "The Pibgrimage" (the feed shows unlock names to everyone).
- Done: AAAA++ (`AaaaPlusPlus`), after the 11th AAAA+ win (`pibs:player` field `aaaaPlusPlus`, or 11 `plus:` wins):
  `V1Red.PLUS_PLUS_RECORD` (Lv 121, held items, perfect DVs, shiny all the same: `shinyPerfect` rewrites CheckShininess for them), at boot or live. `AaaaPlusPlus.hook` glitches his overworld
  tiles and the enemy picture (vTiles2, $9000, only while wTilemap shows it; tile by tile, as the game loads it in
  parts): `glitchFrontpic`'s 1.5 s cycle of corrupt blocks + tears with one magenta/cyan flash (BG palette 1, hardware
  only), small tears, a clean moment (the Hall of Fame's picture: a strip of the same, stepped by CSS); `creditsGlitch` breaks up the credits' walking Pokémon the same way ($9000, 4x4) and twitches the text through wLYOverrides (they scroll per line: rSCX/hSCX do nothing).
  The titles lose their vowels as the name does (`Credits.glitchTitles`). Outcome "beaten-plus-plus": `plusplus:{ms}` in `pibs:halloffame:{userId}`, achievement `aaaa-plus-plus`, Trainer Score
  to S+, first win a shiny Porygon2 and the trainer colour Glitched (`PlayerSprites.GLITCH`, picked for them; the picker
  offers it to nobody else): `Ghosts.glitchSprite` on their ghost and, over the frame (`Ghosts.self`, from OAM), on their own screen; event `AAAA_PLUS_PLUS_WIN`. `GlitchNotice` on /play
  (`/play?glitch`). Dev only: `GET /dev/aaaa-pp?user=`, then in the battle `GET /dev/weaken?user=`
  (any trainer battle one hit from won). `AaaaPlusPlusTest` fights the real battle on data/'s games.
- Next: achievements UI, admin actions on player consoles, a party box for Gold/Silver/Crystal, a real trade between two Pokémon
  ROMs, the byte-level serial endpoint if linked pairs are too slow on the Pi.
- Deploy: `.github/workflows/deploy.yml`. Every push to main is a release: the next version (latest `v*` tag, patch
  bump, the tag pushed by the version job at once so a failed later step never lets two commits share a number; `#minor`/`#major` in the commit message; first 2.0.0), arm64 images `ghcr.io/tomassirio/ppppv2-{backend,
  frontend}:{version,sha,latest}`, both charts as OCI packages `oci://ghcr.io/tomassirio/charts/ppppv2-*` (image tag
  = version), the backend jar built as that version (Dockerfile `versions:set` from `PPPP_VERSION`: the start-up log's "PpppApplication v2.2.25"), the deploy job stamping the checkout's Chart.yaml version/appVersion with it (helm list), a GitHub Release `v{version}` (commits since the last one, chart .tgz attached), then, once approved (the `prod`
  environment's required reviewer: tomassirio; deploy when nobody is playing), Helm releases `ppppv2-backend` / `ppppv2-frontend` in namespace `ppppv2`; GitHub environment `prod`:
  secrets TWINGATE_SERVICE_KEY, KUBECONFIG_CONTENT; vars GOOGLE_CLIENT_ID, PPPP_ADMINS, PPPP_WORKERS).
  Every secret lives in turing-pi-server, sops: the backend's (GOOGLE_CLIENT_SECRET, PPPP_WORKERS_SECRET) in
  config/secrets/secrets.yaml `apps.ppppv2`, applied by its cluster-secrets chart as Secret `ppppv2-backend-env`
  (values `secretName`; the chart makes no Secret); the CI ones in config/github/PPPPv2.yaml + common.yaml, pushed by
  its scripts/sync-github-secrets.sh.
  Namespace and `ppppv2-data-pvc` (NFS 192.168.2.150:/volume1/PPPPv2) come from turing-pi-server's storage chart; v1
  stays in `pppp` with its own /volume1/PPPP. KUBECONFIG_CONTENT = `kubectl config view --raw --minify --flatten
  --context turing | base64` (the k3s admin certificate: renew yearly in turing-pi-server's config/github/common.yaml, then its sync script). Public hostname
  https://pppp-v2.tomassir.io: a Cloudflare Tunnel route to `ppppv2-frontend.ppppv2:80`, set in the Cloudflare
  dashboard. The ROMs were copied to the volume's data/roms by hand (2026-11-23). v1's data was archived on 2026-11-23 to v1's
  `data/v1-archive-20261123/` (local, gitignored).

## Local run (next to a running PPPP v1 dev stack)
- Backend, from `backend/` after `mvn clean package -DskipTests`: `SERVER_PORT=8082 PPPP_DATA_DIR=<abs>/PPPPv2/data
  PPPP_DEV_LOGIN=true SPRING_DATA_REDIS_DATABASE=1 java -jar pppp-app/target/pppp-app-*.jar` (Redis db 1 keeps its
  keys apart from v1's db 0 on the same local Redis).
- Frontend: `PPPP_BACKEND=http://127.0.0.1:8082 npm run dev -- --host 127.0.0.1 --port 5174`. Open it as
  `http://127.0.0.1:5174`, not `localhost`: cookies are per host, and `localhost` belongs to v1's session.
- Brain and worker locally (no Docker Redis on 6379 here? any Redis with REDIS_PORT): the same jar twice, both with
  PPPP_WORKERS_SECRET=s, brain `SERVER_PORT=8092 PPPP_WORKERS_ROLE=brain`, worker `SERVER_PORT=8093
  PPPP_WORKERS_ROLE=worker PPPP_WORKERS_BRAIN=ws://127.0.0.1:8092/internal/worker HOSTNAME=w1` (a second worker:
  another port and HOSTNAME). Export the env in bash: zsh does not split `env $vars`.
- Sign in without Google: `http://127.0.0.1:5174/dev/login?email=someone@example.com` (only with `PPPP_DEV_LOGIN=true`;
  an e-mail listed in `PPPP_ADMINS` gets the admin role; no `email` = the first admin). In `npm run dev` the sign-in
  page's Google button goes to `/dev/login` (`SIGN_IN`), as a local backend has no Google client. Use two browsers or
  profiles for two players.

## Backend (`backend/`)
- Spring Boot 3.5, Java 25, Maven multi-module, MVC layers. Package root `dev.pppp`.
  - `pppp-emulator`: `dev.pppp.emulator` — SameBoy (C) via JNI, one thread per console. No Spring.
    `Bus` is our memory interface (getByte/setByte) for code that pokes a running game.
  - `pppp-core`: `model`, `exception`, `service`, `repository`, `job`, `config` — business logic. No web dependencies; Redis access only in `repository`.
  - `pppp-app`: `controller` (+ `ApiExceptionHandler`), `security`, `realtime` (WebSockets: events, screen, audio, input), `config`, `PpppApplication`.
  - Dependencies point one way: app -> core -> emulator.
- Build/test: `cd backend && mvn -q test`. Run: `mvn -q package -DskipTests && java -jar pppp-app/target/pppp-app-*.jar` with the repo-root `.env` exported (`set -a; . ../.env; set +a`). Integration tests live in pppp-app: `@SpringBootTest @DirtiesContext @AutoConfigureMockMvc @Import(TestRedis.class)` (Testcontainers Redis; Docker required). `@DirtiesContext` gives each class its own context and Redis: shared contexts leak consoles and Redis state between classes.
- Auth in tests: `.with(user("x@y.z").roles("PLAYER"))` or `oidcLogin()`; mutating calls need `.with(csrf())`.
- Emulator: SameBoy v1.0.5 (MIT) through `pppp-emulator/native/sameboy_jni.c` and `SameBoy.java`. Build it before
  tests or a local run: `pppp-emulator/native/build.sh` (git, make, cc, a JDK, RGBDS for the fast CGB boot ROM;
  `BOOT_ROM=<file>` skips RGBDS) writes `src/main/resources/native/<os>-<arch>/` + `cgb_boot.bin` (gitignored). The
  Dockerfile builds the arm64 copy in its own stage; CI builds the runner's before `mvn test`. SameBoy loads Coffee GB's
  parked BESS states. A fresh console runs the boot ROM first (~1 s): tests wait it out.

## Conventions
- User id = lower-cased email: `CurrentUser.id(authentication)`.
- Errors: services throw domain exceptions, `ApiExceptionHandler` alone maps them to ProblemDetail: IllegalArgumentException 400, ForbiddenException 403, NotFoundException 404, IllegalStateException 409, RateLimitedException 429 (chat).
- Live events to browsers: services publish `new LiveEvent(type, payload)` via `ApplicationEventPublisher`; `LiveEventRelay` forwards to every `/ws/events` WebSocket (`EventPublisher`, JSON `{type, data}`).
- Input: keys and pad buttons go down and up over `/ws/input` ("down UP" / "up UP", `InputWebSocketHandler` -> `PlayerConsoles.hold` -> `EmulatorHost.hold`), so a held key stays held on the Game Boy; closing the socket or leaving lets go of everything. `POST /api/v1/me/inputs` is only the fallback single tap. No admin input settings.
- Admin actions announce themselves via `ChatService.postSystem(text)`.
- Redis keys follow the design doc's key layout table exactly.
- Keep it small: no interfaces with one implementation, no speculative config.

## Frontend (`frontend/`)
- SvelteKit 3 + Svelte 5 runes, TypeScript, Vite 8, adapter-static (SPA, `ssr = false`), served by nginx. Config lives in `vite.config.ts` (no svelte.config.js).
- Commands: `cd frontend && npm run check && npm test && npm run build`. Dev: `npm run dev` proxies /api, /ws, /oauth2, /login/oauth2 to localhost:8080.
- Screen designs to match: `frontend/design/PlayV2.mock.html` (canvas v2.1, https://claude.ai/artifact/BJrZcj9MsEe7sN9m6odiMa; views via the hash: #pick, #play, #linked, #scoreboard, #profile-jordan, #phone). Older v1 references: `Play*.dc.html`. The sign-in page (`/`) is the handheld boot-up. Tokens in `src/app.css` have dark and light values (theme: `src/lib/theme.svelte.ts`, Auto/Light/Dark); use tokens, not hex, for anything that sits on the page background.
- Backend calls only through `src/lib/api.ts` (`api(method, path, body)`, adds X-XSRF-TOKEN, throws `ApiError{status, detail}`).
- Live events only through `src/lib/events.ts` (`on(type, handler)` returns unsubscribe; `onOpen` re-fetches snapshots on reconnect; one shared WebSocket).
- Imports via `#lib/*` need the emitted extension: `#lib/session.svelte.js`, `#lib/api.js`.
- Session: `src/lib/session.svelte.ts` (`session.me`, `loadMe()`, `isAdmin()`, `logout()`).
- Backend payload shapes: read the controllers/records in `backend/src/main/java/dev/pppp` rather than guessing.
- Accessibility: real buttons/labels, visible focus, `prefers-reduced-motion` respected, chat rendered as text never HTML.
