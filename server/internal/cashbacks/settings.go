package cashbacks

import (
	"context"
	"net/url"
	"strings"

	"github.com/chinmay28/countroster/server/internal/storage"
	"github.com/chinmay28/countroster/server/internal/timeutil"
)

// maxTokenLen bounds what the Settings form will store, so that a paste
// accident cannot put a megabyte in the row.
const maxTokenLen = 512

// Settings is what the API says about the saved Cashbacks server. The
// token never leaves: only whether there is one.
type Settings struct {
	// Configured is true when an address and a token are saved.
	Configured bool `json:"configured"`
	// URL is the saved address, or "".
	URL string `json:"url"`
}

// Service keeps the Cashbacks server's address and token (the
// cashbacks_settings row) and imports from it.
//
// The row is not in the backup bundle and the token is never returned, for
// the same reason as the cloud backup's: an export must not double as a
// credential file.
type Service struct {
	St     storage.Storage
	Clock  timeutil.Clock
	Client Client
}

func (s *Service) load() (addr, token string, err error) {
	rows, err := s.St.Query(`SELECT url, token FROM cashbacks_settings WHERE id = 1`)
	if err != nil || len(rows) == 0 {
		return "", "", err
	}
	addr, _ = rows[0].Get("url").(string)
	token, _ = rows[0].Get("token").(string)
	return addr, token, nil
}

// Get returns the saved server, without its token.
func (s *Service) Get() (Settings, error) {
	addr, token, err := s.load()
	return Settings{Configured: addr != "" && token != "", URL: addr}, err
}

// Save keeps the address and the token. An empty token keeps the one
// already saved, so the address can be corrected without typing the token
// again; with none saved it is refused. Both are trimmed, and a trailing
// slash on the address is dropped. Problems are a *ConfigError.
func (s *Service) Save(addr, token string) (Settings, error) {
	addr = strings.TrimRight(strings.TrimSpace(addr), "/")
	token = strings.TrimSpace(token)
	if token == "" {
		_, saved, err := s.load()
		if err != nil {
			return Settings{}, err
		}
		token = saved
	}
	if len(token) > maxTokenLen {
		return Settings{}, &ConfigError{"That token is implausibly long; check what was pasted"}
	}
	// The days are not part of what is saved; any valid pair checks the rest.
	if err := (Request{URL: addr, Token: token, From: "2000-01-01", To: "2000-01-01"}).Validate(); err != nil {
		return Settings{}, err
	}
	if u, err := url.Parse(addr); err != nil || (u.Path != "" && u.Path != "/") {
		return Settings{}, &ConfigError{"The Cashbacks address must look like http://host:8484"}
	}
	clock := s.Clock
	if clock == nil {
		clock = timeutil.SystemClock
	}
	err := s.St.Exec(
		`INSERT INTO cashbacks_settings (id, url, token, updated_at) VALUES (1, ?, ?, ?)
     ON CONFLICT(id) DO UPDATE SET
       url        = excluded.url,
       token      = excluded.token,
       updated_at = excluded.updated_at`,
		addr, token, clock.NowISO())
	if err != nil {
		return Settings{}, err
	}
	return s.Get()
}

// Forget removes the saved server. Removing nothing is not an error.
func (s *Service) Forget() error {
	return s.St.Exec(`DELETE FROM cashbacks_settings WHERE id = 1`)
}

// Fetch returns the transactions that posted from the first day to the
// last at the saved server, as Client.Fetch does. With no server saved it
// is a *ConfigError that says where to set one.
func (s *Service) Fetch(ctx context.Context, from, to string) ([]any, error) {
	addr, token, err := s.load()
	if err != nil {
		return nil, err
	}
	if addr == "" || token == "" {
		return nil, &ConfigError{"Set the Cashbacks server in Settings first"}
	}
	return s.Client.Fetch(ctx, Request{URL: addr, Token: token, From: from, To: to})
}
