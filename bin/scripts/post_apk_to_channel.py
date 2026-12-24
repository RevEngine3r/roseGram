#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-2.0-or-later
"""Post the release APK document to the updates channel and print its message id.

api.telegram.org is unusable for this: bots may only multipart-upload 50 MB,
and its URL fetcher only accepts media file types (.apk is rejected on any
host — verified 2026-12-24). Raw MTProto with a plain bot token via the
TeamPGM pyrogram fork takes the full user-sized upload budget instead.

Env: ROSEGRAM_BOT_TOKEN, TELEGRAM_APP_ID, TELEGRAM_APP_HASH (bot-token logins
still need API credentials), optional TG_PROXY=socks5://host:port.
Usage: post_apk_to_channel.py <apk path> <chat id> [caption]
"""
import asyncio
import os
import sys
import tempfile

from pyrogram import Client


def proxy_from_env():
    url = os.environ.get("TG_PROXY", "")
    if not url.startswith("socks5://"):
        return None
    hostport = url[len("socks5://"):].rstrip("/").split(":")
    return {"scheme": "socks5", "hostname": hostport[0], "port": int(hostport[1])}


async def main():
    apk, chat_id = sys.argv[1], int(sys.argv[2])
    caption = sys.argv[3] if len(sys.argv) > 3 else ""
    proxy = proxy_from_env()
    if proxy:
        print(f"Using proxy {proxy['hostname']}:{proxy['port']}", file=sys.stderr)
    async with Client(
        "rosegram-release-post",
        api_id=int(os.environ["TELEGRAM_APP_ID"]),
        api_hash=os.environ["TELEGRAM_APP_HASH"],
        bot_token=os.environ["ROSEGRAM_BOT_TOKEN"],
        workdir=tempfile.mkdtemp(prefix="rosegram-tg-"),
        proxy=proxy,
    ) as client:
        me = await client.get_me()
        print(f"Logged in as bot @{me.username}", file=sys.stderr)
        msg = await client.send_document(chat_id, apk, caption=caption)
        print(f"Uploaded {msg.document.file_name} "
              f"({msg.document.file_size} bytes) as message {msg.id}",
              file=sys.stderr)
        print(msg.id)


if __name__ == "__main__":
    asyncio.run(main())
