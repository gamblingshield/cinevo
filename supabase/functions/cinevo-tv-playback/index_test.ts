import { corsHeadersFor, sanitizeForPlan } from "./index.ts";

Deno.test("CORS allows only the configured Cinevo web origin", () => {
  const allowed = corsHeadersFor("https://gamblingshield.github.io");
  if (allowed["Access-Control-Allow-Origin"] !== "https://gamblingshield.github.io") {
    throw new Error("Configured web origin was not allowed");
  }
  const denied = corsHeadersFor("https://attacker.example");
  if ("Access-Control-Allow-Origin" in denied) {
    throw new Error("Untrusted origin received an allow-origin header");
  }
  const native = corsHeadersFor(null);
  if ("Access-Control-Allow-Origin" in native) {
    throw new Error("Native request unexpectedly received an allow-origin header");
  }
});

Deno.test("Premium receives 1080p and 720p but never 4K", () => {
  const result = sanitizeForPlan({
    "4k": "https://media.example/4k.m3u8",
    "1080p": "https://media.example/1080.m3u8",
    "720p": "https://media.example/720.m3u8",
  }, "premium") as Record<string, unknown>;

  if ("4k" in result) throw new Error("Premium response leaked 4K");
  if (result["1080p"] !== "https://media.example/1080.m3u8") throw new Error("1080p missing");
  if (result["720p"] !== "https://media.example/720.m3u8") throw new Error("720p missing");
});

Deno.test("Ultra receives all supported quality variants", () => {
  const result = sanitizeForPlan({
    "4k": "4k-url",
    "1080p": "1080-url",
    "720p": "720-url",
  }, "ultra") as Record<string, unknown>;

  for (const key of ["4k", "1080p", "720p"]) {
    if (result[key] !== ({ "4k": "4k-url", "1080p": "1080-url", "720p": "720-url" } as Record<string, string>)[key]) {
      throw new Error(`Ultra missing ${key}`);
    }
  }
});

Deno.test("Premium filtering also parses JSON-encoded quality maps", () => {
  const encoded = JSON.stringify({
    "4k": "4k-secret-url",
    "1080p": "1080-url",
    "720p": "720-url",
  });
  const result = sanitizeForPlan(encoded, "premium") as Record<string, unknown>;

  if ("4k" in result) throw new Error("JSON-encoded 4K URL leaked to Premium");
  if (result["1080p"] !== "1080-url") throw new Error("JSON-encoded 1080p missing");
});

Deno.test("Filtering is recursive for episode arrays and nested stream fields", () => {
  const result = sanitizeForPlan({
    episodes: [{
      streamUrl: JSON.stringify({
        "4k": "episode-4k",
        "1080p": "episode-1080",
      }),
    }],
  }, "premium") as { episodes: Array<{ streamUrl: Record<string, unknown> }> };

  const stream = result.episodes[0].streamUrl;
  if ("4k" in stream) throw new Error("Nested episode leaked 4K");
  if (stream["1080p"] !== "episode-1080") throw new Error("Nested 1080p missing");
});

Deno.test("Premium does not receive an ambiguous plain stream URL", () => {
  const result = sanitizeForPlan({
    streamUrl: "https://media.example/unknown-quality.m3u8",
  }, "premium") as Record<string, unknown>;
  if (result.streamUrl !== null) throw new Error("Premium received a stream URL with unknown quality");
});

Deno.test("Premium does not receive malformed JSON in a stream field", () => {
  const result = sanitizeForPlan({
    streamUrl: "{not-valid-json",
  }, "premium") as Record<string, unknown>;
  if (result.streamUrl !== null) throw new Error("Premium received an unparseable stream field");
});

Deno.test("Ultra retains a plain stream URL when no quality map exists", () => {
  const plain = "https://media.example/movie.m3u8";
  const result = sanitizeForPlan({ streamUrl: plain }, "ultra") as Record<string, unknown>;
  if (result.streamUrl !== plain) throw new Error("Ultra plain stream URL unexpectedly changed");
});
