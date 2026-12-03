#!/usr/bin/env python3
"""Skink browser importer.

Reads cookies + bookmarks from other desktop browsers and either
  * writes the cookies into a Firefox/Gecko profile (moz_cookies), and/or
  * exports a skink-import.json that the Skink Android app can import, and/or
  * writes a Netscape bookmarks HTML file Firefox can import.

Sources: Chrome, Chrome Beta, Chromium, Edge, Brave, Vivaldi, Opera, Opera GX,
Yandex, Arc (Chromium family) and Firefox, LibreWolf, Floorp, Zen, Waterfox
(Gecko family), plus a Netscape cookies.txt file.

Passwords are intentionally NOT imported. Cookie values are never printed.
"""
from __future__ import annotations

import argparse
import base64
import configparser
import ctypes
import datetime as dt
import glob
import hashlib
import html
import json
import os
import shutil
import sqlite3
import subprocess
import sys
import tempfile
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Iterable, Optional

CHROMIUM_EPOCH_DELTA = 11644473600  # seconds between 1601-01-01 and 1970-01-01
MAX_UNIX = 253402300799
SESSION_IMPORT_DAYS = 7

OS = "windows" if sys.platform.startswith("win") else "mac" if sys.platform == "darwin" else "linux"


# --------------------------------------------------------------------------- #
# Browser registry
# --------------------------------------------------------------------------- #
@dataclass
class Browser:
    id: str
    name: str
    engine: str  # chromium | gecko
    paths: dict = field(default_factory=dict)  # os -> [path templates]
    flat: bool = False  # Opera-style: profile lives directly in the user-data dir
    mac_service: str = ""  # macOS keychain service
    linux_apps: tuple = ()  # libsecret "application" attribute candidates
    linux_label: str = ""


def _chromium(id, name, win, mac, lin, mac_service, linux_apps, linux_label, flat=False):
    return Browser(id, name, "chromium", {"windows": win, "mac": mac, "linux": lin}, flat,
                   mac_service, linux_apps, linux_label)


BROWSERS: dict[str, Browser] = {b.id: b for b in [
    _chromium("chrome", "Google Chrome",
              [r"%LOCALAPPDATA%\Google\Chrome\User Data"],
              ["~/Library/Application Support/Google/Chrome"],
              ["~/.config/google-chrome", "~/.var/app/com.google.Chrome/config/google-chrome"],
              "Chrome Safe Storage", ("chrome",), "Chrome Safe Storage"),
    _chromium("chrome-beta", "Google Chrome Beta",
              [r"%LOCALAPPDATA%\Google\Chrome Beta\User Data"],
              ["~/Library/Application Support/Google/Chrome Beta"],
              ["~/.config/google-chrome-beta"],
              "Chrome Safe Storage", ("chrome",), "Chrome Safe Storage"),
    _chromium("chromium", "Chromium",
              [r"%LOCALAPPDATA%\Chromium\User Data"],
              ["~/Library/Application Support/Chromium"],
              ["~/.config/chromium", "~/snap/chromium/common/chromium"],
              "Chromium Safe Storage", ("chromium",), "Chromium Safe Storage"),
    _chromium("edge", "Microsoft Edge",
              [r"%LOCALAPPDATA%\Microsoft\Edge\User Data"],
              ["~/Library/Application Support/Microsoft Edge"],
              ["~/.config/microsoft-edge"],
              "Microsoft Edge Safe Storage", ("chromium", "microsoft-edge"), "Chromium Safe Storage"),
    _chromium("brave", "Brave",
              [r"%LOCALAPPDATA%\BraveSoftware\Brave-Browser\User Data"],
              ["~/Library/Application Support/BraveSoftware/Brave-Browser"],
              ["~/.config/BraveSoftware/Brave-Browser"],
              "Brave Safe Storage", ("brave",), "Brave Safe Storage"),
    _chromium("vivaldi", "Vivaldi",
              [r"%LOCALAPPDATA%\Vivaldi\User Data"],
              ["~/Library/Application Support/Vivaldi"],
              ["~/.config/vivaldi"],
              "Vivaldi Safe Storage", ("vivaldi",), "Vivaldi Safe Storage"),
    _chromium("opera", "Opera",
              [r"%APPDATA%\Opera Software\Opera Stable"],
              ["~/Library/Application Support/com.operasoftware.Opera"],
              ["~/.config/opera"],
              "Opera Safe Storage", ("opera",), "Opera Safe Storage", flat=True),
    _chromium("opera-gx", "Opera GX",
              [r"%APPDATA%\Opera Software\Opera GX Stable"],
              ["~/Library/Application Support/com.operasoftware.OperaGX"],
              [],
              "Opera Safe Storage", ("opera",), "Opera Safe Storage", flat=True),
    _chromium("yandex", "Yandex Browser",
              [r"%LOCALAPPDATA%\Yandex\YandexBrowser\User Data"],
              ["~/Library/Application Support/Yandex/YandexBrowser"],
              ["~/.config/yandex-browser"],
              "Yandex Safe Storage", ("yandex-browser",), "Yandex Safe Storage"),
    _chromium("arc", "Arc",
              [r"%LOCALAPPDATA%\Packages\TheBrowserCompany.Arc_*\LocalCache\Local\Arc\User Data"],
              ["~/Library/Application Support/Arc/User Data"],
              [],
              "Arc Safe Storage", (), "Arc Safe Storage"),
]}

