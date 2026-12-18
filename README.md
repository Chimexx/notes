# Notes

Android + macOS notes apps that sync through Google Drive.

- `android/` Kotlin + Jetpack Compose. Built by GitHub Actions (`.github/workflows/android.yml`).
- `mac/` SwiftUI. Built locally with Xcode.
- `shared/` app icon sources and the note file format.

## Android build
Push to `main`. Open the run in the Actions tab and download the `Notes-apk` artifact.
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
