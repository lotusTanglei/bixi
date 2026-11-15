# Signed webhook receiver example

This Node.js 22+ example uses only built-in modules. It accepts `POST /webhook` on
loopback, verifies the exact request bytes, then records a durable accepted-event
entry. It never logs headers, keys, signatures, request bodies or exception text.

Run the tests from the repository root:

```sh
node --test examples/webhook-receiver/receiver.test.mjs
```

To run the example, supply the same UTF-8 key as the Bixi Webhook sender through
`BIXI_WEBHOOK_SIGNING_SECRET`, and configure a private writable ledger location:

```sh
export BIXI_WEBHOOK_STATE_FILE=./webhook-events.json
export BIXI_WEBHOOK_MAX_AGE_SECONDS=300
export PORT=8787
node examples/webhook-receiver/receiver.mjs
```

Inject the signing secret through the environment; do not place it in a tracked
file or command history. Only whitespace-only keys are rejected; significant
leading/trailing spaces in nonblank keys are preserved. Requests are limited to
1 MiB. Use an authenticated HTTPS reverse proxy for a remote deployment.

## Wire contract

- `X-Bixi-Webhook-Id`: `bixi-notice-v1-<tenantId>-<noticeId>-<recipientId>`, with
  positive decimal IDs and at most 200 characters. Retries retain this ID.
- `X-Bixi-Webhook-Timestamp`: canonical decimal Unix seconds, with no leading
  zeroes except `0` itself. Every retry receives a fresh timestamp.
- `X-Bixi-Webhook-Signature`: `sha256=<64 lowercase hex characters>`.
- HMAC-SHA256 signs the UTF-8 prefix `timestamp + "." + eventId + "."` followed
  by the exact raw body bytes. Do not parse, reformat or re-encode JSON first.
- Receiver time is authoritative. Accept only `0 <= now - timestamp <= window`;
  all future timestamps are rejected. The default window is 300 seconds;
  `BIXI_WEBHOOK_MAX_AGE_SECONDS` accepts integer values from 1 through 86400.
  No unsigned sender header can change this receiver policy.

Success returns 204. Invalid authentication/time returns 401; invalid JSON
returns 400; oversized bodies return 413; an already accepted event returns
409. A signed retry with a different body also returns 409 for the same ID.

## Durable side effect and limits

The **entire example side effect** is one ledger entry containing event ID,
acceptance time and SHA-256 of the body. Raw sensitive body data is not stored.
The event ID and this simulated effect are committed together using a private
temporary file, file sync, atomic rename and directory sync. Concurrent requests
are serialized, so one ID wins once. IDs are retained indefinitely, including
after signature expiration: retries may carry fresh timestamps.

Restarting with the same ledger retains duplicate suppression. The process
holds an exclusive adjacent `.lock` file; another receiver cannot open that
ledger. Stop with SIGINT/SIGTERM to release the lock. After a crash, the stale
lock intentionally blocks startup: first prove the previous process is stopped,
then remove only the stale lock while retaining the ledger. Do not delete or
truncate the ledger to clear duplicates. Corrupt or unavailable state blocks
startup. A write/commit error returns 503 and rejects further work until restart
because the commit outcome could be uncertain.

This file ledger is a local single-owner example with no retention compaction
or multi-node coordination. It does **not** make arbitrary HTTP calls, email,
database writes or other external work exactly once. For those effects, use a
shared durable unique event key and commit the effect/outbox in the same database
transaction; preserve the key across restarts and deployments. A duplicate 409
is a rejection and Bixi records it as an HTTP failure even when the first effect
already committed, so production retry/reconciliation policy must account for
this acknowledgement boundary.
