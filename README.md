# Linen: Notebook & Sketch Pad

A native Android (**Kotlin + Jetpack Compose + Material 3**) handwriting & sketching studio engineered for the **Xiaomi Pad 8 & Xiaomi Focus Pen**, styled in the **Linen** neo-brutalist design system (Marigold `#FFC31F` + Vermilion `#FF4726` + Jet Ink `#111111`, Light Warm Paper & Dark Night Charcoal themes).

Backed by the **100% free Firebase Spark tier** (`noteflow-pad-2026`), **on-device Auto-Beautify** (ML Kit Digital Ink + multi-pass geometric disambiguation), and **automatic PDF backups to Google Drive**.

## Key Features

- **Notebooks & Single-Page Drawing Canvas**
  - **Notebooks**: Multi-page continuous vertical notebooks (`1..N`) with customizable covers (preset styles or local photo picker), per-page paper backgrounds (White / Cream / Dark), templates (Blank / Dotted / Ruled / Grid), and portrait/landscape paper sizes (`Default`, `A4`, `A5`, `Letter`, `16:10`, `4:3`, `Square`).
  - **Drawing Canvas**: Dedicated single-page sketching workspace with Auto-Beautify completely hidden so drawing flow is never interrupted.
- **Stylus Studio & Mi Canvas-Style Tools**
  - Floating neo-brutalist tool dock (Ballpoint, Pencil, Fountain, Highlighter, Brush, AI Pen on Notebooks, Lasso, Pixel/Stroke Eraser, Ruler) with per-tool width/opacity/sensitivity popovers and radial long-press quick palette.
  - Palm rejection engineered for Xiaomi Focus Pen with locked/unlocked zoom pill and popover stylus blocking.
  - Shape-to-text & shape-to-ink grouping with smart connected arrows.
- **Upgraded On-Device Auto-Beautify (Zero Paid AI Costs)**
  - Runs **100% offline** via Google ML Kit Digital Ink (`en-US`, `hi`, `te`) with bundled handwriting fonts (**Cursive Flow / Caveat**, **Hand Print / Kalam**, **Neat Marker / Patrick Hand**, **Modern Sans / DM Sans**).
  - **Multi-pass ensemble**: canonical height + generous `WritingArea` headroom, raw exact Focus Pen timestamp pass, italic stem-shear straightening pass, Reciprocal Rank Fusion (`maxResultCount = 15`), and isolated char-split fallback for short suspect tokens.
  - **Geometric `u`/`v` & `i`/`l` disambiguator** (`HandwritingDisambiguator.kt`): distinguishes rounded `u` bowls (bottom width, mid-wall parallelism, right down-stem retrace) from sharp `v` vertices, and dotted/x-height `i` from tall undotted `l`, plus 1-tap alternative suggestion chips.
- **100% Free Firebase Spark Backend (`noteflow-pad-2026`, `asia-south1`)**
  - Firebase Auth (Google Sign-In, Email/Password, Guest/Offline mode) + Cloud Firestore `(default)` with gzip-compressed Base64 page payloads under `users/{uid}/...` protected by `firestore.rules`.
  - Zero Firebase Storage, zero Cloud Functions, zero Blaze billing required.
- **Google Drive PDF Auto-Backup**
  - Generates vector-crisp multi-page PDFs locally via Android `PdfDocument` and uploads/updates `<Note Title>.pdf` via Drive REST API v3 (`drive.file` scope) with an offline retry queue.

## Build Signed APK

Requirements: JDK 17+ (or Android Studio JBR) and Android SDK (`compileSdk 37`, `minSdk 26`, `targetSdk 35`). Release signing credentials stay outside the repo at `%USERPROFILE%\.noteflow\android\keystore.properties`.

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleRelease --no-daemon
```

Signed release output: `app\build\outputs\apk\release\app-release.apk` (ABIs: `arm64-v8a`, `armeabi-v7a`).
Instrumentation suite (`22` tests covering palm rejection, radial wheel, eraser, diagrams, notebooks/canvas, and live ML Kit `ui`/`vl`/`hello` recognition):

```powershell
.\gradlew.bat :app:assembleDebugAndroidTest --no-daemon
adb shell am instrument -w com.noteflow.pad.test/androidx.test.runner.AndroidJUnitRunner
```