GECKO_ROOTS = {
    "windows": [r"%APPDATA%\Mozilla\Firefox"],
    "mac": ["~/Library/Application Support/Firefox"],
    "linux": ["~/.mozilla/firefox", "~/snap/firefox/common/.mozilla/firefox",
              "~/.var/app/org.mozilla.firefox/.mozilla/firefox"],
}
GECKO_FAMILY = {
    "firefox": ("Firefox", GECKO_ROOTS),
    "librewolf": ("LibreWolf", {"windows": [r"%APPDATA%\LibreWolf"],
                                "mac": ["~/Library/Application Support/LibreWolf"],
                                "linux": ["~/.librewolf", "~/.var/app/io.gitlab.librewolf-community/.librewolf"]}),
    "floorp": ("Floorp", {"windows": [r"%APPDATA%\Floorp"],
                          "mac": ["~/Library/Application Support/Floorp"],
                          "linux": ["~/.floorp", "~/.var/app/one.ablaze.floorp/.floorp"]}),
    "zen": ("Zen", {"windows": [r"%APPDATA%\zen"],
                    "mac": ["~/Library/Application Support/zen"],
                    "linux": ["~/.zen", "~/.var/app/app.zen_browser.zen/.zen"]}),
    "waterfox": ("Waterfox", {"windows": [r"%APPDATA%\Waterfox"],
                              "mac": ["~/Library/Application Support/Waterfox"],
                              "linux": ["~/.waterfox"]}),
}


def expand(template: str) -> list[Path]:
    p = os.path.expandvars(os.path.expanduser(template))
    return [Path(x) for x in (glob.glob(p) if "*" in p else [p])]


def existing(templates: Iterable[str]) -> list[Path]:
    out: list[Path] = []
    for t in templates:
        out += [p for p in expand(t) if p.is_dir()]
    return out


# --------------------------------------------------------------------------- #
# Data model
# --------------------------------------------------------------------------- #
@dataclass
class Cookie:
    host: str
    name: str
    value: str
    path: str = "/"
    expires_unix: Optional[int] = None  # None -> session
    secure: bool = False
    http_only: bool = False
    same_site: str = "unspecified"  # no_restriction | lax | strict | unspecified
    created_unix: Optional[int] = None

    def to_json(self) -> dict:
        return {"host": self.host, "name": self.name, "value": self.value, "path": self.path,
                "expiresUnix": self.expires_unix, "secure": self.secure,
                "httpOnly": self.http_only, "sameSite": self.same_site}


@dataclass
class Bookmark:
    title: str
    url: str
    folder: str = ""
    added_unix: Optional[int] = None

    def to_json(self) -> dict:
        return {"title": self.title, "url": self.url, "folder": self.folder, "addedUnix": self.added_unix}


@dataclass
class ReadResult:
    cookies: list = field(default_factory=list)
    bookmarks: list = field(default_factory=list)
    total_rows: int = 0
    undecryptable: int = 0
    app_bound: int = 0  # v20
    notes: list = field(default_factory=list)


SAMESITE_FROM_CHROMIUM = {-1: "unspecified", 0: "no_restriction", 1: "lax", 2: "strict"}
SAMESITE_TO_FIREFOX = {"unspecified": 0, "no_restriction": 0, "lax": 1, "strict": 2}
SAMESITE_FROM_FIREFOX = {0: "no_restriction", 1: "lax", 2: "strict"}


def chromium_time_to_unix(us: int) -> Optional[int]:
    if not us:
        return None
    try:
        return min(MAX_UNIX, max(0, int(us / 1_000_000 - CHROMIUM_EPOCH_DELTA)))
    except (OverflowError, ValueError):
        return None


