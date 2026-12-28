# Linen Anime: Notebook & Sketch Pad

A native Android (**Kotlin + Jetpack Compose + Material 3**) handwriting & sketching studio engineered for the **Xiaomi Pad 8 & Xiaomi Focus Pen**, in the colors of the **Sumineko** brand: warm ink outlines (Ink `#2B2420`), cream paper (`#F6EFDF`), one cocoa accent (`#8A5A36`) and an ink cat as the app icon. The dark theme has roast (`#1C1713`), foam (`#F3EAD7`) and caramel (`#D6A576`) instead, and the icon a cream cat (`SuminekoColors.kt`).

Backed by the **100% free Firebase Spark tier** (`noteflow-pad-2026`), **on-device Auto-Beautify** (ML Kit Digital Ink + multi-pass geometric disambiguation), and **automatic PDF backups to Google Drive**.

## Key Features

- **Notebooks, single-page notes and drawing canvases**
  - Open **Single-page notes** and choose **New Note** for a standalone sheet with handwriting tools. It starts with white ruled paper. The dialog also has the **Convert as I write** switch, which counts for all notes. The **Drawing Canvas** tab has its own **New Canvas** button and sketch library.
  - **Notebooks**: Multi-page continuous vertical notebooks (`1..N`) with customizable covers (preset styles or local photo picker), per-page paper backgrounds (White / Cream / Dark), templates (Blank / Dotted / Ruled / Grid), and portrait/landscape paper sizes (`A4`, `A5`, `Letter`, `16:10`, `4:3`, `Square`). The **+** below the last page asks for the color, pattern and size of a new one, like **Add page** in the second bar, and puts it into the chapter that is open. The hand that writes does not set it off.
  - **Drawing Canvas**: Dedicated single-page sketching workspace with Auto-Beautify completely hidden so drawing flow is never interrupted.
- **Profiles**
  - Several people can write in one account, each with their own notebooks, notes and canvases. The button next to the app name shows whose notes these are. It opens **Who's writing?**, where a profile is picked, added, renamed, given another picture or removed. With more than one profile, the app asks each time it starts.
  - The notes from before belong to the first profile. What a removed profile leaves behind moves there too, so no note is lost. Profiles have no password.
  - Profiles sync with the account. The original Linen does not know them and shows the notes of all profiles together (`Profiles.kt`).
- **Stylus Studio & Mi Canvas-Style Tools**
  - **Top bar**: one bar from edge to edge, light or dark like the theme, with back, the tools (Ballpoint, Pencil, Fountain, Highlighter, Brush, Rainbow pen except on drawing canvases, Lasso, Pixel/Stroke Eraser, Ruler), three inks, undo, redo, share and more. A tap on the tool or ink in use opens its settings below it. For an ink these are three tabs: **Grid**, **Sliders** and **Default**, which has four ready-made palettes for the paper of the page (`LinenInks.palettesFor`). In a narrow window the tools scroll.
  - **Second bar**: hidden until it is wanted. Double tap the page with a finger, or tap the small arrow behind the third ink, to show it and to hide it again. Its large pill has back, pages, undo, redo, add page, share, Auto-Beautify and more, and the zoom pill and the page pill stand below it. It floats over the page, which stays where it is. A double tap means something else while a finger draws, with the text tool and with the eyedropper. The arrow always works, and so does a double tap on a free spot of the top bar.
  - **Ruler**: drag its body to move it and a round knob to turn it. Each end has a handle. **Tap** it and the ruler reaches from one edge of the screen to the other, tap again and it goes back to the length it had. **Pull** it to make the ruler as long as you like. An end that is off the screen keeps its handle at the edge. Finger and pen both work, also while the hand rests on the screen. A pen that starts near an edge of the ruler draws a straight line along it.
  - **Tool ring**: rest the pen on one spot and a ring opens around it, with pen, highlighter and eraser on top, the three inks below, and a wedge that fans out to circle, square, triangle, arrow and rounded box. The shapes are always on the left, because the hand that holds the pen covers the right. Slide onto one and lift, or lift and tap. Near an edge of the screen the ring moves inward. Small letters written slowly do not open it.
  - **Select** (the lasso): touch a line of text, a straight line, an arrow or a shape and drag it. It does not have to be selected first, and a pen may rest on it for a moment. A tap selects the whole line of text, or a box with what is in it. Another tap leaves only the word or only the box. A loop drawn around several things selects them all. Shapes have handles at their corners or ends.
  - **Full screen page**: the last button of the zoom pill in the second bar, or **More options → Full-screen page**. The page fills the whole width down to the bottom edge of the screen and stays there. It moves up and down only, until you zoom in. Two fingers move it with every tool, also where one finger draws, erases or selects. With the thumbnails open it fills the space beside them, and goes back to its place when they close. The choice is kept on the device and is off at first.
  - **Lock**: the first button of the zoom pill in the second bar. It leaves only the page and what writes on it on the screen: the tools, the colors, undo and redo stay in the top bar. The way back, sharing, the menu and the second bar go, and so do Android's clock, battery and navigation bar. The page still moves and zooms, and the tool ring still opens. Tap the lock at the end of the top bar to bring everything back. The back gesture unlocks too.
  - The screen neither dims nor turns off while the app is open.
  - Palm rejection engineered for Xiaomi Focus Pen with popover stylus blocking. A tap outside an open panel only closes the panel. It never leaves ink on the page.
  - Auto-Beautify reads handwriting as text by default. Use **Beautify options → Detect shapes** to opt into automatic frames, circles and connectors. Manual shape tools remain available. The lasso action **Recognize text** always requests text only.
