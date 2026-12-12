"""Build with the pinned inputs using an isolated, caller-selected work directory."""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

from fetch_assets import prepare

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--work-dir", required=True, type=Path)
    parser.add_argument("--sdk", type=Path)
    parser.add_argument("--gradle", default="gradle")
    parser.add_argument("--python-build", default=sys.executable)
    parser.add_argument("--asset-archive", type=Path)
    parser.add_argument("--release-base")
    parser.add_argument("--release", action="store_true")
    parser.add_argument("--write-locks", action="store_true")
    args = parser.parse_args()
    work = args.work_dir.resolve()
    work.mkdir(parents=True, exist_ok=True)
    executable = str(Path(shutil.which(args.gradle) or args.gradle).resolve())
    version_env = os.environ.copy()
    version_env["GRADLE_USER_HOME"] = str(work / "gradle-home")
    version = subprocess.check_output([executable, "--version"], text=True, env=version_env)
    if "Gradle 8.11.1" not in version:
        raise ValueError("Install Gradle 8.11.1")
    python_executable = shutil.which(args.python_build) or args.python_build
    python_version = subprocess.check_output([python_executable, "-c", "import sys;print('%s.%s'%sys.version_info[:2])"], text=True).strip()
    if python_version != "3.13":
        raise ValueError("Chaquopy requires a CPython 3.13 build interpreter")
    sdk_value = str(args.sdk.resolve()) if args.sdk else os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk_value:
        raise ValueError("Supply --sdk or ANDROID_HOME")
    env = os.environ.copy()
    env.update(ANDROID_HOME=sdk_value, ANDROID_SDK_ROOT=sdk_value,
               ANDROID_USER_HOME=str(work / "android-user"), GRADLE_USER_HOME=str(work / "gradle-home"),
               TEMP=str(work / "tmp"), TMP=str(work / "tmp"), PIP_CACHE_DIR=str(work / "pip-cache"))
    env.pop("GRADLE_RO_DEP_CACHE", None)
    for name in ["android-user", "tmp", "pip-cache"]:
        (work / name).mkdir(exist_ok=True)
    assets = prepare(work / "inputs", args.asset_archive.resolve() if args.asset_archive else None, args.release_base)
    command = [executable, "--no-daemon", "--console=plain", "--max-workers=2", "--project-cache-dir", str(work / "project-cache"),
               "-p", str(ROOT), "-PbuildOutputRoot=" + str(work / "app"),
               "-PortAar=" + str(assets / "downloads/onnxruntime-android-1.23.2.aar"),
               "-PportPython=" + str(Path(python_executable).resolve()),
               "-PfixedAssets=" + str(assets / "assets"),
               "-PpinnedWheelDirectory=" + str(assets / "wheels")]
    if args.write_locks:
        command.extend(["--write-locks", "--write-verification-metadata", "sha256"])
    command.append(":app:assembleRelease" if args.release else ":app:assembleDebug")
    subprocess.run(command, env=env, check=True)
    if args.release:
        subprocess.run([python_executable, str(ROOT / "tools/normalize_code_paths.py"), str(work / "app/outputs/apk/release/app-release-unsigned.apk")], check=True)
    variant = "release" if args.release else "debug"
    print("Built APK directory: " + str(work / "app/outputs/apk" / variant))


if __name__ == "__main__":
    main()
