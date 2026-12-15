/**
 * Shadow Chess License & @ShadowChessKeyBot Cloudflare Worker
 *
 * Endpoints:
 *   GET  /health
 *   POST /api/activate
 *   POST /api/verify
 *   POST /api/admin/revoke   (Bearer ADMIN_SECRET)
 *   POST /telegram/webhook   (X-Telegram-Bot-Api-Secret-Token)
 */

const DAY_SECONDS = 86400;
const KEYS_PER_BATCH = 5;
const KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // Excludes 0, O, 1, I
const COOLDOWN_MESSAGE =
  "You have already received your 5 keys. Please come back after 24 hours to generate another set.";

export default {
  async fetch(request, env, ctx) {
    return handleRequest(request, env, { fetchImpl: fetch, nowFn: () => Math.floor(Date.now() / 1000) });
  },
};

export async function handleRequest(request, env, options = {}) {
  const fetchImpl = options.fetchImpl ?? fetch;
  const nowFn = options.nowFn ?? (() => Math.floor(Date.now() / 1000));
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";

  try {
    if (request.method === "GET" && path === "/health") {
      return await handleHealth(env, nowFn());
    }
    if (request.method === "POST" && path === "/api/activate") {
      return await handleActivate(request, env, nowFn());
    }
    if (request.method === "POST" && path === "/api/verify") {
      return await handleVerify(request, env, nowFn());
    }
    if (request.method === "POST" && path === "/api/admin/revoke") {
      return await handleAdminRevoke(request, env, nowFn());
    }
    if (request.method === "POST" && path === "/telegram/webhook") {
      return await handleTelegramWebhook(request, env, fetchImpl, nowFn());
    }
    return jsonResponse(404, { ok: false, code: "NOT_FOUND", error: "Endpoint not found." });
  } catch (err) {
    return jsonResponse(500, {
      ok: false,
      code: "INTERNAL_ERROR",
      error: "Unexpected server error.",
    });
  }
}

async function handleHealth(env, now) {
  if (!env?.DB) {
    return jsonResponse(503, { ok: false, error: "Database binding missing." });
  }
  await env.DB.prepare("SELECT 1 AS alive").first();
  return jsonResponse(200, {
    ok: true,
    service: "shadow-chess-license",
    serverTime: now,
  });
}

async function parseJsonBody(request) {
  const contentType = request.headers.get("content-type") || "";
  if (!contentType.toLowerCase().includes("application/json")) {
    return { ok: false, status: 415, error: "Content-Type must be application/json." };
  }
  try {
    const body = await request.json();
    if (!body || typeof body !== "object" || Array.isArray(body)) {
      return { ok: false, status: 400, error: "Invalid JSON payload." };
    }
    return { ok: true, body };
  } catch {
    return { ok: false, status: 400, error: "Malformed JSON body." };
  }
}

async function handleActivate(request, env, now) {
  const parsed = await parseJsonBody(request);
  if (!parsed.ok) {
    return jsonResponse(parsed.status, { ok: false, code: "BAD_REQUEST", error: parsed.error });
  }

  const rawKey = typeof parsed.body.key === "string" ? parsed.body.key.trim().toUpperCase() : "";
  const rawDeviceId = typeof parsed.body.deviceId === "string" ? parsed.body.deviceId.trim() : "";

  if (!rawKey || rawKey.length < 8 || rawKey.length > 64) {
    return jsonResponse(400, { ok: false, code: "INVALID_INPUT", error: "Invalid activation key format." });
  }
  if (!rawDeviceId || rawDeviceId.length < 16 || rawDeviceId.length > 128) {
    return jsonResponse(400, { ok: false, code: "INVALID_DEVICE", error: "Valid device identifier required." });
  }

  const pepper = env.KEY_HASH_PEPPER || "";
  const keyHash = await sha256Hex(`key-v1:${pepper}:${rawKey}`);
  const deviceHash = await sha256Hex(`device-v1:${pepper}:${rawDeviceId}`);

  const existing = await env.DB.prepare(
    "SELECT key_hash, activated_at, expires_at, device_id_hash, revoked_at FROM license_keys WHERE key_hash = ?"
  )
    .bind(keyHash)
    .first();

  if (!existing) {
    return jsonResponse(404, { ok: false, code: "INVALID_KEY", error: "Activation key not recognized." });
  }

  if (existing.revoked_at !== null && existing.revoked_at !== undefined) {
    return jsonResponse(403, { ok: false, code: "REVOKED", error: "This activation key has been revoked." });
  }

  // First-time activation: atomic conditional bind prevents simultaneous multi-device race
  if (existing.activated_at === null || existing.activated_at === undefined) {
    const expiresAt = now + DAY_SECONDS;
    const bindResult = await env.DB.prepare(
      `UPDATE license_keys
       SET activated_at = ?, expires_at = ?, device_id_hash = ?, last_verified_at = ?
       WHERE key_hash = ? AND activated_at IS NULL AND revoked_at IS NULL`
    )
      .bind(now, expiresAt, deviceHash, now, keyHash)
      .run();

    if ((bindResult?.meta?.changes ?? 0) === 1) {
      return jsonResponse(200, {
        ok: true,
        status: "active",
        activatedAt: now,
        expiresAt,
        serverTime: now,
      });
    }

    // Lost a concurrent activation race: re-read authoritative row
    const raceRow = await env.DB.prepare(
      "SELECT activated_at, expires_at, device_id_hash, revoked_at FROM license_keys WHERE key_hash = ?"
    )
      .bind(keyHash)
      .first();

    return evaluateBoundKey(env, raceRow, keyHash, deviceHash, now);
  }

  return evaluateBoundKey(env, existing, keyHash, deviceHash, now);
}

