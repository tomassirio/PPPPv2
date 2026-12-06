package main

import (
	"fmt"
	"hash/fnv"
	"image/color"
	"math/bits"
	"strings"
	"time"

	tea "charm.land/bubbletea/v2"
	"github.com/charmbracelet/x/ansi"
)

// Colours (24-bit; Bubble Tea brings them down for terminals with fewer).
const (
	cFg     = "#e6edf3"
	cText   = "#c8cfd6"
	cDim    = "#6e7681"
	cLine   = "#30363d"
	cBar    = "#161b22" // header bar
	cCap    = "#262c34" // keycaps
	cSelf   = "#13272d" // your row
	cCyan   = "#56c2d6"
	cGold   = "#e3b341"
	cGreen  = "#3fb950"
	cRed    = "#f0605a"
	cViolet = "#b48cff"
	cInk    = "#0d1117" // text on a coloured pill
)

var nameColors = []string{"#56c2d6", "#ff9ad5", "#3fb950", "#e3b341", "#b48cff", "#f08a5d", "#7ee0c3"}

// Power Rating tiers (PowerRating in the backend), coloured like the browser's tier cards.
var tierColors = map[string]string{"S+": "#c084fc", "S": "#ff7a45", "M": "#ff9ad5", "A": "#e3b341", "B": "#58a6ff", "C": "#3fb950"}

var cartColors = map[string]string{"Crystal": "#56c2d6", "Gold": "#e3b341", "Silver": "#c9d1d9"}

func rgbOf(hex string) (r, g, b int) {
	fmt.Sscanf(hex, "#%02x%02x%02x", &r, &g, &b)
	return
}

func paint(hex, s string) string {
	r, g, b := rgbOf(hex)
	return fmt.Sprintf("\x1b[38;2;%d;%d;%dm%s\x1b[39m", r, g, b, s)
}

func bgSeq(hex string) string {
	r, g, b := rgbOf(hex)
	return fmt.Sprintf("\x1b[48;2;%d;%d;%dm", r, g, b)
}

// pill: text on a coloured background, a space either side.
func pill(s, fg, bg string) string { return bgSeq(bg) + paint(fg, " "+s+" ") + "\x1b[49m" }

func keycap(k string) string { return pill(k, cFg, cCap) }

func bold(s string) string { return "\x1b[1m" + s + "\x1b[22m" }

func nameColor(id string) string {
	h := fnv.New32a()
	h.Write([]byte(id))
	return nameColors[h.Sum32()%uint32(len(nameColors))]
}

func tierColor(t string) string {
	if c, ok := tierColors[t]; ok {
		return c
	}
	return cDim
}

func hexRGBA(hex string) color.RGBA {
	r, g, b := rgbOf(hex)
	return color.RGBA{uint8(r), uint8(g), uint8(b), 255}
}

// fit cuts or pads a line to exactly w cells.
func fit(s string, w int) string {
	s = ansi.Truncate(s, w, "")
	return s + strings.Repeat(" ", max(w-ansi.StringWidth(s), 0))
}

// spread puts left and right at the two ends of w cells.
func spread(left, right string, w int) string {
	gap := w - ansi.StringWidth(left) - ansi.StringWidth(right)
	if gap < 1 {
		return fit(left, w)
	}
	return left + strings.Repeat(" ", gap) + right
}

// bar: one full-width line on a background; colour pills inside it put that background back after them.
func bar(left, right string, w int, bg string) string {
	line := spread(left, right, w)
	return bgSeq(bg) + strings.ReplaceAll(line, "\x1b[49m", bgSeq(bg)) + "\x1b[0m"
}

// meter: a thin bar, frac of w filled.
func meter(frac float64, w int, fill string) string {
	n := min(max(int(frac*float64(w)+0.5), 0), w)
	return paint(fill, strings.Repeat("━", n)) + paint(cLine, strings.Repeat("━", w-n))
}

// section: a small heading with a rule to the panel's edge.
func section(title string, w int) string {
	return bold(paint(cDim, strings.ToUpper(title))) + " " + paint(cLine, strings.Repeat("─", max(w-len([]rune(title))-1, 0)))
}

