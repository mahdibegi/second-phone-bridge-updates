#!/bin/sh
# Builds an installable Magisk module zip that installs the PhoneBridge companion as a
# privileged app, so the device grants android.permission.CAPTURE_AUDIO_OUTPUT and the
# call-audio relay becomes two-way.
#
# Usage:
#   cd android
#   ./app/build/outputs/apk/release/app-release-unsigned.apk must exist, or pass the path:
#   ./scripts/build-magisk-module.sh path/to/SecondPhoneBridge.apk
#
# Output: dist/SecondPhoneBridge-privapp-module.zip — flash it in the Magisk app
# ("Modules → Install from storage") on a rooted device.
set -e

# Always run from android/ so the privapp whitelist resolves regardless of the caller's CWD.
cd "$(dirname "$0")/.."

APK="${1:-app/build/outputs/apk/release/app-release.apk}"
[ -f "$APK" ] || { echo "APK not found: $APK (build it with ./gradlew :app:assembleRelease, or pass a path)"; exit 1; }

MODULE_DIR="dist/SecondPhoneBridge-privapp"
rm -rf "$MODULE_DIR"
mkdir -p "$MODULE_DIR/META-INF/com/google/android" \
         "$MODULE_DIR/system/priv-app/SecondPhoneBridge" \
         "$MODULE_DIR/system/etc/permissions"

cp "$APK" "$MODULE_DIR/system/priv-app/SecondPhoneBridge/SecondPhoneBridge.apk"
cp privapp/privapp-permissions-com.secondphonebridge.companion.xml \
   "$MODULE_DIR/system/etc/permissions/privapp-permissions-com.secondphonebridge.companion.xml"

cat > "$MODULE_DIR/module.prop" <<'EOF'
id=secondphonebridge_privapp
name=Second Phone Bridge (privileged call audio)
version=1.0
versionCode=1
author=PhoneBridge
description=Installs the Second Phone Bridge companion as a privileged system app so two-way cellular call audio relay works. Requires an unlocked/rooted device (Magisk).
EOF

cat > "$MODULE_DIR/META-INF/com/google/android/updater-binary" <<'EOF'
#!/sbin/sh
exit 1
EOF

cat > "$MODULE_DIR/META-INF/com/google/android/update-binary" <<'EOF'
#!/sbin/sh
# Minimal Magisk module installer: relies on the running Magisk's util_functions.
umask 022
OUTFD=$2
ZIPFILE=$3
mount /data 2>/dev/null
if [ -f /data/adb/magisk/util_functions.sh ]; then
  . /data/adb/magisk/util_functions.sh
  install_module
  exit 0
fi
if [ -f /data/adb/ksu/bin/util_functions.sh ]; then
  # KernelSU compatibility: reuse its installer when present.
  . /data/adb/ksu/bin/util_functions.sh
  install_module
  exit 0
fi
echo "! Could not find the Magisk/KernelSU installer functions" >&2
exit 1
EOF

chmod 755 "$MODULE_DIR/META-INF/com/google/android/update-binary"

mkdir -p dist
(cd "$MODULE_DIR" && zip -qry ../SecondPhoneBridge-privapp-module.zip .)
echo "Built dist/SecondPhoneBridge-privapp-module.zip"
echo "Flash it in the Magisk app: Modules → Install from storage, then reboot."
