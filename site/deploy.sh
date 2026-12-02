#!/usr/bin/env bash
# Release: publish the APK as a GitHub release (the app updates itself from there)
# and refresh the download page at bekloppt.rewuschel.de.
# The page lives on the VPS in ~/bekloppt/www, served by a caddy file-server behind the main caddy.
# Usage: bump versionCode/versionName in app/build.gradle.kts, then  NOTES="..." site/deploy.sh
set -euo pipefail
cd "$(dirname "$0")/.."
APK=app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || { echo "build first: ./gradlew assembleRelease"; exit 1; }
[ -z "$(git status --porcelain)" ] || { echo "commit first"; exit 1; }
STAGE=$(mktemp -d); trap 'rm -rf "$STAGE"' EXIT
CODE=$(grep -oP 'versionCode = \K[0-9]+' app/build.gradle.kts)
NAME=$(grep -oP 'versionName = "\K[^"]+' app/build.gradle.kts)
NOTES=${NOTES:-}
TAG="v$NAME"
# version.json: read by the app (GitHub release asset; v1.2-1.4 read it from the page).
python3 -c 'import json,sys; print(json.dumps({"versionCode": int(sys.argv[1]), "versionName": sys.argv[2], "notes": sys.argv[3]}, ensure_ascii=False))' "$CODE" "$NAME" "$NOTES" > "$STAGE/version.json"
cp "$APK" "$STAGE/Tagesplan.apk"

git push origin master
git rev-parse -q --verify "refs/tags/$TAG" >/dev/null || git tag "$TAG"
git push origin "$TAG"
gh release create "$TAG" "$STAGE/Tagesplan.apk" "$STAGE/version.json" --title "Tagesplan $NAME" --notes "${NOTES:-Tagesplan $NAME}" --latest

sed "s/{{VERSION}}/$NAME/g" site/index.html > "$STAGE/index.html"
mkdir -p "$STAGE/fonts" && cp app/src/main/res/font/nunito_*.ttf "$STAGE/fonts/"
ssh vps 'mkdir -p ~/bekloppt/www'
rsync -a --delete "$STAGE/" vps:bekloppt/www/
ssh vps 'chmod -R a+rX ~/bekloppt/www'
echo "released $NAME ($CODE) from $(git rev-parse --short HEAD)"