async function evaluateBoundKey(env, row, keyHash, deviceHash, now) {
  if (!row) {
    return jsonResponse(404, { ok: false, code: "INVALID_KEY", error: "Activation key not recognized." });
  }
  if (row.revoked_at !== null && row.revoked_at !== undefined) {
    return jsonResponse(403, { ok: false, code: "REVOKED", error: "This activation key has been revoked." });
  }
  if (!timingSafeEqualHex(String(row.device_id_hash || ""), deviceHash)) {
    return jsonResponse(403, {
      ok: false,
      code: "DEVICE_MISMATCH",
      error: "This activation key is already bound to another device.",
    });
  }
  if (Number(row.expires_at) <= now) {
    return jsonResponse(403, {
      ok: false,
      code: "EXPIRED",
      error: "This 24-hour activation key has expired.",
      expiresAt: Number(row.expires_at),
      serverTime: now,
    });
  }

  await env.DB.prepare("UPDATE license_keys SET last_verified_at = ? WHERE key_hash = ?")
    .bind(now, keyHash)
    .run();

  return jsonResponse(200, {
    ok: true,
    status: "active",
    activatedAt: Number(row.activated_at),
    expiresAt: Number(row.expires_at),
    serverTime: now,
  });
}

async function handleVerify(request, env, now) {
  const parsed = await parseJsonBody(request);
  if (!parsed.ok) {
    return jsonResponse(parsed.status, { ok: false, code: "BAD_REQUEST", error: parsed.error });
  }

  const rawKey = typeof parsed.body.key === "string" ? parsed.body.key.trim().toUpperCase() : "";
  const rawDeviceId = typeof parsed.body.deviceId === "string" ? parsed.body.deviceId.trim() : "";

  if (!rawKey || !rawDeviceId) {
    return jsonResponse(400, { ok: false, code: "INVALID_INPUT", error: "Key and deviceId are required." });
  }

  const pepper = env.KEY_HASH_PEPPER || "";
  const keyHash = await sha256Hex(`key-v1:${pepper}:${rawKey}`);
  const deviceHash = await sha256Hex(`device-v1:${pepper}:${rawDeviceId}`);

  const row = await env.DB.prepare(
    "SELECT activated_at, expires_at, device_id_hash, revoked_at FROM license_keys WHERE key_hash = ?"
  )
    .bind(keyHash)
    .first();

  if (!row) {
    return jsonResponse(404, { ok: false, code: "INVALID_KEY", error: "Activation key is invalid." });
  }
  if (row.revoked_at !== null && row.revoked_at !== undefined) {
    return jsonResponse(403, { ok: false, code: "REVOKED", error: "This activation key has been revoked." });
  }
  if (row.activated_at === null || row.activated_at === undefined) {
    return jsonResponse(403, { ok: false, code: "NOT_ACTIVATED", error: "Key has not been activated yet." });
  }

  return evaluateBoundKey(env, row, keyHash, deviceHash, now);
}

