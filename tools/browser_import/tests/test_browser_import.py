import hashlib
import json
import os
import sqlite3
import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import browser_import as bi  # noqa: E402

from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes  # noqa: E402

KEY = bi._pbkdf2(b"peanuts", 1)


def enc_v10(plain: bytes, host: str | None = None) -> bytes:
    if host is not None:
        plain = hashlib.sha256(host.encode()).digest() + plain
    pad = 16 - len(plain) % 16
    plain += bytes([pad]) * pad
    e = Cipher(algorithms.AES(KEY), modes.CBC(b" " * 16)).encryptor()
    return b"v10" + e.update(plain) + e.finalize()


def chromium_us(unix: int) -> int:
    return (unix + bi.CHROMIUM_EPOCH_DELTA) * 1_000_000


def make_chromium_profile(profile: Path):
    (profile / "Network").mkdir(parents=True)
    con = sqlite3.connect(profile / "Network" / "Cookies")
    con.execute("CREATE TABLE meta (key TEXT, value TEXT)")
    con.execute("INSERT INTO meta VALUES ('version','24')")
    con.execute("""CREATE TABLE cookies (creation_utc INTEGER, host_key TEXT, name TEXT, value TEXT,
        encrypted_value BLOB, path TEXT, expires_utc INTEGER, is_secure INTEGER, is_httponly INTEGER,
        samesite INTEGER)""")
    rows = [
        (chromium_us(1700000000), ".a.com", "pref", "", enc_v10(b"hash-prefixed", ".a.com"), "/",
         chromium_us(1893456000), 1, 1, 1),
        (chromium_us(1700000000), "b.com", "old", "", enc_v10(b"no-prefix"), "/x", chromium_us(1893456000), 0, 0, 2),
        (chromium_us(1700000000), "c.com", "plain", "visible", b"", "/", chromium_us(1893456000), 0, 0, 0),
        (chromium_us(1700000000), "d.com", "sess", "", enc_v10(b"s", "d.com"), "/", 0, 0, 0, -1),
        (chromium_us(1700000000), "e.com", "lock", "", b"v20" + b"\x01" * 40, "/", 0, 1, 0, -1),
        (chromium_us(1700000000), "f.com", "broken", "", b"v10" + b"\x02" * 17, "/", 0, 0, 0, -1),
    ]
    con.executemany("INSERT INTO cookies VALUES (?,?,?,?,?,?,?,?,?,?)", rows)
    con.commit()
    con.close()
    (profile / "Bookmarks").write_text(json.dumps({"roots": {
        "bookmark_bar": {"name": "Bookmarks bar", "type": "folder", "children": [
            {"type": "url", "name": "Example & Co", "url": "https://example.com/?a=1&b=2",
             "date_added": str(chromium_us(1700000000))},
            {"type": "folder", "name": "News", "children": [
                {"type": "url", "name": "BBC", "url": "https://bbc.co.uk", "date_added": "0"},
                {"type": "url", "name": "js", "url": "javascript:alert(1)", "date_added": "0"}]}]},
        "other": {"name": "Other", "type": "folder", "children": []}}}))


def make_firefox_profile(path: Path, rows=()):
    path.mkdir(parents=True)
    con = sqlite3.connect(path / "cookies.sqlite")
    con.execute("""CREATE TABLE moz_cookies (id INTEGER PRIMARY KEY, originAttributes TEXT NOT NULL DEFAULT '',
        name TEXT, value TEXT, host TEXT, path TEXT, expiry INTEGER, lastAccessed INTEGER, creationTime INTEGER,
        isSecure INTEGER, isHttpOnly INTEGER, inBrowserElement INTEGER DEFAULT 0, sameSite INTEGER DEFAULT 0,
        rawSameSite INTEGER DEFAULT 0, schemeMap INTEGER DEFAULT 0, isPartitionedAttributeSet INTEGER DEFAULT 0,
        CONSTRAINT moz_uniqueid UNIQUE (name, host, path, originAttributes))""")
    for r in rows:
        con.execute("INSERT INTO moz_cookies (name,value,host,path,expiry) VALUES (?,?,?,?,?)", r)
    con.commit()
    con.close()


# Browser id -> (relative user-data dir, profile folder, flat?)
LAYOUTS = {
    "chrome": (".config/google-chrome", "Default", False),
    "edge": (".config/microsoft-edge", "Default", False),
    "brave": (".config/BraveSoftware/Brave-Browser", "Profile 1", False),
    "opera": (".config/opera", "", True),
}


@pytest.fixture
def home(tmp_path, monkeypatch):
    monkeypatch.setenv("HOME", str(tmp_path))
    monkeypatch.setattr(bi, "OS", "linux")
    return tmp_path


