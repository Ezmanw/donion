# browser_import

Imports **cookies and bookmarks** from other browsers into Firefox/Skink, and exports a file the Skink
Android app can import. Passwords are intentionally not imported.

Sources: Chrome, Chrome Beta, Chromium, Edge, Brave, Vivaldi, Opera, Opera GX, Yandex, Arc,
Firefox, LibreWolf, Floorp, Zen, Waterfox, or a Netscape `cookies.txt`.

    python3 browser_import.py --list                                   # what it can see
    python3 browser_import.py --from opera --dry-run                    # counts only, writes nothing
    python3 browser_import.py --from chrome --to-firefox                # into your default Firefox profile (close Firefox first)
    python3 browser_import.py --from all --export skink-import.json     # for the phone
    python3 browser_import.py --from brave --all-profiles --bookmarks-html bookmarks.html
    python3 browser_import.py --cookies-txt cookies.txt --export skink-import.json
    python3 browser_import.py --from edge --domains github.com,google.com --to-firefox

Options worth knowing: `--source-profile "Profile 1"`, `--all-profiles`, `--source-dir PATH --engine chromium`,
`--expiry-unit s|ms` (see below), `--force`.

## Phone
Copy `skink-import.json` to the phone, then Skink > Settings > Import from another browser. Cookies are
injected through a built-in WebExtension (`cookies.set`), bookmarks go into Skink's library. The file holds live
login sessions: treat it like a password and delete it afterwards.
Opera/Chrome on Android can't be read directly (their data is private to the app), so always export from a desktop.

## Limits
- Chrome/Edge 127+ may protect cookies with app-bound encryption (`v20`). Those can't be decrypted outside the
  browser. The tool counts and reports them; use a "Get cookies.txt LOCALLY"-style extension and `--cookies-txt`.
- Linux `v11` cookies need the desktop keyring (`secretstorage` or `secret-tool`). macOS asks for Keychain access.
- Firefox stores cookie expiry in seconds or milliseconds depending on version. `auto` looks at your existing cookies;
  on a brand-new profile it assumes ms. If imported cookies vanish immediately, rerun with `--expiry-unit s`.
- Session cookies (no expiry) are imported with a 7-day expiry.
