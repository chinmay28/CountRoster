package backup

import (
	"fmt"
	"strings"
	"testing"

	"github.com/chinmay28/countroster/server/internal/core"
)

// Every kind of row that can exist without a tracker, and the table it
// lives in. The rest reference a tracker, so a tracker stands for them.
func TestUnconfirmedImportRefusesAnyUserData(t *testing.T) {
	src := newFixture(t)
	src.seed(t)
	bundle, err := src.backup.ExportBundle("1.0.0")
	if err != nil {
		t.Fatal(err)
	}

	cases := []struct{ name, table, insert string }{
		{"tracker", "trackers", ""},
		{"group only", "tracker_groups",
			`INSERT INTO tracker_groups (id, name, color, sort_order, created_at, updated_at)
			 VALUES ('g1', 'Evening', '#888888', 0, '2026-05-25T12:00:00.000-07:00', '2026-05-25T12:00:00.000-07:00')`},
		{"card transaction only", "card_transactions",
			`INSERT INTO card_transactions (id, posted_at, amount, name, raw_description, dedupe_key, status, created_at, updated_at)
			 VALUES ('c1', '2026-05-25', 4.5, 'Cafe', 'CAFE 1', 'k1', 'pending', '2026-05-25T12:00:00.000-07:00', '2026-05-25T12:00:00.000-07:00')`},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			dest := newFixture(t)
			if tc.insert == "" {
				if _, err := dest.app.Trackers.Create(map[string]any{"name": "Tea"}); err != nil {
					t.Fatal(err)
				}
			} else if err := dest.st.Exec(tc.insert); err != nil {
				t.Fatal(err)
			}
			before := dumpTable(t, dest, tc.table)

			if empty, err := dest.backup.Empty(); err != nil || empty {
				t.Errorf("Empty() = %v, %v; want false", empty, err)
			}
			if _, err := dest.backup.ImportBundle(bundle, false); err == nil ||
				!strings.Contains(err.Error(), "non-empty") {
				t.Errorf("unconfirmed import should be refused, got %v", err)
			}
			if after := dumpTable(t, dest, tc.table); after != before {
				t.Errorf("refused import changed %s: %q, was %q", tc.table, after, before)
			}
			if _, err := dest.backup.ImportBundle(bundle, true); err != nil {
				t.Errorf("confirmed import should succeed: %v", err)
			}
		})
	}
}

func TestFreshDatabaseIsEmpty(t *testing.T) {
	f := newFixture(t)
	if empty, err := f.backup.Empty(); err != nil || !empty {
		t.Errorf("Empty() = %v, %v; want true right after migrations", empty, err)
	}
}

// A refused import must leave the trackers untouched too, not only the row
// that caused the refusal.
func TestRefusedImportBringsNothingIn(t *testing.T) {
	src := newFixture(t)
	src.seed(t)
	bundle, err := src.backup.ExportBundle("1.0.0")
	if err != nil {
		t.Fatal(err)
	}
	dest := newFixture(t)
	if _, err := dest.app.Groups.Create(map[string]any{"name": "Evening"}); err != nil {
		t.Fatal(err)
	}
	if _, err := dest.backup.ImportBundle(bundle, false); err == nil {
		t.Fatal("unconfirmed import should be refused")
	}
	if trackers, _ := dest.app.Trackers.List(core.ListOptions{}); len(trackers) != 0 {
		t.Errorf("refused import brought in %d trackers", len(trackers))
	}
}

func TestEmptyCounts(t *testing.T) {
	cases := []struct {
		name   string
		counts map[string]float64
		want   bool
	}{
		{"no counts", nil, true},
		{"only migration metadata", map[string]float64{"app_meta": 1, "trackers": 0}, true},
		{"a tracker", map[string]float64{"app_meta": 1, "trackers": 1}, false},
		{"a group and no tracker", map[string]float64{"trackers": 0, "tracker_groups": 1}, false},
		{"a table this build has never heard of", map[string]float64{"future": 1}, false},
	}
	for _, tc := range cases {
		if got := EmptyCounts(tc.counts); got != tc.want {
			t.Errorf("%s: EmptyCounts = %v, want %v", tc.name, got, tc.want)
		}
	}
}

func dumpTable(t *testing.T, f *fixture, table string) string {
	t.Helper()
	rows, err := f.st.Query(`SELECT * FROM ` + table)
	if err != nil {
		t.Fatal(err)
	}
	var b strings.Builder
	for _, r := range rows {
		for _, v := range r.Values {
			fmt.Fprintf(&b, "%v|", v)
		}
	}
	return b.String()
}