async function handleAdminRevoke(request, env, now) {
  if (!env.ADMIN_SECRET) {
    return jsonResponse(503, { ok: false, error: "Admin secret is not configured." });
  }
  const authHeader = request.headers.get("authorization") || "";
  const expected = `Bearer ${env.ADMIN_SECRET}`;
  if (!timingSafeEqualUtf8(authHeader, expected)) {
    return jsonResponse(401, { ok: false, error: "Unauthorized." });
  }

  const parsed = await parseJsonBody(request);
  if (!parsed.ok) {
    return jsonResponse(parsed.status, { ok: false, error: parsed.error });
  }

  const rawKey = typeof parsed.body.key === "string" ? parsed.body.key.trim().toUpperCase() : "";
  const providedHash = typeof parsed.body.keyHash === "string" ? parsed.body.keyHash.trim().toLowerCase() : "";
  const reason = typeof parsed.body.reason === "string" ? parsed.body.reason.trim().slice(0, 120) : "Admin revoked";
  const pepper = env.KEY_HASH_PEPPER || "";
  const targetHash = providedHash || (rawKey ? await sha256Hex(`key-v1:${pepper}:${rawKey}`) : "");

  if (!targetHash) {
    return jsonResponse(400, { ok: false, error: "Provide key or keyHash." });
  }

  const res = await env.DB.prepare(
    "UPDATE license_keys SET revoked_at = ?, revoke_reason = ? WHERE key_hash = ? AND revoked_at IS NULL"
  )
    .bind(now, reason, targetHash)
    .run();

  return jsonResponse(200, {
    ok: true,
    revoked: (res?.meta?.changes ?? 0) > 0,
    keyHash: targetHash,
    revokedAt: now,
  });
}

async function handleTelegramWebhook(request, env, fetchImpl, now) {
  if (env.TELEGRAM_WEBHOOK_SECRET) {
    const token = request.headers.get("x-telegram-bot-api-secret-token") || "";
    if (!timingSafeEqualUtf8(token, env.TELEGRAM_WEBHOOK_SECRET)) {
      return jsonResponse(401, { ok: false, error: "Invalid Telegram webhook secret." });
    }
  }

  const parsed = await parseJsonBody(request);
  if (!parsed.ok) {
    return jsonResponse(parsed.status, { ok: false, error: parsed.error });
  }

  const message = parsed.body.message || parsed.body.edited_message;
  if (!message || !message.chat || !message.from) {
    return jsonResponse(200, { ok: true, ignored: true });
  }

  const chatId = String(message.chat.id);
  const userId = String(message.from.id);
  const username = typeof message.from.username === "string" ? message.from.username : null;
  const text = (typeof message.text === "string" ? message.text : "").trim();
  const cmd = text.split(/\s+/)[0].toLowerCase().split("@")[0];

  if (cmd === "/status") {
    const summary = await getUserKeyStatusSummary(env.DB, userId, now);
    await sendTelegramMessage(env, fetchImpl, chatId, summary);
    return jsonResponse(200, { ok: true, action: "status", replyText: summary });
  }

  if (cmd === "/help") {
    const helpMsg =
      "Shadow Chess Key Bot (@ShadowChessKeyBot)\n\n" +
      "/start or /keys - Generate 5 unique 24-hour keys (1 batch every 24h)\n" +
      "/status - View status of your issued keys\n\n" +
      "Each key works on one device only and expires 24 hours after first activation.";
    await sendTelegramMessage(env, fetchImpl, chatId, helpMsg);
    return jsonResponse(200, { ok: true, action: "help", replyText: helpMsg });
  }

  // /start, /keys, /getkeys, or default key request
  await env.DB.prepare(
    `INSERT OR IGNORE INTO telegram_users
     (telegram_user_id, username, last_batch_issued_at, total_batches, created_at)
     VALUES (?, ?, 0, 0, ?)`
  )
    .bind(userId, username, now)
    .run();

  // Atomic 24-hour batch claim prevents concurrent batch generation races
  const claim = await env.DB.prepare(
    `UPDATE telegram_users
     SET last_batch_issued_at = ?, total_batches = total_batches + 1, username = COALESCE(?, username)
     WHERE telegram_user_id = ? AND (? - last_batch_issued_at) >= ?`
  )
    .bind(now, username, userId, now, DAY_SECONDS)
    .run();

  if ((claim?.meta?.changes ?? 0) === 0) {
    await sendTelegramMessage(env, fetchImpl, chatId, COOLDOWN_MESSAGE);
    return jsonResponse(200, {
      ok: true,
      action: "cooldown",
      replyText: COOLDOWN_MESSAGE,
    });
  }

  const batchId = crypto.randomUUID();
  const pepper = env.KEY_HASH_PEPPER || "";
  const generatedKeys = [];
  const seenHashes = new Set();

  for (let i = 0; i < KEYS_PER_BATCH; i++) {
    // Retry on astronomical collision or DB uniqueness error
    while (true) {
      const plaintextKey = generateRandomLicenseKey();
      const keyHash = await sha256Hex(`key-v1:${pepper}:${plaintextKey}`);
      if (seenHashes.has(keyHash)) continue;
      const dup = await env.DB.prepare("SELECT 1 FROM license_keys WHERE key_hash = ?")
        .bind(keyHash)
        .first();
      if (dup) continue;
      seenHashes.add(keyHash);
      generatedKeys.push({ plaintextKey, keyHash });
      break;
    }
  }

  const statements = [
    env.DB.prepare(
      "INSERT INTO license_batches (id, telegram_user_id, issued_at, key_count) VALUES (?, ?, ?, ?)"
    ).bind(batchId, userId, now, KEYS_PER_BATCH),
    ...generatedKeys.map((entry) =>
      env.DB.prepare(
        `INSERT INTO license_keys
         (key_hash, batch_id, telegram_user_id, issued_at, activated_at, expires_at, device_id_hash, revoked_at, last_verified_at)
         VALUES (?, ?, ?, ?, NULL, NULL, NULL, NULL, NULL)`
      ).bind(entry.keyHash, batchId, userId, now)
    ),
  ];

  await env.DB.batch(statements);

  const keyLines = generatedKeys.map((entry, idx) => `${idx + 1}. ${entry.plaintextKey}`).join("\n");
  const replyText =
    `Here are your 5 Shadow Chess activation keys:\n\n${keyLines}\n\n` +
    `• Each key can be activated once on one device.\n` +
    `• Each key expires 24 hours after its own first activation.\n` +
    `• Existing active keys are unaffected by new batches.`;

  await sendTelegramMessage(env, fetchImpl, chatId, replyText);

  return jsonResponse(200, {
    ok: true,
    action: "issued",
    batchId,
    keys: generatedKeys.map((k) => k.plaintextKey),
    replyText,
  });
}

