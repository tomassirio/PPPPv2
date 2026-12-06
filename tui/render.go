package main

import (
	"image"
	"image/color"
	"strconv"
)

// A tag is text written over the picture at a cell: a name over a Pib's head.
type tag struct {
	row, col int
	text     string
	fg       color.RGBA
}

var tagBg = color.RGBA{14, 16, 19, 255}

// cells writes rows of cells with 24-bit colours, sending a colour code only when it changes from the cell before.
type cells struct {
	buf    []byte
	fg, bg color.RGBA
	fresh  bool
}

func (c *cells) rgb(prefix string, k color.RGBA) {
	c.buf = append(c.buf, prefix...)
	c.buf = strconv.AppendInt(c.buf, int64(k.R), 10)
	c.buf = append(c.buf, ';')
	c.buf = strconv.AppendInt(c.buf, int64(k.G), 10)
	c.buf = append(c.buf, ';')
	c.buf = strconv.AppendInt(c.buf, int64(k.B), 10)
	c.buf = append(c.buf, 'm')
}

func (c *cells) cell(r rune, fg, bg color.RGBA) {
	if c.fresh || fg != c.fg {
		c.rgb("\x1b[38;2;", fg)
	}
	if c.fresh || bg != c.bg {
		c.rgb("\x1b[48;2;", bg)
	}
	c.fg, c.bg, c.fresh = fg, bg, false
	c.buf = append(c.buf, string(r)...)
}

func (c *cells) endRow(last bool) {
	c.buf = append(c.buf, "\x1b[0m"...)
	if !last {
		c.buf = append(c.buf, '\n')
	}
	c.fresh = true
}

// tagged: the tag characters by cell.
func tagged(tags []tag, cols, rows int) map[[2]int]tagCell {
	over := make(map[[2]int]tagCell)
	for _, t := range tags {
		for i, r := range []rune(t.text) {
			if c := t.col + i; t.row >= 0 && t.row < rows && c >= 0 && c < cols {
				over[[2]int{t.row, c}] = tagCell{r, t.fg}
			}
		}
	}
	return over
}

type tagCell struct {
	r  rune
	fg color.RGBA
}

// halfBlocks draws a picture with "▀": each cell is one pixel wide and two tall, the upper pixel as the text colour
// and the lower as the background, so every colour is kept.
func halfBlocks(img *image.RGBA, tags []tag) string {
	b := img.Bounds()
	cols, rows := b.Dx(), (b.Dy()+1)/2
	over := tagged(tags, cols, rows)
	c := cells{buf: make([]byte, 0, rows*cols*20), fresh: true}
	for row := range rows {
		for x := range cols {
			if t, ok := over[[2]int{row, x}]; ok {
				c.cell(t.r, t.fg, tagBg)
				continue
			}
			top := img.RGBAAt(b.Min.X+x, b.Min.Y+row*2)
			bot := top
			if row*2+1 < b.Dy() {
				bot = img.RGBAAt(b.Min.X+x, b.Min.Y+row*2+1)
			}
			c.cell('▀', top, bot)
		}
		c.endRow(row == rows-1)
	}
	return string(c.buf)
}

// sextants draws a picture with the sextant characters (U+1FB00..1FB3B): each cell is 2 pixels wide and 3 tall, in
// two colours, the cell's two commonest (any other pixel takes the nearer of them). Three pixel rows a line keeps a
// short window sharp. The picture is (2*cols) x (3*rows).
func sextants(img *image.RGBA, tags []tag) string {
	b := img.Bounds()
	cols, rows := b.Dx()/2, b.Dy()/3
	over := tagged(tags, cols, rows)
	c := cells{buf: make([]byte, 0, rows*cols*22), fresh: true}
	var px [6]color.RGBA
	for row := range rows {
		for col := range cols {
			if t, ok := over[[2]int{row, col}]; ok {
				c.cell(t.r, t.fg, tagBg)
				continue
			}
			for i := range 6 {
				px[i] = img.RGBAAt(b.Min.X+col*2+i%2, b.Min.Y+row*3+i/2)
			}
			r, fg, bg := sextant(px)
			if r == ' ' && !c.fresh {
				fg = c.fg // a blank cell needs no text colour: keep the last one, no code sent
			}
			c.cell(r, fg, bg)
		}
		c.endRow(row == rows-1)
	}
	return string(c.buf)
}

