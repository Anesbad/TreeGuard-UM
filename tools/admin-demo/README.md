# TreeGuard UM — Local M6 Admin Demo Fixture

Disposable in-memory **PGlite + PostGIS** server for developing and testing **M6 (Admin Triage)** before live Firebase/Supabase staging credentials are available. All profiles, incidents, coordinates, and tokens in this folder are fictional.

## Requirements

- Node.js `>= 22.18` (uses native TypeScript stripping to import `../../supabase/functions/_shared/admin.ts`)
- No Docker, Supabase CLI, or paid services required.

## Setup & Commands

```powershell
cd tools\admin-demo
npm.cmd install
npm.cmd test   # runs admin.test.mjs against PGlite + PostGIS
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

## Limitations

- The two sample photo reports use a labelled illustration. Only the active fixture admin can request a 60-second preview URL. This fixture does not implement the M2 public photo service.
- Non-M6 routes (`PUT /admin/users/{uid}/role`, `POST /admin/broadcasts`, map/report/parking endpoints) return `404 NOT_FOUND`.
- State resets every time the server restarts.
