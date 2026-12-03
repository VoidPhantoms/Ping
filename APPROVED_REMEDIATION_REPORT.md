# Ping 2.2 — Approved Bug Remediation Report

**Scope:** B-01, B-03, B-06, B-07 and B-08 only  
**Backend SQL / RLS changes:** None  
**Git commit / push:** None

## Completion summary

All five approved findings have source-level remediations in this package. The changes preserve the existing Ping application structure and package ID. No SQL migration or production security policy was edited.

A newer set of in-scope remediation edits appeared in the working tree while the fix was underway. Those edits were reviewed against the five approved findings and preserved rather than overwritten. The final package contains the reconciled in-scope version plus regression checks. The original project tree was not replaced by this package.

The requested Bug Hunter `--fix --approve` command could not be invoked because the Bug Hunter skill/tool was not available in this environment. The approved workflow was followed manually; this report does not claim a Bug Hunter command was run.

## Fixes applied

### B-01 — Duplicate messages after uncertain send failure — FIXED IN SOURCE

- Text sends allocate a client nonce before the network attempt and pass the same nonce into the offline queue if queuing is required.
- Image, file and voice-note upload flows preserve their nonce across online send and offline retry.
- Read-receipt (`markRead`) work is outside the send-failure catch path, so a read-receipt error after a confirmed send does not enqueue a second message.
- Regression coverage checks nonce reuse for send/queue paths and separation of read marking from send failure handling.

### B-03 — FCM transient failures acknowledged as success — FIXED IN SOURCE

- Push delivery retries network exceptions and transient HTTP responses (408, 425, 429 and 5xx) with bounded exponential delays and a maximum of three attempts per target.
- Explicitly unregistered tokens are removed; other failed deliveries are not mistaken for invalid tokens.
- Remaining transient failures return a non-2xx response (502) to the webhook caller; permanent provider rejection is surfaced separately (422).
- Tests exercise retry success, permanent-response non-retry, network exceptions, classification and bounded delays.

### B-06 — Manual status deletion leaves Storage object — FIXED IN SOURCE

- The app first fetches the current user's status media path.
- The path helper requires the exact `status/<signed-in-user-id>/<filename>` shape and encodes each segment.
- The object is deleted through the Supabase Storage API before the status row is deleted. If Storage deletion fails, the row is retained so deletion can be retried.
- Regression coverage checks path ownership/traversal rejection and verifies that Storage deletion precedes row deletion.

### B-07 — Poison outbox item blocks later queue items — FIXED IN SOURCE

- Outbox processing now handles text and action entries individually and continues to later entries after an item failure.
- Transient/network failures are retried; permanent HTTP/input failures are marked failed, and repeated transient failures are capped at five attempts before being marked failed.
- A local SQLite version-4 migration adds retry-count and failed-state fields. This is an on-device database migration, not a Supabase schema migration.
- Failed items remain on the device, are visibly marked in chat, and can be manually retried. The original nonce is preserved for idempotent retries.
- Regression coverage checks retry classification, per-item processing wiring, failed-item visibility and manual retry wiring.

### B-08 — Polling continues while app is backgrounded — FIXED IN SOURCE

- Inbox refresh, chat reconciliation, call-state polling and typing activity are bounded by the Android lifecycle at `RESUMED`.
- The chat realtime connection is closed when the lifecycle-bound block stops and is recreated when the screen resumes.
- Regression coverage verifies lifecycle gates around the polling/realtime blocks.

## Files changed or added

The following files are within the approved remediation scope:

1. `app/build.gradle.kts`
2. `app/src/main/java/com/voidphantoms/ping/data/Models.kt`
3. `app/src/main/java/com/voidphantoms/ping/data/OutboxRetryPolicy.kt` — added
4. `app/src/main/java/com/voidphantoms/ping/data/PingBackend.kt`
5. `app/src/main/java/com/voidphantoms/ping/data/PingMessageSyncWorker.kt`
6. `app/src/main/java/com/voidphantoms/ping/data/PingOfflineStore.kt`
7. `app/src/main/java/com/voidphantoms/ping/data/StatusMediaPath.kt` — added
8. `app/src/main/java/com/voidphantoms/ping/ui/ChatScreen.kt`
9. `app/src/main/java/com/voidphantoms/ping/ui/PingScreens.kt`
10. `app/src/test/java/com/voidphantoms/ping/data/OutboxRetryPolicyTest.kt` — added
11. `app/src/test/java/com/voidphantoms/ping/data/StatusMediaPathTest.kt` — added
12. `scripts/test_remediation.py` — added
13. `supabase/functions/ping-push/fcm_delivery.ts` — added
14. `supabase/functions/ping-push/index.ts`
15. `supabase/functions/ping-push/tests/fcm_delivery_test.mjs` — added
16. `APPROVED_REMEDIATION_REPORT.md` — added verification and updated bug inventory

