# Supabase backend maintenance

Configure `config/supabase.properties` (from `config/supabase.properties.example`) with your own Supabase project URL and publishable key before building the online Android app.

Source layout:
- `supabase/migrations/001_findback_schema.sql`: initial schema, private media and RLS.
- `002_cache_and_cleanup.sql`: private cache and service-only storage policies.
- `003_live_function_definitions.sql`: final command/snapshot/cleanup/AI/rate-limit definitions from the running project, including validation fixes.
- `004_function_permissions.sql`: explicit execution privileges. This must run after definitions on a fresh project, since newly created functions otherwise grant PUBLIC execution by default.
- `supabase/functions/findback`: deployed Edge Function, pinned supabase-js 2.99.0.

These numbered SQL files describe installation on a **fresh** project. The current project has already received the equivalent incremental migrations; do not reapply the initial schema there. New projects need their own public URL/key and a server-only Gemini credential named `findback_gemini_api_key` in Supabase Vault. Never put that credential or a service-role/secret key in Android BuildConfig.

`findback` has verify_jwt=false to permit pilot registration. Its user routes explicitly call Auth getUser(jwt) before accessing data. Database commands independently validate auth.uid and restrict state transitions. Public RPC wrappers are invokers; privileged implementation functions live in an unexposed schema. The Android client has SELECT-only RLS access and modifies state through transactional validated commands. The bucket is private; image reads require user JWT and owner/participant/post-image rules.

The operator explicitly chose a pilot without email ownership verification. The server registers confirmed-login identities with a pilot flag, but public profiles always show isVerified=false. Google OAuth and SMTP/reset emails are not configured. FCM closed-app push was added in 1.4.2; see the current section below. Review this flow and enable appropriate email verification before opening public signup.

Gemini: 25 photo suggestion calls/user/day; 20 new image comparisons/user/day; up to five pairs per refresh; same image pair/model results cached 30 days. Only consented public report photos are sent for matching. Private proof/chat/hidden details are never sent. Temporary AI input photos are removed after processing. Metadata matching continues if comparison fails or exceeds quota. Gemini/provider limits are independent of Supabase Free.

Deletion: recent password sign-in required (5 minutes), authenticated media cleanup through Storage API, related document cleanup, then Auth Admin deleteUser. If interrupted, retry after signing in; some previously removed data will remain removed.

Security adviser: no table/RLS/function-exposure warnings remained after this migration. The project still reports disabled compromised-password screening. The free pilot uses password length validation; before public release review [Supabase password protection](https://supabase.com/docs/guides/auth/password-security#password-strength-and-leaked-password-protection) and its plan availability. This does not block the authorized small trial.

No paid Supabase upgrade was performed. Snapshot polling while foregrounded replaces Firestore listeners for this small pilot; larger deployments need pagination and Realtime.

## 1.4.0 moderation and device notifications

`20261017125455_moderation_notifications.sql` adds trusted private membership, restrictions, audit records and `findback_admin`. This update is already deployed to the existing project. Apply it after 004 on a fresh install; use `activate_admin.sql` only after creating the selected Auth identity. Membership must never come from editable user_metadata. The shipped project admin has been activated separately. No admin password or server key is present in the client/source.

Soft restrictions take effect on snapshot/commands, media RLS, AI quota/matching and Edge Functions. Native auth banned_until is honored too. The admin RPC requires server membership, a meaningful decision note and prevents self/admin bans. Decisions are manual and audited. Reporter notifications and admin alerts are stored in the existing notification collection. The private tables intentionally have RLS without client policies (deny all); narrow authenticated SECURITY DEFINER entry points check the real user and membership.

Android notification consent is per account. WorkManager polls under the user JWT every 15 minutes when network constraints permit; foreground snapshots deliver new unread alerts sooner. This is delayed background sync, not instant push. Android permission, channel state, recipient isolation, read/dedup and logout cancellation are checked.

Security advisor still reports disabled leaked-password screening and informational no-client-policy notices for the three private moderation tables. No paid plan change was made.

Run isolated SQL regressions with `cd supabase/tests && npm ci && npm test`. These tests create a local PGlite database and never modify the live project.

## 1.4.1 native notification repair

The Supabase schema, Auth, RLS and Edge Function are unchanged from the deployed 1.4.0 release. The Android client now restores per-account notification choices on login, activates delivery after a successful snapshot when OS permission is granted, migrates channel preferences without overriding a user block/mute, and uses a server-data timestamp baseline. Worker requests are bound to the active recipient. Settings provides a native alert check, sync status, an immediate sync request, and channel/battery settings links.

No FCM send credential or instant push sender has been configured. Native alerts while the app is closed still depend on periodic WorkManager scheduling (minimum 15-minute interval, may be delayed). A successful local notification check verifies Android display, not server push delivery. See `NOTIFICATIONS_1_4_1_VI.md`.

## 1.4.2 FCM push (current)

`20261018143819_instant_push.sql` is deployed. Private `findback_push.devices` and `jobs` tables have RLS and no client table grants. Authenticated callers use a narrow device RPC; installation proofs are hashed, session IDs are verified, and monotonic revisions/token generations prevent late requests from reverting a binding. The backend-only server RPC delegates to a private SECURITY DEFINER function. Anonymous and member access to the sender RPC is revoked.

The FCM service account, limited worker wake-up capability and endpoint are stored in Vault. There are no private sender keys in source, migrations, APK or release ZIP. The `findback-push` Edge Function authenticates its wake-up header, reads configuration through the server-only RPC, signs short-lived Google OAuth tokens with Web Crypto, and sends high-priority data-only FCM messages. Its platform JWT check is disabled because it implements its own server capability authentication.

An AFTER INSERT trigger on new notification documents enqueues current recipient devices and wakes the worker with pg_net after commit. Per-device leases, bounded retry/backoff, invalid-token handling and a cron retry check prevent transient failures from dropping the durable job. Payloads carry generic text and an account/session binding rather than private message contents. No historical notifications are backfilled.

Android initializes Firebase Messaging independently from the Firebase data backend; Supabase remains the Auth/data backend. The client registers only after notification consent, handles token updates, rejects stale/wrong-recipient data messages, shares deduplication with fallback polling and navigates through the existing route whitelist. Client Firebase project options come from the public Android google-services.json; a server service-account JSON must never be copied there.

The self-test is authenticated, device-proof-bound and limited to one request/minute. It queues a real FCM delivery to that installation, with a short delay to allow returning Home. It does not create an in-app inbox record.