- **Upgraded On-Device Auto-Beautify (Zero Paid AI Costs)**
  - The **wand** in the second bar switches converting on and off, for all notes. When it is off, ink stays ink. The small arrow next to it opens **Beautify options**: font, size, pause, shapes, and **Beautify this page** for ink that is already there.
  - New text comes out about as big as it was written. Text that stands together gets one size. The **Size** bar in the options makes the text on the page larger or smaller while it is dragged, and new text gets the same size. **Match** goes back to the size of the writing. New text stays where it was written.
  - **Resizing only some text**: tap it with **Select**, then drag the size bar at the bottom of the screen or the corner of the frame, or tap **A−** or **A+**. All other text keeps its size, and words behind it on the line make room. **Default size** makes it as large as it was written again. Typed text gets an ordinary size. Select **Recognize text** first for raw ink. Each size change is one step to undo.
  - Reads English, **100% offline**, via Google ML Kit Digital Ink (`en-US`). Eight bundled fonts: **Caveat**, **Patrick Hand**, **Dancing Script**, **DM Sans**, **Inter**, **Bricolage**, **Noto Serif** and **JetBrains Mono**. Notes that already use Kalam keep it.
  - **Four readings per row** (`HandwritingReader.kt`): the row as written, set upright, evened out and smoothed. The readings vote, and two bundled lists settle close calls: everyday words and names (`res/raw/english_words.txt`), and casual ones like “yoo”, “tmrw” and “haha” (`res/raw/casual_words.txt`). The letters of each word are also read one by one (`LetterFit.kt`), so that “yoo” does not become “you” only because that is more common. Strokes are matched to words afterwards, so each word keeps its own ink for undo.
  - **How sure**: every word gets a percentage, worked out from how well its readings agree (`Certainty.kt`). Below 80% it is marked with a dashed line, and the editor asks “Did you write …?” with the other readings to tap.
  - **Pauses**: the rest of a word, a late dot or crossbar, and a full stop, comma, `:`, `!` or `?` that comes later join the text they belong to (`WordTail.kt`).
  - **Geometric `u`/`v` & `i`/`l` disambiguator** (`HandwritingDisambiguator.kt`): distinguishes rounded `u` bowls (bottom width, mid-wall parallelism, right down-stem retrace) from sharp `v` vertices, and dotted/x-height `i` from tall undotted `l`, plus 1-tap alternative suggestion chips.
- **100% Free Firebase Spark Backend (`noteflow-pad-2026`, `asia-south1`)**
  - Firebase Auth (Google Sign-In, Email/Password, Guest/Offline mode) + Cloud Firestore `(default)` with gzip-compressed Base64 page payloads under `users/{uid}/...` protected by `firestore.rules`.
  - Zero Firebase Storage, zero Cloud Functions, zero Blaze billing required.
- **Google Drive PDF Auto-Backup**
  - Generates vector-crisp multi-page PDFs locally via Android `PdfDocument` and uploads/updates `<Note Title>.pdf` via Drive REST API v3 (`drive.file` scope) with an offline retry queue.