// sextant picks a cell's character and its two colours (text colour for the set pixels, background for the rest)
// from its six pixels, left to right, top to bottom.
func sextant(px [6]color.RGBA) (rune, color.RGBA, color.RGBA) {
	// the two commonest colours (the first seen wins a tie)
	var cols [6]color.RGBA
	var counts [6]int
	n := 0
	for _, p := range px {
		i := 0
		for i < n && cols[i] != p {
			i++
		}
		if i == n {
			cols[n] = p
			n++
		}
		counts[i]++
	}
	a, b := 0, -1
	for i := 1; i < n; i++ {
		if counts[i] > counts[a] {
			a, b = i, a
		} else if b < 0 || counts[i] > counts[b] {
			b = i
		}
	}
	bg := cols[a]
	if b < 0 {
		return ' ', bg, bg
	}
	fg := cols[b]
	bits := 0
	for i, p := range px {
		if dist(p, fg) < dist(p, bg) {
			bits |= 1 << i
		}
	}
	switch bits {
	case 0:
		return ' ', fg, bg
	case 63:
		return '█', fg, bg
	case 21:
		return '▌', fg, bg
	case 42:
		return '▐', fg, bg
	}
	code := 0x1FB00 + bits - 1
	if bits > 42 {
		code -= 2
	} else if bits > 21 {
		code--
	}
	return rune(code), fg, bg
}

func dist(a, b color.RGBA) int {
	dr, dg, db := int(a.R)-int(b.R), int(a.G)-int(b.G), int(a.B)-int(b.B)
	return dr*dr + dg*dg + db*db
}

// toRGBA: the picture as RGBA (decoded PNGs are paletted), once per frame, so drawing reads pixels directly.
func toRGBA(src image.Image) *image.RGBA {
	if r, ok := src.(*image.RGBA); ok {
		return r
	}
	b := src.Bounds()
	dst := image.NewRGBA(image.Rect(0, 0, b.Dx(), b.Dy()))
	for y := range b.Dy() {
		for x := range b.Dx() {
			dst.SetRGBA(x, y, rgba(src.At(b.Min.X+x, b.Min.Y+y)))
		}
	}
	return dst
}

func rgba(c color.Color) color.RGBA {
	r, g, b, _ := c.RGBA()
	return color.RGBA{uint8(r >> 8), uint8(g >> 8), uint8(b >> 8), 255}
}

// resize scales a picture to w x h. Nearest pixel keeps the Game Boy's own colours (what sextants need: a colour
// averaged between two turns into speckle); smooth averages each output pixel's share of the input instead.
func resize(src *image.RGBA, w, h int, smooth bool) *image.RGBA {
	b := src.Bounds()
	if b.Dx() == w && b.Dy() == h {
		return src
	}
	dst := image.NewRGBA(image.Rect(0, 0, w, h))
	for y := range h {
		y0 := y * b.Dy() / h
		y1 := max((y+1)*b.Dy()/h, y0+1)
		for x := range w {
			if !smooth {
				dst.SetRGBA(x, y, src.RGBAAt(b.Min.X+(2*x+1)*b.Dx()/(2*w), b.Min.Y+(2*y+1)*b.Dy()/(2*h)))
				continue
			}
			x0 := x * b.Dx() / w
			x1 := max((x+1)*b.Dx()/w, x0+1)
			var r, g, bl, n int
			for sy := y0; sy < y1; sy++ {
				for sx := x0; sx < x1; sx++ {
					c := src.RGBAAt(b.Min.X+sx, b.Min.Y+sy)
					r, g, bl, n = r+int(c.R), g+int(c.G), bl+int(c.B), n+1
				}
			}
			dst.SetRGBA(x, y, color.RGBA{uint8(r / n), uint8(g / n), uint8(bl / n), 255})
		}
	}
	return dst
}
