package main

import (
	"os"

	"golang.org/x/sys/unix"
)

// cellAspect: how many times taller than wide a character cell is, from the pixel size the terminal reports
// (TIOCGWINSZ; tmux passes it on). 2 when the terminal does not say, or says something odd.
func cellAspect() float64 {
	ws, err := unix.IoctlGetWinsize(int(os.Stdout.Fd()), unix.TIOCGWINSZ)
	if err != nil || ws.Xpixel == 0 || ws.Ypixel == 0 || ws.Col == 0 || ws.Row == 0 {
		return 2
	}
	r := (float64(ws.Ypixel) / float64(ws.Row)) / (float64(ws.Xpixel) / float64(ws.Col))
	if r < 1.2 || r > 3.5 {
		return 2
	}
	return r
}
