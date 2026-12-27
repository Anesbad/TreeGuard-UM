// Run with one Android Studio emulator open. Never targets a physical device.
import {execFileSync} from "node:child_process";
import {existsSync} from "node:fs";
import {join} from "node:path";
import {fileURLToPath} from "node:url";
import {setTimeout as delay} from "node:timers/promises";
import {startDemo} from "./demo.mjs";

const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT
    || (process.env.LOCALAPPDATA && join(process.env.LOCALAPPDATA, "Android", "Sdk"));
const adb = sdk ? join(sdk, "platform-tools", process.platform === "win32" ? "adb.exe" : "adb") : "adb";
const apk = fileURLToPath(new URL(process.argv.includes("--bundled")
    ? "../../demo-apk/TreeGuard-UM-rehearsal.apk"
    : "../../app/build/outputs/apk/debug/app-debug.apk", import.meta.url));
if (!existsSync(apk)) throw new Error("Build the debug APK in Android Studio first.");
const devices = execFileSync(adb, ["devices"], {encoding:"utf8"});
const emulators = Array.from(devices.matchAll(/^(emulator-\d+)\s+device\b/gm), m => m[1]);
if (emulators.length !== 1) throw new Error("Start one emulator in Android Studio and wait for it to boot.");
const command = (...args) => execFileSync(adb, ["-s", emulators[0], ...args], {encoding:"utf8"});
const port = "tcp:8786";
command("reverse", "--no-rebind", port, port);
process.on("exit", () => {
    try { command("reverse", "--remove", port); } catch { /* Emulator already closed. */ }
});
process.on("SIGINT", () => process.exit(0));
process.on("SIGTERM", () => process.exit(0));
await startDemo();
console.log(command("install", "--no-streaming", "-r", apk));
await delay(1800);
console.log(command("shell", "am", "start", "-S", "-W", "-n", "com.example.treeguardum/.MainActivity"));
console.log("Choose a fixture account. Open Campus map, Parking and alert settings, or Alert inbox. See docs/Demo.md for the two-account scenario. Press Ctrl+C here to stop the demo.");
