# Vexron licensing staging

This branch and Cloudflare resources are isolated from production.

- Git branch: `staging/vexron-licensing`
- Worker: `shadow-chess-license-staging`
- D1 database: `shadow-chess-keys-staging`
- D1 ID: `a5acb272-aaf6-483c-8367-ff8b535af9c3`

## Safety rules

- Never bind this Worker to the production D1 database.
- Never copy production Telegram tokens, encryption keys, webhook secrets, or payment credentials into staging.
- Use newly generated mock-only values and dedicated test Telegram bots if Telegram interaction testing is enabled.
- Use mock payment sessions only; do not send or accept real payments.
- Do not deploy production or change production webhooks from this branch.

## Current status

The staging database has been created empty. The deployed production Worker and the GitHub source differ materially; source reconciliation is required before application changes are tested. No production resources have been modified.

## Local configuration

Use `wrangler.staging.toml` for staging commands. Set staging-only secrets with `wrangler secret put <NAME> --config wrangler.staging.toml`. Never use production secret values. Payment recipient details must be externalized before payment-flow tests can be considered reliable.

## Validation

Run the existing backend tests and add isolated tests for order recovery, duplicate evidence, authorization, approval idempotency, key expiry, and revocation. Any live Telegram checks must use dedicated test bots.
