const DEFAULT_STATUS = {
  version: 2,
  enabled: true,
  title: "Maintenance en cours",
  message: "CINEVO est temporairement indisponible. Nos équipes travaillent à rétablir le service. Merci de votre patience.",
  updatedAt: null
};

const ALLOWED_ORIGINS = new Set([
  "https://gamblingshield.github.io",
  "http://127.0.0.1:5500",
  "http://localhost:5500"
]);

function corsHeaders(origin) {
  const headers = {
    "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
    "Access-Control-Allow-Headers": "Authorization, Content-Type, apikey",
    "Access-Control-Max-Age": "86400",
    "Vary": "Origin"
  };
  if (ALLOWED_ORIGINS.has(origin)) headers["Access-Control-Allow-Origin"] = origin;
  return headers;
}

function json(data, status, origin) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      ...corsHeaders(origin),
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store, max-age=0"
    }
  });
}

async function readStatus(env) {
  const raw = await env.MAINTENANCE_KV.get("status");
  if (!raw) return DEFAULT_STATUS;
  try {
    const value = JSON.parse(raw);
    if (value.version !== 2) return DEFAULT_STATUS;
    return {
      version: 2,
      enabled: value.enabled !== false,
      title: String(value.title || DEFAULT_STATUS.title).slice(0, 100),
      message: String(value.message || DEFAULT_STATUS.message).slice(0, 600),
      updatedAt: value.updatedAt || null
    };
  } catch {
    return DEFAULT_STATUS;
  }
}

async function verifyAdministrator(request, env) {
  const authorization = request.headers.get("Authorization") || "";
  const token = authorization.match(/^Bearer\s+(.+)$/i)?.[1];
  if (!token || !env.SUPABASE_URL || !env.SUPABASE_PUBLISHABLE_KEY) return false;

  try {
    const response = await fetch(env.SUPABASE_URL.replace(/\/$/, "") + "/auth/v1/user", {
      headers: {
        apikey: env.SUPABASE_PUBLISHABLE_KEY,
        Authorization: "Bearer " + token
      }
    });
    if (!response.ok) return false;
    const user = await response.json();
    const metadata = user?.app_metadata || {};
    return metadata.role === "admin" || metadata.cinevo_role === "admin";
  } catch {
    return false;
  }
}

export default {
  async fetch(request, env) {
    const origin = request.headers.get("Origin") || "";
    const url = new URL(request.url);

    if (origin && !ALLOWED_ORIGINS.has(origin)) {
      return json({ error: "Origine non autorisée." }, 403, "");
    }

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders(origin) });
    }

    if (url.pathname === "/status" && request.method === "GET") {
      try {
        return json(await readStatus(env), 200, origin);
      } catch {
        return json({ error: "Statut de maintenance temporairement indisponible." }, 503, origin);
      }
    }

    if (url.pathname === "/admin" && request.method === "POST") {
      if (!await verifyAdministrator(request, env)) {
        return json({ error: "Accès administrateur refusé." }, 403, origin);
      }

      let body;
      try {
        body = await request.json();
      } catch {
        return json({ error: "Corps JSON invalide." }, 400, origin);
      }

      if (!body || !["enable", "disable"].includes(body.action)) {
        return json({ error: "Action inconnue." }, 400, origin);
      }

      try {
        const previous = await readStatus(env);
        const status = {
          version: 2,
          enabled: body.action === "enable",
          title: String(body.title || previous.title || DEFAULT_STATUS.title).trim().slice(0, 100),
          message: String(body.message || previous.message || DEFAULT_STATUS.message).trim().slice(0, 600),
          updatedAt: new Date().toISOString()
        };
        await env.MAINTENANCE_KV.put("status", JSON.stringify(status));
        return json(status, 200, origin);
      } catch {
        return json({ error: "Impossible d'enregistrer le statut dans Cloudflare KV." }, 503, origin);
      }
    }

    return json({ error: "Not found" }, 404, origin);
  }
};
