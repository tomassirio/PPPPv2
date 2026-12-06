package main

import "time"

// Game Boy buttons by key (Key.String()), sent over /ws/input as "down A" / "up A" (dev.pppp.emulator.Button).
var buttons = map[string]string{
	"up": "UP", "down": "DOWN", "left": "LEFT", "right": "RIGHT",
	"z": "A", "x": "B", "enter": "START", "backspace": "SELECT",
}

// holds keeps buttons down for terminals that never say when a key comes up (no Kitty keyboard protocol): a press
// holds its button for `first` (long enough to reach the terminal's key repeat), each repeat for `repeat` more, and
// the button lets go once that runs out. Terminals that report releases use down/up as they come instead.
type holds struct {
	first, repeat time.Duration
	until         map[string]time.Time
}

func newHolds(first time.Duration) holds {
	return holds{first: first, repeat: 120 * time.Millisecond, until: map[string]time.Time{}}
}

// press reports whether the button just went down (and needs a "down").
func (h holds) press(button string, now time.Time) bool {
	_, held := h.until[button]
	d := h.repeat
	if !held {
		d = h.first
	}
	if cur := h.until[button]; now.Add(d).After(cur) {
		h.until[button] = now.Add(d)
	}
	return !held
}

// expired lets go of the buttons whose time ran out and returns them (each needs an "up").
func (h holds) expired(now time.Time) []string {
	var out []string
	for b, t := range h.until {
		if !now.Before(t) {
			out = append(out, b)
			delete(h.until, b)
		}
	}
	return out
}

func (h holds) any() bool { return len(h.until) > 0 }
