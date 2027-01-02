package cashbacks

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"testing"

	"github.com/chinmay28/countroster/server/internal/migrate"
	"github.com/chinmay28/countroster/server/internal/storage"
	"github.com/chinmay28/countroster/server/internal/timeutil"
)

func newService(t *testing.T) *Service {
	t.Helper()
	st, err := storage.Open(":memory:")
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { st.Close() })
	if _, err := migrate.Run(st); err != nil {
		t.Fatal(err)
	}
	return &Service{St: st, Clock: timeutil.SystemClock}
}

func TestSettings(t *testing.T) {
	s := newService(t)
	if got, err := s.Get(); err != nil || got.Configured || got.URL != "" {
		t.Fatalf("a new database = %+v, %v", got, err)
	}
	// Nothing saved: an import says where to set it, and an address alone
	// is not enough.
	var ce *ConfigError
	if _, err := s.Fetch(context.Background(), "2027-01-01", "2027-01-02"); !errors.As(err, &ce) || !strings.Contains(err.Error(), "Settings") {
		t.Errorf("fetch with nothing saved: %v", err)
	}
	if _, err := s.Save("http://cash.example:8484", ""); !errors.As(err, &ce) {
		t.Errorf("an address with no token: %v", err)
	}

	got, err := s.Save(" http://cash.example:8484/ ", " "+token+" ")
	if err != nil || !got.Configured || got.URL != "http://cash.example:8484" {
		t.Fatalf("save = %+v, %v", got, err)
	}
	// What the API says never holds the token.
	if out, _ := json.Marshal(got); strings.Contains(string(out), token) {
		t.Errorf("the settings carry the token: %s", out)
	}
	// An empty token keeps the saved one; a new address replaces the old.
	if got, err := s.Save("http://10.0.0.5:8484", ""); err != nil || got.URL != "http://10.0.0.5:8484" {
		t.Errorf("address alone = %+v, %v", got, err)
	}
	if _, saved, _ := s.load(); saved != token {
		t.Errorf("the token was not kept: %q", saved)
	}
	for name, addr := range map[string]string{"not http": "ftp://host", "a path": "http://host:8484/api", "nothing": ""} {
		if _, err := s.Save(addr, token); !errors.As(err, &ce) {
			t.Errorf("%s: %v", name, err)
		}
	}
	if _, err := s.Save("http://host:8484", strings.Repeat("x", 600)); !errors.As(err, &ce) {
		t.Errorf("a huge token: %v", err)
	}

	if err := s.Forget(); err != nil {
		t.Fatal(err)
	}
	if got, _ := s.Get(); got.Configured || got.URL != "" {
		t.Errorf("after forgetting = %+v", got)
	}
	if err := s.Forget(); err != nil {
		t.Errorf("forgetting nothing: %v", err)
	}
}

func TestFetchUsesTheSavedServer(t *testing.T) {
	srv, asked := standIn(t, `{"transactions":[{"date":"2027-01-01","description":"EXAMPLE COFFEE","amount":-4.5,"account":"Chase 0806"}]}`, 200)
	s := newService(t)
	if _, err := s.Save(srv.URL, token); err != nil {
		t.Fatal(err)
	}
	got, err := s.Fetch(context.Background(), "2027-01-01", "2027-01-05")
	if err != nil || len(got) != 1 {
		t.Fatalf("fetch = %v, %v", got, err)
	}
	if len(*asked) != 1 || (*asked)[0] != "GET /api/v1/transactions/export?from=2027-01-01&to=2027-01-05" {
		t.Errorf("asked %v", *asked)
	}
}
