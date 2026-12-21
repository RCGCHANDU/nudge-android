# Nudge — Calm, Smart Android Reminders

Nudge is more than an alarm app. It stays quiet for everyday tasks, gently escalates when something is truly urgent or keeps getting snoozed, breaks big tasks into tiny 2-minute steps, and can ask for **real proof** (a photo, a few steps, or tapping an NFC tag) before letting an alert stop.

## What’s Inside
- **Voice & plain-English capture** — Speak or type naturally (for example, `"Take vitamin D every morning at 8am photo"`) and tap chips to fine-tune.
- **Smart follow-ups** — Calm nudge → firm follow-up with a *"Break it down"* prompt → urgent full-screen alert only when needed.
- **Proof to dismiss** — Quick photo, step count (with automatic accelerometer fallback), or NFC tag tap — plus a safe *"Can't prove right now?"* override with a short note.
- **Tiny-step helper** — Automatically offers small 2-minute starter steps when you snooze something twice.
- **Ready for GitHub cloud builds** — Zero heavy Android tools needed on a small computer.

## Build & Install on Your Pixel 7a (3 Easy Steps)
1. **Create a new empty repository on GitHub** (e.g. `nudge-android`), then push this folder to `main`.
2. **Wait ~2–3 minutes** for the **Actions** tab on GitHub to finish running **Build Nudge Android App**.
3. **Download `nudge-debug-apk`** from the Actions run summary, unzip it on your Pixel 7a, and tap `app-debug.apk` to install.

## Shipping to Google Play Later
To create a signed Play Store file (`app-release.aab`):
1. Generate an upload keystore once with `keytool -genkey -v -keystore release.keystore -alias nudge -keyalg RSA -keysize 2048 -validity 10000`.
2. Base64-encode it and add these four GitHub repository secrets (**Settings → Secrets and variables → Actions**):
   - `KEYSTORE_BASE64`
   - `KEYSTORE_PASSWORD`
   - `KEY_ALIAS`
   - `KEY_PASSWORD`
3. Re-run the workflow and upload `nudge-playstore-aab` to the Google Play Console.
