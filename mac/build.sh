#!/bin/bash
# Builds Notes.app using only the Command Line Tools (no Xcode needed).
set -euo pipefail
cd "$(dirname "$0")"
swift build -c release
BIN="$(swift build -c release --show-bin-path)/Notes"
APP="build/Notes.app"
rm -rf "$APP" && mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
cp "$BIN" "$APP/Contents/MacOS/Notes"
cp Resources/Info.plist "$APP/Contents/Info.plist"
iconutil -c icns Resources/AppIcon.iconset -o "$APP/Contents/Resources/AppIcon.icns"
codesign --force --deep --sign - "$APP"
echo "Built $APP"
[ "${1:-}" = "run" ] && open "$APP" || echo "Run it with: open mac/build/Notes.app   (or ./build.sh run)"
