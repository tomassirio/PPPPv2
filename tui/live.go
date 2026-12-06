package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"image"
	"image/png"
	"sync"
	"sync/atomic"
	"time"

	tea "charm.land/bubbletea/v2"
	"github.com/coder/websocket"
)

// Messages from the sockets to the model.
type (
	frameMsg  struct{} // a new picture is in Live.frame
	spotsMsg  struct{ ghosts, radar []Spot }
	screenMsg struct {
		code   int    // close code: 4408 away, 4409 no game, 4429 full, 4503 restarting; 0 = open
		reason string // shown while it retries
	}
	eventMsg struct {
		Type string          `json:"type"`
		Data json.RawMessage `json:"data"`
	}
	eventsOpenMsg struct{}
)

// Live keeps the three sockets: /ws/screen (PNG frames + who is around), /ws/input (buttons), /ws/events (live events).
// The screen reconnects by itself except when the server paused the console (away) or there is no game yet: then
// the model calls openScreen again.
type Live struct {
	c      *Client
	send   func(tea.Msg)
	ctx    context.Context
	cancel context.CancelFunc
	input  chan string
	screen sync.Mutex // one screen loop at a time
	// The newest picture. One frameMsg at a time: pictures that come faster than the terminal draws are skipped,
	// not queued (a queue is what made the picture trail behind and stutter).
	frame   atomic.Pointer[image.RGBA]
	pending atomic.Bool
}

func newLive(c *Client) *Live {
	ctx, cancel := context.WithCancel(context.Background())
	return &Live{c: c, ctx: ctx, cancel: cancel, input: make(chan string, 64)}
}

func (l *Live) start(send func(tea.Msg)) {
	l.send = send
	go l.runEvents()
	go l.runInput()
	go l.openScreen()
}

func (l *Live) stop() { l.cancel() }

// Input sends one line on /ws/input ("down A", "up A", "active"); dropped when the socket is backed up.
func (l *Live) Input(line string) {
	select {
	case l.input <- line:
	default:
	}
}

func (l *Live) openScreen() {
	if !l.screen.TryLock() {
		return
	}
	defer l.screen.Unlock()
	for l.ctx.Err() == nil {
		code, reason := l.screenOnce()
		l.send(screenMsg{code, reason})
		if code == 4408 || code == 4409 || code == 4401 {
			return // the player decides: Continue, pick a game, sign in again
		}
		sleep(l.ctx, 3*time.Second)
	}
}

func (l *Live) screenOnce() (int, string) {
	conn, err := l.c.Dial(l.ctx, "/ws/screen")
	if err != nil {
		var apiErr *APIError
		if errors.As(err, &apiErr) && apiErr.Status == 401 {
			return 4401, "Signed out: run pppp login"
		}
		return -1, "Can't reach the server, retrying…"
	}
	defer conn.CloseNow()
	l.send(screenMsg{0, ""})
	for {
		kind, data, err := conn.Read(l.ctx)
		if err != nil {
			status := websocket.CloseStatus(err)
			var ce websocket.CloseError
			reason := "Connection lost, retrying…"
			if errors.As(err, &ce) && ce.Reason != "" {
				reason = ce.Reason + "…"
			}
			return int(status), reason
		}
		if kind == websocket.MessageBinary {
			if img, err := png.Decode(bytes.NewReader(data)); err == nil {
				l.frame.Store(toRGBA(img))
				if !l.pending.Swap(true) {
					l.send(frameMsg{})
				}
			}
			continue
		}
		var spots struct{ Ghosts, Radar []Spot }
		if json.Unmarshal(data, &spots) == nil {
			l.send(spotsMsg{spots.Ghosts, spots.Radar})
		}
	}
}

func (l *Live) runInput() {
	for l.ctx.Err() == nil {
		conn, err := l.c.Dial(l.ctx, "/ws/input")
		if err != nil {
			sleep(l.ctx, 2*time.Second)
			continue
		}
		for err == nil {
			select {
			case line := <-l.input:
				err = conn.Write(l.ctx, websocket.MessageText, []byte(line))
			case <-l.ctx.Done():
				err = l.ctx.Err()
			}
		}
		conn.CloseNow()
	}
}

func (l *Live) runEvents() {
	for l.ctx.Err() == nil {
		conn, err := l.c.Dial(l.ctx, "/ws/events")
		if err != nil {
			sleep(l.ctx, 3*time.Second)
			continue
		}
		l.send(eventsOpenMsg{})
		alive := time.NewTicker(25 * time.Second) // presence: the server drops a socket silent for 90 s
		done := make(chan struct{})
		go func() {
			defer close(done)
			for {
				_, data, err := conn.Read(l.ctx)
				if err != nil {
					return
				}
				var e eventMsg
				if json.Unmarshal(data, &e) == nil {
					l.send(e)
				}
			}
		}()
	loop:
		for {
			select {
			case <-alive.C:
				_ = conn.Write(l.ctx, websocket.MessageText, []byte("alive"))
			case <-done:
				break loop
			case <-l.ctx.Done():
				break loop
			}
		}
		alive.Stop()
		conn.CloseNow()
		sleep(l.ctx, 2*time.Second)
	}
}

func sleep(ctx context.Context, d time.Duration) {
	select {
	case <-time.After(d):
	case <-ctx.Done():
	}
}
