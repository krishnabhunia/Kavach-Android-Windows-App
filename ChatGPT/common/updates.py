"""GitHub release discovery and authenticated-digest-verified Windows updates."""
from __future__ import annotations

from dataclasses import dataclass
import hashlib
import hmac
from pathlib import Path
import re
import shutil
import tempfile
from urllib.parse import urlsplit
import zipfile

import requests

REPOSITORY = "krishnabhunia/kavach-android-windows-app"
API = f"https://api.github.com/repos/{REPOSITORY}"
VERSION_PATTERN = re.compile(r"^v?(\d+)\.(\d+)\.(\d+)(?:-beta\.(\d+)(?:\.(\d+))?)?$")
MAX_DOWNLOAD = 512 * 1024 * 1024


def version_key(value: str) -> tuple[int, ...]:
    match = VERSION_PATTERN.fullmatch(value)
    if not match:
        raise ValueError("Unsupported version format")
    major, minor, patch, beta, attempt = match.groups()
    return int(major), int(minor), int(patch), int(beta is None), int(beta or 0), int(attempt or 0)


@dataclass(frozen=True)
class Release:
    version: str
    asset_url: str
    sha256: str
    page_url: str


def headers(token: str = "") -> dict:
    result = {"Accept": "application/vnd.github+json", "User-Agent": "Kavach-Updater",
              "X-GitHub-Api-Version": "2022-11-28"}
    if token:
        result["Authorization"] = f"Bearer {token}"
    return result


def latest_release(current: str, include_beta: bool = False, token: str = "") -> Release | None:
    response = requests.get(API + "/releases?per_page=100", headers=headers(token), timeout=(8, 20),
                            allow_redirects=False)
    if response.status_code in (401, 403, 404):
        raise ValueError("Cannot read releases. For this private repository, save a GitHub token with read-only Contents access.")
    if response.is_redirect:
        raise ValueError("GitHub API redirects are not permitted for release metadata.")
    response.raise_for_status()
    candidates = []
    for release in response.json():
        version = release.get("tag_name", "").removeprefix("v")
        if not VERSION_PATTERN.fullmatch(version) or release.get("draft"):
            continue
        if not include_beta and (release.get("prerelease") or "-beta." in version):
            continue
        if version_key(version) <= version_key(current):
            continue
        asset = next((item for item in release.get("assets", [])
                      if item.get("name") == f"Kavach_{version}.zip"), None)
        if asset:
            digest = asset.get("digest") or ""
            candidates.append(Release(version, asset.get("url", ""), digest.removeprefix("sha256:"),
                                      f"https://github.com/{REPOSITORY}/releases/tag/v{version}"))
    return max(candidates, key=lambda item: version_key(item.version), default=None)


def download_installer(release: Release, token: str = "", destination: Path | None = None) -> Path:
    """Download only the configured repo's asset and extract exactly one installer.

    The SHA-256 comes from the authenticated GitHub API, not from inside the ZIP.
    The GitHub token is never forwarded to the redirected asset host.
    """
    if not re.fullmatch(re.escape(API) + r"/releases/assets/\d+", release.asset_url):
        raise ValueError("Unexpected release asset URL")
    if not re.fullmatch(r"[0-9a-fA-F]{64}", release.sha256):
        raise ValueError("GitHub has not supplied a SHA-256 digest. Automatic installation is blocked.")
    version_key(release.version)
    directory = destination or Path(tempfile.mkdtemp(prefix="Kavach-update-"))
    directory.mkdir(parents=True, exist_ok=True)
    archive_path = directory / "release.zip.part"
    auth_headers = headers(token)
    auth_headers["Accept"] = "application/octet-stream"
    response = requests.get(release.asset_url, headers=auth_headers, timeout=(8, 60), stream=True,
                            allow_redirects=False)
    try:
        if response.is_redirect:
            target = response.headers.get("Location", "")
            parsed = urlsplit(target)
            if parsed.scheme != "https" or not (parsed.hostname or "").endswith(".githubusercontent.com") or parsed.username:
                raise ValueError("Untrusted release download redirect")
            response.close()
            response = requests.get(target, headers={"Accept": "application/octet-stream", "User-Agent": "Kavach-Updater"},
                                    timeout=(8, 60), stream=True, allow_redirects=False)
        if response.is_redirect:
            raise ValueError("Unexpected additional release redirect")
        response.raise_for_status()
        digest = hashlib.sha256()
        size = 0
        with archive_path.open("wb") as output:
            for chunk in response.iter_content(1024 * 1024):
                size += len(chunk)
                if size > MAX_DOWNLOAD:
                    raise ValueError("Release exceeds the 512 MB download limit")
                digest.update(chunk)
                output.write(chunk)
        if not hmac.compare_digest(digest.hexdigest().lower(), release.sha256.lower()):
            raise ValueError("Release checksum mismatch. Nothing was installed.")
        with zipfile.ZipFile(archive_path) as archive:
            member = archive.getinfo(f"windows-x64/Kavach_{release.version}.exe")
            if member.file_size > MAX_DOWNLOAD or member.is_dir():
                raise ValueError("Invalid installer size")
            target = directory / f"Kavach_{release.version}.exe"
            with archive.open(member) as source, target.open("wb") as output:
                shutil.copyfileobj(source, output, 1024 * 1024)
        return target
    finally:
        response.close()
        archive_path.unlink(missing_ok=True)
