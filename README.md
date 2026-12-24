# Notes

Android + macOS notes apps that sync through Google Drive.

- `android/` Kotlin + Jetpack Compose. Built by GitHub Actions (`.github/workflows/android.yml`).
- `mac/` SwiftUI. Built locally with the Command Line Tools.
- `shared/` app icon sources and the note file format.

## Android build
Push to `master`. The "Android APK" workflow signs the app and puts `Notes.apk` on the `latest` release.
Add these repository secrets so every build is signed with the same key (needed for Google sign-in):
`KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Mac build
Needs only the Command Line Tools (`xcode-select --install`). No Xcode, no Apple account.
```
cd mac && ./build.sh run
```
This makes `mac/build/Notes.app`. Drag it to Applications if you like.

## Google sign-in
Android needs nothing in code: an OAuth client of type Android (package `app.notes`, SHA-1 of the signing key) in your Google Cloud project.
The Mac reads `~/Library/Application Support/Notes/google-client.json`:
```
{"client_id": "....apps.googleusercontent.com", "client_secret": "..."}
```
using a Desktop-app OAuth client from the same project. Notes sync as Markdown files; see `shared/SYNC_FORMAT.md`.

## Import and export
Export writes a folder that opens as an Obsidian vault: one `.md` per note with its title, tags and dates as properties, the app's folders as folders,
and pictures and files in `attachments/`. Import reads that folder back, an Obsidian vault, or any Markdown files.
The rules are in `Exchange.kt` and `Exchange.swift`, which must stay the same; both are tested in CI with the same cases.
