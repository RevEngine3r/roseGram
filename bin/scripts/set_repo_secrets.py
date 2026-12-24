"""Publish roseGram release secrets/variables to GitHub Actions.

Reads only local files (keystore, release.env, local.properties) plus the
ROSEGRAM_BOT_TOKEN environment variable; encrypts with the repo's Actions
public key and PUTs through the REST API. Requires GH_TOKEN in the
environment (Git Credential Manager's token works).

Usage: GH_TOKEN=... ROSEGRAM_BOT_TOKEN=... python bin/scripts/set_repo_secrets.py
"""

import base64
import json
import os
import sys
import urllib.request
from pathlib import Path

from nacl.public import PublicKey, SealedBox

REPO = "RevEngine3r/roseGram"
API = "https://api.github.com"
CHANNEL_ID = "-1005681384965"
ROOT = Path(__file__).resolve().parents[2]


def api(method: str, path: str, body: dict | None = None) -> tuple[int, dict]:
    req = urllib.request.Request(
        f"{API}/{path}",
        method=method,
        headers={
            "Authorization": f"Bearer {os.environ['GH_TOKEN']}",
            "Accept": "application/vnd.github+json",
            "User-Agent": "rosegram-release-setup",
        },
        data=json.dumps(body).encode() if body is not None else None,
    )
    try:
        with urllib.request.urlopen(req) as resp:
            return resp.status, json.loads(resp.read() or b"{}")
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


def env_file(path: Path) -> dict[str, str]:
    out = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line.startswith("export "):
            line = line[len("export "):]
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            out[k.strip()] = v.strip().strip('"').strip("'")
    return out


def main() -> int:
    keystore = ROOT / "TMessagesProj" / "rosegram-release.keystore"
    signing = env_file(ROOT / "bin" / "scripts" / "release.env")
    app = env_file(ROOT / "local.properties")

    secrets = {
        "ROSEGRAM_KEYSTORE_B64": base64.b64encode(keystore.read_bytes()).decode(),
        "KEYSTORE_PASS": signing["KEYSTORE_PASS"],
        "ALIAS_PASS": signing["ALIAS_PASS"],
        "ALIAS_NAME": signing["ALIAS_NAME"],
        "ROSEGRAM_BOT_TOKEN": os.environ["ROSEGRAM_BOT_TOKEN"],
        "LOCAL_PROPERTIES": base64.b64encode(
            f"TELEGRAM_APP_ID={app['TELEGRAM_APP_ID']}\n"
            f"TELEGRAM_APP_HASH={app['TELEGRAM_APP_HASH']}\n".encode()
        ).decode(),
    }

    status, key = api("GET", f"repos/{REPO}/actions/secrets/public-key")
    if status != 200:
        print(f"public-key request failed: {status} {key}")
        return 1
    box = SealedBox(PublicKey(base64.b64decode(key["key"])))

    for name, value in secrets.items():
        status, body = api(
            "PUT",
            f"repos/{REPO}/actions/secrets/{name}",
            {
                "encrypted_value": base64.b64encode(
                    box.encrypt(value.encode())
                ).decode(),
                "key_id": key["key_id"],
            },
        )
        print(f"secret {name}: {status}")
        if status not in (201, 204):
            print(f"  {body}")

    var = {"name": "ROSEGRAM_CHANNEL_ID", "value": CHANNEL_ID}
    status, body = api("PUT", f"repos/{REPO}/actions/variables/ROSEGRAM_CHANNEL_ID", var)
    if status == 404:
        status, body = api("POST", f"repos/{REPO}/actions/variables", var)
    print(f"variable ROSEGRAM_CHANNEL_ID: {status}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
