# TreeGuard UM

WIA2007 Android starter for a Universiti Malaya campus tree hazard reporting prototype aligned with SDG target 13.1. This snapshot includes M2 hazard reporting and M6 Admin Triage with a shared local PostgreSQL/PostGIS fixture. The account picker is debug-only. Live authentication, storage, model, map integration, notification delivery and the signed team build still require integration.

## Review M2

See [M2 setup and tests in Chinese](M2-Guide.md) and [M2 integration notes](docs/M2.md). The same commands below start both modules. Choose **Use fixture Reporter** then **Report a hazard**. Check **My reports** for sync and moderation status.

## Review M6

Start one emulator in Android Studio. For a fresh checkout, run these commands from the project root with Android Studio’s JDK and Node 22.18+.

~~~powershell
.\gradlew.bat :app:assembleDebug
npm.cmd --prefix tools/admin-demo ci --ignore-scripts
npm.cmd --prefix tools/admin-demo run review
~~~

On an already built checkout, only the last command is needed. The launcher forwards port 8786 to loopback, starts the in-memory database, installs the existing debug APK, and opens the app. Leave the terminal running. Choose **Use fixture Admin** and **Open Admin Triage**. Press Ctrl+C when finished. Restarting the server resets the sample data.

See [M6 test steps and integration checklist](docs/M6.md), [manual server setup](tools/admin-demo/README.md) and [database contract](supabase/admin/README.md).

## Run locally

1. In Android Studio, choose **Clone Repository** and use the shared repository URL after accepting access.
2. Open the repository root and let Gradle sync. Use Android Studio's bundled JDK for Gradle and install Android SDK 37 if prompted.
3. Choose the **app** run configuration and run it on an emulator or a device with Android API 24 or newer.

The starter uses Java, XML Views, and the checked-in Gradle wrapper. The command-line equivalent on Windows is `.\gradlew.bat :app:assembleDebug`. Use `./gradlew :app:assembleDebug` on macOS or Linux.

## Work together

Create a feature branch for your assigned task, commit under your own name, and open a pull request into `main`. Link your task and include a short test result in the pull request. Keep API credentials, signing keys, local configuration, and participant data outside Git.

Android Studio's Empty Views Activity template generated the base project. Codex helped with starter setup and verification. Record this assistance and the exact prompt in the course AI Usage Log if you build on this starter.
