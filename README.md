# CodePreview

Android app for a focused coding-content preview screen.

## Visual direction

The main screen follows the supplied reference:
- Live preview panel on top
- Code editor panel underneath
- Rounded dark panels and subtle borders
- Three-dot preview header and running status
- File name, line numbers, syntax highlighting, and active line

## Current implementation

- Native Android shell using Kotlin
- WebView-hosted single-screen interface
- CodeMirror HTML/CSS/JavaScript editor
- Live HTML preview in a sandboxed iframe
- Starter HTML project shown on launch

## Build

GitHub Actions builds a debug APK on pushes to main or by manual dispatch.

Note: CodeMirror assets currently load from a CDN, so the first editor load requires internet. Bundling editor assets locally is a follow-up task for offline use.
