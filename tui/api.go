package main

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
	"time"

	"github.com/coder/websocket"
)

// Client talks to a PPPPv2 server as one signed-in player (Authorization: Bearer, from `pppp login`).
type Client struct {
	Server string // https://pppp-v2.tomassir.io, no trailing slash
	Token  string
	http   http.Client
}

func NewClient(server, token string) *Client {
	return &Client{Server: strings.TrimRight(server, "/"), Token: token, http: http.Client{Timeout: 15 * time.Second}}
}

// APIError is a non-2xx answer; Detail is the ProblemDetail's text, shown to the player as is.
type APIError struct {
	Status int
	Detail string
}

func (e *APIError) Error() string {
	if e.Detail != "" {
		return e.Detail
	}
	return fmt.Sprintf("the server answered %d", e.Status)
}

// Do sends body as JSON and decodes a JSON answer into out (either may be nil). Returns the status for 2xx answers.
func (c *Client) Do(method, path string, body, out any) (int, error) {
	var r io.Reader
	if body != nil {
		b, err := json.Marshal(body)
		if err != nil {
			return 0, err
		}
		r = bytes.NewReader(b)
	}
	req, err := http.NewRequest(method, c.Server+path, r)
	if err != nil {
		return 0, err
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if c.Token != "" {
		req.Header.Set("Authorization", "Bearer "+c.Token)
	}
	res, err := c.http.Do(req)
	if err != nil {
		return 0, err
	}
	defer res.Body.Close()
	data, _ := io.ReadAll(res.Body)
	if res.StatusCode >= 300 {
		var problem struct{ Detail string }
		_ = json.Unmarshal(data, &problem)
		return res.StatusCode, &APIError{res.StatusCode, problem.Detail}
	}
	if out != nil && len(data) > 0 && res.StatusCode != http.StatusNoContent {
		if err := json.Unmarshal(data, out); err != nil {
			return res.StatusCode, err
		}
	}
	return res.StatusCode, nil
}

// Dial opens one of the server's WebSockets (/ws/screen, /ws/input, /ws/events) as this player.
func (c *Client) Dial(ctx context.Context, path string) (*websocket.Conn, error) {
	url := "ws" + strings.TrimPrefix(c.Server, "http") + path
	conn, res, err := websocket.Dial(ctx, url, &websocket.DialOptions{
		HTTPHeader: http.Header{"Authorization": {"Bearer " + c.Token}},
	})
	if err != nil {
		if res != nil && res.StatusCode >= 400 {
			return nil, &APIError{Status: res.StatusCode}
		}
		return nil, err
	}
	conn.SetReadLimit(1 << 20) // a frame's PNG is a few KB
	return conn, nil
}

// Payloads, as the backend's records (dev.pppp.model) spell them. Only the fields the terminal shows.

type Me struct {
	ID       string   `json:"id"`
	Name     string   `json:"name"`
	Roles    []string `json:"roles"`
	Nickname string   `json:"nickname"`
}

type Config struct {
	ChatMaxLength int     `json:"chatMaxLength"`
	Fast          float64 `json:"fast"`
	Brand         struct {
		Name    string `json:"name"`
		Player  string `json:"player"`
		Players string `json:"players"`
	} `json:"brand"`
}

type Cartridge struct {
	ID    string `json:"id"`
	Title string `json:"title"`
	Name  string `json:"name"`
}

type MyGame struct {
	Game      string      `json:"game"`
	Available []Cartridge `json:"available"`
	Speed     *float64    `json:"speed"`
}

type Member struct {
	Species   int    `json:"species"`
	Level     int    `json:"level"`
	HPPercent int    `json:"hpPercent"`
	Status    string `json:"status"`
	Shiny     bool   `json:"shiny"`
	Egg       bool   `json:"egg"`
	Tier      string `json:"tier"`
}

type ScoreRow struct {
	UserID       string   `json:"userId"`
	Caught       int      `json:"caught"`
	Seen         int      `json:"seen"`
	Game         string   `json:"game"`
	Online       bool     `json:"online"`
	TrainerScore int      `json:"trainerScore"`
	Title        string   `json:"title"`
	Grade        string   `json:"grade"`
	Party        []Member `json:"party"`
	Location     string   `json:"location"`
	PlayTime     string   `json:"playTime"`
	JohtoBadges  int      `json:"johtoBadges"` // bit masks
	KantoBadges  int      `json:"kantoBadges"`
	TrainerName  string   `json:"trainerName"`
}

type ScoreEvent struct {
	User   string `json:"user"`
	Type   string `json:"type"`
	Detail string `json:"detail"`
	Points int    `json:"points"`
	At     int64  `json:"at"`
}

type ChatMessage struct {
	ID   string `json:"id"`
	User string `json:"user"`
	Name string `json:"name"`
	Text string `json:"text"`
	Kind string `json:"kind"`
	At   int64  `json:"at"`
}

type Challenge struct {
	From      string `json:"from"`
	To        string `json:"to"`
	Kind      string `json:"kind"`
	ExpiresAt int64  `json:"expiresAt"`
}

type LinkState struct {
	Lobby []struct {
		UserID string `json:"userId"`
		Kind   string `json:"kind"`
	} `json:"lobby"`
	Ready    string     `json:"ready"`
	Incoming *Challenge `json:"incoming"`
	Outgoing *Challenge `json:"outgoing"`
	Session  *struct {
		Peer string `json:"peer"`
		Kind string `json:"kind"`
	} `json:"session"`
	Links []struct {
		A    string `json:"a"`
		B    string `json:"b"`
		Kind string `json:"kind"`
	} `json:"links"`
	Now int64 `json:"now"`
}

// Spot is a player on (or near) the screen: their sprite's top left in screen pixels (/ws/screen's text message).
type Spot struct {
	User string `json:"user"`
	X    int    `json:"x"`
	Y    int    `json:"y"`
}
