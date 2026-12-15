import test from "node:test";
import assert from "node:assert/strict";
import { handleRequest } from "../src/index.js";

/**
 * In-memory D1-compatible test database supporting atomic conditional updates
 * matching our exact SQL statements in src/index.js.
 */
class MockD1Database {
  constructor() {
    this.telegramUsers = new Map();
    this.batches = new Map();
    this.keys = new Map();
  }

  prepare(sql) {
    const normalized = sql.replace(/\s+/g, " ").trim();
    const db = this;
    return {
      params: [],
      bind(...args) {
        this.params = args;
        return this;
      },
      async first() {
        return db._execFirst(normalized, this.params);
      },
      async run() {
        return db._execRun(normalized, this.params);
      },
      async all() {
        return db._execAll(normalized, this.params);
      },
    };
  }

  async batch(statements) {
    const results = [];
    for (const stmt of statements) {
      results.push(await stmt.run());
    }
    return results;
  }

  _execFirst(sql, params) {
    if (sql === "SELECT 1 AS alive") {
      return { alive: 1 };
    }
    if (sql.startsWith("SELECT key_hash, activated_at, expires_at, device_id_hash, revoked_at FROM license_keys WHERE key_hash = ?")) {
      const row = this.keys.get(params[0]);
      return row ? { ...row } : null;
    }
    if (sql.startsWith("SELECT activated_at, expires_at, device_id_hash, revoked_at FROM license_keys WHERE key_hash = ?")) {
      const row = this.keys.get(params[0]);
      return row ? { ...row } : null;
    }
    if (sql.startsWith("SELECT 1 FROM license_keys WHERE key_hash = ?")) {
      return this.keys.has(params[0]) ? { 1: 1 } : null;
    }
    throw new Error(`Unhandled first SQL: ${sql}`);
  }

  _execAll(sql, params) {
    if (sql.startsWith("SELECT activated_at, expires_at, revoked_at FROM license_keys WHERE telegram_user_id = ?")) {
      const uid = params[0];
      const results = Array.from(this.keys.values())
        .filter((k) => k.telegram_user_id === uid)
        .sort((a, b) => b.issued_at - a.issued_at)
        .map((k) => ({ ...k }));
      return { results };
    }
    throw new Error(`Unhandled all SQL: ${sql}`);
  }

  _execRun(sql, params) {
    if (sql.startsWith("INSERT OR IGNORE INTO telegram_users")) {
      const [userId, username, createdAt] = params;
      if (!this.telegramUsers.has(userId)) {
        this.telegramUsers.set(userId, {
          telegram_user_id: userId,
          username,
          last_batch_issued_at: 0,
          total_batches: 0,
          created_at: createdAt,
        });
        return { meta: { changes: 1 } };
      }
      return { meta: { changes: 0 } };
    }

    if (sql.startsWith("UPDATE telegram_users SET last_batch_issued_at = ?")) {
      const [now, username, userId, nowCheck, cooldownSec] = params;
      const user = this.telegramUsers.get(userId);
      if (user && nowCheck - user.last_batch_issued_at >= cooldownSec) {
        user.last_batch_issued_at = now;
        user.total_batches += 1;
        if (username) user.username = username;
        return { meta: { changes: 1 } };
      }
      return { meta: { changes: 0 } };
    }

    if (sql.startsWith("INSERT INTO license_batches")) {
      const [id, userId, issuedAt, count] = params;
      this.batches.set(id, { id, telegram_user_id: userId, issued_at: issuedAt, key_count: count });
      return { meta: { changes: 1 } };
    }

    if (sql.startsWith("INSERT INTO license_keys")) {
      const [keyHash, batchId, userId, issuedAt] = params;
      if (this.keys.has(keyHash)) throw new Error("UNIQUE constraint failed: license_keys.key_hash");
      this.keys.set(keyHash, {
        key_hash: keyHash,
        batch_id: batchId,
        telegram_user_id: userId,
        issued_at: issuedAt,
        activated_at: null,
        expires_at: null,
        device_id_hash: null,
        revoked_at: null,
        revoke_reason: null,
        last_verified_at: null,
      });
      return { meta: { changes: 1 } };
    }

    if (sql.includes("WHERE key_hash = ? AND activated_at IS NULL AND revoked_at IS NULL")) {
      const [activatedAt, expiresAt, deviceHash, lastVerifiedAt, keyHash] = params;
      const row = this.keys.get(keyHash);
      if (row && row.activated_at === null && row.revoked_at === null) {
        row.activated_at = activatedAt;
        row.expires_at = expiresAt;
        row.device_id_hash = deviceHash;
        row.last_verified_at = lastVerifiedAt;
        return { meta: { changes: 1 } };
      }
      return { meta: { changes: 0 } };
    }

    if (sql.startsWith("UPDATE license_keys SET last_verified_at = ? WHERE key_hash = ?")) {
      const [now, keyHash] = params;
      const row = this.keys.get(keyHash);
      if (row) {
        row.last_verified_at = now;
        return { meta: { changes: 1 } };
      }
      return { meta: { changes: 0 } };
    }

    if (sql.startsWith("UPDATE license_keys SET revoked_at = ?, revoke_reason = ? WHERE key_hash = ?")) {
      const [now, reason, keyHash] = params;
      const row = this.keys.get(keyHash);
      if (row && row.revoked_at === null) {
        row.revoked_at = now;
        row.revoke_reason = reason;
        return { meta: { changes: 1 } };
      }
      return { meta: { changes: 0 } };
    }

    throw new Error(`Unhandled run SQL: ${sql}`);
  }
}

