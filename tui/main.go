// pppp: play PPPPv2 in a terminal. `pppp login` signs this terminal in through a browser, `pppp` plays,
// `pppp logout` signs it out. The server is the same one the browser uses: same console, same save.
package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"time"

	tea "charm.land/bubbletea/v2"
)

const defaultServer = "https://pppp-v2.tomassir.io"

var version = "dev" // set by the release build (-X main.version)

type settings struct {
	Server string `json:"server"`
	Token  string `json:"token"`
}

func settingsPath() string {
	dir, err := os.UserConfigDir()
	if err != nil {
		dir = os.TempDir()
	}
	return filepath.Join(dir, "pppp", "config.json")
}

func loadSettings() settings {
	var s settings
	if b, err := os.ReadFile(settingsPath()); err == nil {
		_ = json.Unmarshal(b, &s)
	}
	return s
}

func saveSettings(s settings) error {
	p := settingsPath()
	if err := os.MkdirAll(filepath.Dir(p), 0o700); err != nil {
		return err
	}
	b, _ := json.MarshalIndent(s, "", "  ")
	return os.WriteFile(p, b, 0o600) // the token signs in as the player
}

func main() {
	server := flag.String("server", "", "PPPPv2 server (default: the last one signed in to, else "+defaultServer+")")
	hold := flag.Duration("hold", 300*time.Millisecond, "terminals without key releases: how long a tap holds a button")
	fps := flag.Int("fps", 30, "pictures a second at most (up to 60): a scrolling map rewrites the whole screen each one, more than tmux or a slow terminal keeps up with evenly")
	aspect := flag.Float64("aspect", 0, "how many times taller than wide a character is (0: ask the terminal, else 2); the screen keeps its shape with it")
	pixels := flag.String("pixels", "auto", "how the screen is drawn: half (▀, every colour, needs 76 rows for full size), sextant (2×3 pixels a character, sharp in short windows; the font must have them) or auto")
	flag.Usage = func() {
		fmt.Fprintln(os.Stderr, "usage: pppp [flags] [login|logout|version]")
		flag.PrintDefaults()
	}
	flag.Parse()

	s := loadSettings()
	if *server != "" {
		s.Server = *server
	} else if env := os.Getenv("PPPP_SERVER"); env != "" {
		s.Server = env
	}
	if s.Server == "" {
		s.Server = defaultServer
	}

	var err error
	switch flag.Arg(0) {
	case "login":
		err = login(s)
	case "logout":
		err = logout(s)
	case "version":
		fmt.Println("pppp", version)
	case "":
		if s.Token == "" {
			err = errors.New("not signed in: run pppp login")
			break
		}
		if *pixels != "auto" && *pixels != "half" && *pixels != "sextant" {
			err = errors.New("-pixels: auto, half or sextant")
			break
		}
		err = play(NewClient(s.Server, s.Token), *hold, *pixels, *aspect, *fps)
	default:
		flag.Usage()
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "pppp:", err)
		os.Exit(1)
	}
}

func login(s settings) error {
	c := NewClient(s.Server, "")
	var start struct {
		Code      string `json:"code"`
		Secret    string `json:"secret"`
		ExpiresIn int    `json:"expiresIn"`
	}
	if _, err := c.Do("POST", "/api/v1/public/terminal/codes", nil, &start); err != nil {
		return fmt.Errorf("couldn't reach %s: %w", s.Server, err)
	}
	url := c.Server + "/terminal?code=" + start.Code
	fmt.Printf("\n  Open this page in a browser where you're signed in:\n\n      %s\n\n  and check the code:\n\n      %s\n\n", url, start.Code)
	fmt.Println("  Press Enter to open it here. Waiting for the browser…")
	go func() {
		if _, err := bufio.NewReader(os.Stdin).ReadString('\n'); err == nil {
			openBrowser(url)
		}
	}()

	deadline := time.Now().Add(time.Duration(start.ExpiresIn) * time.Second)
	for time.Now().Before(deadline) {
		time.Sleep(2 * time.Second)
		var got struct {
			Token string `json:"token"`
		}
		status, err := c.Do("POST", "/api/v1/public/terminal/token", map[string]string{"code": start.Code, "secret": start.Secret}, &got)
		var apiErr *APIError
		switch {
		case errors.As(err, &apiErr) && apiErr.Status == http.StatusNotFound:
			return errors.New("the code expired: run pppp login again")
		case err != nil:
			continue // the network blinked; keep polling
		case status == http.StatusOK && got.Token != "":
			s.Token = got.Token
			if err := saveSettings(s); err != nil {
				return err
			}
			var me Me
			if _, err := NewClient(s.Server, s.Token).Do("GET", "/api/v1/me", nil, &me); err != nil || me.ID == "" {
				return errors.New("signed in, but this account can't play yet (not on the allowlist?)")
			}
			fmt.Printf("\n  ✓ Signed in as %s. Run pppp to play.\n", me.Name)
			return nil
		}
	}
	return errors.New("the code expired: run pppp login again")
}

func logout(s settings) error {
	if s.Token != "" {
		_, _ = NewClient(s.Server, s.Token).Do("DELETE", "/api/v1/terminal/token", nil, nil)
	}
	s.Token = ""
	if err := saveSettings(s); err != nil {
		return err
	}
	fmt.Println("Signed out.")
	return nil
}

func openBrowser(url string) {
	cmd := "xdg-open"
	if runtime.GOOS == "darwin" {
		cmd = "open"
	}
	_ = exec.Command(cmd, url).Start()
}

func play(c *Client, hold time.Duration, pixels string, aspect float64, fps int) error {
	var me Me
	status, err := c.Do("GET", "/api/v1/me", nil, &me)
	if err != nil {
		return fmt.Errorf("couldn't reach %s: %w", c.Server, err)
	}
	if status == http.StatusNoContent {
		return errors.New("signed out (the token expired or was revoked): run pppp login")
	}
	m := newModel(c, me, hold)
	m.pixels = pixels
	m.aspect, m.fixedAspect = aspect, aspect > 0
	p := tea.NewProgram(m, tea.WithFPS(min(max(fps, 1), 60)))
	m.live.start(p.Send)
	_, err = p.Run()
	m.live.stop()
	return err
}
