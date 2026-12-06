package main

import (
	"encoding/json"
	"fmt"
	"image"
	"net/url"
	"slices"
	"strings"
	"time"

	tea "charm.land/bubbletea/v2"
)

const (
	gbW, gbH   = 160, 72 // the Game Boy screen in cells
	sideMin    = 34      // narrowest panel column worth showing beside the screen
	minRows    = 24      // a third of full size: below that the game's text can't be read
	panelCount = 5
)

var panelNames = [panelCount]string{"Run", "Scores", "Activity", "Chat", "Link"}

type model struct {
	c    *Client
	live *Live
	me   Me
	cfg  Config

	w, h          int
	sw, sh        int    // the screen in cells this frame (size())
	pixels        string // -pixels: auto, half, sextant
	sextant       bool   // this frame draws 2x3 pixels a cell
	bare          bool   // the screen has no border: the rows it gives back make the picture a whole 48
	ph            int    // panel rows inside its border
	spots         int    // counts spotsMsg, so the cached picture knows its name tags moved
	frame         *image.RGBA
	picture       []string // frame drawn for picKey; drawn again when any of it changes
	picKey        picKey
	aspect        float64 // cell height / width (-aspect, else measured)
	fixedAspect   bool
	ghosts, radar []Spot
	screen        screenMsg // why there is no picture (code != 0)
	game          MyGame
	pick          int

	names    map[string]string
	species  []string
	rows     []ScoreRow
	activity []ScoreEvent
	chat     []ChatMessage
	link     LinkState

	panel      int
	showPanels bool // small terminals: the panel in place of the screen
	typing     bool
	draft      []rune
	lobbySel   int
	confirm    bool // "Reset the Game Boy?" asked

	note      string // a card: gift, achievement, wave, an error
	noteUntil time.Time
	god       string
	godUntil  time.Time

	holds      holds
	held       map[string]bool // what is down on the server
	releases   bool            // the terminal reports key releases (Kitty keyboard protocol)
	ticking    bool
	lastActive time.Time
	fast       bool
}

func newModel(c *Client, me Me, hold time.Duration) *model {
	return &model{c: c, live: newLive(c), me: me, names: map[string]string{}, holds: newHolds(hold),
		held: map[string]bool{}, screen: screenMsg{-1, "Connecting…"}}
}

// Loading.

type loadedMsg struct {
	what string
	v    any
	err  error
}
type actedMsg struct {
	then string // what to load again
	err  error
	v    any
}
type clockMsg time.Time
type holdTickMsg time.Time

func (m *model) get(what, path string, out any) tea.Cmd {
	return func() tea.Msg {
		_, err := m.c.Do("GET", path, nil, out)
		return loadedMsg{what, out, err}
	}
}

func (m *model) act(method, path string, body any, then string, out any) tea.Cmd {
	return func() tea.Msg {
		_, err := m.c.Do(method, path, body, out)
		return actedMsg{then, err, out}
	}
}

func (m *model) reload(what string) tea.Cmd {
	switch what {
	case "rows":
		return m.get("rows", "/api/v1/scoreboard", &[]ScoreRow{})
	case "activity":
		return m.get("activity", "/api/v1/activity?limit=40", &[]ScoreEvent{})
	case "chat":
		return m.get("chat", "/api/v1/chat/messages?limit=60", &[]ChatMessage{})
	case "link":
		return m.get("link", "/api/v1/link", &LinkState{})
	case "names":
		return m.get("names", "/api/v1/players/names", &map[string]string{})
	case "game":
		return m.get("game", "/api/v1/me/game", &MyGame{})
	}
	return nil
}

func clock() tea.Cmd {
	return tea.Tick(time.Second, func(t time.Time) tea.Msg { return clockMsg(t) })
}

func (m *model) Init() tea.Cmd {
	return tea.Batch(clock(), m.get("config", "/api/v1/public/config", &Config{}),
		m.get("words", "/api/v1/notes/words", &struct {
			Words map[string][]string `json:"words"`
		}{}),
		m.reload("names"), m.reload("game"), m.reload("rows"), m.reload("activity"), m.reload("chat"), m.reload("link"))
}

func (m *model) admin() bool { return slices.Contains(m.me.Roles, "ADMIN") }

func (m *model) say(format string, a ...any) {
	m.note, m.noteUntil = fmt.Sprintf(format, a...), time.Now().Add(6*time.Second)
}

// Update.