@pytest.mark.parametrize("bid", list(LAYOUTS))
def test_read_chromium_family(home, bid):
    rel, prof, flat = LAYOUTS[bid]
    udir = home / rel
    profile = udir / prof if prof else udir
    make_chromium_profile(profile)
    b = bi.BROWSERS[bid]
    profs = bi.chromium_profiles(b, udir)
    assert profile in profs
    r = bi.read_chromium_cookies(profile, b, udir, os_name="linux")
    by = {c.name: c for c in r.cookies}
    assert by["pref"].value == "hash-prefixed" and by["pref"].secure and by["pref"].http_only
    assert by["pref"].same_site == "lax" and by["pref"].expires_unix == 1893456000
    assert by["old"].value == "no-prefix" and by["old"].same_site == "strict" and by["old"].path == "/x"
    assert by["plain"].value == "visible" and by["plain"].same_site == "no_restriction"
    assert by["sess"].expires_unix is None and by["sess"].same_site == "unspecified"
    assert r.app_bound == 1 and r.undecryptable == 1 and r.total_rows == 6
    assert "lock" not in by and "broken" not in by
    bm = bi.read_chromium_bookmarks(profile)
    assert {(x.title, x.folder) for x in bm} == {("Example & Co", "Bookmarks bar"), ("BBC", "Bookmarks bar/News")}


def test_detect_sources(home):
    make_chromium_profile(home / ".config/google-chrome/Default")
    make_chromium_profile(home / ".config/opera")
    ids = {d["id"] for d in bi.detect_sources()}
    assert {"chrome", "opera"} <= ids and "brave" not in ids


def test_cookies_txt(tmp_path):
    f = tmp_path / "c.txt"
    f.write_text("# Netscape HTTP Cookie File\n"
                 ".x.com\tTRUE\t/\tTRUE\t1893456000\tn\tv\n"
                 "#HttpOnly_.y.com\tTRUE\t/a\tFALSE\t0\tsid\tsecret\n"
                 "garbage line\n")
    r = bi.read_cookies_txt(f)
    assert len(r.cookies) == 2
    assert r.cookies[0].secure and r.cookies[0].expires_unix == 1893456000
    assert r.cookies[1].http_only and r.cookies[1].expires_unix is None and r.cookies[1].path == "/a"


def test_firefox_as_source(tmp_path):
    prof = tmp_path / "ff"
    make_firefox_profile(prof, [("a", "1", ".s.com", "/", 1893456000), ("b", "2", "t.com", "/", 1893456000000)])
    con = sqlite3.connect(prof / "places.sqlite")
    con.executescript("""
      CREATE TABLE moz_places (id INTEGER PRIMARY KEY, url TEXT);
      CREATE TABLE moz_bookmarks (id INTEGER PRIMARY KEY, type INTEGER, fk INTEGER, parent INTEGER, title TEXT, dateAdded INTEGER);
      INSERT INTO moz_bookmarks VALUES (1,2,NULL,0,'',0),(2,2,NULL,1,'toolbar',0),(3,2,NULL,2,'Dev',0);
      INSERT INTO moz_places VALUES (1,'https://mdn.dev'),(2,'place:sort=8');
      INSERT INTO moz_bookmarks VALUES (4,1,1,3,'MDN',1700000000000000),(5,1,2,3,'smart',0);
    """)
    con.commit()
    con.close()
    r = bi.read_gecko(prof)
    assert {c.name: c.expires_unix for c in r.cookies} == {"a": 1893456000, "b": 1893456000}
    assert [(b.title, b.folder) for b in r.bookmarks] == [("MDN", "Bookmarks bar/Dev")]


def test_write_firefox_cookies_and_backup(tmp_path):
    prof = tmp_path / "ff"
    make_firefox_profile(prof, [("old", "x", "z.com", "/", 1893456000)])  # seconds -> auto picks 's'
    cookies = [bi.Cookie(".a.com", "n", "v", "/", 1893456000, True, True, "lax", 1700000000),
               bi.Cookie("b.com", "sess", "q", "/", None)]
    n, backup = bi.write_firefox_cookies(prof, cookies)
    assert n == 2 and backup and backup.exists()
    con = sqlite3.connect(prof / "cookies.sqlite")
    row = con.execute("SELECT value, expiry, isSecure, isHttpOnly, sameSite, creationTime FROM moz_cookies "
                      "WHERE name='n'").fetchone()
    assert row == ("v", 1893456000, 1, 1, 1, 1700000000 * 1_000_000)
    sess = con.execute("SELECT expiry FROM moz_cookies WHERE name='sess'").fetchone()[0]
    assert sess > 1_700_000_000
    # replace on unique key
    bi.write_firefox_cookies(prof, [bi.Cookie(".a.com", "n", "v2", "/", 1893456000)])
    assert con.execute("SELECT COUNT(*) FROM moz_cookies WHERE name='n'").fetchone()[0] == 1
    assert con.execute("SELECT value FROM moz_cookies WHERE name='n'").fetchone()[0] == "v2"


