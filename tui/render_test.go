package main

import (
	"image"
	"image/color"
	"strings"
	"testing"
)

func TestHalfBlocks(t *testing.T) {
	img := image.NewRGBA(image.Rect(0, 0, 3, 4))
	red, blue := color.RGBA{255, 0, 0, 255}, color.RGBA{0, 0, 255, 255}
	for x := range 3 {
		img.Set(x, 0, red)
		img.Set(x, 1, blue)
		img.Set(x, 2, blue)
		img.Set(x, 3, blue)
	}
	out := halfBlocks(img, nil)
	lines := strings.Split(out, "\n")
	if len(lines) != 2 {
		t.Fatalf("rows = %d, want 2", len(lines))
	}
	// one colour code for a row of the same colours, then three blocks
	if want := "\x1b[38;2;255;0;0m\x1b[48;2;0;0;255m▀▀▀\x1b[0m"; lines[0] != want {
		t.Errorf("row 0 = %q, want %q", lines[0], want)
	}
	if strings.Count(lines[1], "\x1b[38") != 1 {
		t.Errorf("row 1 repeats its colour: %q", lines[1])
	}

	tagged := halfBlocks(img, []tag{{row: 0, col: 1, text: "AB", fg: red}})
	if !strings.Contains(tagged, "A") || !strings.Contains(tagged, "B") || strings.Count(strings.Split(tagged, "\n")[0], "▀") != 1 {
		t.Errorf("tag not written over the picture: %q", tagged)
	}
	// a tag past the edge is cut, not wrapped
	if cut := halfBlocks(img, []tag{{row: 0, col: 2, text: "XYZ", fg: red}}); strings.Contains(cut, "Y") {
		t.Errorf("tag ran past the edge: %q", cut)
	}
}

func TestResize(t *testing.T) {
	img := image.NewRGBA(image.Rect(0, 0, 4, 4))
	for y := range 4 {
		for x := range 4 {
			if x < 2 {
				img.Set(x, y, color.RGBA{200, 0, 0, 255})
			} else {
				img.Set(x, y, color.RGBA{0, 0, 100, 255})
			}
		}
	}
	if resize(img, 4, 4, true) != img {
		t.Error("same size should be the picture as is")
	}
	if got := resize(img, 2, 2, true).RGBAAt(0, 1); got != (color.RGBA{200, 0, 0, 255}) {
		t.Errorf("left = %v", got)
	}
	if got := resize(img, 1, 1, true).RGBAAt(0, 0); got != (color.RGBA{100, 0, 50, 255}) {
		t.Errorf("average = %v, want {100 0 50}", got)
	}
	// nearest keeps only the picture's own colours, in an even pattern: 4 -> 6 doubles every other pixel
	n := resize(img, 6, 4, false)
	for x, want := range []uint8{200, 200, 200, 0, 0, 0} {
		if got := n.RGBAAt(x, 0).R; got != want {
			t.Errorf("nearest x=%d red = %d, want %d", x, got, want)
		}
	}
}

// shows decodes a sextant cell back to its six pixels.
func shows(r rune, fg, bg color.RGBA) [6]color.RGBA {
	bits := 0
	switch r {
	case ' ':
	case '█':
		bits = 63
	case '▌':
		bits = 21
	case '▐':
		bits = 42
	default:
		bits = int(r-0x1FB00) + 1
		if bits >= 21 {
			bits++
		}
		if bits >= 42 {
			bits++
		}
	}
	var out [6]color.RGBA
	for i := range 6 {
		out[i] = bg
		if bits&(1<<i) != 0 {
			out[i] = fg
		}
	}
	return out
}

func TestSextant(t *testing.T) {
	k, w, g := color.RGBA{0, 0, 0, 255}, color.RGBA{255, 255, 255, 255}, color.RGBA{40, 40, 40, 255}
	cells := [][6]color.RGBA{
		{w, w, w, w, w, w}, {k, w, w, w, w, w}, {k, w, k, w, k, w}, {w, k, w, k, w, k},
		{w, w, w, w, k, k}, {k, k, k, k, k, w}, {w, k, k, w, w, k},
	}
	for _, px := range cells {
		if r, fg, bg := sextant(px); shows(r, fg, bg) != px {
			t.Errorf("%v shows as %v (%U)", px, shows(r, fg, bg), r)
		}
	}
	// a third colour takes the nearer of the two
	r, fg, bg := sextant([6]color.RGBA{k, w, g, w, w, w})
	if want := ([6]color.RGBA{k, w, k, w, w, w}); shows(r, fg, bg) != want {
		t.Errorf("third colour: shows %v, want %v", shows(r, fg, bg), want)
	}
	// every two-colour pattern maps to a sextant (or a half/full block), never past U+1FB3B
	for bits := range 64 {
		var px [6]color.RGBA
		for i := range 6 {
			px[i] = w
			if bits&(1<<i) != 0 {
				px[i] = k
			}
		}
		r, fg, bg := sextant(px)
		if r > 0x1FB3B || shows(r, fg, bg) != px {
			t.Errorf("pattern %06b: %U shows %v", bits, r, shows(r, fg, bg))
		}
	}
}

func TestSize(t *testing.T) {
	m := &model{w: 212, h: 51, aspect: 2.35}
	w, h, sextant, bare := m.size()
	// 49 rows left: 48 bare sextant rows (every pixel row), 1.5 pixels a column
	if w != 120 || h != 48 || !sextant || !bare {
		t.Errorf("212x51: %dx%d sextant=%v bare=%v, want 120x48 sextant bare", w, h, sextant, bare)
	}
	m = &model{w: 300, h: 80, aspect: 2}
	if w, h, sextant, _ := m.size(); w != 160 || h != 72 || sextant {
		t.Errorf("300x80: %dx%d sextant=%v, want 160x72 half blocks", w, h, sextant)
	}
}

func BenchmarkSextants(b *testing.B) {
	img := image.NewRGBA(image.Rect(0, 0, gbW, gbH*2))
	for i := range img.Pix {
		img.Pix[i] = uint8(i * 7)
	}
	for b.Loop() {
		sextants(resize(img, 240, 144, false), nil)
	}
}
