#!/bin/bash
# Builds a new version and publishes it as a GitHub release; the app on the phone offers it as an update.
# usage: ./release.sh "What changed"
set -e
cd "$(dirname "$0")"
export JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}
export ANDROID_HOME=${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}
NOTES="${1:-Small fixes and improvements}"
CODE=$(( $(grep -m1 versionCode app/build.gradle | awk '{print $2}') + 1 ))
sed -i '' "s/versionCode [0-9]*/versionCode $CODE/; s/versionName \"[^\"]*\"/versionName \"1.$CODE\"/" app/build.gradle
gradle -q assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk ~/Downloads/hop.apk
git add -A
git commit -q -m "Hop 1.$CODE: $NOTES" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
git push -q origin main
gh release create "v$CODE" ~/Downloads/hop.apk --repo JasperConway/hop --title "Hop 1.$CODE" --notes "$NOTES"
echo "Released Hop 1.$CODE"
