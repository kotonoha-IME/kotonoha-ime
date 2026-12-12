"""Fetch the fixed arm64 build inputs and verify every byte before use."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import sys
import tempfile
from urllib.error import HTTPError, URLError
from urllib.parse import urljoin
from urllib.request import urlopen
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify(path, item):
    return path.is_file() and path.stat().st_size == item["bytes"] and sha256(path) == item["sha256"]


def obtain(item, destination, base=None, local=None):
    destination.parent.mkdir(parents=True, exist_ok=True)
    if verify(destination, item):
        return destination
    if local and not verify(local, item):
        raise ValueError("Local asset failed SHA-256 verification: " + local.name)
    url = item.get("url")
    if not local and not url:
        if not base:
            raise ValueError("Supply --asset-archive or --release-base for " + item["name"])
        url = urljoin(base.rstrip("/") + "/", item["name"])
    with tempfile.NamedTemporaryFile(dir=destination.parent, delete=False) as tmp:
        temporary = Path(tmp.name)
    try:
        with (local.open("rb") if local else urlopen(url, timeout=60)) as source, temporary.open("wb") as target:
            shutil.copyfileobj(source, target)
        if not verify(temporary, item):
            raise ValueError("Downloaded asset failed SHA-256 verification: " + item["name"])
        temporary.replace(destination)
    finally:
        temporary.unlink(missing_ok=True)
    return destination


def prepare(cache, archive=None, base=None):
    lock = json.loads((ROOT / "BUILD_REQUIREMENTS.lock.json").read_bytes())
    if lock["abi"] != "arm64-v8a":
        raise ValueError("This release only supports arm64-v8a")
    cache.mkdir(parents=True, exist_ok=True)
    packed = obtain(lock["bundle"], cache / lock["bundle"]["name"], base, archive)
    with zipfile.ZipFile(packed) as container:
        if container.testzip() is not None:
            raise ValueError("Corrupt fixed asset archive")
        if len(container.namelist()) != len(set(container.namelist())):
            raise ValueError("Duplicate ZIP entries")
        expected = lock["bundle_members"]
        if set(container.namelist()) != set(expected):
            raise ValueError("Unexpected ZIP member list")
        for name, item in expected.items():
            relative = Path(name)
            if relative.is_absolute() or ".." in relative.parts or "\\" in name or ":" in name:
                raise ValueError("Unsafe archive member")
            target = cache / relative
            if verify(target, item):
                continue
            target.parent.mkdir(parents=True, exist_ok=True)
            content = container.read(name)
            if len(content) != item["bytes"] or hashlib.sha256(content).hexdigest() != item["sha256"]:
                raise ValueError("Invalid ZIP member: " + name)
            with tempfile.NamedTemporaryFile(dir=target.parent, delete=False) as temp:
                temporary = Path(temp.name)
            try:
                temporary.write_bytes(content)
                temporary.replace(target)
            finally:
                temporary.unlink(missing_ok=True)
    for item in lock["direct_downloads"]:
        obtain(item, cache / "downloads" / item["name"])
    for path in sorted((cache / "wheels").glob("*.whl")):
        with zipfile.ZipFile(path) as wheel:
            metadata = next(name for name in wheel.namelist() if name.endswith(".dist-info/WHEEL"))
            if "android_24_arm64_v8a" not in wheel.read(metadata).decode("utf-8"):
                raise ValueError("Unsupported wheel ABI: " + path.name)
    print("Verified fixed build assets for arm64-v8a.")
    return cache


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--cache", type=Path, default=ROOT / ".build-assets")
    parser.add_argument("--asset-archive", type=Path)
    parser.add_argument("--release-base")
    args = parser.parse_args()
    try:
        prepare(args.cache.resolve(), args.asset_archive.resolve() if args.asset_archive else None, args.release_base)
    except (ValueError, OSError, HTTPError, URLError, zipfile.BadZipFile) as error:
        print("Asset preparation failed: " + str(error), file=sys.stderr)
        sys.exit(1)
