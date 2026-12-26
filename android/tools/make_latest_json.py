#!/usr/bin/env python3
"""정식 서명한 릴리스 APK에서 앱이 새 판을 읽는 latest.json을 만든다. 표준 라이브러리만 쓴다.

쓰는 법: python3 tools/make_latest_json.py <APK> <바뀐 것을 적은 글 파일> <출력 파일>
판 번호와 versionCode는 APK에서 읽는다. ANDROID_HOME의 빌드 도구(aapt2, apksigner)와 자바가 있어야 한다.
앱(feature/update의 Release.kt)이 받지 않을 것이면 만들지 않고 까닭을 알린다.
올리는 차례는 README 「릴리스」에 있다.
"""

import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

APP_ID = "kr.hossam.lecturestudio.android"
DOWNLOADS = "https://github.com/leekh4232/hossam-lecture-studio/releases/download"
# 앱이 받는 가장 큰 크기(Release.kt의 MAX_APK, GitHub.kt의 MAX_JSON)
MAX_APK = 500 * 1024 * 1024
MAX_JSON = 1024 * 1024


def build_tools() -> Path:
    home = os.environ.get("ANDROID_HOME") or sys.exit("ANDROID_HOME이 잡혀 있지 않습니다.")
    versions = [path for path in Path(home, "build-tools").glob("*") if re.fullmatch(r"\d+\.\d+\.\d+", path.name)]
    if not versions:
        sys.exit(f"빌드 도구가 없습니다: {home}/build-tools")
    return max(versions, key=lambda path: [int(part) for part in path.name.split(".")])


def run(tool: str, *args: str) -> str:
    # Windows의 apksigner는 .bat이라 확장자까지 찾아야 한다
    path = next(build_tools().glob(f"{tool}.*"), build_tools() / tool)
    done = subprocess.run([path, *args], capture_output=True, encoding="utf-8")
    if done.returncode != 0:
        sys.exit(f"{tool}이 APK를 받지 않았습니다.\n{done.stdout}{done.stderr}")
    return done.stdout


def latest(apk: Path, notes: str) -> dict:
    badging = run("aapt2", "dump", "badging", str(apk))
    package = re.search(r"^package: name='([^']*)' versionCode='(\d+)' versionName='([^']*)'", badging, re.M)
    if not package:
        sys.exit("APK에서 앱 ID와 판 번호를 읽지 못했습니다.")
    app_id, code, version = package.groups()
    if app_id != APP_ID:
        sys.exit(f"릴리스 앱이 아닙니다: {app_id}")
    if not re.fullmatch(r"(0|[1-9]\d{0,5})(\.(0|[1-9]\d{0,5})){2}", version):
        sys.exit(f"판 번호가 숫자 셋이 아닙니다: {version}")
    name = f"hossam-lecture-studio-android-{version}.apk"
    if apk.name != name:
        sys.exit(f"APK의 이름은 {name}이어야 합니다: {apk.name}")
    if apk.stat().st_size > MAX_APK:
        sys.exit("APK가 앱이 받는 크기(500MB)보다 큽니다.")
    if not notes:
        sys.exit("바뀐 것이 비어 있습니다.")
    return {
        "version": version,
        # 앱은 받은 APK에서 직접 읽는다. 다음 판을 낼 때 사람이 견주려고 적는다
        "versionCode": int(code),
        "notes": notes,
        "url": f"{DOWNLOADS}/android-v{version}/{name}",
        "size": apk.stat().st_size,
        "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
    }


def main() -> None:
    if len(sys.argv) != 4:
        sys.exit("쓰는 법: python3 tools/make_latest_json.py <APK> <바뀐 것을 적은 글 파일> <출력 파일>")
    apk, notes, output = map(Path, sys.argv[1:])
    signers = run("apksigner", "verify", "--print-certs", str(apk))
    result = latest(apk, notes.read_text(encoding="utf-8").strip())
    text = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
    if len(text.encode("utf-8")) > MAX_JSON:
        sys.exit("바뀐 것이 너무 깁니다(latest.json은 1MB까지).")
    output.write_text(text, encoding="utf-8")
    print(text + signers, end="")


if __name__ == "__main__":
    main()
