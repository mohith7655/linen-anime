# Linen Anime for Windows

The notes from the tablet on a PC, to read and to add to by typing. It is one `.exe` written in [Zig](https://ziglang.org), drawn with Direct2D, and has no other files to install. It uses the same Firebase project, data format and security rules as the Android app.

## What it does

- Shows notebooks, single-page notes and drawing canvases with their ink, text, shapes and pictures, in chapters and for every profile.
- **Typing**: click anywhere on a page and type. Without a click, typing goes on below what is there. Click a text to change it. Long lines break by themselves, and a full page continues on the next one.
- Font, size, bold and the inks of the tablet, for new text or for the one that is open. The arrows beside a text move it.
- **Unlimited canvas**: "Add canvas" beside the pages adds one, and "Maximize" above it gives it the whole window. There a click is where to type, dragging or scrolling moves it in every direction, and Ctrl with the wheel zooms.
- New notebooks, notes, canvases and pages, renaming, deleting, search in titles and first lines, light and dark.
- Works without internet. Everything is saved about a second after typing stops and uploaded a little later. What was changed elsewhere is fetched at the start, when the window comes to the front, and once a minute.
- A page that was changed in two places at once is kept twice, as on the tablet.

It does not draw: there is no pen, eraser or lasso, and no PDF export.

| Keys | |
| --- | --- |
| Ctrl+N | Quick note |
| Ctrl+F | Search |
| Ctrl+Z, Ctrl+Y | Undo, redo |
| Ctrl+B | Bold |
| Ctrl + mouse wheel, Ctrl+0 | Zoom, back to 100% |
| Shift + mouse wheel | Sideways |
| Home | On a maximized canvas: show everything |
| F5 | Sync now |
| Esc | Close the text, then the maximized canvas, then the note |

## Signing in

Use the account from the tablet.

- **With Google**: the browser opens for this. Firebase must allow it once: in the Firebase console under **Authentication → Settings → Authorized domains**, add `localhost`.
- **With a password**: an account that so far has only Google gets one with **Email a password link**. Google goes on working on the tablet.

The sign-in is stored encrypted for the Windows user (DPAPI).

## Where the notes are

In the folder `Linen Anime Data` next to the `.exe`, or in `%LOCALAPPDATA%\Linen Anime` if nothing can be written there. `LINEN_DATA` names another folder. Each account has its own. Notes written before signing in move into the account.

## Building

Needs [Zig 0.14.1](https://ziglang.org/download/0.14.1/), exactly this version. In this folder:

```powershell
zig build --release
```

The program is then `zig-out\bin\Linen Anime.exe`. Fonts and the Firebase address come from `../app`.

```powershell
zig build test
zig build synctest
.\test-sync.ps1
```

`zig build test` runs the unit tests. `test-sync.ps1` plays two computers against the local Firebase emulators with the real `firestore.rules`. It needs `firebase-tools` and `JAVA_HOME` pointing to Java 21.
