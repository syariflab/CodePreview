# CodePreview

A lightweight Android app that opens a website project folder and displays its live website preview with a read-only source-code panel.

## Current scope

- Choose a project folder using Android's Storage Access Framework.
- Load the root `index.html` file.
- Resolve relative CSS, JavaScript, image, font, and other project assets from the selected folder.
- Show the rendered page above a read-only, line-numbered HTML source panel.
- Remember the selected folder permission for the next launch.
- No code editing and no saving.

## Notes

- The project entry point must be `index.html` in the selected folder's root.
- The source panel uses CodeMirror 5 from CDN, so syntax highlighting currently requires an internet connection.
- Project files are read only. CodePreview does not modify the selected project.
- Only project resources under the selected folder are served through the local preview host.

## Build

Run:

```bash
gradle :app:assembleDebug
```

APK output:

`app/build/outputs/apk/debug/app-debug.apk`
