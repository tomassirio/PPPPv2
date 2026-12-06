# pppp: PPPPv2 in the terminal

Plays your own PPPPv2 Game Boy from a terminal: same console, same save, same scoreboard as the browser.

## Install

```sh
curl -fsSL https://raw.githubusercontent.com/tomassirio/PPPPv2/main/tui/install.sh | sh
```

It puts the newest release's binary for your machine (macOS or Linux, arm64 or amd64) in `~/.local/bin/pppp` and
says so if that folder is not on your PATH. `PPPP_INSTALL_DIR=/usr/local/bin` puts it elsewhere,
`PPPP_VERSION=v2.2.49` picks a release. Run again to update.

From a checkout: `tui/install.sh` does the same, and builds the code there with Go 1.26 when the release has no
binary; `tui/install.sh --source` always builds.

## Play

```sh
pppp login     # shows a code and a link; approve it in a browser where you're signed in
pppp           # play
pppp logout    # forget this terminal
```

`-server https://…` (or `PPPP_SERVER`) picks another server; the default is https://pppp-v2.tomassir.io.

The screen fits the window. With 76 rows or more it is drawn at full size with half blocks (▀, one character per
pixel wide, every colour kept). In a shorter window it switches to sextant characters (🬀, 2×3 pixels a character), which
keep almost every pixel row, so the game's text stays sharp; the window needs at least 28 rows. Your terminal font must
have sextants: Kitty, WezTerm, Ghostty, foot and iTerm2 draw them themselves. If you see boxes or question marks, run
`pppp -pixels half`. Truecolor terminals look best.

Walking around the map rewrites nearly the whole screen every picture, so the client draws at most 30 pictures a
second (`-fps`, up to 60). If walking still stutters, tmux is usually the one falling behind: try `-fps 20`, or play
outside tmux.

| Keys | |
|---|---|
| ←↑↓→, z, x | D-pad, A, B |
| enter, backspace | Start, Select |
| space | Fast |
| m | say something in chat (`/pray …`, `/help`) |
| 1–5 / tab | Run, Scores, Activity, Chat, Link panels (`p` on narrow windows) |
| t / b, j / k, c, u | Link panel: ready to trade / battle, pick, challenge, unplug |
| a / d | accept / decline a challenge |
| w | wave at a Pib next to you |
| ctrl+r, ctrl+c | reset the Game Boy (asks first), quit |

Holding a direction works best in terminals with the Kitty keyboard protocol (Kitty, WezTerm, Ghostty, foot, recent
iTerm2 with it turned on): they report key releases. Elsewhere a tap holds its button for 300 ms (`-hold`) and the
terminal's key repeat keeps it held.