# --------------------------------------------------------------------------- #
# Helpers
# --------------------------------------------------------------------------- #
def copy_sqlite(src: Path, tmp: Path) -> Path:
    """Copy a (possibly locked) sqlite file with its WAL/SHM next to it."""
    dst = tmp / src.name
    shutil.copy2(src, dst)
    for ext in ("-wal", "-shm"):
        side = Path(str(src) + ext)
        if side.exists():
            try:
                shutil.copy2(side, Path(str(dst) + ext))
            except OSError:
                pass
    return dst


def connect_ro(path: Path) -> sqlite3.Connection:
    con = sqlite3.connect(str(path))
    con.row_factory = sqlite3.Row
    return con


# --------------------------------------------------------------------------- #
# Chromium cookie decryption
# --------------------------------------------------------------------------- #
def _aes_cbc_decrypt(key: bytes, data: bytes) -> bytes:
    from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
    d = Cipher(algorithms.AES(key), modes.CBC(b" " * 16)).decryptor()
    raw = d.update(data) + d.finalize()
    pad = raw[-1]
    if not 1 <= pad <= 16:
        raise ValueError("bad padding")
    return raw[:-pad]


def _aes_gcm_decrypt(key: bytes, nonce: bytes, data: bytes) -> bytes:
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    return AESGCM(key).decrypt(nonce, data, None)


def _pbkdf2(password: bytes, iterations: int) -> bytes:
    return hashlib.pbkdf2_hmac("sha1", password, b"saltysalt", iterations, 16)


def _dpapi_unprotect(blob: bytes) -> bytes:
    class DataBlob(ctypes.Structure):
        _fields_ = [("cbData", ctypes.c_ulong), ("pbData", ctypes.POINTER(ctypes.c_char))]

    buf = ctypes.create_string_buffer(blob, len(blob))
    inp = DataBlob(len(blob), ctypes.cast(buf, ctypes.POINTER(ctypes.c_char)))
    out = DataBlob()
    if not ctypes.windll.crypt32.CryptUnprotectData(ctypes.byref(inp), None, None, None, None, 0, ctypes.byref(out)):
        raise OSError("CryptUnprotectData failed")
    try:
        return ctypes.string_at(out.pbData, out.cbData)
    finally:
        ctypes.windll.kernel32.LocalFree(out.pbData)


class KeyStore:
    """Lazily resolves the per-browser cookie encryption keys for this OS."""

    def __init__(self, browser: Browser, user_data_dir: Path, *, os_name: str = OS,
                 linux_v11_password: Optional[bytes] = None):
        self.b, self.dir, self.os = browser, user_data_dir, os_name
        self._v10: Optional[bytes] = None
        self._v11: Optional[bytes] = None
        self._v11_tried = False
        self._v11_override = linux_v11_password

    def v10(self) -> Optional[bytes]:
        if self._v10 is None:
            if self.os == "windows":
                self._v10 = self._windows_key()
            elif self.os == "mac":
                pw = self._mac_password()
                self._v10 = _pbkdf2(pw, 1003) if pw else None
            else:
                self._v10 = _pbkdf2(b"peanuts", 1)
        return self._v10

    def v11(self) -> Optional[bytes]:
        if not self._v11_tried:
            self._v11_tried = True
            pw = self._v11_override or self._linux_keyring_password()
            self._v11 = _pbkdf2(pw, 1) if pw else None
        return self._v11

    def _windows_key(self) -> Optional[bytes]:
        try:
            state = json.loads((self.dir / "Local State").read_text(encoding="utf-8"))
            enc = base64.b64decode(state["os_crypt"]["encrypted_key"])
            if enc.startswith(b"DPAPI"):
                enc = enc[5:]
            return _dpapi_unprotect(enc)
        except Exception:
            return None

    def _mac_password(self) -> Optional[bytes]:
        try:
            out = subprocess.run(["security", "find-generic-password", "-w", "-s", self.b.mac_service],
                                 capture_output=True, timeout=60, check=True)
            return out.stdout.strip()
        except Exception:
            return None

    def _linux_keyring_password(self) -> Optional[bytes]:
        try:
            import secretstorage  # type: ignore
            conn = secretstorage.dbus_init()
            for item in secretstorage.get_default_collection(conn).get_all_items():
                if item.get_label() == self.b.linux_label:
                    return item.get_secret()
        except Exception:
            pass
        for app in self.b.linux_apps:
            try:
                out = subprocess.run(["secret-tool", "lookup", "application", app],
                                     capture_output=True, timeout=30)
                if out.returncode == 0 and out.stdout.strip():
                    return out.stdout.strip()
            except Exception:
                continue
        return None


