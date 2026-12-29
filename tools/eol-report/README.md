# End of Life Report

A PDF of PPPPv2's whole run: the final standings, who held #1 and for how long, the Hall of Fame, the group Pokédex,
blackouts, achievements, link play, chat, a card per Pib and, before the goodbye, a page for the best Pib: whoever is
#1 in the data it is made from. Made from prod's Redis, drawn with the game's own art.

Everything it writes goes to `out/` (gitignored: it holds players' emails, chat and pictures). Never commit it.

## At the end of service, by itself

At 31 Dec 2026 17:00 Argentina (20:00 UTC) the brain copies all of Redis once to `/data/eol/snapshot.json`
(`EndOfService`); play goes on, but only that copy counts. At 20:15 UTC the workflow `.github/workflows/eol-report.yml`
waits for it, builds this report from it and mails it to every Pib on the final scoreboard with a Trainer Score of 50+, plus the
addresses in the secret `EOL_ALSO_MAIL` (`mail.py`: each page as a
picture in the email, the PDF attached; who got it in `/data/eol/mailed.txt`, the PDF kept as `/data/eol/report.pdf`).
Rehearse it from the Actions tab: mode `test` mails only `EOL_TEST_TO`, source `live` uses today's Redis.

By hand, from the copy:

    kubectl --context turing -n ppppv2 exec ppppv2-backend-0 -- cat /data/eol/snapshot.json > out/snapshot.json
    SNAPSHOT=$PWD/out/snapshot.json tools/eol-report/report.sh
    TO=you@example.com PPPP_MAIL_PASSWORD=... .venv/bin/python -I mail.py   # without TO: everyone who really played, once each

## Before running

1. Prod's Redis on port 16379 (read only; the default kube context is not the cluster, so name it):
   `kubectl --context turing -n ppppv2 port-forward pod/ppppv2-backend-redis-0 16379:6379`
2. A local backend on 8082 with dev login and the ROMs in `data/roms` (CLAUDE.md, "Local run"). Its own Redis does
   not matter: it only serves the art (`BACKEND` to use another).
3. `backend/pppp-core` and `pppp-emulator` compiled (`mvn -q package -DskipTests` in `backend/`), and a JDK 25 on the
   PATH or in `JAVA_HOME`: `DumpPics.java` reads trainer pictures from the Crystal ROM (`ROM` to pick another file).

## Run

    tools/eol-report/report.sh

It makes `.venv` (redis, pillow, playwright + its Chromium) the first time, then:

| Step | Reads | Writes |
|---|---|---|
| `dump.py` | Redis (`REDIS_PORT`) | `out/dump.json` |
| `art.py` | the backend, Google, the ROM | `out/img/`, `words.json`, `ach.json`, `tiers.json` |
| `analyze.py` | `dump.json` | `out/stats.json` |
| `build.py` | `stats.json`, `img/`, `frontend/src/lib/assets` | `out/report.html` |
| `render.py` | `report.html` | `out/report.pdf`, `out/pages/*.jpg` |
| `mail.py` | `report.pdf`, `pages/`, `dump.json` | the emails, `out/mailed.txt` |

Each step can run again on its own; tweak `build.py` and rerun the last two to iterate on the layout. Times are UTC;
play counts from 27 Nov 2026 (`START` in `build.py`) to the day it runs, 31 Dec 2026 at the latest. Use Playwright's Chromium: a managed Chrome
can hang printing, and Preview draws CSS shadows and filters as grey boxes, so the report uses none (blurred badges
and silhouettes are baked into the images by `art.py`).