## Windows version

[`windows/`](windows/README.md) has Linen Anime for the PC, written in Zig. It signs in to the same account and shows the same notebooks, notes and canvases, and you add to them by typing.

## Linen Anime

The debug-signed `preview` build is called **Linen Anime** and uses `com.noteflow.pad.anime`. It installs next to `com.noteflow.pad` and next to the earlier previews (such as `com.noteflow.pad.preview6`), and updates none of them. For another separate copy, change the ID in `app/build.gradle.kts` and the name in `app/src/preview/res/values/strings.xml`, and register that ID in Firebase. The handwriting model is downloaded once.

### The same notes as in Linen

Linen Anime is registered in the Firebase project of the original app (`noteflow-pad-2026`). Whoever signs in to both with the same account has the same notes in both. Each app also keeps its own copy on the tablet, and without signing in the notes stay there.

- A note is uploaded when it is saved. **Sync & Backup Now**, behind the account button of the library, fetches what was written elsewhere.
- Linen Anime never replaces newer writing. Before it uploads a page it looks whether that page has changed in the cloud since the last sync (`PageSync.kt`, `FirebaseSyncRepository.kt`). Just opening and closing a note changes nothing there.
- A page that was written on in both places is kept twice, one next to the other.
- The PDF in Google Drive waits as well, until this copy of the note is up to date.
- The original app (2.8.1) does not look: it uploads all pages of a note whenever it saves that. So tap **Sync & Backup Now** there before going on with a note that was changed in Linen Anime. Pages that it sets back are put right by the next one in Linen Anime.

Firebase knows the app by its ID and by the SHA-1 fingerprint of the debug key on this PC. Google sign-in refuses a build that was signed with another key until its fingerprint is added under **Project settings → Your apps → Linen Anime**.

### Building and testing it

```powershell
.\gradlew.bat -PtestPreview :app:assemblePreview :app:assemblePreviewAndroidTest :app:testPreviewUnitTest
adb -e install -r app\build\outputs\apk\preview\app-preview.apk
adb -e install -r app\build\outputs\apk\androidTest\preview\app-preview-androidTest.apk
adb -e shell am instrument -w com.noteflow.pad.anime.test/androidx.test.runner.AndroidJUnitRunner
```

The [handwriting evaluation](HANDWRITING.md) covers word grouping, delayed marks and testing limits.

This build cannot be debugged (`isDebuggable = false` in `app/build.gradle.kts`), because Android then compiles it in advance: it starts and draws faster. Take that line out to use the debugger or the debug log (`adb -e logcat -s LinenBeautify:D`), which reports batch sizes, word boundaries, model state and cancellation without printing note text or pen coordinates.

## Build Signed APK

Requirements: JDK 17+ (or Android Studio JBR) and Android SDK (`compileSdk 37`, `minSdk 26`, `targetSdk 35`). The commands above are all that the `preview` build needs.

All builds use the Firebase project in `app/google-services.json`. Before a `release` build can sign in with Google, the fingerprint of its key has to be added in Firebase, as described under [Linen Anime](#linen-anime). Release signing credentials stay outside the repo at `%USERPROFILE%\.noteflow\android\keystore.properties`.

```powershell
.\gradlew.bat :app:assembleRelease
```

Signed release output: `app\build\outputs\apk\release\app-release.apk` (ABIs: `arm64-v8a`, `armeabi-v7a`).

## Device tests

`36` tests in `NoteFlowDeepTest` cover palm rejection, tool ring, full screen page, eraser, diagrams, text sizes, notebooks/canvas, and live ML Kit `ui`/`vl`/`hello` recognition. `28` in `EditorFlowTest` use the editor like a person with a stylus. `5` in `CanvasLockTest` cover the locked canvas and the screen that stays on. `7` in `AddPageAtEndTest` cover the + below the last page. Run them on an emulator with nothing else going on, using the `adb` commands under [Linen Anime](#linen-anime). They turn the screen, so a tablet that shows upright apps in the middle of a wide screen has to stop doing that first: `adb -e shell wm set-ignore-orientation-request false`. On a slow emulator add `-e patience 3` after `am instrument -w`: every wait in the editor tests is then three times as long.

## Fonts

All bundled fonts are licensed under the [SIL Open Font License 1.1](https://openfontlicense.org).
