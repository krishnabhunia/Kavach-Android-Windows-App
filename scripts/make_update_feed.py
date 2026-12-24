#!/usr/bin/env python3
"""Writes latest.json, the update feed the Kavach apps read.

Usage: make_update_feed.py <version> <dir> <owner/repo>

<dir> must hold the release files, named as published:
  KavachKid_<v>.apk  KavachFamily_<v>.apk  KavachDesktop_Setup_<v>.exe  KavachDesktop_<v>.exe
  KavachDesktop_<v>.dmg
Every entry gets its download URL in <owner/repo>'s release claude-v<v> and its SHA-256.
<owner/repo> is the Kavach repo itself (public); it is written in lower case, the
form the apps compare against.
"""
import datetime
import hashlib
import json
import os
import re
import sys


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def main(argv):
    if len(argv) != 4:
        sys.exit(__doc__)
    version, folder, repo = argv[1], argv[2], argv[3]
    if not re.fullmatch(r"\d+\.\d+(\.\d+)?", version):
        sys.exit(f"bad version {version!r}")
    tag = f"claude-v{version}"
    if not re.fullmatch(r"[A-Za-z0-9._-]+/[A-Za-z0-9._-]+", repo):
        sys.exit(f"bad repo {repo!r}")
    base = f"https://github.com/{repo.lower()}/releases/download/{tag}/"

    def entry(name):
        path = os.path.join(folder, name)
        if not os.path.isfile(path):
            sys.exit(f"missing {path}")
        return {"url": base + name, "sha256": sha256(path)}

    feed = {
        "version": version,
        "tag": tag,
        "publishedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "android": {
            "KavachKid": entry(f"KavachKid_{version}.apk"),
            "KavachFamily": entry(f"KavachFamily_{version}.apk"),
        },
        "windows": {
            "installer": entry(f"KavachDesktop_Setup_{version}.exe"),
            "portable": entry(f"KavachDesktop_{version}.exe"),
        },
        # Kavach Desktop for macOS (Apple silicon), since 1.25.0.
        "mac": {
            "dmg": entry(f"KavachDesktop_{version}.dmg"),
        },
    }
    with open(os.path.join(folder, "latest.json"), "w", encoding="utf-8") as f:
        json.dump(feed, f, indent=2)
        f.write("\n")
    print(json.dumps(feed, indent=2))


if __name__ == "__main__":
    main(sys.argv)