func (m *model) Update(msg tea.Msg) (tea.Model, tea.Cmd) {
	switch msg := msg.(type) {
	case tea.WindowSizeMsg:
		m.w, m.h = msg.Width, msg.Height
		if !m.fixedAspect {
			m.aspect = cellAspect()
		}
	case tea.KeyboardEnhancementsMsg:
		m.releases = msg.SupportsEventTypes()
	case clockMsg:
		return m, clock()
	case frameMsg:
		m.live.pending.Store(false)
		m.frame = m.live.frame.Load()
	case spotsMsg:
		m.ghosts, m.radar = msg.ghosts, msg.radar
		m.spots++
	case screenMsg:
		m.screen = msg
		if msg.code == 4409 {
			return m, m.reload("game")
		}
	case loadedMsg:
		return m, m.loaded(msg)
	case actedMsg:
		if msg.err != nil {
			m.say("%v", msg.err)
		}
		return m, m.acted(msg)
	case eventsOpenMsg:
		return m, tea.Batch(m.reload("rows"), m.reload("activity"), m.reload("chat"), m.reload("link"))
	case eventMsg:
		return m, m.event(msg)
	case holdTickMsg:
		for _, b := range m.holds.expired(time.Time(msg)) {
			m.up(b)
		}
		if m.holds.any() {
			return m, holdTick()
		}
		m.ticking = false
	case tea.KeyReleaseMsg:
		if b, ok := buttons[msg.String()]; ok && m.releases {
			m.up(b)
		}
	case tea.KeyPressMsg:
		return m, m.key(msg)
	}
	return m, nil
}

func holdTick() tea.Cmd {
	return tea.Tick(30*time.Millisecond, func(t time.Time) tea.Msg { return holdTickMsg(t) })
}

func (m *model) loaded(msg loadedMsg) tea.Cmd {
	if msg.err != nil {
		return nil // panels keep what they had; the events socket brings it back
	}
	switch v := msg.v.(type) {
	case *Config:
		m.cfg = *v
	case *struct {
		Words map[string][]string `json:"words"`
	}:
		m.species = v.Words["Pokémon"]
	case *map[string]string:
		m.names = *v
	case *MyGame:
		m.game = *v
		m.fast = v.Speed != nil && *v.Speed > 1
	case *[]ScoreRow:
		m.rows = *v
	case *[]ScoreEvent:
		m.activity = *v
	case *[]ChatMessage:
		m.chat = nil
		for i := len(*v) - 1; i >= 0; i-- { // newest first from the server
			m.addChat((*v)[i])
		}
	case *LinkState:
		m.link = *v
	}
	return nil
}

func (m *model) acted(msg actedMsg) tea.Cmd {
	switch msg.then {
	case "picked":
		if msg.err == nil {
			go m.live.openScreen()
		}
		return m.reload("game")
	case "reply":
		if r, ok := msg.v.(*struct{ Reply string }); ok && msg.err == nil && r.Reply != "" {
			m.addChat(ChatMessage{Name: "", Text: r.Reply, Kind: "LOCAL", At: time.Now().UnixMilli()})
		}
		return nil
	case "":
		return nil
	}
	return m.reload(msg.then)
}

func (m *model) addChat(c ChatMessage) {
	if (c.Kind == "SYSTEM" || c.Kind == "ADMIN") && !m.admin() {
		return
	}
	m.chat = append(m.chat, c)
	if len(m.chat) > 200 {
		m.chat = m.chat[len(m.chat)-200:]
	}
}

func (m *model) event(e eventMsg) tea.Cmd {
	var who struct {
		User     string `json:"user"`
		From     string `json:"from"`
		Name     string `json:"name"`
		Text     string `json:"text"`
		Points   int    `json:"points"`
		Quantity int    `json:"quantity"`
	}
	_ = json.Unmarshal(e.Data, &who)
	mine := who.User == m.me.ID
	switch e.Type {
	case "SCOREBOARD_CHANGED":
		var rows []ScoreRow
		if json.Unmarshal(e.Data, &rows) == nil {
			m.rows = rows
		}
	case "PROGRESS":
		var ev ScoreEvent
		if json.Unmarshal(e.Data, &ev) == nil {
			m.activity = append([]ScoreEvent{ev}, m.activity...)
			if len(m.activity) > 60 {
				m.activity = m.activity[:60]
			}
			if ev.User == m.me.ID && ev.Type != "SEEN" {
				m.say("★ You %s", activityText(ev, m.name))
			}
		}
	case "CHAT_MESSAGE":
		var c ChatMessage
		if json.Unmarshal(e.Data, &c) == nil {
			m.addChat(c)
		}
	case "LOBBY_CHANGED", "LINK_CHALLENGE", "LINK_SESSION":
		return m.reload("link")
	case "MYSTERY_GIFT":
		if mine {
			m.say("★ Mystery Gift! %s ×%d is in your PC. Save to keep it.", who.Name, max(who.Quantity, 1))
		}
	case "ACHIEVEMENT_UNLOCKED":
		if mine {
			m.say("★ Achievement: %s  +%d", who.Name, who.Points)
		}
	case "GOD_MESSAGE":
		m.god, m.godUntil = who.Text, time.Now().Add(8*time.Second)
	case "WAVE":
		if mine {
			m.say("👋 %s waves at you", m.name(who.From))
		}
	}
	return nil
}

