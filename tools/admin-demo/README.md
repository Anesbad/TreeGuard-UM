# TreeGuard UM — Local integration fixture

Disposable in-memory **PGlite + PostGIS** server for developing and testing reporting, zones, parking, the alert inbox and moderation before live Firebase/Supabase staging credentials are available. All profiles, incidents, coordinates, and tokens in this folder are fictional.

## Requirements

- Node.js `>= 22.18` (uses native TypeScript stripping to import `../../supabase/functions/_shared/admin.ts`)
- No Docker, Supabase CLI, or paid services required.

## Setup & Commands

```powershell
cd tools\admin-demo
npm.cmd install
npm.cmd test   # runs admin.test.mjs, report.test.mjs and campus.test.mjs against PGlite + PostGIS
npm.cmd start  # serves http://127.0.0.1:8786/v1
```

## Fixture Tokens

| Header | Mapped UID | Role |
|---|---|---|
| `Authorization: Bearer treeguard-fixture-admin` | `demo-admin` | `admin` (active) |
| `Authorization: Bearer treeguard-fixture-reporter` | `demo-reporter` | `reporter` (active) |

With the emulator running, use this in a second PowerShell window once per device connection.

~~~powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse tcp:8786 tcp:8786
~~~

The debug app connects to http://127.0.0.1:8786/v1 through this tunnel. No LAN permission is needed. Run the debug app in Android Studio and tap **Use fixture Admin** followed by **Open Admin Triage**.

## M2 reporting

Choose **Use fixture Reporter**, then **Report a hazard**. New uploads can be viewed through short-lived loopback URLs subject to profile and visibility checks. The original seeded illustrations remain admin-only. The fixture implements POST /reports, GET /reports/mine and GET /reports/{id}/photo under /v1. See [M2](../../docs/M2.md).

## Limitations

- Seeded reports use the supplied JPEG demo image; only the active fixture admin can request its 60-second preview URL. M2 uploads use the report photo service with profile and visibility checks.
- Map, parking, inbox, admin broadcasts and flags share the hosted SQL migrations. Firebase sign-in, live role changes, storage and device push require the staging services.
- Reports and photos reset on every server restart. The phone retains its own local queue.
