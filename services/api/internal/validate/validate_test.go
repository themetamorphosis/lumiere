package validate

import "testing"

func TestHandle(t *testing.T) {
	cases := map[string]bool{"@Noor": true, "no": false, "admin": false, "a-b": false, "good_name1": true, "ünï": false}
	for in, ok := range cases {
		if _, err := Handle(in); (err == nil) != ok {
			t.Errorf("Handle(%q) err=%v, want ok=%v", in, err, ok)
		}
	}
	if h, _ := Handle("  @MixedCase "); h != "mixedcase" {
		t.Errorf("normalize: %q", h)
	}
}

func TestSlug(t *testing.T) {
	cases := map[string]bool{"my-list": true, "-x-": false, "ab": false, "share": false, "a/b": false, "Top-10": true}
	for in, ok := range cases {
		if _, err := Slug(in); (err == nil) != ok {
			t.Errorf("Slug(%q) err=%v, want ok=%v", in, err, ok)
		}
	}
}

func TestPassword(t *testing.T) {
	cases := map[string]bool{"short1": false, "lettersonly": false, "letters1": true, "letters!": true}
	for in, ok := range cases {
		if err := Password(in); (err == nil) != ok {
			t.Errorf("Password(%q) err=%v, want ok=%v", in, err, ok)
		}
	}
	long := ""
	for i := 0; i < 40; i++ {
		long += "é"
	}
	if Password(long+"1") == nil {
		t.Error("80-byte password accepted")
	}
}

func TestEmail(t *testing.T) {
	if e, err := Email("Bob@Example.COM"); err != nil || e != "Bob@example.com" {
		t.Errorf("got %q %v", e, err)
	}
	for _, bad := range []string{"bob", "bob@", "Bob <bob@x.com>", "bob@localhost", "a b@x.com"} {
		if _, err := Email(bad); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestEscapeLike(t *testing.T) {
	if got := EscapeLike(`a%b_c\`); got != `a\%b\_c\\` {
		t.Errorf("got %q", got)
	}
}