// box draws a rounded border round lines (each fitted to w), h lines tall inside, titles on the top edge.
func box(lines []string, w, h int, title, right, edge string) []string {
	fill := max(w-ansi.StringWidth(title)-ansi.StringWidth(right)-2, 0)
	out := []string{paint(edge, "╭─") + title + paint(edge, strings.Repeat("─", fill)) + right + paint(edge, "─╮")}
	for i := range h {
		l := ""
		if i < len(lines) {
			l = lines[i]
		}
		out = append(out, paint(edge, "│")+fit(l, w)+"\x1b[0m"+paint(edge, "│"))
	}
	return append(out, paint(edge, "╰"+strings.Repeat("─", w)+"╯"))
}

// size: the screen in cells for this window, keeping the Game Boy's shape for the terminal's cells (aspect).
// Header and status line take 2 rows, the border 2 more. Half blocks (1x2 pixels a cell) at full size need 72
// rows; with fewer, sextants (2x3 pixels a cell) show every pixel row in 48. A window with 48 rows to spare but
// not 50 drops the screen's border instead of pixel rows (bare). Sideways the scale snaps to 1, 1.25, 1.5 or 2
// pixels a column when near one: an even pattern of doubled pixels, not the moiré of 1.31.
func (m *model) size() (w, h int, sextant, bare bool) {
	avail := m.h - 4
	sextant = m.pixels == "sextant" || (m.pixels != "half" && avail < gbH)
	aspect := m.aspect
	if aspect == 0 {
		aspect = 2
	}
	width := func(h int) int {
		w := int(float64(h)*float64(gbW)/float64(gbH*2)*aspect + 0.5) // 160x144 pixels
		if sextant {
			for _, c := range []float64{1, 1.25, 1.5, 2} {
				if s := float64(2*w) / gbW; s > c*0.9 && s < c*1.1 {
					return int(c * gbW / 2)
				}
			}
		}
		return w
	}
	rows := gbH
	if sextant {
		rows = gbH * 2 / 3
		if avail < rows && avail+2 >= rows {
			avail, bare = rows, true
		}
	}
	h = min(rows, avail)
	for h > minRows && width(h)+2 > m.w {
		h, bare = h-1, false
	}
	return width(h), h, sextant, bare
}

func (m *model) wide() bool {
	sw, _, _, _ := m.size()
	return m.w >= sw+2+sideMin+2
}

func (m *model) View() tea.View {
	v := tea.NewView(m.render())
	v.AltScreen = true
	v.KeyboardEnhancements.ReportEventTypes = true // key releases where the terminal can (Kitty protocol)
	v.WindowTitle = "pppp"
	return v
}

func (m *model) render() string {
	if m.w == 0 {
		return ""
	}
	m.sw, m.sh, m.sextant, m.bare = m.size()
	m.ph = m.sh
	if m.bare {
		m.ph = m.sh - 2
	}
	if m.sh < minRows || m.w < m.sw+2 {
		return fmt.Sprintf("\n  The Game Boy needs a window of at least %d×%d characters (this one is %d×%d).\n  Make it bigger or the font smaller.\n\n  ctrl+c quits",
			m.sw+2, minRows+4, m.w, m.h)
	}
	screenTitle := bold(paint(cText, " ◓ GAME BOY "))
	var where string
	if r := m.myRow(); r != nil && r.Location != "" {
		where = paint(cDim, " "+r.Location+" ")
	}
	var body []string
	if m.wide() {
		sideW := min(m.w-m.sw-2-1, 90)
		left := m.screenBox(screenTitle, where, m.edge(!m.typing && m.panel != 4))
		right := box(m.panelLines(sideW-2), sideW-2, m.ph, m.tabs(), "", m.edge(m.typing || m.panel == 4))
		for i := range left {
			body = append(body, left[i]+" "+right[i])
		}
	} else if m.showPanels {
		body = box(m.panelLines(m.sw), m.sw, m.ph, m.tabs(), "", cCyan)
	} else {
		body = m.screenBox(screenTitle, where, m.edge(!m.typing))
	}
	return strings.Join(append(append([]string{m.header()}, body...), m.status()), "\n")
}