async function getUserKeyStatusSummary(db, userId, now) {
  const rows = await db
    .prepare(
      "SELECT activated_at, expires_at, revoked_at FROM license_keys WHERE telegram_user_id = ? ORDER BY issued_at DESC"
    )
    .bind(userId)
    .all();

  const items = rows?.results || [];
  if (items.length === 0) {
    return "You have not generated any keys yet. Send /keys to receive 5 keys.";
  }

  let unused = 0;
  let active = 0;
  let expired = 0;
  let revoked = 0;

  for (const r of items) {
    if (r.revoked_at !== null && r.revoked_at !== undefined) {
      revoked++;
    } else if (r.activated_at === null || r.activated_at === undefined) {
      unused++;
    } else if (Number(r.expires_at) <= now) {
      expired++;
    } else {
      active++;
    }
  }

  return (
    `Shadow Chess Key Summary (${items.length} total):\n` +
    `• Unused: ${unused}\n` +
    `• Active: ${active}\n` +
    `• Expired: ${expired}\n` +
    `• Revoked: ${revoked}`
  );
}

async function sendTelegramMessage(env, fetchImpl, chatId, text) {
  if (!env.TELEGRAM_BOT_TOKEN) return;
  const endpoint = `https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/sendMessage`;
  await fetchImpl(endpoint, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      chat_id: chatId,
      text,
      disable_web_page_preview: true,
    }),
  });
}

export function generateRandomLicenseKey() {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  let chars = "";
  for (let i = 0; i < 16; i++) {
    chars += KEY_ALPHABET[bytes[i] % KEY_ALPHABET.length];
  }
  return `SC-${chars.slice(0, 4)}-${chars.slice(4, 8)}-${chars.slice(8, 12)}-${chars.slice(12, 16)}`;
}

async function sha256Hex(input) {
  const encoded = new TextEncoder().encode(input);
  const digest = await crypto.subtle.digest("SHA-256", encoded);
  return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
}

function timingSafeEqualHex(a, b) {
  return timingSafeEqualUtf8(String(a).toLowerCase(), String(b).toLowerCase());
}

function timingSafeEqualUtf8(a, b) {
  const enc = new TextEncoder();
  const ab = enc.encode(String(a));
  const bb = enc.encode(String(b));
  const len = Math.max(ab.length, bb.length);
  let diff = ab.length ^ bb.length;
  for (let i = 0; i < len; i++) {
    diff |= (ab[i] ?? 0) ^ (bb[i] ?? 0);
  }
  return diff === 0;
}

function jsonResponse(status, body) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
    },
  });
}
