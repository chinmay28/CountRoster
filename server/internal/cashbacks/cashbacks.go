// Package cashbacks reads card transactions from a Cashbacks server
// (github.com/chinmay28/cashbacks), for the transactions inbox.
//
// It is a pull, made when the owner asks and for the days they name:
// one GET of Cashbacks' /api/v1/transactions/export. Nothing is stored
// here, not the address and not the token; both arrive with each request.
package cashbacks

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strings"
	"time"
)

// MaxItems is the most transactions one import takes, which is also the
// most Cashbacks returns for one range of days.
const MaxItems = 5000

const bodyLimit = 8 << 20

// Request names a Cashbacks server and the days wanted.
type Request struct {
	// URL is the server's address: "http://host:8484".
	URL string
	// Token is its API token.
	Token string
	// From and To are the first and last day, YYYY-MM-DD, both included.
	From, To string
}

// ConfigError is a request that cannot be sent as it stands: the caller
// can fix it.
type ConfigError struct{ Msg string }

func (e *ConfigError) Error() string { return e.Msg }

// SourceError is a failure that came from the Cashbacks server, or from
// not reaching it.
type SourceError struct{ Msg string }

func (e *SourceError) Error() string { return e.Msg }

var dayRe = regexp.MustCompile(`^\d{4}-\d{2}-\d{2}$`)

// Validate reports the first thing wrong with a request, as a
// *ConfigError, or nil.
func (r Request) Validate() error {
	u, err := url.Parse(strings.TrimSpace(r.URL))
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" || u.User != nil || u.RawQuery != "" || u.Fragment != "" {
		return &ConfigError{"The Cashbacks address must look like http://host:8484"}
	}
	if strings.TrimSpace(r.Token) == "" {
		return &ConfigError{"The Cashbacks token is missing"}
	}
	for _, d := range []string{r.From, r.To} {
		if !dayRe.MatchString(d) {
			return &ConfigError{"The first and last day must be dates like 2027-01-31"}
		}
		if _, err := time.Parse("2006-01-02", d); err != nil {
			return &ConfigError{"The first and last day must be dates like 2027-01-31"}
		}
	}
	if r.To < r.From {
		return &ConfigError{"The last day is before the first"}
	}
	return nil
}

// Client fetches from a Cashbacks server. The zero value works; HTTP may
// be set to a client with another resolver or a test transport.
type Client struct {
	HTTP *http.Client
}

func (c Client) http() *http.Client {
	if c.HTTP != nil {
		return c.HTTP
	}
	return &http.Client{Timeout: 30 * time.Second}
}

// Fetch returns the transactions that posted in the days of the request,
// each one an item of core's transaction import: an object with date,
// description, amount and account, and nothing else. Numbers are kept as
// json.Number, as the API's own decoder keeps them.
//
// The token goes to the address given and nowhere else: a redirect is not
// followed.
func (c Client) Fetch(ctx context.Context, r Request) ([]any, error) {
	if err := r.Validate(); err != nil {
		return nil, err
	}
	base := strings.TrimRight(strings.TrimSpace(r.URL), "/")
	q := url.Values{"from": {r.From}, "to": {r.To}}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, base+"/api/v1/transactions/export?"+q.Encode(), nil)
	if err != nil {
		return nil, &ConfigError{"The Cashbacks address must look like http://host:8484"}
	}
	req.Header.Set("Authorization", "Bearer "+strings.TrimSpace(r.Token))
	req.Header.Set("Accept", "application/json")

	hc := *c.http()
	hc.CheckRedirect = func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }
	resp, err := hc.Do(req)
	if err != nil {
		return nil, &SourceError{"Cashbacks did not answer at " + base}
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, bodyLimit+1))
	if err != nil || len(body) > bodyLimit {
		return nil, &SourceError{"Cashbacks sent an answer that could not be read"}
	}

	var got struct {
		Transactions []map[string]any `json:"transactions"`
		Error        struct {
			Message string `json:"message"`
		} `json:"error"`
	}
	dec := json.NewDecoder(strings.NewReader(string(body)))
	dec.UseNumber()
	decodeErr := dec.Decode(&got)

	switch {
	case resp.StatusCode == http.StatusUnauthorized || resp.StatusCode == http.StatusForbidden:
		return nil, &SourceError{"Cashbacks refused the token"}
	case resp.StatusCode == http.StatusNotFound:
		return nil, &SourceError{"That server has no transaction export; Cashbacks v2027.1.36 or later is needed"}
	case resp.StatusCode != http.StatusOK:
		msg := fmt.Sprintf("Cashbacks answered %d", resp.StatusCode)
		if decodeErr == nil && got.Error.Message != "" {
			msg += ": " + got.Error.Message
		}
		return nil, &SourceError{msg}
	case decodeErr != nil || got.Transactions == nil:
		return nil, &SourceError{"That address did not answer like a Cashbacks server"}
	case len(got.Transactions) > MaxItems:
		return nil, &SourceError{fmt.Sprintf("Cashbacks sent more than %d transactions; ask for fewer days", MaxItems)}
	}

	items := make([]any, len(got.Transactions))
	for i, t := range got.Transactions {
		// Only what the import reads is passed on.
		items[i] = map[string]any{
			"date": t["date"], "description": t["description"],
			"amount": t["amount"], "account": t["account"],
		}
	}
	return items, nil
}