// screenBox: the screen in its border, or bare with a column of space each side (same width, two rows fewer).
func (m *model) screenBox(title, right, edge string) []string {
	if !m.bare {
		return box(m.screenLines(), m.sw, m.sh, title, right, edge)
	}
	lines := m.screenLines()
	out := make([]string, m.sh)
	for i := range out {
		l := ""
		if i < len(lines) {
			l = lines[i]
		}
		out[i] = " " + fit(l, m.sw) + "\x1b[0m "
	}
	return out
}

// cartridgeName: "Crystal" for pokemon-crystal-version-usa-europe-rev-1.
func cartridgeName(id string) string {
	for _, n := range []string{"Crystal", "Gold", "Silver", "Red", "Blue", "Yellow"} {
		if strings.Contains(id, strings.ToLower(n)) {
			return n
		}
	}
	return id
}

func (m *model) edge(on bool) string {
	if on {
		return cCyan
	}
	return cLine
}

func (m *model) header() string {
	now := time.Now()
	if now.Before(m.godUntil) {
		return bar(bold(paint(cInk, "  ✦ "+m.god)), "", m.w, cViolet)
	}
	brand := m.cfg.Brand.Name
	if brand == "" {
		brand = "PPPPv2"
	}
	cart := cartridgeName(m.game.Game)
	cc, ok := cartColors[cart]
	if !ok {
		cc = cDim
	}
	left := " " + pill(bold("◓ "+brand), cInk, cCyan) + " " + pill(strings.ToUpper(cart), cInk, cc) + "  " + bold(paint(cFg, m.name(m.me.ID)))
	if r := m.myRow(); r != nil {
		left += "  " + paint(cDim, fmt.Sprintf("#%d", m.rank())) + "  " + paint(cGold, fmt.Sprint(r.TrainerScore)) + " " + paint(tierColor(r.Grade), r.Grade)
	}

	var right []string
	if now.Before(m.noteUntil) {
		right = append(right, paint(cGold, m.note))
	}
	if m.link.Session != nil {
		right = append(right, pill("⚡ "+m.name(m.link.Session.Peer), cInk, cGold))
	}
	if m.fast {
		right = append(right, pill("▸▸ FAST", cInk, cGold))
	}
	online := 0
	for _, r := range m.rows {
		if r.Online {
			online++
		}
	}
	right = append(right, paint(cGreen, "●")+paint(cText, fmt.Sprintf(" %d online ", online)))
	return bar(left, strings.Join(right, "  "), m.w, cBar)
}

func (m *model) status() string {
	if m.typing {
		hint := paint(cDim, "⏎ send · esc back · tab @name · /help")
		return spread(" "+pill("SAY", cInk, cCyan)+" "+paint(cFg, string(m.draft))+paint(cCyan, "▌"), hint+" ", m.w)
	}
	if m.confirm {
		return " " + pill("RESET?", cInk, cRed) + " " + paint(cText, "The Game Boy restarts from your last save.") + "  " + keycap("y") + paint(cDim, " yes  ") + keycap("n") + paint(cDim, " no")
	}
	group := func(keys ...[2]string) string {
		var out []string
		for _, k := range keys {
			out = append(out, keycap(k[0])+" "+paint(cDim, k[1]))
		}
		return strings.Join(out, " ")
	}
	game := group([2]string{"←↑↓→", ""}, [2]string{"z", "A"}, [2]string{"x", "B"}, [2]string{"⏎", "Start"}, [2]string{"⌫", "Select"})
	var client [][2]string
	if m.cfg.Fast > 1 {
		client = append(client, [2]string{"␣", "Fast"})
	}
	client = append(client, [2]string{"m", "Chat"})
	if m.wide() {
		client = append(client, [2]string{"1-5", "Panels"})
	} else {
		client = append(client, [2]string{"p", "Panels"})
	}
	client = append(client, [2]string{"w", "Wave"}, [2]string{"^R", "Reset"}, [2]string{"^C", "Quit"})
	return " " + game + paint(cLine, "  │  ") + group(client...)
}