No `supabase/migrations/*.sql` file changed. No Supabase RLS policy, production schema, account/call lifecycle SQL or unrelated feature was modified.

## Verification evidence

| Check | Result | What it establishes |
|---|---:|---|
| `python3 scripts/test_remediation.py` | **8/8 passed** | Source-wiring regression guards for the five approved findings, including the failed-outbox UI retry path |
| `node --experimental-strip-types --test supabase/functions/ping-push/tests/fcm_delivery_test.mjs` | **9/9 passed** | FCM status classification, bounded backoff, retry on transient HTTP/network errors and no retry on permanent responses |
| Kotlin compiler harness for `OutboxRetryPolicy.kt` and `StatusMediaPath.kt` | **13 assertions passed** | Actual JVM execution of retry classification and status-path validation/encoding helpers |
| `python3 scripts/verify_project.py` | **207/207 passed** | Existing project static-integrity checks |
| Node TypeScript syntax check of `supabase/functions/ping-push/index.ts` | **Passed** | TypeScript syntax parses under Node's type-stripping mode; not a Deno type-check |
| Python bytecode syntax checks | **Passed** | Python scripts parse |
| SQL migration comparison against task-start working copy | **All four migrations unchanged** | No production SQL migration was changed |

### Checks that could not be run

- **Android Gradle build / JUnit suite:** blocked. This archive has no `gradlew`, the environment has no `gradle` executable, and no Android SDK is configured. An APK was not built.
- **Full Android/Kotlin app compilation:** not verified. The isolated JVM harness compiles only the two pure Kotlin helper files; it is not an Android app build.
- **Live Supabase Storage, database and webhook tests:** not run; no staging credentials/environment were available.
- **Deno Edge Function type-check/deployment:** not run; Deno is not installed. The Node check is syntax-only.
- **Physical-device / foreground-background lifecycle test:** not run; no Android device/ADB is available.
- **WorkManager + SQLite migration runtime test:** not run on Android. The migration and queue/UI wiring were statically inspected and guarded, but device database upgrade behavior still needs an instrumented test.

Accordingly, the findings are marked **fixed in source**, not claimed as fully production-runtime verified.

## Updated bug inventory

| ID | Priority | Updated status |
|---|---|---|
| B-01 | P2 | **Fixed in source** — Android runtime send/retry test still required |
| B-02 | P1 | **Open** — stale active calls; requires separate approval for backend SQL/scheduled cleanup work |
| B-03 | P2 | **Fixed in source** — retry helper tests pass; live webhook/provider test still required |
| B-04 | P2 | **Open** — concurrent group owner transfer; SQL transaction/locking change requires separate approval |
| B-05 | P2 | **Open** — concurrent abuse-report rate-limit race; SQL change requires separate approval |
| B-06 | P2 | **Fixed in source** — helper/path checks pass; live Storage deletion test still required |
| B-07 | P2 | **Fixed in source** — policy/helper tests and source guards pass; Android worker/SQLite migration test still required |
| B-08 | P2 | **Fixed in source** — lifecycle wiring checks pass; physical-device background/foreground test still required |
| M-01 | P2 | **Manual review remains open** — historical message edit/delete RLS behavior not reproduced; any policy change needs separate approval |
| M-02 | P2 | **Manual review remains open** — logout/session refresh/outbox race needs concurrency testing |
| M-03 | P2 | **Manual review remains open** — expired ringing-call token behavior needs staging test |

No P0 finding was recorded in the reviewed audit. Signal Protocol E2EE, background/locked-screen calling and long-call token renewal remain documented feature gaps, not bugs fixed by this remediation.

## Change-control statement

- No commit was created.
- Nothing was pushed to GitHub.
- No production SQL schema or RLS policy was changed.
- The outstanding B-02, B-04, B-05 and M-01 items remain outside this approval.
