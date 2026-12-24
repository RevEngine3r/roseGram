// SPDX-License-Identifier: GPL-2.0-or-later
//
// GitHub release-asset mirror — Cloudflare Worker.
//
// Telegram's Bot API servers cannot fetch github.com (IP-blocked), so CI
// serves release APK URLs through this worker: the request path is passed
// through verbatim onto https://github.com and the response is streamed
// back with zero buffering.
//
//   https://<worker-host>/RevEngine3r/roseGram/releases/download/<tag>/<file>.apk
//     -> https://github.com/RevEngine3r/roseGram/releases/download/<tag>/<file>.apk
//        -> (GitHub 302) objects.githubusercontent.com  (followed + streamed)
//
// Deploy as a normal Worker (not a Snippet — the stream needs a real
// Worker runtime), e.g. Dashboard -> Workers & Pages -> Create -> Worker.
// The allowlist below keeps this from being an open GitHub proxy.

const UPSTREAM = "https://github.com";

const ALLOW_PREFIXES = [
  "/RevEngine3r/roseGram/releases/download/",
];

// GitHub sometimes 429s the default Cloudflare-Workers UA.
const FETCH_HEADERS = {
  "user-agent": "roseGram-release-fetch/1.0",
  "accept": "*/*",
};

const COPY_RESPONSE_HEADERS = [
  "content-type",
  "content-length",
  "content-disposition",
  "last-modified",
  "etag",
];

export default {
  async fetch(request) {
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method Not Allowed", { status: 405 });
    }

    const url = new URL(request.url);
    const path = url.pathname; // still percent-encoded; GitHub re-decodes it

    if (!ALLOW_PREFIXES.some((p) => path.startsWith(p))) {
      return new Response("Forbidden path", { status: 403 });
    }
    // Telegram's URL fetcher requires a recognizable extension in the path.
    if (!/\.apk$/i.test(path)) {
      return new Response("Only .apk assets are mirrored", { status: 403 });
    }

    const upstream = await fetch(UPSTREAM + path + url.search, {
      method: request.method,
      headers: FETCH_HEADERS,
      redirect: "follow",
    });

    const headers = new Headers();
    for (const name of COPY_RESPONSE_HEADERS) {
      const value = upstream.headers.get(name);
      if (value) headers.set(name, value);
    }
    // Releases are immutable per tag, but the redirect chain is not ours to
    // cache aggressively; one hour absorbs retries without stale pinning.
    headers.set("cache-control", "public, max-age=3600");

    // upstream.body streams straight through — no 55 MB buffering.
    return new Response(upstream.body, {
      status: upstream.status,
      statusText: upstream.statusText,
      headers,
    });
  },
};