func (m *model) tabs() string {
	var out []string
	for i, n := range panelNames {
		if i == m.panel {
			out = append(out, pill(bold(fmt.Sprintf("%d %s", i+1, n)), cInk, cCyan))
		} else {
			out = append(out, paint(cDim, fmt.Sprintf(" %d %s ", i+1, n)))
		}
	}
	return strings.Join(out, "")
}

// The screen.

func (m *model) screenLines() []string {
	switch {
	case m.screen.code == 4409:
		return m.picker()
	case m.screen.code == 4408:
		return centered([]string{bold(paint(cFg, "Paused while you were away")), "", paint(cDim, "Your game was saved where you left it."), "",
			keycap("⏎") + paint(cText, " Continue    ") + keycap("q") + paint(cText, " Quit")}, m.sw, m.sh)
	case m.screen.code == 4401:
		return centered([]string{bold(paint(cFg, "Signed out")), "", paint(cText, "Run ") + bold("pppp login") + paint(cText, " again.")}, m.sw, m.sh)
	case m.screen.code != 0 || m.frame == nil:
		reason := m.screen.reason
		if reason == "" {
			reason = "Waiting for the picture…"
		}
		return centered([]string{paint(cCyan, "◓"), "", paint(cDim, reason)}, m.sw, m.sh)
	}
	if key := (picKey{m.frame, m.sw, m.sh, m.sextant, m.spots}); key != m.picKey || m.picture == nil {
		var picture string
		if m.sextant {
			picture = sextants(resize(m.frame, m.sw*2, m.sh*3, false), m.tags())
		} else {
			picture = halfBlocks(resize(m.frame, m.sw, m.sh*2, true), m.tags())
		}
		m.picture, m.picKey = strings.Split(picture, "\n"), key
	}
	lines := m.picture
	if in := m.link.Incoming; in != nil {
		left := max(0, int((in.ExpiresAt-time.Now().UnixMilli())/1000))
		lines = overlay(lines, []string{
			bold(paint(cGold, "⚡ "+m.name(in.From)+" challenges you")),
			"",
			paint(cText, strings.ToLower(in.Kind)+" · you'll both go to the Cable Club"),
			"",
			keycap("a") + paint(cText, " Accept    ") + keycap("d") + paint(cText, " Decline    ") + paint(cDim, fmt.Sprintf("0:%02d", left)),
		}, m.sw)
	}
	return lines
}

// tags: the names over other Pibs' heads, and an edge marker toward the ones near but off screen.
func (m *model) tags() []tag {
	var out []tag
	for i, g := range m.ghosts {
		if i == 0 {
			continue // the player
		}
		n := m.name(g.User)
		row, col := g.Y*m.sh/(gbH*2)-1, (g.X+8)*m.sw/gbW-len([]rune(n))/2
		out = append(out, tag{row: row, col: col, text: n, fg: hexRGBA(nameColor(g.User))})
	}
	for _, g := range m.radar {
		n := m.name(g.User)
		w := len([]rune(n)) + 1
		row, col := min(max(g.Y*m.sh/(gbH*2), 0), m.sh-1), min(max(g.X*m.sw/gbW, 0), m.sw-w)
		switch {
		case g.X < 0:
			n = "◂" + n
		case g.X >= gbW:
			n += "▸"
		case g.Y < 0:
			n = "▴" + n
		default:
			n = "▾" + n
		}
		out = append(out, tag{row: row, col: col, text: n, fg: hexRGBA(nameColor(g.User))})
	}
	return out
}

func (m *model) picker() []string {
	lines := []string{bold(paint(cFg, "Pick your game")), paint(cDim, "You pick once: this cartridge is yours for the whole run."), ""}
	for i, c := range m.game.Available {
		name := cartridgeName(c.ID)
		cc, ok := cartColors[name]
		if !ok {
			cc = cText
		}
		if i == m.pick {
			lines = append(lines, paint(cCyan, "› ")+pill(bold(strings.ToUpper(name)), cInk, cc))
		} else {
			lines = append(lines, "  "+paint(cc, " "+strings.ToUpper(name)+" "))
		}
		lines = append(lines, "")
	}
	lines = append(lines, keycap("↑↓")+paint(cDim, " choose  ")+keycap("⏎")+paint(cDim, " pick"))
	return centered(lines, m.sw, m.sh)
}

