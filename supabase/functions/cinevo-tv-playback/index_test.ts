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

Deno.test("Premium filters quality maps inside stream_sources", () => {
  const result = sanitizeForPlan({
    stream_sources: {
      vf: {
        "4k": "vf-4k",
        "1080p": "vf-1080",
        "720p": "vf-720",
      },
      vo: {
        "4k": "vo-4k",
        "1080p": "vo-1080",
      },
    },
  }, "premium") as {
    stream_sources: Record<string, Record<string, unknown>>;
  };

  for (const source of Object.values(result.stream_sources)) {
    if ("4k" in source) throw new Error("Premium response leaked a nested 4K source");
  }
  if (result.stream_sources.vf["1080p"] !== "vf-1080") {
    throw new Error("Premium VF 1080p source missing");
  }
  if (result.stream_sources.vo["1080p"] !== "vo-1080") {
    throw new Error("Premium VO 1080p source missing");
  }
});

Deno.test("Ultra filtering is recursive inside source maps and episode arrays", () => {
  const result = sanitizeForPlan({
    stream_sources: {
      main: { "4k": "main-4k", "1080p": "main-1080" },
    },
    episodes: [{
      streamUrl: {
        "4k": "episode-4k",
        "1080p": "episode-1080",
        "720p": "episode-720",
      },
    }],
  }, "ultra") as {
    stream_sources: { main: Record<string, unknown> };
    episodes: Array<{ streamUrl: Record<string, unknown> }>;
  };

  if (result.stream_sources.main["4k"] !== "main-4k") {
    throw new Error("Ultra source map lost 4K");
  }
  if (result.episodes[0].streamUrl["4k"] !== "episode-4k") {
    throw new Error("Ultra episode map lost 4K");
  }
});


Deno.test("Premium never receives an ambiguous auto fallback URL", () => {
  const result = sanitizeForPlan({
    stream_sources: {
      "4k": "source-4k",
      "1080p": "source-1080",
      "720p": "source-720",
      "auto": "unclassified-fallback-url",
    },
  }, "premium") as { stream_sources: Record<string, unknown> };

  if ("auto" in result.stream_sources) {
    throw new Error("Premium response leaked an unclassified auto fallback URL");
  }
  if (result.stream_sources["1080p"] !== "source-1080") {
    throw new Error("Premium 1080p source missing");
  }
});


Deno.test("Premium rejects an auto-only legacy source map", () => {
  const result = sanitizeForPlan({
    stream_sources: { auto: "unclassified-fallback-url" },
  }, "premium") as { stream_sources: { auto: unknown } };

  if (result.stream_sources.auto !== null) {
    throw new Error("Premium received an auto-only unclassified source");
  }
});
