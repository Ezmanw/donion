#!/usr/bin/env python3
"""Install / uninstall the Skink theme into a Firefox profile (stdlib only)."""
from __future__ import annotations

import argparse
import configparser
import os
import shutil
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
OS = "windows" if sys.platform.startswith("win") else "mac" if sys.platform == "darwin" else "linux"
BEGIN, END = "// >>> skink >>>", "// <<< skink <<<"
CSS_FILES = ["userChrome.css", "userContent.css"]

ROOTS = {
    "windows": [r"%APPDATA%\Mozilla\Firefox"],
    "mac": ["~/Library/Application Support/Firefox"],
    "linux": ["~/.mozilla/firefox", "~/snap/firefox/common/.mozilla/firefox",
              "~/.var/app/org.mozilla.firefox/.mozilla/firefox"],
}
POLICY_DIRS = {
    "windows": [r"C:\Program Files\Mozilla Firefox\distribution"],
    "mac": ["/Applications/Firefox.app/Contents/Resources/distribution"],
    "linux": ["/usr/lib/firefox/distribution", "/usr/lib/firefox-esr/distribution", "/opt/firefox/distribution"],
}


def profiles() -> list[tuple[Path, bool]]:
    out = []
    for t in ROOTS[OS]:
        root = Path(os.path.expandvars(os.path.expanduser(t)))
        ini = root / "profiles.ini"
        if not ini.exists():
            continue
        cp = configparser.RawConfigParser()
        cp.read(ini, encoding="utf-8")
        inst = {cp[s].get("Default") for s in cp.sections() if s.startswith("Install")}
        for s in cp.sections():
            if s.startswith("Profile") and cp[s].get("Path"):
                rel = cp[s]["Path"]
                p = root / rel if cp[s].get("IsRelative", "1") == "1" else Path(rel)
                if p.is_dir():
                    out.append((p, cp[s].get("Default") == "1" or rel in inst))
    return out


def choose_profile(explicit: str | None) -> Path:
    if explicit:
        return Path(explicit)
    ps = profiles()
    if not ps:
        sys.exit("error: no Firefox profile found; run Firefox once or pass --profile PATH")
    defaults = [p for p, d in ps if d] or [p for p, _ in ps]
    return next((p for p in defaults if "default-release" in p.name), defaults[0])


def locked(profile: Path) -> bool:
    lock = profile / "lock"
    if lock.is_symlink():
        try:
            os.kill(int(os.readlink(lock).split("+")[-1]), 0)
            return True
        except (ValueError, OSError):
            return False
    if (profile / "parent.lock").exists() and OS == "windows":
        try:
            os.close(os.open(profile / "parent.lock", os.O_RDWR))
            return False
        except OSError:
            return True
    return False


def strip_block(text: str) -> str:
    if BEGIN not in text:
        return text
    pre, rest = text.split(BEGIN, 1)
    post = rest.split(END, 1)[1] if END in rest else ""
    return (pre.rstrip("\n") + "\n" + post.lstrip("\n")).lstrip("\n")


def install(profile: Path, dry: bool) -> None:
    chrome = profile / "chrome"
    userjs = profile / "user.js"
    stamp = time.strftime("%Y%m%d-%H%M%S")
    backup = profile / f"skink-backup-{stamp}"
    # Only back up files that are the user's own, never our previous install.
    existing = [chrome / f for f in CSS_FILES
                if (chrome / f).exists() and "Skink -" not in (chrome / f).read_text(encoding="utf-8", errors="ignore")[:300]]
    base = strip_block(userjs.read_text(encoding="utf-8")) if userjs.exists() else ""
    print(f"Profile: {profile}")
    if dry:
        print("[dry-run] would back up:", [p.name for p in existing] + (["user.js"] if base.strip() else []))
        print("[dry-run] would copy:", CSS_FILES, "and merge user.js")
        return
    if existing or base.strip():
        backup.mkdir(exist_ok=True)
        for p in existing:
            shutil.copy2(p, backup / p.name)
        if base.strip():
            (backup / "user.js").write_text(base, encoding="utf-8")
        print(f"Backed up your existing files to {backup.name}")
    chrome.mkdir(exist_ok=True)
    for f in CSS_FILES:
        shutil.copy2(HERE / "chrome" / f, chrome / f)
    mine = (HERE / "user.js").read_text(encoding="utf-8").strip()
    present = {ln.strip() for ln in base.splitlines()}
    lines = [ln for ln in mine.splitlines() if ln.strip().startswith("//") or ln.strip() not in present]
    userjs.write_text((base.rstrip("\n") + "\n\n" if base.strip() else "") +
                      f"{BEGIN}\n" + "\n".join(lines) + f"\n{END}\n", encoding="utf-8")
    print("Installed userChrome.css, userContent.css and user.js. Restart Firefox.")


def uninstall(profile: Path, dry: bool) -> None:
    chrome, userjs = profile / "chrome", profile / "user.js"
    print(f"Profile: {profile}")
    backups = sorted(profile.glob("skink-backup-*"))
    if dry:
        print("[dry-run] would remove Skink CSS + user.js block;",
              f"restore from {backups[0].name}" if backups else "no backup to restore")
        return
    for f in CSS_FILES:
        (chrome / f).unlink(missing_ok=True)
    if userjs.exists():
        rest = strip_block(userjs.read_text(encoding="utf-8"))
        userjs.write_text(rest, encoding="utf-8") if rest.strip() else userjs.unlink()
    if backups:  # oldest backup = the user's original files
        for p in backups[0].iterdir():
            dest = userjs if p.name == "user.js" else chrome / p.name
            chrome.mkdir(exist_ok=True)
            if p.name == "user.js" and userjs.exists():
                continue
            shutil.copy2(p, dest)
        print(f"Restored originals from {backups[0].name}")
    print("Uninstalled. Restart Firefox.")


def policies(dry: bool) -> None:
    src = HERE / "policies" / "policies.json"
    for d in POLICY_DIRS[OS]:
        dest = Path(d)
        if dest.parent.exists():
            if dry:
                print(f"[dry-run] would copy policies.json to {dest}")
                return
            try:
                dest.mkdir(exist_ok=True)
                shutil.copy2(src, dest / "policies.json")
                print(f"Installed policies.json to {dest}")
            except PermissionError:
                cmd = (f'copy "{src}" "{dest}\\policies.json" (run as Administrator)' if OS == "windows"
                       else f'sudo mkdir -p "{dest}" && sudo cp "{src}" "{dest}/policies.json"')
                print("Need elevated rights. Run:\n  " + cmd)
            return
    print(f"Firefox install dir not found; copy {src} to <Firefox>/distribution/policies.json manually.")


def main() -> int:
    ap = argparse.ArgumentParser(description="Install the Skink theme into a Firefox profile")
    ap.add_argument("--profile")
    ap.add_argument("--uninstall", action="store_true")
    ap.add_argument("--with-policies", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--force", action="store_true", help="ignore the Firefox-is-running check")
    a = ap.parse_args()
    prof = choose_profile(a.profile)
    if locked(prof) and not a.force:
        sys.exit("error: Firefox is running on this profile; close it or use --force")
    (uninstall if a.uninstall else install)(prof, a.dry_run)
    if a.with_policies and not a.uninstall:
        policies(a.dry_run)
    return 0


if __name__ == "__main__":
    sys.exit(main())
