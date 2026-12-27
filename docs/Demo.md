# TreeGuard UM rehearsal and deployment

## Choose the environment

| Build | Intended use | Limits |
| --- | --- | --- |
| TreeGuard-UM-rehearsal.apk | Run on an emulator connected to the local fixture. Try the map, M2 upload, experimental M3, parking, inbox and moderation. | Two debug identities, disposable data, no Firebase sign-in. |
| TreeGuard-UM-signed.apk | Team demo with the hosted gateway. | Real Firebase Auth and Supabase. Manual category selection until a smaller model passes validation. |

Both builds use the same Android package and different signing keys. Use separate emulator instances or a separate device. Do not uninstall an app with unsynced drafts. Use only fictional incidents and consented, non-identifying test photos.

## Run the local scenario

1. Open one emulator and put the private team file in `app/google-services.json`. Run the commands in the root README. If using the existing rehearsal APK, run `npm.cmd --prefix tools/admin-demo run review -- --bundled` after installing Node dependencies. Leave the server terminal open. Reopening the app preserves the local queue. Restarting the server clears server data.
2. Choose **Use fixture Admin**. Under **Parking and alert settings**, enable both options and save. Tap **Set parked spot**, agree to the 12-hour retention notice, choose a campus point such as the Main Library and save. Add a named area there, then edit or delete it. A temporary spot expires after 12 hours. Multiple matching locations produce one inbox item.
3. Switch to **Use fixture Reporter**. Create a fresh report using a test photo. Confirm capture time, category, share consent and a pin near the parked location. Check My reports. The zone should say **Community reported**. A single account repeating a report cannot corroborate it.
4. Switch to **Use fixture Admin** and submit another report in the same category within 25 m and one hour of the first. Use the same pin to simplify the rehearsal. Choose a specific hazard rather than Other. A new zone corroborates only when two active accounts have qualifying visible evidence. An existing event outside its 30-minute deadline will not be sent again.
5. Return home to check the unread count. Open **Alert inbox** and tap **Refresh** if it was already open. Tap the targeted alert and inspect the two public photos. Flag one photo. Under **Open Admin Triage**, filter to flagged reports and review, dismiss or hide the evidence. Removing one of two qualifying photos downgrades the zone. Resolve the incident and refresh the map. The alert opens the latest state. In Statistics, check counts and export a CSV using the Android file picker.
6. In the admin inbox compose and preview a campus broadcast. Confirm and refresh as an opted-in account. A second distinct broadcast within 30 minutes is blocked. Switch accounts to check that parking data and inbox entries stay private.
7. For offline evidence, sign in before disconnecting. Queue a photo, restart, reconnect, then inspect history and compare server counts. The fixture accepts `M2_DROP_ACK=1` to simulate a lost first acknowledgement. See [M2 validation](M2-emulator-validation.md). Use a new server between runs when quotas have been reached.

The original seeded illustration is admin-only in the fixture. Use newly uploaded test photos for the public photo demo. Real users should avoid identifiable faces or plates. The offline map is an illustrative OSM extract, with credit and dataset information in [M2](M2.md). The three hosted area filters divide the campus into north, central and south latitude bands for the demo. They are not official UM boundaries. The map displays approximate positions and an illustrative 35 m radius. The targeting distance is 65 m.

## Hosted setup for the project maintainer

