#!/bin/sh
# Release de prueba de VentaGo2 App y comprobación en las tiendas.
# Corre desde cualquier cwd. No publica y no toca Remote Config.
#
#   fastlane/release.sh patch
#   fastlane/release.sh minor
#   fastlane/release.sh 2.0.0
#   fastlane/release.sh ios
#   fastlane/release.sh verify
set -eu

ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
export PATH="/opt/homebrew/opt/ruby/bin:/usr/bin:/bin:${PATH}"
export LANG=en_US.UTF-8
export LC_ALL=en_US.UTF-8
if [ -z "${JAVA_HOME:-}" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME="$(/usr/libexec/java_home 2>/dev/null || true)"
  export JAVA_HOME
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -d "${HOME}/Library/Android/sdk" ]; then
  export ANDROID_HOME="${HOME}/Library/Android/sdk"
fi

if [ "$#" -ne 1 ]; then
  echo "uso: fastlane/release.sh patch|minor|X.Y.Z|ios|verify" >&2
  exit 2
fi

case "$1" in
  patch|minor)
    bundle exec fastlane release "bump:$1"
    ;;
  verify)
    bundle exec fastlane verify
    exit 0
    ;;
  ios)
    bundle exec fastlane ios_testflight
    ;;
  *)
    printf '%s\n' "$1" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$' || {
      echo "uso: fastlane/release.sh patch|minor|X.Y.Z|ios|verify" >&2
      exit 2
    }
    bundle exec fastlane release "version:$1"
    ;;
esac

echo "RELEASE result=ok"
bundle exec fastlane verify
