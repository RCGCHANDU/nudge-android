# Nudge — Calm, Smart Android Reminders (v1.0)

Nudge is more than an alarm app. It stays quiet for everyday tasks, gently escalates when something is truly urgent or keeps getting snoozed, breaks big tasks into tiny 2-minute steps, and can ask for **real proof** (a photo, a few steps, or tapping an NFC tag) before letting an alert stop.

## What’s Inside
- **Voice, plain-English & instant capture** — Speak or type naturally (for example, `"Take vitamin D every morning at 8am photo"` or `"Yoga every Mon, Wed, Fri at 6pm"`), share text into Nudge from any app, or capture right from the **Quick Settings voice tile** and **Home Screen widget**.
- **Calm defaults & smart follow-ups** — Calm nudge → firm follow-up with a *"Break it down"* prompt → urgent full-screen alert only when needed. Includes **Quiet Hours**, **alert sound modes** (*Alarm*, *Gentle chime*, *Vibrate only*), and flexible snooze (*10m*, *30m*, *1h*, or *Tomorrow*).
- **Proof to dismiss & private photo history** — Quick photo, step count (with automatic accelerometer fallback), or NFC tag tap — plus a safe *"Can't prove right now?"* override with a short note. Verified proof photos stay private inside Nudge (hidden from your public gallery), with an in-app photo log and one-tap cleanup in Settings.
- **Tiny steps, flexible repeats & streaks** — Automatically offers small 2-minute starter steps when you snooze twice, supports inline title/note editing, date & time pickers, Daily / Weekdays / Weekly / Monthly / Custom-days / Every-2h repeats, and tracks calm streaks on repeating habits.
- **Private, offline & reliable** — First-launch permissions guide, instant search, Undo snackbars, Direct-Boot-safe local storage, local JSON backup & restore, and calm light/dark themes. Zero accounts, zero cloud tracking.

## Build & Install on Your Pixel 7a (3 Easy Steps)
1. **Push this repository to GitHub** (`main` branch).
2. **Wait ~2–3 minutes** for the **Actions** tab on GitHub to finish running **Build Nudge Android App** (runs unit tests and builds Debug APK, Release APK, and Play Store AAB).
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
