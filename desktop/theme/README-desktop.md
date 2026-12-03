# Skink for desktop (Firefox / Gecko)

Standard Firefox layout (tab strip on top, nav bar below, normal sidebar and bookmarks toolbar) with
Material 3 Expressive styling: tonal purple palette, pill address bar, rounded tabs, springy motion.
Nothing is moved or hidden. It is a customised stock Firefox, not a fork; a real fork means building
`mozilla-central` yourself (hours, tens of GB).

Written against Firefox 130+. The CSS prefers Firefox's own custom properties over deep selectors, but
selector names drift between releases. If something looks unstyled, inspect it with the Browser Toolbox
(`devtools.chrome.enabled` in `about:config`) and adjust `chrome/userChrome.css`.

## Install
Close Firefox first, then:

    python3 install.py                 # default profile (or: --profile /path/to/profile)
    python3 install.py --dry-run       # show what would happen
    python3 install.py --with-policies # also installs policies.json (telemetry off, uBlock Origin offered)

Windows: `py install.py`. Restart Firefox afterwards. Your existing `chrome/` files and `user.js` are backed up
to `skink-backup-<time>` inside the profile, and `--uninstall` restores them.

## Bring your data over
Use the importer in `../../tools/browser_import` (Chrome, Edge, Brave, Opera, Vivaldi, Firefox family...):

    python3 ../../tools/browser_import/browser_import.py --list
    python3 ../../tools/browser_import/browser_import.py --from opera --to-firefox --bookmarks-html bookmarks.html

Then in Firefox: Library > Import and Backup > Import Bookmarks from HTML.