func centered(lines []string, w, h int) []string {
	out := make([]string, max((h-len(lines))/2, 0))
	for _, l := range lines {
		out = append(out, strings.Repeat(" ", max((w-ansi.StringWidth(l))/2, 0))+l)
	}
	return out
}

// overlay draws a bordered card in the middle of the picture.
func overlay(lines, card []string, width int) []string {
	w := 0
	for _, l := range card {
		w = max(w, ansi.StringWidth(l))
	}
	w += 4
	padded := []string{""}
	for _, l := range card {
		padded = append(padded, "  "+l)
	}
	framed := box(append(padded, ""), w, len(card)+2, "", "", cGold)
	top, left := (len(lines)-len(framed))/2, max((width-w-2)/2, 0)
	for i, f := range framed {
		row := top + i
		if row < 0 || row >= len(lines) {
			continue
		}
		l := lines[row]
		lines[row] = ansi.Truncate(l, left, "") + "\x1b[0m" + bgSeq(cBar) + strings.ReplaceAll(f, "\x1b[0m", "\x1b[0m"+bgSeq(cBar)) + "\x1b[0m" + ansi.TruncateLeft(l, left+w+2, "")
	}
	return lines
}

// Panels.

func (m *model) myRow() *ScoreRow {
	for i := range m.rows {
		if m.rows[i].UserID == m.me.ID {
			return &m.rows[i]
		}
	}
	return nil
}

func (m *model) rank() int {
	for i, r := range m.rows {
		if r.UserID == m.me.ID {
			return i + 1
		}
	}
	return 0
}

func (m *model) panelLines(w int) []string {
	inner := w - 2 // a space either side
	var lines []string
	switch m.panel {
	case 0:
		lines = m.runPanel(inner)
	case 1:
		lines = m.scoresPanel(inner)
	case 2:
		lines = m.activityPanel(inner)
	case 3:
		lines = m.chatPanel(inner)
	case 4:
		lines = m.linkPanel(inner)
	}
	out := []string{""}
	for _, l := range lines {
		out = append(out, " "+l)
	}
	return out
}

func (m *model) runPanel(w int) []string {
	r := m.myRow()
	if r == nil {
		return []string{"", paint(cDim, "Play a little: your run shows here once"), paint(cDim, "the game has been read.")}
	}
	out := []string{
		spread(bold(paint(cFg, "⌂ "+r.Location)), paint(cDim, "◷ "+r.PlayTime), w),
		"",
		section("Trainer Score", w),
		spread(bold(paint(cGold, fmt.Sprint(r.TrainerScore)))+"  "+pill(bold(r.Grade), cInk, tierColor(r.Grade))+"  "+paint(cText, r.Title),
			bold(paint(cFg, fmt.Sprintf("#%d", m.rank()))), w),
		meter(float64(r.TrainerScore)/1000, w, cGold),
		"",
		section("Party", w),
	}
	for _, p := range r.Party {
		out = append(out, m.memberLine(p, w))
	}
	if len(r.Party) == 0 {
		out = append(out, paint(cDim, "None yet"))
	}
	out = append(out, "",
		section("Badges", w),
		paint(cDim, "Johto ")+badges(r.JohtoBadges)+"   "+paint(cDim, "Kanto ")+badges(r.KantoBadges),
		"",
		section("Pokédex", w),
		spread(meter(float64(r.Caught)/251, max(w-24, 8), cRed), paint(cFg, fmt.Sprintf("%d", r.Caught))+paint(cDim, fmt.Sprintf(" caught · %d seen", r.Seen)), w),
		"",
		section("Latest", w))
	for i, e := range m.activity {
		if i == 6 {
			break
		}
		out = append(out, fit(m.activityLine(e), w))
	}
	return out
}

