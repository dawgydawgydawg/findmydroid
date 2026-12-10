#!/bin/bash
# Build the Nextcloud app archive for the app store: dist/findmydroid-<version>.tar.gz
#
# Signing (needed for the app store) happens when the app's private key and certificate are found:
#   NC_APP_KEY  (default ~/.config/findmydroid/nextcloud/findmydroid.key)   - never commit it
#   NC_APP_CERT (default nextcloud-app/findmydroid.crt, public, issued by Nextcloud)
# The code signature (appinfo/signature.json) is made with `occ integrity:sign-app` in a throwaway
# Nextcloud container (CONTAINER=podman by default, docker in CI); the archive signature for the
# app store upload is written to dist/findmydroid-<version>.tar.gz.sig.
# The bundled APK (apk/) is never included: store installs download it from GitHub releases.
set -euo pipefail
cd "$(dirname "$0")/.."
APP=findmydroid
SRC=nextcloud-app/$APP
VERSION=$(sed -n 's:.*<version>\(.*\)</version>.*:\1:p' $SRC/appinfo/info.xml | head -1)
KEY=${NC_APP_KEY:-$HOME/.config/findmydroid/nextcloud/$APP.key}
CERT=${NC_APP_CERT:-nextcloud-app/$APP.crt}
CONTAINER=${CONTAINER:-podman}
# pinned by digest: this container sees the app's private key, so it must be exactly the image we reviewed
NC_IMAGE=${NC_IMAGE:-docker.io/library/nextcloud:35.0.3-apache@sha256:8b59ac6b521409e84ae084429f1cc9e4b381aa39d836ac38f7a03e9fb913fd9f}
mkdir -p dist
STAGE=$(mktemp -d "$PWD/dist/.stage.XXXXXX")
trap 'rm -rf "$STAGE"' EXIT

mkdir "$STAGE/$APP"
# development tools (Psalm, Composer) are never shipped
tar -C $SRC --exclude=./apk --exclude=./tests --exclude=./vendor --exclude=./composer.json --exclude=./composer.lock --exclude=./psalm.xml --exclude=.git --exclude=.gitignore --exclude=.DS_Store -cf - . | tar -C "$STAGE/$APP" -xf -

if [ -f "$KEY" ] && [ -f "$CERT" ]; then
  echo "signing app code with $CERT"
  cp "$CERT" "$STAGE/app.crt"
  # the key is mounted read-only into a throwaway container that has no network at all
  $CONTAINER run --rm --network none --security-opt label=disable -v "$STAGE:/stage" -v "$KEY:/stage-key/app.key:ro" "$NC_IMAGE" sh -ec '
    cd /var/www/html && cp -a /usr/src/nextcloud/. . 2>/dev/null || true
    pw=$(head -c 32 /dev/urandom | od -An -tx1 | tr -d " \n")
    php occ maintenance:install --database sqlite --admin-user signer --admin-pass "$pw" >/dev/null
    php occ integrity:sign-app --privateKey=/stage-key/app.key --certificate=/stage/app.crt --path=/stage/'$APP'
    chown -R "$(stat -c %u:%g /stage)" /stage/'$APP
  rm "$STAGE/app.crt"
  [ -s "$STAGE/$APP/appinfo/signature.json" ] || { echo "code signing failed: no appinfo/signature.json" >&2; exit 1; }
  SIGNED=1
else
  echo "no app key/certificate: building an UNSIGNED archive (fine for manual installs, not for the app store)"
  SIGNED=0
fi

OUT=dist/$APP-$VERSION.tar.gz
tar -C "$STAGE" --sort=name --owner=0 --group=0 --numeric-owner --mtime='2000-01-01 00:00Z' -czf "$OUT" $APP
echo "built $OUT ($(du -h "$OUT" | cut -f1))"
if [ "$SIGNED" = 1 ]; then
  openssl dgst -sha512 -sign "$KEY" "$OUT" | openssl base64 -A > "$OUT.sig"
  echo "archive signature: $OUT.sig"
fi