def test_expiry_ms_autodetect(tmp_path):
    prof = tmp_path / "ff"
    make_firefox_profile(prof, [("old", "x", "z.com", "/", 1893456000000)])
    bi.write_firefox_cookies(prof, [bi.Cookie("a.com", "n", "v", "/", 1893456000)])
    con = sqlite3.connect(prof / "cookies.sqlite")
    assert con.execute("SELECT expiry FROM moz_cookies WHERE name='n'").fetchone()[0] == 1893456000000


def test_dry_run_writes_nothing(tmp_path):
    prof = tmp_path / "ff"
    make_firefox_profile(prof)
    n, backup = bi.write_firefox_cookies(prof, [bi.Cookie("a.com", "n", "v")], dry_run=True)
    assert n == 1 and backup is None
    assert sqlite3.connect(prof / "cookies.sqlite").execute("SELECT COUNT(*) FROM moz_cookies").fetchone()[0] == 0
    assert not list(prof.glob("*.bak-*"))


def test_missing_table_errors(tmp_path):
    (tmp_path / "ff").mkdir()
    sqlite3.connect(tmp_path / "ff" / "cookies.sqlite").close()
    with pytest.raises(SystemExit):
        bi.write_firefox_cookies(tmp_path / "ff", [])


def test_firefox_running_detection(tmp_path):
    if os.name == "nt":
        pytest.skip("posix lock symlink")
    p = tmp_path / "ff"
    p.mkdir()
    os.symlink(f"127.0.0.1:+{os.getpid()}", p / "lock")
    assert bi.firefox_running(p)
    (p / "lock").unlink()
    os.symlink("127.0.0.1:+999999999", p / "lock")
    assert not bi.firefox_running(p)


def test_export_json_shape_and_perms(tmp_path):
    out = tmp_path / "skink-import.json"
    bi.write_export_json(out, "chrome", [bi.Cookie(".a.com", "n", "v", "/", None, True, False, "strict")],
                         [bi.Bookmark("T", "https://t.com", "Bookmarks bar", 5)])
    d = json.loads(out.read_text())
    assert d["version"] == 1 and d["source"] == "chrome"
    assert d["cookies"][0] == {"host": ".a.com", "name": "n", "value": "v", "path": "/", "expiresUnix": None,
                               "secure": True, "httpOnly": False, "sameSite": "strict"}
    assert d["bookmarks"][0] == {"title": "T", "url": "https://t.com", "folder": "Bookmarks bar", "addedUnix": 5}
    if os.name != "nt":
        assert oct(out.stat().st_mode & 0o777) == "0o600"


def test_bookmarks_html(tmp_path):
    out = tmp_path / "b.html"
    bi.write_bookmarks_html(out, [bi.Bookmark("A & B", "https://x.com/?a=1&b=2", "Bar/News", 100),
                                  bi.Bookmark("Top", "https://top.com", "", None)])
    t = out.read_text()
    assert t.startswith("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
    assert "A &amp; B" in t and "a=1&amp;b=2" in t and 'ADD_DATE="100"' in t
    assert t.count("<DL><p>") == t.count("</DL><p>") == 3
    assert "<H3>Bar</H3>" in t and "<H3>News</H3>" in t


def test_cli_end_to_end_no_secret_in_stdout(home, tmp_path, capsys):
    udir = home / ".config/google-chrome"
    make_chromium_profile(udir / "Default")
    ff = tmp_path / "ffprof"
    make_firefox_profile(ff)
    out = tmp_path / "e.json"
    html_out = tmp_path / "b.html"
    code = bi.main(["--from", "chrome", "--export", str(out), "--bookmarks-html", str(html_out),
                    "--to-firefox", str(ff), "--domains", "a.com,c.com"])
    stdout = capsys.readouterr().out
    assert code == 2  # partial: v20 + broken rows
    assert "hash-prefixed" not in stdout and "visible" not in stdout
    assert "app-bound" in stdout and "--cookies-txt" in stdout
    assert {c["name"] for c in json.loads(out.read_text())["cookies"]} == {"pref", "plain"}
    assert sqlite3.connect(ff / "cookies.sqlite").execute("SELECT COUNT(*) FROM moz_cookies").fetchone()[0] == 2
    assert html_out.exists()


def test_cli_dry_run_and_missing(home, capsys):
    make_chromium_profile(home / ".config/google-chrome/Default")
    assert bi.main(["--from", "chrome", "--dry-run"]) == 2
    assert bi.main(["--from", "brave"]) == 1
    assert bi.main([]) == 1


def test_domain_filter_and_dedupe():
    cs = [bi.Cookie(".a.com", "n", "1"), bi.Cookie(".a.com", "n", "2"), bi.Cookie("x.b.com", "m", "3")]
    assert len(bi.dedupe(cs)) == 2
    assert [c.name for c in bi.filter_domains(cs, "b.com")] == ["m"]
