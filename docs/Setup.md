# How to run TreeGuard UM on your computer

This guide is for teammates setting up `treeguard-um` on Windows. By the end, you will have the Android app running on the emulator, connected to the online server or to your own local Supabase server.

## 1. Install

For the fast way (part 4), you only need Android Studio. Docker, Scoop and the Supabase CLI are only for part 5.

- Android Studio: Install the latest version so Gradle, AGP, and the emulator system images stay compatible with the project without SDK or toolchain mismatches.
- Docker Desktop: Keep it open and finished starting before you run any local Supabase commands.
- Scoop and the Supabase CLI. Run in PowerShell:

```powershell
Set-ExecutionPolicy RemoteSigned -Scope CurrentUser
irm get.scoop.sh | iex
scoop bucket add supabase https://github.com/supabase/scoop-bucket.git
scoop install supabase
```

## 2. Get the code

- Clone the project: https://github.com/Anesbad/TreeGuard-UM
- Use the integrated checkout. See [Demo.md](Demo.md) for staging deployment and local rehearsal. The team gateway is deployed. Alerts appear in the app inbox only.
- Open the project in Android Studio.

## 3. The private file

Message Anas privately to get `google-services.json`, place it inside the `app/` folder, and never commit or push it to GitHub.

## 4. The fast way: use the online server

You don't need Docker or the `adb` command for this.

Create or open `C:\Users\YOUR_NAME\.gradle\gradle.properties`, add this line, sync Gradle, and press Run:

```properties
treeguardApiBaseUrl=https://brxyvvvuoirrrjodsead.supabase.co/functions/v1/treeguard/v1
```

Register and verify your email. To become an Admin, send Anas your user ID. Use test data only.

## 5. Start the server

The next parts are only for people who want to run the server on their own computer.

Open Docker Desktop first, then run these commands from the project folder. The first run takes a while because it pulls images and initializes the local stack.

```powershell
supabase start
supabase functions serve treeguard
```

Migrations create the tables automatically when the local stack starts. Leave `supabase functions serve treeguard` running in its terminal while you test.

## 6. Connect the app

Create or open `C:\Users\YOUR_NAME\.gradle\gradle.properties` and add this line. If you already added the online address, replace that line. Don't keep both.

```properties
treeguardApiBaseUrl=http://127.0.0.1:54321/functions/v1/treeguard/v1
```

Sync Gradle after saving the file. Without this line, the app falls back to the old demo server instead of your local function.

Start the emulator, then run this port reverse command. Repeat it whenever the emulator restarts.

```powershell
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse tcp:54321 tcp:54321
```

Press Run and log in.

## 7. Test accounts

Register in the app with your own email and verify it; every new account starts as a `reporter`.

Each teammate has an independent local database, so being an admin on one PC does not carry over to another PC.

For the first admin only, follow the verified UID procedure in [bootstrap.sql](../supabase/bootstrap.sql). Use Change roles after that.

Close the app completely and reopen it so the session refreshes with the new role.

## 8. Check that it works

- As a Reporter, you can sign in, view your profile, and access the report creation and history actions without admin controls.
- As an Admin, you also see the two extra admin buttons: `Open Admin Triage` and `Change roles`.
- Submit a test report inside the campus area, then check the history screen (and admin triage/database if needed) to confirm it was stored.

## 9. Common problems

| Problem | What to do |
| --- | --- |
| docker not found | Open Docker, then restart Android Studio. |
| failed to copy edge runtime | Run `supabase functions serve treeguard` again. This usually clears it right away. |
| Unable to reach the server, or The request timed out | Confirm `supabase functions serve treeguard` is still running, `gradle.properties` points to `127.0.0.1:54321`, and re-run the `adb reverse tcp:54321 tcp:54321` command. |
| SERVER_ERROR | Run `supabase migration up`. This also helps when somebody adds a new SQL file. |
| Token time is wrong | The server allows a 60-second difference, so this is rare. Restart Docker first. If it is still there, sync the Windows clock. Restarting the emulator doesn't fix it. |
| Photo doesn't open with the local server | This is normal, because it needs https. It works online. |

## 10. Stop the server

Run this command when you are done working; your local database rows remain saved for the next session.

```powershell
supabase stop
```

If you get stuck, ask Anas.