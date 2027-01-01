package backup

import "github.com/chinmay28/countroster/server/internal/storage"

// holdsUserData reports whether rows in a captured table are the user's.
// app_meta is the exception: migrations write it, so it is never empty.
func holdsUserData(table string) bool { return table != "app_meta" }

// Empty reports whether the database holds nothing a restore would lose: no
// row in any table a restore replaces. Trackers alone are not the answer —
// a group or an imported card transaction can exist without one.
func (s *Service) Empty() (bool, error) { return isEmpty(s.St) }

func isEmpty(st storage.Storage) (bool, error) {
	for _, t := range backupTables {
		if !holdsUserData(t.Name) {
			continue
		}
		rows, err := st.Query(`SELECT 1 FROM ` + t.Name + ` LIMIT 1`)
		if err != nil {
			return false, err
		}
		if len(rows) > 0 {
			return false, nil
		}
	}
	return true, nil
}

// EmptyCounts is Empty for a database known only by its manifest's
// row_counts, such as another server's.
func EmptyCounts(rowCounts map[string]float64) bool {
	for table, n := range rowCounts {
		if holdsUserData(table) && n > 0 {
			return false
		}
	}
	return true
}