def decrypt_chromium_value(blob: bytes, host: str, keys: KeyStore) -> tuple[Optional[str], str]:
    """Return (plaintext, status) where status is ok | v20 | fail."""
    tag = blob[:3]
    try:
        if tag == b"v20":
            return None, "v20"
        if tag in (b"v10", b"v11") and keys.os == "windows":
            key = keys.v10()
            if not key:
                return None, "fail"
            plain = _aes_gcm_decrypt(key, blob[3:15], blob[15:])
        elif tag == b"v10":
            key = keys.v10()
            if not key:
                return None, "fail"
            plain = _aes_cbc_decrypt(key, blob[3:])
        elif tag == b"v11":
            key = keys.v11()
            if not key:
                return None, "fail"
            plain = _aes_cbc_decrypt(key, blob[3:])
        else:
            return None, "fail"
    except Exception:
        return None, "fail"
    # Chromium DB v24+ prefixes SHA-256(host_key) to the plaintext.
    if len(plain) >= 32 and plain[:32] == hashlib.sha256(host.encode("utf-8")).digest():
        plain = plain[32:]
    try:
        return plain.decode("utf-8"), "ok"
    except UnicodeDecodeError:
        return plain.decode("latin-1"), "ok"


# --------------------------------------------------------------------------- #
# Chromium readers
# --------------------------------------------------------------------------- #
def chromium_profiles(browser: Browser, user_data_dir: Path) -> list[Path]:
    found = []
    if (user_data_dir / "Network" / "Cookies").exists() or (user_data_dir / "Cookies").exists():
        found.append(user_data_dir)
    if not browser.flat or not found:
        for d in sorted(user_data_dir.iterdir()) if user_data_dir.is_dir() else []:
            if d.is_dir() and (d.name == "Default" or d.name.startswith("Profile ")) and \
               ((d / "Network" / "Cookies").exists() or (d / "Cookies").exists() or (d / "Bookmarks").exists()):
                found.append(d)
    return found


def read_chromium_cookies(profile: Path, browser: Browser, user_data_dir: Path, *,
                          os_name: str = OS, linux_v11_password: Optional[bytes] = None) -> ReadResult:
    res = ReadResult()
    db = profile / "Network" / "Cookies"
    if not db.exists():
        db = profile / "Cookies"
    if not db.exists():
        res.notes.append(f"no Cookies database in {profile.name}")
        return res
    keys = KeyStore(browser, user_data_dir, os_name=os_name, linux_v11_password=linux_v11_password)
    with tempfile.TemporaryDirectory() as tmp:
        con = connect_ro(copy_sqlite(db, Path(tmp)))
        try:
            cols = {r["name"] for r in con.execute("PRAGMA table_info(cookies)")}
            wanted = ["host_key", "name", "value", "encrypted_value", "path", "expires_utc",
                      "is_secure", "is_httponly", "samesite", "creation_utc"]
            sel = ", ".join(c if c in cols else f"NULL AS {c}" for c in wanted)
            for r in con.execute(f"SELECT {sel} FROM cookies"):
                res.total_rows += 1
                host = r["host_key"] or ""
                value = r["value"] or ""
                blob = bytes(r["encrypted_value"] or b"")
                if blob:
                    plain, status = decrypt_chromium_value(blob, host, keys)
                    if status == "v20":
                        res.app_bound += 1
                        continue
                    if plain is None:
                        res.undecryptable += 1
                        continue
                    value = plain
                res.cookies.append(Cookie(
                    host=host, name=r["name"], value=value, path=r["path"] or "/",
                    expires_unix=chromium_time_to_unix(r["expires_utc"] or 0),
                    secure=bool(r["is_secure"]), http_only=bool(r["is_httponly"]),
                    same_site=SAMESITE_FROM_CHROMIUM.get(r["samesite"] if r["samesite"] is not None else -1, "unspecified"),
                    created_unix=chromium_time_to_unix(r["creation_utc"] or 0)))
        finally:
            con.close()
    return res