// Keys.

func (m *model) key(k tea.KeyPressMsg) tea.Cmd {
	s := k.String()
	if s == "ctrl+c" {
		m.releaseAll()
		return tea.Quit
	}
	if m.confirm {
		m.confirm = false
		if s == "y" {
			return m.act("POST", "/api/v1/me/reset", nil, "", nil)
		}
		return nil
	}
	if m.typing {
		return m.typeKey(k)
	}
	switch m.screen.code {
	case 4409: // pick a game
		switch s {
		case "up", "k":
			m.pick = max(m.pick-1, 0)
		case "down", "j":
			m.pick = min(m.pick+1, len(m.game.Available)-1)
		case "enter":
			if m.pick < len(m.game.Available) {
				return m.act("PUT", "/api/v1/me/game", map[string]string{"cartridgeId": m.game.Available[m.pick].ID}, "picked", nil)
			}
		case "q":
			return tea.Quit
		}
		return nil
	case 4408, 4401: // paused while away / signed out
		switch s {
		case "enter":
			m.screen = screenMsg{-1, "Waking your Game Boy…"}
			go m.live.openScreen()
		case "q":
			return tea.Quit
		}
		return nil
	}
	if in := m.link.Incoming; in != nil {
		switch s {
		case "a":
			return m.act("POST", "/api/v1/link/challenges/accept", nil, "link", nil)
		case "d":
			return m.act("POST", "/api/v1/link/challenges/decline", nil, "link", nil)
		}
	}
	if b, ok := buttons[s]; ok && (!m.showPanels || m.wide()) {
		return m.press(b, k.IsRepeat)
	}
	switch s {
	case "space":
		if m.cfg.Fast > 1 {
			m.fast = !m.fast
			speed := 1.0
			if m.fast {
				speed = m.cfg.Fast
			}
			return m.act("PUT", "/api/v1/me/speed", map[string]float64{"speed": speed}, "", nil)
		}
	case "m":
		m.releaseAll()
		m.typing, m.draft = true, nil
		if m.wide() {
			m.panel = 3
		}
	case "1", "2", "3", "4", "5":
		m.panel = int(s[0] - '1')
	case "p", "esc":
		if !m.wide() {
			m.showPanels = s == "p" && !m.showPanels
		}
	case "tab":
		m.panel = (m.panel + 1) % panelCount
	case "w":
		return m.wave()
	case "ctrl+r":
		m.confirm = true
	}
	if m.panel == 4 {
		return m.linkKey(s)
	}
	return nil
}

func (m *model) press(b string, repeat bool) tea.Cmd {
	if time.Since(m.lastActive) > time.Minute {
		m.lastActive = time.Now()
		m.live.Input("active")
	}
	if m.releases {
		if !repeat {
			m.down(b)
		}
		return nil
	}
	if m.holds.press(b, time.Now()) {
		m.down(b)
	}
	if !m.ticking {
		m.ticking = true
		return holdTick()
	}
	return nil
}

func (m *model) down(b string) {
	if !m.held[b] {
		m.held[b] = true
		m.live.Input("down " + b)
	}
}

func (m *model) up(b string) {
	if m.held[b] {
		delete(m.held, b)
		m.live.Input("up " + b)
	}
}

func (m *model) releaseAll() {
	for b := range m.held {
		m.up(b)
	}
	m.holds.until = map[string]time.Time{}
}

func (m *model) typeKey(k tea.KeyPressMsg) tea.Cmd {
	switch k.String() {
	case "esc":
		m.typing = false
	case "enter":
		text := strings.TrimSpace(string(m.draft))
		m.typing, m.draft = false, nil
		return m.send(text)
	case "backspace":
		if len(m.draft) > 0 {
			m.draft = m.draft[:len(m.draft)-1]
		}
	case "tab":
		m.draft = []rune(completeMention(string(m.draft), m.handles()))
	default:
		if k.Text != "" && (m.cfg.ChatMaxLength == 0 || len(m.draft) < m.cfg.ChatMaxLength) {
			m.draft = append(m.draft, []rune(k.Text)...)
		}
	}
	return nil
}

