# AAAA+ (AAAA Reloaded) — design

PPPPv2's last patch. Mt. Silver's Red (AAAA, `V1Red`) comes back harder, stays on the summit, and every win pays out
one of the Pokémon no Pib has caught yet. Gold, Silver and Crystal; behind the existing `aaaa` feature flag.

## 1. The reward list (frozen 2026-12-21)

The 19 species missing from prod's `pibs:dex:caught` on 2026-12-21 (232/251 caught), in Pokédex order, as a constant
(`AaaaPlus.REWARDS`), never recomputed:

Bulbasaur, Ivysaur, Venusaur, Charmander, Charmeleon, Charizard, Squirtle, Wartortle, Blastoise, Omanyte, Omastar,
Kabuto, Kabutops, Articuno, Zapdos, Moltres, Mewtwo, Mew, Celebi.

## 2. The team (ROM, `V1Red.RECORD`)

All Lv 100, fully evolved, nicknames kept (ICE BIRB, ♂?♀? PkMn!, CHORIZARD, RAYITO, PAJA, CASCOTE), competitive
movesets in place of abilities (Gen 2 has none):

| Slot | Species | Moves |
|---|---|---|
| 1 | Articuno | Ice Beam, Toxic, Reflect, Rest |
| 2 | Dragonite (was Dragonair) | Thunder Wave, Earthquake, Thunderbolt, Ice Beam |
| 3 | Charizard | Fire Blast, Earthquake, Rock Slide, DragonBreath |
| 4 | Zapdos | Thunder, Drill Peck, Thunder Wave, Rest |
| 5 | Hypno | Hypnosis, Dream Eater, Psychic, Fire Punch |
| 6 | Golem (was Graveler) | Earthquake, Rock Slide, Explosion, Curse |

Shiny: Red's entry in `TrainerClassDVs` (class $3F) becomes Atk 15 / Def 10 / Spd 10 / Spc 10, so every one of them is
shiny. Verified on the real ROMs (enemy DVs read in battle).

## 3. Red's look and words

- Inverted colours: every colour c of Red's palettes becomes 31 - c per RGB555 channel.
  - Trainer picture (battle, intro of the fight): his entry in the ROM's trainer palette table is inverted.
  - Overworld sprite: Red's object in Silver Cave Room 3 shares PAL_OW_RED with the player, so his map object is moved
    to an object palette the room doesn't use, and a frame hook (only on that map) writes the inverted palette into
    OBJ palette RAM for that slot.
  - The Hall of Fame's AAAA+ tab draws his picture inverted too.
- Seen text: "<……> <……>" becomes "Hesitation is Defeat...".
- Red eyes: while that text box is open (A pressed in front of him, before the battle), the frame hook redraws his
  eye pixels in VRAM with a pure red colour (one palette colour swapped for the duration; which one is chosen with a
  screenshot on the real ROM, so the rest of him keeps the inverted look). After the text, the tiles go back.

## 4. Red stays

The Silver Cave Room 3 script's `disappear` and `setevent EVENT_RED_IN_MT_SILVER` after his defeat become no-ops: he
can be fought again at once (the credits still roll after each win). `the-silent-summit` stops depending on that
flag and unlocks from `AaaaCalls.battles` "beaten".

## 5. Wins and rewards

- A win = `AaaaCalls.battles` reporting "beaten" (Red's class lost). Each is stored as field `plus:{epoch ms}` in
  `pibs:halloffame:{userId}`: JSON {team (the player's party at the win), reward (species name or null)}.
  These are AAAA+ wins, counted apart from the old Mt. Silver wins (`red:{ms}`); from this patch on a win writes only
  `plus:`. A player reset removes the hash as today.
- Reward: a player's Nth AAAA+ win queues `REWARDS[N-1]` (N ≤ 19; after 19 nothing). Every Pib can earn all 19.
  Lv 10, ordinary wild-style DVs with Gen 2's natural shiny odds (1 in 8192: shiny DVs drawn at that rate, else random
  non-shiny DVs). Delivered through the Mystery Gift queue (`GiftMon`: into the party once it has room, Pokédex
  marked, the "Mystery Gift waiting" reminder when full), with a `MYSTERY_GIFT` card.

## 6. Hall of Fame: AAAA+ tab

`GET /api/v1/hall-of-fame` gains `plus`: entries {user, at, team, reward}, newest first. `/hall-of-fame` gets a third
tab, "AAAA+", after Hall of Fame and Mt. Silver: the Mt. Silver scene re-tinted red with the inverted Red picture,
each win with the Pib, date, the beaten-with team and the reward; a per-Pib count "n / 19".

## 7. Testing

- Real-ROM tests (data/'s Gold, Silver, Crystal; skipped without them): team record, shiny DVs in battle, the new
  text, Red still present after a win, inverted palette bytes, eye pixels red while the text shows.
- Unit: reward N for win N, nothing past 19, shiny odds function.
- Local: dev endpoint `GET /dev/aaaa?user=` puts a free console in front of Red (warp to Silver Cave Room 3, Red
  visible) with a strong Lv 100 party, so the challenge can be played in the browser.

## Out of scope

Rematch credits skip, new achievements for AAAA+, changing the old Mt. Silver tab.
