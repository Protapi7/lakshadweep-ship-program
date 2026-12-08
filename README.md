# Lakshadweep Ship Program

## NEW: fully online app + admin site (`/docs`)
- **Users** open the site / install it to the home screen (Android: *Install app*, iPhone: *Share → Add to Home Screen*). It has **no offline cache** — it always loads the latest program, re-checks every minute and when reopened. Users can only **view and share**.
- **Admin** opens `/admin.html` (not linked anywhere), signs in with a GitHub token that has write access to this repo, uploads the Cochin Port Authority PDF (ship or HSC). The PDF is read in the browser into per-vessel, per-date stops: **Kochi departure → each island (arrival/departure time, next-day arrivals on their own date) → Kochi arrival**. Preview/edit, then **Publish**.
- **Share** button sends the next sailing + the booking link (set in admin) or, if none is set, the app download link.

### One-time setup
1. Push this repo to GitHub, then **Settings → Pages → Deploy from branch → `main` / `/docs`**.
2. **Settings → Developer settings → Fine-grained tokens**: repo-only, *Contents: Read and write*. Keep it private — it *is* the admin password.
3. Open `https://<user>.github.io/lakshadweep-ship-program/admin.html`, paste repo + token, **Save & check access**.

`docs/data/schedule.json` is the live data. The native Android and iOS apps (`android/` and `ios/`) also automatically connect online to `https://protapi7.github.io/lakshadweep-ship-program/data/schedule.json` on launch, resume, and pull-to-refresh to display the latest published ship and HSC schedules (while preserving any locally imported PDFs or manual entries).

---
# Lakshadweep Ship Program (iOS & Android)

Native **Android** (Kotlin + Material 3 + PDFBox + `PdfRenderer`) and **iOS** (SwiftUI + `PDFKit`) mobile application for viewing, importing, editing, and sharing **Lakshadweep Ship Programs** and **Ticket Release Dates**.

## Features
- **Ship Program List:** View vessels (`M.V. Kavaratti`, `M.V. Corals`, `M.V. Lagoons`, `M.V. Arabian Sea`, `M.V. Lakshadweep Sea`, `M.V. Minicoy`, HSC vessels), routes/islands (`Kochi`, `Beypore`, `Kavaratti`, `Agatti`, `Minicoy`, `Kadmat`, `Andrott`, `Kalpeni`, etc.), departure/arrival dates, status badges, and live ticket release countdowns.
- **PDF Upload & Smart Import:** Pick any official Lakshadweep Ship Program PDF (or share/open a PDF directly into the app). Extracts vessels, islands, voyage numbers, sailing dates, and ticket release dates into an editable preview list before adding.
- **Quick Edit & Release Date Editing:** Edit any program's details or tap **Edit Date** directly on any card for 1-tap release date & time updates.
- **Add Additional Programs:** Tap **+ Add Program** to add new voyages manually with quick vessel chips and island route builder chips.
- **Saved PDFs Library:** Stores uploaded PDFs locally for offline viewing (native page viewer + raw extracted text) and re-parsing.
- **Share & Backup:** Share individual programs or the full schedule to WhatsApp/Telegram, plus JSON export/import backup.

---

## Direct iOS IPA Installation

### Option A: Free Direct Install from Windows (No Apple Developer Account Needed)
1. Download `LakshadweepShipProgram-unsigned.ipa` from `builds/ios-unsigned-ipa/` (or GitHub Actions artifacts).
2. Connect your iPhone to Windows (with **iTunes** installed).
3. Open **Sideloadly** (or **AltStore**), drag `LakshadweepShipProgram-unsigned.ipa`, enter your Apple ID, and click **Start**.
4. On iPhone: **Settings → General → VPN & Device Management** → Trust your Apple ID certificate.

### Option B: Signed Ad-Hoc IPA / OTA Install (Apple Developer Account)
Add these GitHub repository secrets in **Settings → Secrets and variables → Actions**:
- `IOS_P12_BASE64` — Base64 of your Apple Distribution/Ad-Hoc `.p12` certificate
- `IOS_P12_PASSWORD` — Password for `.p12`
- `IOS_PROVISION_PROFILE_BASE64` — Base64 of your Ad-Hoc `.mobileprovision` for `com.lakshadweep.shipprogram`
- `IOS_TEAM_ID` — Your 10-character Apple Developer Team ID

Once added, `Build Android APK/AAB and iOS IPA` automatically produces `ios-signed-ipa`.

---

## Android Direct APK & Google Play Store Upload

### Direct Android Install
- Install `builds/android-debug-apk/app-debug.apk` (or `app-release.apk`) directly on any Android device.

### Google Play Store Upload (`.aab`)
This repo includes `.github/workflows/deploy-playstore.yml` and builds a Play Store `.aab` (`com.lakshadweep.shipprogram`).

**Required Access / Setup in Google Play Console:**
1. **Google Play Console Developer Account** (with `com.lakshadweep.shipprogram` app created — the very first `.aab` must be uploaded manually once in Play Console to initialize the app listing).
2. **Release Upload Keystore (`.jks`)**: Generate with `scripts/generate-android-keystore.ps1` (or `keytool`) and add to GitHub Secrets:
   - `ANDROID_KEYSTORE_BASE64`
   - `ANDROID_KEYSTORE_PASSWORD`
   - `ANDROID_KEY_ALIAS`
   - `ANDROID_KEY_PASSWORD`
3. **Google Play Developer API Service Account**:
   - In Google Cloud Console → Create Service Account → Download JSON key.
   - In Google Play Console → **Users and permissions** → Invite the service account email with **Release apps to testing tracks / production** permission.
   - Add the JSON file contents to GitHub Secret `PLAY_STORE_SERVICE_ACCOUNT_JSON`.
4. Run **Actions → Deploy to Google Play Store** and choose track (`internal`, `alpha`, `beta`, or `production`).
