"""Commit+push local changes (when any) and always trigger a RoseGram release.

Every run dispatches .github/workflows/upstream-release.yml with
force_build=true, so a signed arm64 build + GitHub Release + @ros3Gram post
happens even when upstream had no new commits.

Usage: python bin/scripts/push_and_release.py [-m "commit msg"] [--no-trigger] [--dry-run]

Auth: uses GH_TOKEN from the environment, else the Git Credential Manager
token already used for git push.
"""

import argparse
import json
import os
import subprocess
import sys
import time
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

REPO = "RevEngine3r/roseGram"
WORKFLOW = "upstream-release.yml"
API = "https://api.github.com"
GIT_ID = ("-c", "user.name=RevEngine3r",
          "-c", "user.email=91720115+RevEngine3r@users.noreply.github.com")
# Regenerated build churn, never part of a release commit.
CHURN = ("TMessagesProj/objectbox-models/default.json",)
ROOT: Path = Path.cwd()


def git(*args: str, capture: bool = False) -> str:
    proc = subprocess.run(("git", *args), check=True, cwd=ROOT,
                          text=True, capture_output=capture)
    return proc.stdout if capture else ""


def dirty_files() -> list[str]:
    for rel in CHURN:
        if (ROOT / rel).exists():
            git("checkout", "--", rel)
    # ignore-submodules=dirty: media/jlatexmath carry intentional content-only patches
    out = git("status", "--porcelain", "--ignore-submodules=dirty", capture=True)
    return [line[3:] for line in out.splitlines() if line.strip()]


def gh_token() -> str:
    tok = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    if tok:
        return tok
    proc = subprocess.run(("git", "credential", "fill"),
                          input="protocol=https\nhost=github.com\n\n",
                          text=True, capture_output=True, check=True, cwd=ROOT)
    for line in proc.stdout.splitlines():
        if line.startswith("password="):
            return line[len("password="):]
    sys.exit("no GH_TOKEN and no credential for github.com")


def api_call(method: str, path: str, token: str, body: dict | None = None) -> int:
    req = urllib.request.Request(
        f"{API}/{path}", method=method,
        headers={"Authorization": f"Bearer {token}",
                 "Accept": "application/vnd.github+json",
                 "User-Agent": "rosegram-push-and-release",
                 "Content-Type": "application/json"},
        data=json.dumps(body).encode() if body else None)
    try:
        with urllib.request.urlopen(req) as resp:
            resp.read()
            return resp.status
    except urllib.error.HTTPError as e:
        print(e.read().decode(errors="replace"), file=sys.stderr)
        return e.code


def main() -> int:
    global ROOT
    ap = argparse.ArgumentParser()
    ap.add_argument("-m", "--message", help="commit message (default: chore date)")
    ap.add_argument("--no-trigger", action="store_true", help="commit+push only")
    ap.add_argument("--dry-run", action="store_true", help="show changes, do nothing")
    args = ap.parse_args()

    ROOT = Path(subprocess.run(("git", "rev-parse", "--show-toplevel"),
                               check=True, text=True,
                               capture_output=True).stdout.strip())
    branch = git("rev-parse", "--abbrev-ref", "HEAD", capture=True).strip()
    if branch == "HEAD":
        branch = "main"

    files = dirty_files()
    if files:
        print(f"{len(files)} changed file(s):")
        print("\n".join(f"  {f}" for f in files[:20]))
        if args.dry_run:
            print("dry-run: would commit+push, then dispatch the release workflow")
            return 0
        msg = args.message or ("chore: local changes "
                               f"{datetime.now(timezone.utc):%Y-%m-%d %H:%M}Z")
        git("add", "-A")
        git(*GIT_ID, "commit", "-m", msg)
        git("push", "origin", f"HEAD:{branch}")
        print(f"pushed commit: {git('rev-parse', '--short', 'HEAD', capture=True).strip()}")
    else:
        print("working tree clean, nothing to push")
        if args.dry_run:
            return 0

    if args.no_trigger:
        return 0
    token = gh_token()
    status = api_call(
        "POST", f"repos/{REPO}/actions/workflows/{WORKFLOW}/dispatches", token,
        {"ref": branch, "inputs": {"force_build": True}})
    print(f"workflow_dispatch {WORKFLOW} (force_build): HTTP {status}")
    return 0 if status == 204 else 1


if __name__ == "__main__":
    sys.exit(main())
