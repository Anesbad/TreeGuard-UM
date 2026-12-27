# TreeGuard UM — M6 Admin Triage SQL & Edge Handler

Server-side backend contract for **M6 (FR6.1–FR6.3)** aligned with the 13 Dec 2026 *System Architecture and Technical Design* (automated publication + corroboration-triggered alerts; admins handle exceptions, moderation, resolution, and aggregate reporting).

## Files

- `install.sql` — Creates `treeguard.admin_areas` (new table to support area filtering and stats breakdown) and the `api` RPCs:
  - `api.m6_queue(actor, filters)` — FR6.1 queue listing with category, status (`visible`, `hidden`, `removed`, `flagged`), area, and ≤ 30-day time filters, newest/oldest sort, keyset cursor pagination (20/page), and up to 25 open flags per report.
  - `api.m6_moderate(actor, target, action, reason, request_key, flag)` — FR6.2 transactional moderation (`dismiss_flag`, `hide_photo`, `hide_report`, `remove_report`, `resolve`) with `FOR SHARE` admin verification, shared advisory lock `(12007, 1)`, 24-hour idempotency via `treeguard.operation_keys`, corroboration re-check, unsent alert/push cancellation, and append-only `treeguard.admin_audit` logging.
  - `api.m6_stats(actor, starting, ending)` — FR6.3 date-bounded (≤ 30 days) report buckets by category/area/status, separate `resolved_count` and `expired_count`, and `median_minutes` resolution time (denominator: `resolved_count`).
- `../functions/_shared/admin.ts` — Shared TypeScript handler (`handleAdmin`) and PostgREST RPC adapter (`adminPostgrest`) for the Edge Function gateway at `/v1`:
  - `GET /admin/reports`
  - `GET /admin/stats`
  - `GET /admin/stats.csv` (aggregate-only RFC 4180 CSV with formula-injection neutralisation)
  - `POST /admin/reports/{id}/actions`
  - `POST /admin/zones/{id}/resolve`

## Integration Requirements for M1 / M2 / M4 / M5

1. **Apply order:** Use the ordered [migrations](../migrations/) for the integrated project. The standalone `install.sql` is a historical reference. The campus migration also updates moderation and zone recomputation.
2. **Gateway auth:** The Edge Function gateway must verify the Firebase RS256 ID token and email verification first, then pass `verifiedUid` separately to `handleAdmin`. Every RPC re-checks `treeguard.profiles` (`role = 'admin'` and `state = 'active'`) inside the transaction.
3. **Shared advisory lock:** `publish_report` (M1/M2) and the zone-expiry worker (M5) **must** acquire `pg_advisory_xact_lock(12007, 1)` before reading/updating zone state or alert events so moderation, publication, and expiry serialise cleanly.
4. **Permissions:** `anon` and `authenticated` have no access to `treeguard.admin_areas` or `api.m6_*`; only `service_role` may execute the RPCs.
5. **Campus areas (`treeguard.admin_areas`):** Confirm and seed actual Universiti Malaya campus sub-area polygons with M1 (Anas) and M4 (Abdelraouf). Reports outside all polygons appear under `unassigned` (`Unassigned area`).
6. **Non-M6 admin routes:** `handleAdmin` returns `null` for `PUT /admin/users/{uid}/role` (M1) and `POST /admin/broadcasts` (M5) so the shared router handles them.
7. **Error envelope:** Errors return `{ "code", "message", "request_id" }` with `Cache-Control: no-store` and no SQL/internal leakage.