def read_chromium_bookmarks(profile: Path) -> list[Bookmark]:
    f = profile / "Bookmarks"
    if not f.exists():
        return []
    try:
        data = json.loads(f.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return []
    out: list[Bookmark] = []
    roots = data.get("roots", {})
    root_names = {"bookmark_bar": "Bookmarks bar", "other": "Other bookmarks", "synced": "Mobile bookmarks"}

    def walk(node: dict, path: str):
        t = node.get("type")
        if t == "url":
            url = node.get("url", "")
            if url.split(":", 1)[0].lower() in ("http", "https", "ftp"):
                try:
                    added = chromium_time_to_unix(int(node.get("date_added", "0")))
                except ValueError:
                    added = None
                out.append(Bookmark(node.get("name") or url, url, path, added))
        elif t == "folder" or "children" in node:
            name = node.get("name", "")
            sub = f"{path}/{name}" if path and name else (name or path)
            for ch in node.get("children", []):
                walk(ch, sub)

    for key, node in roots.items():
        if isinstance(node, dict) and "children" in node:
            walk({"type": "folder", "name": root_names.get(key, node.get("name", key)),
                  "children": node["children"]}, "")
    return out


# --------------------------------------------------------------------------- #
# Gecko readers (source) and profile discovery
# --------------------------------------------------------------------------- #
def gecko_profiles(roots: list[Path]) -> list[tuple[str, Path, bool]]:
    """Return [(name, path, is_default)] from every profiles.ini under roots."""
    found = []
    for root in roots:
        ini = root / "profiles.ini"
        if not ini.exists():
            continue
        cp = configparser.RawConfigParser()
        cp.read(ini, encoding="utf-8")
        install_defaults = {cp[s].get("Default") for s in cp.sections() if s.startswith("Install")}
        for s in cp.sections():
            if not s.startswith("Profile"):
                continue
            rel = cp[s].get("Path")
            if not rel:
                continue
            p = root / rel if cp[s].get("IsRelative", "1") == "1" else Path(rel)
            is_def = cp[s].get("Default") == "1" or rel in install_defaults
            if p.is_dir():
                found.append((cp[s].get("Name", rel), p, is_def))
    return found


def gecko_expiry_to_unix(v: int) -> Optional[int]:
    if not v:
        return None
    if v > 10**11:  # milliseconds
        v //= 1000
    return min(MAX_UNIX, int(v))


def read_gecko(profile: Path, want_cookies=True, want_bookmarks=True) -> ReadResult:
    res = ReadResult()
    with tempfile.TemporaryDirectory() as tmp:
        if want_cookies and (profile / "cookies.sqlite").exists():
            con = connect_ro(copy_sqlite(profile / "cookies.sqlite", Path(tmp)))
            try:
                for r in con.execute("SELECT name, value, host, path, expiry, isSecure, isHttpOnly, sameSite, "
                                     "creationTime, originAttributes FROM moz_cookies"):
                    res.total_rows += 1
                    if r["originAttributes"]:  # container / private / partitioned cookies
                        continue
                    res.cookies.append(Cookie(
                        host=r["host"], name=r["name"], value=r["value"], path=r["path"] or "/",
                        expires_unix=gecko_expiry_to_unix(r["expiry"]),
                        secure=bool(r["isSecure"]), http_only=bool(r["isHttpOnly"]),
                        same_site=SAMESITE_FROM_FIREFOX.get(r["sameSite"], "unspecified"),
                        created_unix=int((r["creationTime"] or 0) / 1_000_000) or None))
            finally:
                con.close()
        if want_bookmarks and (profile / "places.sqlite").exists():
            con = connect_ro(copy_sqlite(profile / "places.sqlite", Path(tmp)))
            try:
                folders = {r["id"]: (r["parent"], r["title"] or "") for r in
                           con.execute("SELECT id, parent, title FROM moz_bookmarks WHERE type = 2")}
                root_names = {"menu": "Bookmarks menu", "toolbar": "Bookmarks bar",
                              "unfiled": "Other bookmarks", "mobile": "Mobile bookmarks"}
                for r in con.execute("SELECT b.parent, b.title, b.dateAdded, p.url FROM moz_bookmarks b "
                                     "JOIN moz_places p ON p.id = b.fk WHERE b.type = 1"):
                    url = r["url"] or ""
                    if url.split(":", 1)[0].lower() not in ("http", "https", "ftp"):
                        continue
                    parts, pid, guard = [], r["parent"], 0
                    while pid in folders and guard < 32:
                        parent, title = folders[pid]
                        if parent != 0 or title in root_names:
                            parts.append(root_names.get(title, title))
                        pid, guard = parent, guard + 1
                    parts = [p for p in reversed(parts) if p]
                    res.bookmarks.append(Bookmark(r["title"] or url, url, "/".join(parts),
                                                  int((r["dateAdded"] or 0) / 1_000_000) or None))
            finally:
                con.close()
    return res


# --------------------------------------------------------------------------- #
# cookies.txt (Netscape) reader
# --------------------------------------------------------------------------- #
def read_cookies_txt(path: Path) -> ReadResult:
    res = ReadResult()
    for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
        http_only = False
        if line.startswith("#HttpOnly_"):
            http_only, line = True, line[len("#HttpOnly_"):]
        if not line.strip() or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) < 7:
            continue
        domain, _flag, cpath, secure, expiry, name, value = parts[:7]
        res.total_rows += 1
        try:
            exp = int(expiry)
        except ValueError:
            exp = 0
        res.cookies.append(Cookie(host=domain, name=name, value=value, path=cpath or "/",
                                  expires_unix=min(MAX_UNIX, exp) if exp > 0 else None,
                                  secure=secure.upper() == "TRUE", http_only=http_only))
    return res