function makeEnv(db) {
  const sentMessages = [];
  return {
    env: {
      DB: db,
      TELEGRAM_BOT_TOKEN: "test-token",
      TELEGRAM_WEBHOOK_SECRET: "webhook-secret-123",
      KEY_HASH_PEPPER: "pepper-xyz",
      ADMIN_SECRET: "admin-secret-999",
    },
    sentMessages,
    fetchImpl: async (url, init) => {
      sentMessages.push({ url, body: JSON.parse(init.body) });
      return new Response(JSON.stringify({ ok: true }), { status: 200 });
    },
  };
}

function jsonReq(path, body, headers = {}) {
  return new Request(`https://shadow-chess-license.shadowchesskeys.workers.dev${path}`, {
    method: "POST",
    headers: { "content-type": "application/json", ...headers },
    body: JSON.stringify(body),
  });
}

test("GET /health returns ok and serverTime", async () => {
  const db = new MockD1Database();
  const { env, fetchImpl } = makeEnv(db);
  const res = await handleRequest(
    new Request("https://shadow-chess-license.shadowchesskeys.workers.dev/health"),
    env,
    { fetchImpl, nowFn: () => 1700000000 }
  );
  assert.equal(res.status, 200);
  const data = await res.json();
  assert.equal(data.ok, true);
  assert.equal(data.serverTime, 1700000000);
});

