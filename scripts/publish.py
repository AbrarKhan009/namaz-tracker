#!/usr/bin/env python3
"""Prepare docs/ (GitHub Pages) for a release.

Usage: python3 scripts/publish.py "What's new text" [--apk path/to/app-release.apk]

- copies www/index.html to docs/app/index.html (self-update content)
- copies the signed APK to docs/download/NamazTracker.apk (when --apk is given)
- writes docs/version.json with the APK version from android/app/build.gradle,
  the content version from the <meta name="content-version"> tag and its SHA-256
"""
import hashlib, json, re, shutil, sys
from pathlib import Path

root = Path(__file__).resolve().parent.parent
site = "https://abrarkhan009.github.io/namaz-tracker/"
notes = sys.argv[1] if len(sys.argv) > 1 and not sys.argv[1].startswith("--") else ""
apk = sys.argv[sys.argv.index("--apk") + 1] if "--apk" in sys.argv else None

html = (root / "www/index.html").read_bytes()
cv = int(re.search(rb'<meta name="content-version" content="(\d+)"', html).group(1))
gradle = (root / "android/app/build.gradle").read_text()
code = int(re.search(r"versionCode (\d+)", gradle).group(1))
name = re.search(r'versionName "([^"]+)"', gradle).group(1)

(root / "docs/app").mkdir(parents=True, exist_ok=True)
(root / "docs/app/index.html").write_bytes(html)
if apk:
    (root / "docs/download").mkdir(parents=True, exist_ok=True)
    shutil.copyfile(apk, root / "docs/download/NamazTracker.apk")

version = {
    "apkVersionCode": code,
    "apkVersionName": name,
    "apkUrl": site + "download/NamazTracker.apk",
    "minApkVersionCode": 3,
    "contentVersion": cv,
    "contentUrl": site + "app/index.html",
    "contentSha256": hashlib.sha256(html).hexdigest(),
    "notes": notes,
}
(root / "docs/version.json").write_text(json.dumps(version, indent=2) + "\n")
print(json.dumps(version, indent=2))