# --------------------------------------------------------------------------- #
# Writers
# --------------------------------------------------------------------------- #
def firefox_running(profile: Path) -> bool:
    lock = profile / "lock"
    if lock.is_symlink():  # posix: 'ip:+PID'
        try:
            pid = int(os.readlink(lock).split("+")[-1])
            os.kill(pid, 0)
            return True
        except (ValueError, OSError, ProcessLookupError):
            return False
    if OS == "windows" and (profile / "parent.lock").exists():
        try:
            fd = os.open(profile / "parent.lock", os.O_RDWR)
            os.close(fd)
            return False
        except OSError:
            return True
    return False


def detect_expiry_unit(con: sqlite3.Connection) -> str:
    row = con.execute("SELECT MAX(expiry) FROM moz_cookies").fetchone()
    if row and row[0]:
        return "ms" if row[0] > 10**11 else "s"
    return "ms"  # recent Firefox stores milliseconds; override with --expiry-unit


def write_firefox_cookies(profile: Path, cookies: list[Cookie], *, expiry_unit: str = "auto",
                          dry_run: bool = False) -> tuple[int, Optional[Path]]:
    db = profile / "cookies.sqlite"
    if not db.exists():
        raise SystemExit("error: cookies.sqlite not found - start Firefox once with this profile first")
    con = sqlite3.connect(str(db))
    try:
        cols = [r[1] for r in con.execute("PRAGMA table_info(moz_cookies)")]
        if not cols:
            raise SystemExit("error: moz_cookies table missing - start Firefox once with this profile first")
        unit = detect_expiry_unit(con) if expiry_unit == "auto" else expiry_unit
        if dry_run:
            return len(cookies), None
        backup = db.with_name(f"cookies.sqlite.bak-{time.strftime('%Y%m%d-%H%M%S')}")
        con.close()
        shutil.copy2(db, backup)
        con = sqlite3.connect(str(db))
        now = int(time.time())
        n = 0
        for c in cookies:
            exp_s = c.expires_unix if c.expires_unix else now + SESSION_IMPORT_DAYS * 86400
            exp = exp_s * 1000 if unit == "ms" else exp_s
            created = (c.created_unix or now) * 1_000_000
            ss = SAMESITE_TO_FIREFOX.get(c.same_site, 0)
            row = {"originAttributes": "", "name": c.name, "value": c.value, "host": c.host,
                   "path": c.path, "expiry": exp, "lastAccessed": now * 1_000_000,
                   "creationTime": created, "isSecure": int(c.secure), "isHttpOnly": int(c.http_only),
                   "inBrowserElement": 0, "sameSite": ss, "rawSameSite": ss, "schemeMap": 0}
            use = {k: v for k, v in row.items() if k in cols}
            con.execute(f"INSERT OR REPLACE INTO moz_cookies ({','.join(use)}) VALUES ({','.join('?' * len(use))})",
                        list(use.values()))
            n += 1
        con.commit()
        return n, backup
    finally:
        con.close()


def write_export_json(path: Path, source: str, cookies: list[Cookie], bookmarks: list[Bookmark]) -> None:
    doc = {"version": 1, "source": source,
           "exportedAt": dt.datetime.now(dt.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "cookies": [c.to_json() for c in cookies], "bookmarks": [b.to_json() for b in bookmarks]}
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False)
    try:
        os.chmod(path, 0o600)
    except OSError:
        pass


def write_bookmarks_html(path: Path, bookmarks: list[Bookmark]) -> None:
    tree: dict = {"_items": [], "_dirs": {}}
    for b in bookmarks:
        node = tree
        for part in [p for p in b.folder.split("/") if p]:
            node = node["_dirs"].setdefault(part, {"_items": [], "_dirs": {}})
        node["_items"].append(b)

    lines = ["<!DOCTYPE NETSCAPE-Bookmark-file-1>",
             '<META HTTP-EQUIV="Content-Type" CONTENT="text/html; charset=UTF-8">',
             "<TITLE>Bookmarks</TITLE>", "<H1>Bookmarks</H1>", "<DL><p>"]

    def emit(node: dict, depth: int):
        pad = "    " * depth
        for b in node["_items"]:
            add = f' ADD_DATE="{b.added_unix}"' if b.added_unix else ""
            lines.append(f'{pad}<DT><A HREF="{html.escape(b.url, quote=True)}"{add}>{html.escape(b.title)}</A>')
        for name, sub in node["_dirs"].items():
            lines.append(f"{pad}<DT><H3>{html.escape(name)}</H3>")
            lines.append(f"{pad}<DL><p>")
            emit(sub, depth + 1)
            lines.append(f"{pad}</DL><p>")

    emit(tree, 1)
    lines.append("</DL><p>")
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


