package main

import (
	"testing"
	"time"
)

func TestHolds(t *testing.T) {
	h := newHolds(300 * time.Millisecond)
	t0 := time.Unix(0, 0)
	ms := func(n int) time.Time { return t0.Add(time.Duration(n) * time.Millisecond) }

	if !h.press("UP", t0) {
		t.Fatal("first press should go down")
	}
	if got := h.expired(ms(250)); len(got) != 0 {
		t.Fatalf("let go too early: %v", got)
	}
	// key repeat keeps it held, without another "down"
	if h.press("UP", ms(280)) {
		t.Fatal("a repeat sent another down")
	}
	if got := h.expired(ms(350)); len(got) != 0 {
		t.Fatalf("repeat did not keep it held: %v", got)
	}
	// repeats stop: up once the repeat time passes the first hold
	if got := h.expired(ms(410)); len(got) != 1 || got[0] != "UP" || h.any() {
		t.Fatalf("expired = %v, want [UP]", got)
	}
	if !h.press("UP", ms(500)) {
		t.Fatal("a new press after letting go should go down")
	}
}
