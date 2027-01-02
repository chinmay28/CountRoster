package cashbacks

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

const token = "a-token-of-some-length"

// A stand-in Cashbacks server: the export route behind a bearer token.
func standIn(t *testing.T, body string, status int) (*httptest.Server, *[]string) {
	t.Helper()
	var asked []string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		asked = append(asked, r.Method+" "+r.URL.RequestURI())
		if r.Header.Get("Authorization") != "Bearer "+token {
			w.WriteHeader(http.StatusUnauthorized)
			w.Write([]byte(`{"error":{"code":"unauthorized","message":"a valid token is required"}}`))
			return
		}
		w.Header().Set("Content-Type", "application/json")
		w.WriteHeader(status)
		w.Write([]byte(body))
	}))
	t.Cleanup(srv.Close)
	return srv, &asked
}

func TestFetch(t *testing.T) {
	srv, asked := standIn(t, `{"from":"2027-01-01","to":"2027-01-05","transactions":[
		{"id":"x1","date":"2027-01-01","description":"EXAMPLE COFFEE","amount":-4.5,"account":"Chase 0806","issuer":"chase","card_last4":"0806"},
		{"id":"x2","date":"2027-01-05","description":"TRAVEL CREDIT","amount":300,"account":"Chase 0806","issuer":"chase","card_last4":"0806"}]}`, 200)

	// A trailing slash and stray spaces in what was typed do not matter.
	got, err := Client{}.Fetch(context.Background(), Request{URL: " " + srv.URL + "/ ", Token: " " + token + " ", From: "2027-01-01", To: "2027-01-05"})
	if err != nil || len(got) != 2 {
		t.Fatalf("fetch = %v, %v", got, err)
	}
	if want := "GET /api/v1/transactions/export?from=2027-01-01&to=2027-01-05"; len(*asked) != 1 || (*asked)[0] != want {
		t.Errorf("asked %v, want one %q", *asked, want)
	}
	first := got[0].(map[string]any)
	if len(first) != 4 || first["date"] != "2027-01-01" || first["description"] != "EXAMPLE COFFEE" ||
		first["amount"] != json.Number("-4.5") || first["account"] != "Chase 0806" {
		t.Errorf("first item = %#v; want only date, description, amount and account", first)
	}

	// No transactions in those days is an empty list, not an error.
	empty, _ := standIn(t, `{"transactions":[]}`, 200)
	if got, err := (Client{}).Fetch(context.Background(), Request{URL: empty.URL, Token: token, From: "2027-01-01", To: "2027-01-01"}); err != nil || got == nil || len(got) != 0 {
		t.Errorf("empty days = %#v, %v", got, err)
	}
}

func TestFetchSaysWhatWentWrong(t *testing.T) {
	ok, _ := standIn(t, `{"transactions":[]}`, 200)
	notCashbacks, _ := standIn(t, `<html>hello</html>`, 200)
	old, _ := standIn(t, `{"error":{"message":"not found"}}`, 404)
	refuses, _ := standIn(t, `{"error":{"code":"invalid","message":"ask for fewer days"}}`, 400)
	elsewhere := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		t.Errorf("a redirect was followed, carrying %q", r.Header.Get("Authorization"))
	}))
	t.Cleanup(elsewhere.Close)
	redirects := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, elsewhere.URL, http.StatusFound)
	}))
	t.Cleanup(redirects.Close)
	gone := httptest.NewServer(http.NotFoundHandler())
	gone.Close()

	day := func(u, tok string) Request { return Request{URL: u, Token: tok, From: "2027-01-01", To: "2027-01-02"} }
	for name, c := range map[string]struct {
		req    Request
		config bool
		says   string
	}{
		"no address":        {day("", token), true, "address"},
		"not http":          {day("ftp://host", token), true, "address"},
		"address with user": {day("http://me:pw@host", token), true, "address"},
		"no token":          {day(ok.URL, "  "), true, "token"},
		"a bad day":         {Request{URL: ok.URL, Token: token, From: "2027-02-30", To: "2027-03-01"}, true, "dates"},
		"days reversed":     {Request{URL: ok.URL, Token: token, From: "2027-01-05", To: "2027-01-01"}, true, "before"},
		"wrong token":       {day(ok.URL, "another-token"), false, "refused the token"},
		"nothing there":     {day(gone.URL, token), false, "did not answer"},
		"not cashbacks":     {day(notCashbacks.URL, token), false, "did not answer like"},
		"an older server":   {day(old.URL, token), false, "v2027.1.36"},
		"its own refusal":   {day(refuses.URL, token), false, "ask for fewer days"},
		"a redirect":        {day(redirects.URL, token), false, "answered 302"},
	} {
		_, err := Client{}.Fetch(context.Background(), c.req)
		var ce *ConfigError
		var se *SourceError
		if c.config && !errors.As(err, &ce) || !c.config && !errors.As(err, &se) {
			t.Errorf("%s: err = %T %v", name, err, err)
			continue
		}
		if !strings.Contains(err.Error(), c.says) {
			t.Errorf("%s: %q does not say %q", name, err, c.says)
		}
		if strings.Contains(err.Error(), token) {
			t.Errorf("%s: the error carries the token", name)
		}
	}
}