func (m *model) memberLine(p Member, w int) string {
	if p.Egg {
		return paint(cText, "◓ Egg")
	}
	name := fmt.Sprintf("#%d", p.Species)
	if p.Species >= 1 && p.Species <= len(m.species) {
		name = m.species[p.Species-1]
	}
	c := cGreen
	if p.HPPercent < 50 {
		c = cGold
	}
	if p.HPPercent < 20 {
		c = cRed
	}
	tier := paint(tierColor(p.Tier), fmt.Sprintf("%-2s", p.Tier))
	extra := ""
	if p.Shiny {
		extra += paint(cGold, " ✦")
	}
	if p.Status != "" && p.Status != "OK" {
		extra += " " + pill(p.Status, cInk, cRed)
	}
	left := bold(paint(cFg, fmt.Sprintf("%-11s", name))) + paint(cDim, " Lv") + paint(cText, fmt.Sprintf("%-3d", p.Level)) + " " + meter(float64(p.HPPercent)/100, 10, c)
	return spread(left+extra, tier, w)
}

func badges(mask int) string {
	var sb strings.Builder
	for i := range 8 {
		if mask&(1<<i) != 0 {
			sb.WriteString(paint(cGold, "●"))
		} else {
			sb.WriteString(paint(cLine, "●"))
		}
	}
	return sb.String()
}

func (m *model) scoresPanel(w int) []string {
	out := []string{paint(cDim, fmt.Sprintf("%3s   %-15s", "#", m.cfg.Brand.Players)) + paint(cDim, spread("", "Score  Badges", w-21)), ""}
	medal := map[int]string{1: cGold, 2: "#c9d1d9", 3: "#d18b47"}
	// As many as fit; when you are further down, the top ones, a gap, then you.
	room, mine := m.ph-4, m.rank()-1
	for i, r := range m.rows {
		if i >= room-1 && mine >= room {
			if i == room-1 {
				out = append(out, paint(cDim, "  ⋮"))
			}
			if i != mine {
				continue
			}
		}
		rank := paint(cDim, fmt.Sprintf("%3d", i+1))
		if c, ok := medal[i+1]; ok {
			rank = bold(paint(c, fmt.Sprintf("%3d", i+1)))
		}
		dot := paint(cGreen, "●")
		nameC := nameColor(r.UserID)
		if !r.Online {
			dot, nameC = paint(cLine, "●"), cDim
		}
		nb := bits.OnesCount(uint(r.JohtoBadges&0xff)) + bits.OnesCount(uint(r.KantoBadges&0xff))
		left := rank + " " + dot + " " + paint(nameC, fit(m.name(r.UserID), 15))
		right := bold(paint(cFg, fmt.Sprintf("%4d", r.TrainerScore))) + " " + paint(tierColor(r.Grade), fmt.Sprintf("%-2s", r.Grade)) + "  " + paint(cGold, fmt.Sprintf("◆%-2d", nb))
		line := spread(left, right, w)
		if r.UserID == m.me.ID {
			line = bgSeq(cSelf) + strings.ReplaceAll(line, "\x1b[49m", bgSeq(cSelf)) + "\x1b[49m"
		}
		out = append(out, line)
	}
	return out
}

var feedIcons = map[string][2]string{
	"CAUGHT": {"◓", cRed}, "SEEN": {"○", cDim}, "BADGE": {"●", cGold}, "ACHIEVEMENT": {"★", cGold}, "TITLE": {"▲", cViolet},
	"LEVEL": {"▴", cGreen}, "HALL_OF_FAME": {"♛", cGold}, "LINK_WIN": {"⚔", cGreen}, "LINK_LOSS": {"⚔", cRed},
}

func (m *model) activityLine(e ScoreEvent) string {
	icon := paint(cDim, "·")
	if i, ok := feedIcons[e.Type]; ok {
		icon = paint(i[1], i[0])
	}
	who := paint(nameColor(e.User), m.name(e.User))
	what := activityText(e, m.name)
	if e.User == m.me.ID {
		who = bold(paint(cGold, "You"))
		what = strings.Replace(what, "is now", "are now", 1)
	}
	line := icon + " " + who + " " + paint(cText, what)
	if e.Points > 0 {
		line += " " + paint(cGold, fmt.Sprintf("+%d", e.Points))
	}
	return line + " " + paint(cDim, ago(e.At))
}

