# Vexron licensing staging

This branch and Cloudflare resources are isolated from production.

- Git branch: `staging/vexron-licensing`
- Worker: `shadow-chess-license-staging`
- Worker URL: `https://shadow-chess-license-staging.shadowchesskeys.workers.dev`
- D1 database: `shadow-chess-keys-staging`
- D1 ID: `a5acb272-aaf6-483c-8367-ff8b535af9c3`

## Safety rules

- Never bind this Worker to the production D1 database.
- Never copy production Telegram tokens, encryption keys, webhook secrets, or payment credentials into staging.
- Use newly generated mock-only values and dedicated test Telegram bots if Telegram interaction testing is enabled.
- Use mock payment sessions only; do not send or accept real payments.
- Do not deploy production or change production webhooks from this branch.

## Current setup

- A separate staging Worker was deployed from a read-only snapshot of the currently deployed production Worker source.
- Three production Worker URL references in that snapshot were rewritten to the staging Worker URL.
- A separate D1 database was created and its application table/index schema was cloned from production. No production customer rows, drafts, submissions, activation keys, claims, or events were copied.
- Staging-only `WEBHOOK_SECRET` and `KEY_ENCRYPTION_SECRET` were generated directly in Cloudflare. Their values were not displayed or copied from production.
- Worker Logs and Traces are enabled; query-string redaction is enabled.
- No Telegram bot tokens, administrator ID, URL-shortener token, or payment recipient credentials are configured.
- The staging Worker is bound to the staging D1 database and has newly generated staging-only `WEBHOOK_SECRET` and `KEY_ENCRYPTION_SECRET` values.
- No Telegram webhook was registered or changed.

## Staging features

- Payment proof flow: customer uploads a receipt; the admin manually approves or rejects it; a key is issued only after approval.
- Help section: customers can tap **Contact Support**, reply to the support prompt with a text description, and the issue is sent to the admin bot with the customer's name, username, and Telegram ID. The customer receives an acknowledgement stating a 2–3 week resolution window.
- Support requests currently accept text descriptions only; image/document attachments are not part of this support form.

Do not use the existing repository migration `0001_initial.sql` against this staging database: it describes a different schema. The staging database already has the live application's table/index definitions without data.

## Local configuration

The branch's `cloudflare-backend/src/index.js` is the reconciled staging Worker source. `wrangler.staging.toml` points to the staging Worker and staging D1 database. Do not run the repository's current migrations against the staging database until a migration plan is reviewed.

Required manual configuration before Telegram testing:
1. Create dedicated customer and admin test bots with BotFather.
2. Add their tokens to the staging Worker as `BOT_TOKEN` and `ADMIN_BOT_TOKEN`.
3. Set `ADMIN_TELEGRAM_ID` to the intended test administrator's Telegram ID.
4. Keep the generated staging-only `WEBHOOK_SECRET` and `KEY_ENCRYPTION_SECRET`; do not replace them with production values.
5. Leave `SHRINKME_API_TOKEN` unset unless a separate test account is available. The production short-link account must not be used.
6. Configure mock payment settings only after payment recipients are externalized from code.

## Validation still required

- Confirm the staging Worker health endpoint after test-bot configuration.
- Register webhooks only for dedicated test bots, using the staging URL.
- Run existing tests only after aligning them with the staging Worker source.
- Add isolated tests for order recovery, duplicate evidence, authorization, approval idempotency, key expiry, and revocation.
- Any live Telegram checks must use dedicated test bots and mock payment submissions.