# --------------------------------------------------------------------------- #
# Discovery
# --------------------------------------------------------------------------- #
def detect_sources() -> list[dict]:
    out = []
    for b in BROWSERS.values():
        for d in existing(b.paths.get(OS, [])):
            profs = chromium_profiles(b, d)
            if profs:
                out.append({"id": b.id, "name": b.name, "engine": "chromium", "dir": d,
                            "profiles": [p.name if p != d else "(root)" for p in profs]})
    for bid, (name, roots) in GECKO_FAMILY.items():
        profs = gecko_profiles(existing(roots.get(OS, [])))
        if profs:
            out.append({"id": bid, "name": name, "engine": "gecko", "dir": profs[0][1].parent,
                        "profiles": [p[0] for p in profs]})
    return out


def pick_firefox_destination(explicit: Optional[str]) -> Optional[Path]:
    if explicit:
        return Path(explicit)
    profs = gecko_profiles(existing(GECKO_ROOTS[OS]))
    if not profs:
        return None
    defaults = [p for p in profs if p[2]] or profs
    release = [p for p in defaults if "default-release" in p[1].name]
    return (release or defaults)[0][1]


# --------------------------------------------------------------------------- #
# CLI
# --------------------------------------------------------------------------- #
def collect(args) -> tuple[ReadResult, list[str]]:
    total = ReadResult()
    labels: list[str] = []

    def merge(r: ReadResult):
        total.cookies += r.cookies
        total.bookmarks += r.bookmarks
        total.total_rows += r.total_rows
        total.undecryptable += r.undecryptable
        total.app_bound += r.app_bound
        total.notes += r.notes

    if args.cookies_txt:
        merge(read_cookies_txt(Path(args.cookies_txt)))
        labels.append("cookies.txt")

    selected: list[dict] = []
    if args.source_dir:
        engine = args.engine or "chromium"
        base = BROWSERS.get(args.source if args.source in BROWSERS else "chrome")
        selected.append({"id": args.source or "custom", "name": "custom", "engine": engine,
                         "dir": Path(args.source_dir), "browser": base})
    elif args.source:
        detected = detect_sources()
        ids = [d["id"] for d in detected] if args.source == "all" else [s.strip() for s in args.source.split(",")]
        for d in detected:
            if d["id"] in ids:
                selected.append(d)
        missing = set(ids) - {d["id"] for d in selected}
        if missing and args.source != "all":
            raise SystemExit(f"error: not found on this machine: {', '.join(sorted(missing))}")

    for s in selected:
        label = s["id"]
        if s["engine"] == "gecko" and not args.source_dir:
            profs = gecko_profiles(existing(GECKO_FAMILY[s["id"]][1].get(OS, [])))
            if args.source_profile:
                profs = [p for p in profs if p[0] == args.source_profile or p[1].name == args.source_profile]
            elif not args.all_profiles:
                profs = [p for p in profs if p[2]] or profs[:1]
            for _, p, _ in profs:
                merge(read_gecko(p, not args.no_cookies, not args.no_bookmarks))
        elif s["engine"] == "gecko":
            merge(read_gecko(Path(s["dir"]), not args.no_cookies, not args.no_bookmarks))
        else:
            b = s.get("browser") or BROWSERS[s["id"]]
            udir = Path(s["dir"])
            profs = chromium_profiles(b, udir) or ([udir] if (udir / "Network").exists() else [])
            if args.source_profile:
                profs = [p for p in profs if p.name == args.source_profile or
                         (args.source_profile == "(root)" and p == udir)]
            elif not args.all_profiles:
                profs = [p for p in profs if p.name in ("Default", udir.name) or p == udir] or profs[:1]
            for p in profs:
                if not args.no_cookies:
                    merge(read_chromium_cookies(p, b, udir))
                if not args.no_bookmarks:
                    merge(ReadResult(bookmarks=read_chromium_bookmarks(p)))
        labels.append(label)
    return total, labels


def dedupe(cookies: list[Cookie]) -> list[Cookie]:
    seen: dict = {}
    for c in cookies:
        seen[(c.name, c.host, c.path)] = c
    return list(seen.values())