1. Use the team's staging project and a test-only Firebase account. Back up the staging schema and fixtures before deployment. Confirm that the private bucket is `report-photos`, PostGIS uses `extensions` and the Data API exposes `api`. Keep `treeguard` private. Verify the migration list first. Never reset the shared database.
2. From the project root with an authenticated Supabase CLI linked to the team project, review `supabase migration list` and `supabase db push --dry-run`. Apply pending migrations with `supabase db push`. Apply the campus migration `20261227155254_campus.sql` followed by `20261227160801_inbox_only.sql`. The older install.sql files should not be replayed.
3. Deploy `supabase functions deploy treeguard --no-verify-jwt`. This function verifies Firebase tokens for treeguard-um itself, including verified email, issuer, audience, time and current profile state. Verify that signed-out calls to /v1/me, /v1/zones, /v1/parking and /v1/alerts return 401. A 404 indicates the previous gateway or an incorrect path.
4. The `dispatch` function runs retention cleanup only. Set `DISPATCH_SECRET` to a random secret of at least 32 characters and deploy with `supabase functions deploy dispatch --no-verify-jwt`. Enable Cron and pg_net, configure the matching Vault entries and run [schedule.sql](../supabase/schedule.sql). Check the Cron job and HTTP result. Inbox delivery runs in the database transaction that creates an alert.
5. Register two disposable accounts and verify email. If no active admin exists, use [bootstrap.sql](../supabase/bootstrap.sql) once with a verified UID. Use **Change roles** after that. Recheck last-admin protection, reporter denial and access revocation. Check both accounts with alerts on and off, a far-away location, expired pin, closure and app restart. Confirm that only the owner can mark an alert as read. Confirm private storage links expire, jobs retry, and account deletion removes test data. Only a signed-in test user should exercise destructive controls.
6. Android debug uses the loopback fixture unless `treeguardApiBaseUrl` overrides it. Release defaults to the team's HTTPS gateway. Remove conflicting local overrides before signing. Build with `.\gradlew.bat :app:assembleRelease` then run `.\tools\sign-demo.ps1` with Android Studio's JDK. The script creates or reuses a demo-only key under the Windows user's .android/TreeGuardUM, protects its password with Windows DPAPI, verifies the signature and prints the SHA-256. Keep the key private. Confirm the signed APK on the demo phone and record its hash, Git revision and migration number.
7. Use only synthetic or consented data. Record a project teardown date. Purge the demo environment, private media and any exports after the approved retention period.

## Verification boundaries

Use `npm.cmd --prefix tools/admin-demo test`, `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease` and `.\gradlew.bat :app:connectedDebugAndroidTest` on a disposable emulator. The fixture runs the actual SQL migrations but models Supabase storage and uses a single database connection. It cannot demonstrate multi-connection locking, hosted performance, or real account verification. Collect the team's own test evidence, including map p95 at 50 simulated users, success at 100, offline retries, real-device inference and usability.

## Validation record · 26–28 December 2026

The checks below ran on Windows. Students should repeat the critical flows and record their own evidence.

| Check | Observation |
| --- | --- |
| Debug JVM suite | 32 passed, including HTTP verbs, auth retry and idempotency keys. |
| Node / PostGIS | 27 passed. The count includes parent suites. Tests cover the hosted SQL chain with simulated provider schemas, service permissions, moderation, retention, near and far cases, ownership, disabled profiles and requalification. |
| Map workload | `node tools/admin-demo/map-load.mjs` issued simultaneous map and detail requests for 50 and 100 synthetic UIDs. Successful pairs were 50/50 and 100/100. Map handler p95 was 334 ms and 427 ms respectively on the merged schema while the regression suite ran. One local batch per size, two active fixture zones, one in-memory SQL connection, no network or render time. |
| Android API 37 | Verified offline inference on synthetic input and app context. Installed the signed release and verified the login screen. In the debug rehearsal, verified all five landmark labels, saved a temporary spot, opted into both alerts and used two fixture upload requests at the saved pin. A separate admin broadcast appeared alongside the single targeted alert. The inbox displayed one live event. Opening it showed two reports. Flagging a photo added the flag to the admin queue. |
| Edge Functions | Both entry points passed Deno checks. The authenticated retention worker runs every minute. A rolled-back hosted test confirmed one targeted inbox entry and a change from one unread to zero on opening. Cron and the HTTP response both confirmed success. |
| Hosted account and storage checks | The gateway rejected an unverified Firebase account. A verified reporter could access map, history, parking and inbox. Admin access was denied. Retrying an upload preserved one report. A second verified user read the temporary photo through a signed link. Temporary test data was removed. |
| Hosted map reads · 28 Dec MYT | Four bursts against one synthetic zone using eight verified test sessions. The two 50-client batches completed 50/50 pairs each, with feed p95 of 1.133 s and 1.171 s. The two 100-client batches completed 100/100 each, with feed p95 of 1.775 s and 4.502 s. Each client requested the feed then the matching detail. Timings include HTTPS from the test computer. These measurements preceded the inbox-only update. They exclude Android rendering and do not represent 100 distinct accounts or sustained load. |

The 3-second hosted overlay target, correctness under concurrent PostgreSQL writes and the 2-minute reconnect target need separate measurements. Keep these distinct from local handler timing.
