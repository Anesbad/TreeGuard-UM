# TreeGuard UM

TreeGuard UM helps students, staff and visitors at Universiti Malaya report tree hazards and check the areas around their parked vehicles. A person who finds a fallen branch can share a photo and a campus pin. Other users can see the report on the map, and a second independent report can trigger a nearby parking alert.

This Android prototype is a WIA2007 Mobile Application Development group project aligned with **SDG 13.1**, which focuses on resilience to climate-related hazards. Map markers represent community observations. Follow campus safety instructions when deciding whether a route is safe.

[Run locally](#run-locally) · [Try the demo](#try-the-demo) · [Connect to staging](#connect-to-staging) · [Architecture](#architecture) · [Run tests](#run-tests)

## What the app does

| Module | Team lead | Features |
| --- | --- | --- |
| M1 · Accounts | Anas | Email registration, verification, login, password reset, profiles and admin delegation. The server checks permissions on privileged actions. |
| M2 · Reporting | Chen Haomai | Camera or gallery, photo preview, sharing consent, capture time, GPS or manual pin, private notes, offline uploads and report history. |
| M3 · Photo categories | Mao Shengwu | The debug build offers experimental on-device suggestions. Reporters choose the final category. Release uses manual selection. |
| M4 · Campus map | Abdelraouf | Offline streets and landmarks, active hazard markers, zone details, public photo previews and photo flags. |
| M5 · Parking and alerts | Dean | Up to three saved areas, a temporary spot, opt-in alerts, an inbox and admin broadcasts. The hosted worker handles phone notifications. |
| M6 · Admin triage | Anes Maredj | Filter the queue, review flags, hide photos, remove reports, resolve zones, view statistics and export aggregate CSV files. |

Anes Maredj coordinates the project and integration. Use fictional incidents and non-identifying test photos throughout the demo.

## Run locally

The quickest setup uses **one Android emulator and a disposable local database**. It includes two sample accounts and seeded incidents. You can exercise the map, reports, parking, inbox and moderation without Docker or a hosted database. Firebase login, role changes and real push delivery require staging.

### Prerequisites

- Git and Android Studio with Android SDK Platform 37, Platform Tools, the Android Emulator and a system image. The app supports API 24 and above. The team tested API 37.
- Android Studio's bundled JDK or a compatible Java installation. The Gradle wrapper requests a Java 25 daemon. Allow the first build to download dependencies and the toolchain.
- Node.js 22.18 or newer with npm. Node 24 was used for the local tests.
- The team's **`google-services.json`** from Anas. Place it in `app/google-services.json` before Gradle sync. The Google Services plugin needs it even for local builds. Keep it private.

### Windows PowerShell

Clone the repository and open its root in Android Studio. The commands below check out the integration branch. After the pull request merges, use the default branch and skip the last command.

```powershell
git clone https://github.com/Anesbad/TreeGuard-UM.git
cd TreeGuard-UM
git switch integration/demo
```

Place the Firebase file in `app/`, sync Gradle and start one emulator from **Device Manager**. Wait for its home screen. From the project root, run the following commands. Adjust the JDK path if Android Studio is installed elsewhere.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat -PtreeguardApiBaseUrl=http://127.0.0.1:8786/v1 :app:assembleDebug
npm.cmd --prefix tools/admin-demo ci --ignore-scripts
npm.cmd --prefix tools/admin-demo run review
```

### macOS and Linux

Use the same checkout and Firebase file. Set `JAVA_HOME` to your JDK and `ANDROID_HOME` to the SDK location shown in Android Studio. Start one emulator, then run these commands from the root.

```bash
./gradlew -PtreeguardApiBaseUrl=http://127.0.0.1:8786/v1 :app:assembleDebug
npm --prefix tools/admin-demo ci --ignore-scripts
npm --prefix tools/admin-demo run review
```

The launcher forwards emulator port 8786 to the computer, starts the local PGlite/PostGIS server, installs the debug APK and opens the app. Wait for **Local demo**, then select **Use fixture Reporter** or **Use fixture Admin**.

Keep the terminal open. **Ctrl+C** stops the server. Restarting it resets server data, while the emulator retains its local queue. Use a fresh emulator profile for repeatable tests. The [fixture guide](tools/admin-demo/README.md) also covers manual startup.

## Try the demo

1. Choose **Use fixture Admin** and open **Campus map**. The fresh database has two active zones. Tap the red marker to inspect a corroborated incident. The seeded photo is available to the fixture admin only.
2. In **Parking and alert settings**, turn on nearby alerts and campus broadcasts, then save. Set a temporary spot near the Main Library, away from the seeded incidents. The spot expires after 12 hours.
3. Switch to **Use fixture Reporter** and select **Report a hazard**. Add a fresh test photo, confirm the capture time, choose **Broken branch**, place the pin at the saved location and confirm sharing. Check **My reports** for the upload status.
4. Switch back to Admin. Submit a second test report with the same category and pin within one hour. The zone should change from **Community reported** to **Corroborated by users**.
5. Open **Alert inbox**. Tap the nearby alert to check the zone and photos. Flag one photo, then open **Admin Triage** and filter to flagged reports. Review the flag or hide the photo. Resolve the zone and refresh the map.
6. In **Statistics**, check the totals and export a CSV. In the inbox, preview and send a short test broadcast. Only opted-in accounts receive it.

For offline recovery, submit while disconnected, reopen the app and reconnect. Check that the same report appears once in history. The [rehearsal guide](docs/Demo.md) includes a lost-acknowledgement test and the full two-account walkthrough.

### Review M6

Start a fresh fixture and select **Use fixture Admin**. Open **Admin Triage** to see five seeded reports, including two with open flags. Follow [the M6 test cases](docs/M6.md) for moderation, access checks and CSV export.

## Connect to staging

**Deployment dependency.** The last hosted check returned HTTP 404 for zones, parking and alerts. Use the local fixture for the complete rehearsal until the team deploys the integration migrations and functions.

For an authenticated debug build, obtain the current HTTPS API URL from the backend maintainer. It should end in `/functions/v1/treeguard/v1`. Set the following property in your personal Gradle file (`%USERPROFILE%\.gradle\gradle.properties` on Windows or `~/.gradle/gradle.properties` on macOS and Linux). Replace the placeholder and keep a single entry.

```properties
treeguardApiBaseUrl=https://<project-ref>.supabase.co/functions/v1/treeguard/v1
```

Sync Gradle, select the **app** configuration and press **Run**. Register with a test email, verify it, then sign in. New verified accounts start as Reporters. An existing admin can grant access using the user ID from **My profile**. The backend checks the role again for each privileged action.

- **Local Supabase development** uses Docker and the Supabase CLI. See [setup instructions](docs/Setup.md).
- **Hosted deployment** requires the ordered [migrations](supabase/migrations/), a private `report-photos` bucket and the `treeguard` and `dispatch` Edge Functions. The maintainer configures Firebase messaging credentials, a worker secret and [scheduled dispatch](supabase/schedule.sql). See the [deployment steps](docs/Demo.md#hosted-setup-for-the-project-maintainer).
- **Signed demo** uses the release build and the team's HTTPS gateway by default. Check for a local URL override before running `.\gradlew.bat :app:assembleRelease` and `.\tools\sign-demo.ps1` on Windows. Use separate devices or emulator profiles for debug and release because they share a package name and use different signing keys.

## Architecture

```mermaid
flowchart LR
    App["Android · Java and XML"] --> Auth["Firebase Auth"]
    App --> Queue["Room and WorkManager"]
    App --> Map["MapLibre and bundled campus data"]
    App -->|"HTTPS and Firebase ID token"| API["Supabase · treeguard"]
    API --> DB["PostgreSQL and PostGIS"]
    API --> Media["Private photo storage"]
    Cron["Supabase Cron"] --> Worker["dispatch"]
    Worker --> DB
    Worker --> Media
    Worker --> FCM["Firebase Cloud Messaging"]
    FCM --> App
```

- **Reporting.** The app prepares a JPEG up to 512 KiB, stores the queued report locally and retries using the same UUID. The gateway checks the session and campus boundary, then publishes the report. The author's note stays private. Visible photos use temporary signed links. [Reporting details](docs/M2.md)
- **Zones.** Reports of the same category within 25 m can join a zone. Two eligible reports from distinct active accounts with visible photos and qualifying timestamps can corroborate it. The **Other** category stays community-reported. Community zones normally expire after 24 hours and corroborated zones after 72 hours. The 35 m map circle is illustrative.
- **Alerts.** Corroboration creates one inbox delivery per opted-in account with a saved location within 65 m. Multiple matching pins still produce one entry. The worker rechecks eligibility before sending push notifications. Broadcasts use separate consent and a 30-minute campus-wide limit.
- **Moderation.** Hiding evidence can downgrade a zone and cancel unsent alerts. Resolving it removes it from the active map. The admin export contains aggregate counts and resolution statistics.
- **Classification.** Debug includes an experimental 89 MB CLIP model running through ONNX Runtime. The pilot fell short of the team's coverage target, so release uses manual categories. [Model setup](docs/M3.md) · [Evaluation](docs/M3-validation.md)

## Repository layout

| Path | Purpose |
| --- | --- |
| [app/src/main](app/src/main/) | Shared Android screens, resources, networking and campus data |
| [app/src/debug](app/src/debug/) · [app/src/release](app/src/release/) | Build-specific account controls and classifier behavior |
| [supabase/functions](supabase/functions/) | Authenticated gateway, shared handlers and notification worker |
| [supabase/migrations](supabase/migrations/) | Authoritative schema and database functions in deployment order |
| [tools/admin-demo](tools/admin-demo/) | Local server, sample data, integration tests and emulator launcher |
| [docs](docs/) | Setup, module notes, validation results and rehearsal guide |

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), distributed under the [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/). The campus extract covers the main contiguous UM site. See [data attribution](docs/M2.md#data-attribution) and the [CLIP license](app/src/debug/assets/m3/CLIP-LICENSE.txt).

## Run tests

Run from the repository root after installing dependencies. On macOS and Linux use `./gradlew` and `npm` in place of the Windows commands.

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
npm.cmd --prefix tools/admin-demo test
.\gradlew.bat :app:connectedDebugAndroidTest
node tools/admin-demo/map-load.mjs
```

The connected tests require a running emulator. The local load script measures map and detail reads against an in-memory database. For hosted performance, real push and multi-device checks, use the [validation record](docs/Demo.md). [GitHub Actions](.github/workflows/check.yml) runs the build, JVM tests, lint, database tests and Deno checks on pull requests and pushes to `main`.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Missing Google Services configuration | Confirm the filename and location are exactly `app/google-services.json` and the package is `com.example.treeguardum`. |
| Login appears instead of Local demo | Rebuild using the loopback override in the local commands and reinstall the debug APK. |
| Local server unavailable | Keep the launcher running. Check that exactly one emulator is online, then restart the launcher after an emulator reboot. |
| APK signature mismatch | Use a separate emulator profile or device. Save pending drafts before replacing a build. |
| Missing photo or notification | Use an uploaded test photo for the Reporter account. Check the inbox for local alerts. Real push requires staging, device permission and the dispatch worker. |
| Hosted routes return 404 | Verify the gateway URL and deployment revision with the backend maintainer. |

## Contributing

Branch from the team's agreed integration point. Keep changes focused, include test results in your pull request and link the relevant module or issue. Keep Firebase configuration, service credentials, signing keys, APKs and participant data outside Git.
