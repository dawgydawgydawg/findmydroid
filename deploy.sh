#!/bin/bash
# Build the phone app, bundle it into the Nextcloud app, and install/update it in a Nextcloud running on Kubernetes.
# Adjust NS / the pod selector for your cluster, or copy nextcloud-app/findmydroid into custom_apps by hand.
#   ./deploy.sh            build APK + deploy
#   ./deploy.sh --no-apk   deploy the Nextcloud app only (keeps the bundled APK from the last build)
set -euo pipefail
cd "$(dirname "$0")"
NS=${NS:-nextcloud}
if [ "${1:-}" != "--no-apk" ]; then
  # HEAVY: optional wrapper command (e.g. a memory limiter); JAVA_HOME/ANDROID_HOME from the environment if set
  (cd android && JAVA_HOME=${JAVA_HOME:-~/.local/opt/jdk-21} ANDROID_HOME=${ANDROID_HOME:-~/.local/opt/android-sdk} \
    ${HEAVY:-} ./gradlew --no-daemon -q -Dorg.gradle.jvmargs=-Xmx1800m -Pkotlin.compiler.execution.strategy=in-process assembleRelease)
  mkdir -p nextcloud-app/findmydroid/apk
  cp android/app/build/outputs/apk/release/app-release.apk nextcloud-app/findmydroid/apk/findmydroid.apk
fi
POD=$(kubectl -n $NS get pod -l app.kubernetes.io/name=nextcloud,app.kubernetes.io/component=app -o jsonpath='{.items[0].metadata.name}' 2>/dev/null || true)
[ -n "$POD" ] || POD=$(kubectl -n $NS get pods -o name | grep -E '^pod/nextcloud-[0-9a-f]+-' | head -1 | cut -d/ -f2)
echo "deploying to $POD"
# stage, then swap in one move so Nextcloud never sees a half-copied app
# development tools (vendor/, composer, psalm) are never deployed
tar -C nextcloud-app --exclude=findmydroid/vendor --exclude=findmydroid/composer.json --exclude=findmydroid/composer.lock --exclude=findmydroid/psalm.xml -cf - findmydroid | kubectl -n $NS exec -i "$POD" -c nextcloud -- sh -c '
  set -e; cd /var/www/html/custom_apps
  rm -rf .findmydroid-new && mkdir .findmydroid-new && tar -C .findmydroid-new -xf - --no-same-owner
  chown -R www-data:www-data .findmydroid-new
  rm -rf .findmydroid-old; [ -d findmydroid ] && mv findmydroid .findmydroid-old
  mv .findmydroid-new/findmydroid findmydroid && rmdir .findmydroid-new && rm -rf .findmydroid-old'
kubectl -n $NS exec "$POD" -c nextcloud -- su -s /bin/sh www-data -c 'php occ app:enable findmydroid; php occ app:list | grep findmydroid'