func (m *model) activityPanel(w int) []string {
	var out []string
	for _, e := range m.activity {
		out = append(out, strings.Split(ansi.Wordwrap(m.activityLine(e), w, " "), "\n")...)
	}
	return out
}

func (m *model) chatPanel(w int) []string {
	var lines []string
	handle := "@" + strings.ToLower(strings.ReplaceAll(m.name(m.me.ID), " ", ""))
	for _, c := range m.chat {
		t := paint(cDim, time.UnixMilli(c.At).Format("15:04"))
		who := bold(paint(nameColor(c.User), m.name(c.User)))
		text := paint(cText, c.Text)
		switch c.Kind {
		case "LOCAL", "HELP":
			who, text = paint(cDim, "›"), paint(cDim, c.Text)
		case "SYSTEM", "ADMIN":
			who = paint(cViolet, "system")
		}
		line := t + " " + who + " " + text
		if strings.Contains(strings.ToLower(c.Text), handle) {
			line = t + " " + who + " " + bold(paint(cGold, c.Text))
		}
		lines = append(lines, strings.Split(ansi.Wordwrap(line, w, " "), "\n")...)
	}
	room := m.ph - 3
	if len(lines) > room {
		lines = lines[len(lines)-room:]
	}
	if len(lines) == 0 {
		lines = append(lines, paint(cDim, "No messages yet."))
	}
	if !m.typing {
		lines = append(lines, "", keycap("m")+paint(cDim, " say something"))
	}
	return lines
}

func (m *model) linkPanel(w int) []string {
	l := m.link
	ready := func(key, label, kind string) string {
		if l.Ready == kind {
			return keycap(key) + " " + pill("✓ "+label, cInk, cGreen)
		}
		return keycap(key) + " " + paint(cText, " "+label+" ")
	}
	out := []string{}
	if l.Session != nil {
		out = append(out, pill(bold("⚡ LINKED"), cInk, cGold)+"  "+bold(paint(cFg, m.name(l.Session.Peer)))+paint(cDim, " · "+strings.ToLower(l.Session.Kind)),
			keycap("u")+paint(cDim, " unplug"), "")
	}
	out = append(out, section("Ready for", w), ready("t", "Trade", "TRADE")+"   "+ready("b", "Battle", "BATTLE"), "")
	if o := l.Outgoing; o != nil {
		out = append(out, paint(cGold, "◷ Waiting for "+m.name(o.To)+" to answer…"), "")
	}
	out = append(out, section("Lobby", w))
	others := m.lobbyOthers()
	if len(others) == 0 {
		out = append(out, paint(cDim, "Nobody is waiting"))
	}
	for i, o := range others {
		line := paint(nameColor(o.UserID), fit(m.name(o.UserID), 16)) + paint(cText, strings.ToLower(o.Kind))
		if i == m.lobbySel {
			out = append(out, spread(paint(cCyan, "› ")+line, keycap("c")+paint(cDim, " challenge"), w))
		} else {
			out = append(out, "  "+line)
		}
	}
	out = append(out, "", section("Live now", w))
	if len(l.Links) == 0 {
		out = append(out, paint(cDim, "Nobody is linked"))
	}
	for _, p := range l.Links {
		out = append(out, paint(nameColor(p.A), m.name(p.A))+paint(cDim, " × ")+paint(nameColor(p.B), m.name(p.B))+"  "+paint(cDim, strings.ToLower(p.Kind)))
	}
	return append(out, "", keycap("j")+keycap("k")+paint(cDim, " pick"))
}

func ago(at int64) string {
	d := time.Since(time.UnixMilli(at))
	switch {
	case d < time.Minute:
		return "now"
	case d < time.Hour:
		return fmt.Sprintf("%dm", int(d.Minutes()))
	case d < 24*time.Hour:
		return fmt.Sprintf("%dh", int(d.Hours()))
	}
	return fmt.Sprintf("%dd", int(d.Hours()/24))
}