def filter_domains(cookies: list[Cookie], domains: Optional[str]) -> list[Cookie]:
    if not domains:
        return cookies
    wanted = [d.strip().lstrip(".").lower() for d in domains.split(",") if d.strip()]
    return [c for c in cookies if any(c.host.lstrip(".").lower().endswith(w) for w in wanted)]


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description="Import cookies and bookmarks from other browsers into Skink / Firefox.")
    ids = ", ".join(list(BROWSERS) + list(GECKO_FAMILY))
    p.add_argument("--from", dest="source", help=f"browser id, comma list, or 'all' ({ids})")
    p.add_argument("--list", action="store_true", help="list browsers and profiles found on this machine")
    p.add_argument("--source-dir", help="custom user-data / profile directory")
    p.add_argument("--engine", choices=["chromium", "gecko"], help="engine for --source-dir (default chromium)")
    p.add_argument("--source-profile", help="profile folder/name to read (default: Default)")
    p.add_argument("--all-profiles", action="store_true", help="read every profile")
    p.add_argument("--cookies-txt", help="also read a Netscape cookies.txt file")
    p.add_argument("--to-firefox", nargs="?", const="auto", metavar="PROFILE",
                   help="write cookies into a Firefox profile (path, or auto)")
    p.add_argument("--expiry-unit", choices=["auto", "s", "ms"], default="auto")
    p.add_argument("--export", metavar="FILE", help="write skink-import.json for the Android app")
    p.add_argument("--bookmarks-html", metavar="FILE", help="write Netscape bookmarks HTML")
    p.add_argument("--domains", help="only these domains (comma list, subdomains included)")
    p.add_argument("--no-cookies", action="store_true")
    p.add_argument("--no-bookmarks", action="store_true")
    p.add_argument("--dry-run", action="store_true")
    p.add_argument("--force", action="store_true", help="skip the Firefox-is-running check")
    return p


def main(argv: Optional[list[str]] = None) -> int:
    args = build_parser().parse_args(argv)

    if args.list:
        found = detect_sources()
        if not found:
            print("No supported browsers found.")
        for d in found:
            print(f"{d['id']:<12} {d['name']:<20} {d['dir']}  profiles: {', '.join(d['profiles'])}")
        return 0
    if not (args.source or args.source_dir or args.cookies_txt):
        print("Nothing to import. Use --list, then --from <browser> (or --cookies-txt FILE).", file=sys.stderr)
        return 1

    try:
        res, labels = collect(args)
    except SystemExit as e:
        print(e, file=sys.stderr)
        return 1

    cookies = dedupe(filter_domains(res.cookies, args.domains))
    bookmarks = res.bookmarks
    print(f"Sources: {', '.join(labels) or '-'}")
    print(f"Cookies: {len(cookies)} readable of {res.total_rows} rows; "
          f"{res.undecryptable} undecryptable; {res.app_bound} app-bound (v20, unsupported)")
    top = {}
    for c in cookies:
        d = c.host.lstrip(".")
        top[d] = top.get(d, 0) + 1
    if top:
        print("Top domains:", ", ".join(f"{d} ({n})" for d, n in sorted(top.items(), key=lambda x: -x[1])[:8]))
    print(f"Bookmarks: {len(bookmarks)}")
    for n in res.notes:
        print("note:", n)
    if res.app_bound:
        print("hint: Chrome/Edge 127+ lock cookies with app-bound encryption. Export them with a cookies.txt "
              "extension (e.g. 'Get cookies.txt LOCALLY') and re-run with --cookies-txt FILE.")

    if args.dry_run:
        print("Dry run: nothing written.")
        return 2 if (res.undecryptable or res.app_bound) else 0

    if args.export:
        write_export_json(Path(args.export), "+".join(labels), cookies, bookmarks)
        print(f"Wrote {args.export} (0600). WARNING: it contains live login sessions - treat it like a "
              "password and delete it after importing.")
    if args.bookmarks_html:
        write_bookmarks_html(Path(args.bookmarks_html), bookmarks)
        print(f"Wrote {args.bookmarks_html}")
    if args.to_firefox:
        dest = pick_firefox_destination(None if args.to_firefox == "auto" else args.to_firefox)
        if not dest:
            print("error: no Firefox profile found", file=sys.stderr)
            return 1
        if firefox_running(dest) and not args.force:
            print("error: Firefox looks like it is running on this profile - close it (or use --force)",
                  file=sys.stderr)
            return 1
        n, backup = write_firefox_cookies(dest, cookies, expiry_unit=args.expiry_unit)
        print(f"Wrote {n} cookies into {dest.name}; backup: {backup.name if backup else '-'}")

    return 2 if (res.undecryptable or res.app_bound) else 0


if __name__ == "__main__":
    sys.exit(main())
