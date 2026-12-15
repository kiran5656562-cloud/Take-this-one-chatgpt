# Shadow Chess License Backend (Cloudflare Worker + D1 + @ShadowChessKeyBot)

Deployment-ready source code for the Shadow Chess license server and `@ShadowChessKeyBot` (`https://t.me/ShadowChessKeyBot`).

> Note: This directory is provided for deployment to your Cloudflare account and Telegram bot. Neither Cloudflare nor Telegram was modified from the local workspace.

## Architecture & Guarantees

- **5 Independent Keys per Batch**: `/start` or `/keys` issues 5 cryptographically random `SC-XXXX-XXXX-XXXX-XXXX` keys.
- **Hashed Storage**: Plaintext keys and raw device IDs are hashed with SHA-256 (+ `KEY_HASH_PEPPER`) before storing in D1 (`license_keys`).
- **Atomic Single-Device Binding**: `POST /api/activate` uses an atomic `UPDATE ... WHERE activated_at IS NULL AND revoked_at IS NULL` so simultaneous activations from two devices never bind both; only the first succeeds and later devices receive `403 DEVICE_MISMATCH`.
- **Per-Key 24h Expiry (Server Time)**: Each key's `expires_at` is set to `activated_at + 86400` at its own first successful activation, using Cloudflare server time.
- **24h Daily Cooldown**: `UPDATE telegram_users ... WHERE (? - last_batch_issued_at) >= 86400` atomically prevents generating a second batch within 24 hours and replies with:
  `"You have already received your 5 keys. Please come back after 24 hours to generate another set."`
  New batches never overwrite or reset earlier keys.
- **Endpoints**:
  - `GET /health`
  - `POST /api/activate`
  - `POST /api/verify`
  - `POST /api/admin/revoke` (requires `Authorization: Bearer <ADMIN_SECRET>`)
  - `POST /telegram/webhook` (verifies `X-Telegram-Bot-Api-Secret-Token`)

## Separate Deployment Steps

1. Install Wrangler CLI (`npm install -g wrangler`) and log in (`wrangler login`).
2. Create or reuse your D1 database (`wrangler d1 create shadow-chess-license-db`) and put its `database_id` in `wrangler.toml`.
3. Apply the additive SQL migration without dropping existing records:
   ```bash
   wrangler d1 migrations apply shadow-chess-license-db --remote
   ```
4. Set secret bindings in Cloudflare (never commit secrets in source files):
   ```bash
   wrangler secret put TELEGRAM_BOT_TOKEN
   wrangler secret put TELEGRAM_WEBHOOK_SECRET
   wrangler secret put KEY_HASH_PEPPER
   wrangler secret put ADMIN_SECRET
   ```
5. Deploy the Worker:
   ```bash
   wrangler deploy
   ```
6. Register the Telegram webhook with Bot API using the same `TELEGRAM_WEBHOOK_SECRET`:
   ```bash
   curl -X POST "https://api.telegram.org/bot${TELEGRAM_BOT_TOKEN}/setWebhook" \
     -H "Content-Type: application/json" \
     -d '{"url":"https://shadow-chess-license.shadowchesskeys.workers.dev/telegram/webhook","secret_token":"YOUR_TELEGRAM_WEBHOOK_SECRET"}'
   ```
