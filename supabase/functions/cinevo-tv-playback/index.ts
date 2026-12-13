// Cinevo authenticated playback gateway — draft implementation.
// Deploy only after the private-table migration is applied and client integration is tested.
// This endpoint is intentionally TV-only: the current Android TV app allows Premium/Ultra.
const ALLOWED_WEB_ORIGIN = "https://gamblingshield.github.io";

export function corsHeadersFor(origin: string | null) {
  const headers: Record<string, string> = {
    "Access-Control-Allow-Headers": "authorization, apikey, content-type",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Vary": "Origin",
    "Content-Type": "application/json; charset=utf-8",
    "Cache-Control": "no-store",
  };
  if (origin === ALLOWED_WEB_ORIGIN) headers["Access-Control-Allow-Origin"] = ALLOWED_WEB_ORIGIN;
  return headers;
}


function json(body: unknown, status = 200, origin: string | null = null) {
  return new Response(JSON.stringify(body), { status, headers: corsHeadersFor(origin) });
}

export function sanitizeForPlan(value: unknown, plan: string, parentKey = ""): unknown {
  if (Array.isArray(value)) return value.map((item) => sanitizeForPlan(item, plan, parentKey));
  const isStreamField = /^(streamurl|streamurlvo|streambackup)$/i.test(parentKey);

  // Some legacy streamUrl values are JSON-encoded quality maps.
  if (typeof value === "string" && value.trim().startsWith("{")) {
    try {
      return sanitizeForPlan(JSON.parse(value), plan, parentKey);
    } catch {
      // An unknown/malformed stream representation cannot safely be sent to Premium.
      return plan === "premium" && isStreamField ? null : value;
    }
  }

  // Plain stream URLs and legacy "auto" fallbacks have no declared quality.
  // They could resolve to a 4K master, so Premium receives neither.
  if (typeof value === "string" && plan === "premium" &&
      (isStreamField || /^auto$/i.test(parentKey))) return null;
  if (!value || typeof value !== "object") return value;

  const input = value as Record<string, unknown>;
  const qualityKeys = ["720p", "1080p", "4k"];
  const hasQualityMap = qualityKeys.some((key) => typeof input[key] === "string" && input[key] !== "");
  if (hasQualityMap) {
    const allowed = plan === "ultra" ? ["4k", "1080p", "720p"] : ["1080p", "720p"];
    const filtered: Record<string, unknown> = {};
    for (const key of allowed) {
      if (typeof input[key] === "string" && input[key] !== "") filtered[key] = input[key];
    }
    for (const [key, child] of Object.entries(input)) {
      // "auto" is a legacy fallback URL with no declared quality. Premium
      // must not receive it because it could resolve to a 4K master.
      if (plan === "premium" && /^auto$/i.test(key) && typeof child === "string") continue;
      if (!qualityKeys.includes(key)) filtered[key] = sanitizeForPlan(child, plan, key);
    }
    return filtered;
  }

  return Object.fromEntries(
    Object.entries(input).map(([key, child]) => [key, sanitizeForPlan(child, plan, key)]),
  );
}

if (import.meta.main) {
  Deno.serve(async (req: Request) => {
  const origin = req.headers.get("Origin");
  if (origin && origin !== ALLOWED_WEB_ORIGIN) return json({ error: "origin_not_allowed" }, 403, origin);
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: corsHeadersFor(origin) });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405, origin);

  const supabaseUrl = Deno.env.get("SUPABASE_URL");
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY");
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  if (!supabaseUrl || !anonKey || !serviceKey) {
    console.error("Missing required Supabase function environment variables");
    return json({ error: "server_not_configured" }, 500, origin);
  }

  const authorization = req.headers.get("Authorization") ?? "";
  const tokenMatch = authorization.match(/^Bearer\s+(.+)$/i);
  if (!tokenMatch) return json({ error: "unauthorized" }, 401, origin);

  let body: { catalog_id?: unknown };
  try {
    body = await req.json();
  } catch {
    return json({ error: "invalid_json" }, 400, origin);
  }
  const catalogId = typeof body.catalog_id === "string" ? body.catalog_id.trim() : "";
  if (!catalogId || catalogId.length > 200) return json({ error: "invalid_catalog_id" }, 400, origin);

  // Validate the caller's access token against Supabase Auth; never trust a client email or plan.
  const authResponse = await fetch(`${supabaseUrl}/auth/v1/user`, {
    headers: { apikey: anonKey, Authorization: `Bearer ${tokenMatch[1]}` },
  });
  if (!authResponse.ok) return json({ error: "unauthorized" }, 401, origin);
  const authUser = await authResponse.json();
  const email = typeof authUser.email === "string" ? authUser.email.trim().toLowerCase() : "";
  if (!email) return json({ error: "account_email_required" }, 403, origin);

  const serviceHeaders = {
    apikey: serviceKey,
    Authorization: `Bearer ${serviceKey}`,
    Accept: "application/json",
  };
  const memberUrl = new URL(`${supabaseUrl}/rest/v1/cinevo_members`);
  memberUrl.searchParams.set("email", `eq.${email}`);
  memberUrl.searchParams.set("select", "plan,role");
  memberUrl.searchParams.set("limit", "2");
  const memberResponse = await fetch(memberUrl, { headers: serviceHeaders });
  if (!memberResponse.ok) {
    console.error("Member entitlement lookup failed", memberResponse.status);
    return json({ error: "entitlement_check_failed" }, 503, origin);
  }
  const members = await memberResponse.json();
  // cinevo_members.email is the table's primary key in production. Keep the
  // defensive row-count check so unexpected schema drift or API behavior fails closed.
  if (!Array.isArray(members) || members.length !== 1) {
    return json({ error: "entitlement_not_unique" }, 403, origin);
  }
  const member = members[0];
  const plan = typeof member?.plan === "string" ? member.plan.toLowerCase() : "free";
  if (!member || !["premium", "ultra"].includes(plan)) {
    return json({ error: "tv_subscription_required" }, 403, origin);
  }

  const playbackUrl = new URL(`${supabaseUrl}/rest/v1/cinevo_playback`);
  playbackUrl.searchParams.set("catalog_id", `eq.${catalogId}`);
  playbackUrl.searchParams.set("select", "playback_data");
  playbackUrl.searchParams.set("limit", "1");
  const playbackResponse = await fetch(playbackUrl, { headers: serviceHeaders });
  if (!playbackResponse.ok) {
    console.error("Private playback lookup failed", playbackResponse.status);
    return json({ error: "playback_lookup_failed" }, 503, origin);
  }
  const rows = await playbackResponse.json();
  if (!Array.isArray(rows) || !rows[0]?.playback_data) return json({ error: "playback_not_found" }, 404, origin);

  return json({
    catalog_id: catalogId,
    plan,
    playback_data: sanitizeForPlan(rows[0].playback_data, plan),
  }, 200, origin);
  });
}