func (m *model) send(text string) tea.Cmd {
	switch {
	case text == "":
		return nil
	case strings.HasPrefix(text, "/pray "):
		return m.act("POST", "/api/v1/me/prayers", map[string]string{"text": strings.TrimSpace(text[6:])}, "", nil)
	case strings.HasPrefix(text, "/"):
		return m.act("POST", "/api/v1/chat/commands", map[string]string{"text": text}, "reply", &struct{ Reply string }{})
	}
	return m.act("POST", "/api/v1/chat/messages", map[string]string{"text": text}, "", nil)
}

func (m *model) linkKey(s string) tea.Cmd {
	others := m.lobbyOthers()
	switch s {
	case "t", "b":
		kind := map[string]string{"t": "TRADE", "b": "BATTLE"}[s]
		var body map[string]any
		if m.link.Ready == kind {
			body = map[string]any{"kind": nil}
		} else {
			body = map[string]any{"kind": kind}
		}
		return m.act("PUT", "/api/v1/link/ready", body, "link", nil)
	case "j", "]":
		m.lobbySel = min(m.lobbySel+1, max(len(others)-1, 0))
	case "k", "[":
		m.lobbySel = max(m.lobbySel-1, 0)
	case "c":
		if m.lobbySel < len(others) {
			o := others[m.lobbySel]
			return m.act("POST", "/api/v1/link/challenges", map[string]string{"userId": o.UserID, "kind": o.Kind}, "link", nil)
		}
	case "u":
		if m.link.Session != nil {
			return m.act("DELETE", "/api/v1/link/session", nil, "link", nil)
		}
	}
	return nil
}

func (m *model) wave() tea.Cmd {
	if len(m.ghosts) < 2 {
		return nil
	}
	me, best, dist := m.ghosts[0], "", 1<<30
	for _, g := range m.ghosts[1:] {
		if d := max(abs(g.X-me.X), abs(g.Y-me.Y)); d <= 48 && d < dist { // 3 steps of 16 px
			best, dist = g.User, d
		}
	}
	if best == "" {
		m.say("Nobody close enough to wave at")
		return nil
	}
	return m.act("POST", "/api/v1/wave/"+url.PathEscape(best), nil, "", nil)
}

// Names.

func (m *model) name(id string) string {
	if n := m.names[id]; n != "" {
		return n
	}
	if i := strings.IndexByte(id, '@'); i > 0 {
		return id[:i]
	}
	return id
}

// handles: what @mentions match, the shown name without spaces.
func (m *model) handles() []string {
	var out []string
	for _, r := range m.rows {
		out = append(out, strings.ReplaceAll(m.name(r.UserID), " ", ""))
	}
	return out
}

func completeMention(draft string, handles []string) string {
	at := strings.LastIndexByte(draft, '@')
	if at < 0 || strings.ContainsRune(draft[at:], ' ') {
		return draft
	}
	prefix := strings.ToLower(draft[at+1:])
	for _, h := range handles {
		if strings.HasPrefix(strings.ToLower(h), prefix) {
			return draft[:at+1] + h + " "
		}
	}
	return draft
}

func activityText(e ScoreEvent, name func(string) string) string {
	switch e.Type {
	case "BADGE":
		return "earned the " + e.Detail + " Badge"
	case "CAUGHT":
		return "caught " + e.Detail
	case "SEEN":
		return "saw " + e.Detail
	case "LEVEL":
		return "reached Lv. " + e.Detail
	case "HALL_OF_FAME":
		return "entered the Hall of Fame"
	case "ACHIEVEMENT":
		return "unlocked " + e.Detail
	case "TITLE":
		return "is now " + e.Detail
	case "LINK_WIN":
		if e.Detail != "" {
			return "beat " + name(e.Detail) + " in a link battle"
		}
		return "won a link battle"
	case "LINK_LOSS":
		if e.Detail != "" {
			return "lost a link battle against " + name(e.Detail)
		}
		return "lost a link battle"
	}
	return strings.ToLower(e.Type)
}

func (m *model) lobbyOthers() []struct {
	UserID string `json:"userId"`
	Kind   string `json:"kind"`
} {
	var out []struct {
		UserID string `json:"userId"`
		Kind   string `json:"kind"`
	}
	for _, r := range m.link.Lobby {
		if r.UserID != m.me.ID {
			out = append(out, r)
		}
	}
	return out
}

func abs(n int) int {
	if n < 0 {
		return -n
	}
	return n
}

// picKey: what the drawn picture depends on.
type picKey struct {
	frame   *image.RGBA
	w, h    int
	sextant bool
	spots   int
}
