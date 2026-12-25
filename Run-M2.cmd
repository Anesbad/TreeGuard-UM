@echo off
setlocal
cd /d "%~dp0"
where node >nul 2>nul
if errorlevel 1 (
  echo Install Node.js 24 LTS with npm first, then reopen this file.
  goto failed
)
node -e "const [a,b]=process.versions.node.split('.').map(Number);process.exit(a>22||(a===22&&b>=18)?0:1)"
if errorlevel 1 (
  echo Node.js 22.18 or later required. Node.js 24 LTS is recommended.
  goto failed
)
echo Please boot exactly one Android Studio emulator. Leave this window open.
if not exist "tools\admin-demo\node_modules\.package-lock.json" (
  call npm.cmd --prefix tools\admin-demo ci --ignore-scripts --no-audit --no-fund
  if errorlevel 1 goto failed
)
if /I "%~1"=="build" goto build
if not exist "demo-apk\TreeGuard-M2-debug.apk" goto build
echo Running the prebuilt APK. Use Run-M2.cmd build to compile your changes.
node tools\admin-demo\review.mjs --bundled
if errorlevel 1 goto failed
exit /b 0
:build
call gradlew.bat :app:assembleDebug
if errorlevel 1 goto failed
node tools\admin-demo\review.mjs
if errorlevel 1 goto failed
exit /b 0
:failed
echo Check the message above and see M2-Guide.md. No files need to be pushed to GitHub.
pause
exit /b 1