test("Telegram webhook generates 5 unique keys, enforces exact 24h cooldown, and preserves prior keys on next batch", async () => {
  const db = new MockD1Database();
  const { env, fetchImpl, sentMessages } = makeEnv(db);
  let now = 1700000000;

  const webhookReq = () =>
    jsonReq(
      "/telegram/webhook",
      {
        message: {
          chat: { id: 4242 },
          from: { id: 4242, username: "kiran" },
          text: "/keys",
        },
      },
      { "x-telegram-bot-api-secret-token": "webhook-secret-123" }
    );

  // Batch 1 at t=0 -> 5 unique keys
  const res1 = await handleRequest(webhookReq(), env, { fetchImpl, nowFn: () => now });
  assert.equal(res1.status, 200);
  const b1 = await res1.json();
  assert.equal(b1.action, "issued");
  assert.equal(b1.keys.length, 5);
  assert.equal(new Set(b1.keys).size, 5);
  assert.equal(db.keys.size, 5); // Stored as hashes, never plaintext

  // Ensure D1 doesn't store plaintext keys
  for (const keyHash of db.keys.keys()) {
    assert.ok(!b1.keys.includes(keyHash));
    assert.equal(keyHash.length, 64);
  }

  // Request again 3 hours later -> exact cooldown message
  now += 3 * 3600;
  const resEarly = await handleRequest(webhookReq(), env, { fetchImpl, nowFn: () => now });
  const earlyData = await resEarly.json();
  assert.equal(earlyData.action, "cooldown");
  assert.equal(
    earlyData.replyText,
    "You have already received your 5 keys. Please come back after 24 hours to generate another set."
  );
  assert.equal(
    sentMessages[sentMessages.length - 1].body.text,
    "You have already received your 5 keys. Please come back after 24 hours to generate another set."
  );

  // Activate KEY-1 from Batch 1 on Device A at t=+3h
  const devA = "a".repeat(64);
  const actRes = await handleRequest(
    jsonReq("/api/activate", { key: b1.keys[0], deviceId: devA }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(actRes.status, 200);
  const actData = await actRes.json();
  assert.equal(actData.expiresAt, now + 86400);

  // Request Batch 2 after 24h from first batch (now = t0 + 86400) -> allowed!
  now = 1700000000 + 86400;
  const res2 = await handleRequest(webhookReq(), env, { fetchImpl, nowFn: () => now });
  const b2 = await res2.json();
  assert.equal(b2.action, "issued");
  assert.equal(b2.keys.length, 5);
  assert.equal(db.keys.size, 10);

  // Verify Batch 1 KEY-1 still keeps its original binding & expiry (now = t0+24h, activated at t0+3h -> still 3h left!)
  const verifyRes = await handleRequest(
    jsonReq("/api/verify", { key: b1.keys[0], deviceId: devA }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(verifyRes.status, 200);
  const vData = await verifyRes.json();
  assert.equal(vData.expiresAt, 1700000000 + 3 * 3600 + 86400);
});

test("Single-device binding, reinstall persistence, independent keys, simultaneous race protection, expiry, and revocation", async () => {
  const db = new MockD1Database();
  const { env, fetchImpl } = makeEnv(db);
  let now = 1700000000;

  // Generate 5 keys
  const genRes = await handleRequest(
    jsonReq(
      "/telegram/webhook",
      { message: { chat: { id: 77 }, from: { id: 77 }, text: "/start" } },
      { "x-telegram-bot-api-secret-token": "webhook-secret-123" }
    ),
    env,
    { fetchImpl, nowFn: () => now }
  );
  const { keys } = await genRes.json();
  const [key1, key2] = keys;

  const deviceA = "1".repeat(64);
  const deviceB = "2".repeat(64);

  // Simultaneous activation race on KEY-1 between Device A and Device B -> only 1 succeeds
  const [raceA, raceB] = await Promise.all([
    handleRequest(jsonReq("/api/activate", { key: key1, deviceId: deviceA }), env, { fetchImpl, nowFn: () => now }),
    handleRequest(jsonReq("/api/activate", { key: key1, deviceId: deviceB }), env, { fetchImpl, nowFn: () => now }),
  ]);
  const statuses = [raceA.status, raceB.status].sort();
  assert.deepEqual(statuses, [200, 403]);
  const winnerDevice = raceA.status === 200 ? deviceA : deviceB;
  const loserDevice = winnerDevice === deviceA ? deviceB : deviceA;

  // Reinstall on winner device (calling /api/activate again with same deviceId) succeeds without extending expiry
  now += 3600;
  const reinstallRes = await handleRequest(
    jsonReq("/api/activate", { key: key1, deviceId: winnerDevice }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(reinstallRes.status, 200);
  const reinstallData = await reinstallRes.json();
  assert.equal(reinstallData.expiresAt, 1700000000 + 86400);

  // Reject loser device on /api/verify and /api/activate
  const rejectVerify = await handleRequest(
    jsonReq("/api/verify", { key: key1, deviceId: loserDevice }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(rejectVerify.status, 403);
  assert.equal((await rejectVerify.json()).code, "DEVICE_MISMATCH");

  // Independent key: KEY-2 can still be activated on loserDevice at t=+1h -> its own 24h starts at t=+1h!
  const actKey2 = await handleRequest(
    jsonReq("/api/activate", { key: key2, deviceId: loserDevice }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(actKey2.status, 200);
  const key2Data = await actKey2.json();
  assert.equal(key2Data.expiresAt, 1700000000 + 3600 + 86400);

  // Advance to 24h01m from t=0: KEY-1 is expired, KEY-2 still has 59m left!
  now = 1700000000 + 86400 + 60;
  const expiredRes = await handleRequest(
    jsonReq("/api/verify", { key: key1, deviceId: winnerDevice }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(expiredRes.status, 403);
  assert.equal((await expiredRes.json()).code, "EXPIRED");

  const stillActiveRes = await handleRequest(
    jsonReq("/api/verify", { key: key2, deviceId: loserDevice }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(stillActiveRes.status, 200);

  // Admin revokes KEY-2 -> immediately rejected on next verify
  const revokeRes = await handleRequest(
    jsonReq(
      "/api/admin/revoke",
      { key: key2, reason: "Abuse detected" },
      { authorization: "Bearer admin-secret-999" }
    ),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(revokeRes.status, 200);
  assert.equal((await revokeRes.json()).revoked, true);

  const afterRevoke = await handleRequest(
    jsonReq("/api/verify", { key: key2, deviceId: loserDevice }),
    env,
    { fetchImpl, nowFn: () => now }
  );
  assert.equal(afterRevoke.status, 403);
  assert.equal((await afterRevoke.json()).code, "REVOKED");
});
