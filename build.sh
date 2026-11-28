#!/data/data/com.termux/files/usr/bin/bash
# Build a tiny signed Android APK for the Web2Native web app.
# Uses only tools already present in Termux: aapt2, javac, dx, keytool, apksigner, zip.
set -euo pipefail

APP_DIR="$(cd "$(dirname "$0")" && pwd)"
HOME_DIR="${HOME:-/data/data/com.termux/files/home}"
if [ -f "$APP_DIR/toolchain/android.jar" ]; then
    ANDROID_JAR="$APP_DIR/toolchain/android.jar"
else
    ANDROID_JAR="$HOME_DIR/popup/android.jar"
fi
BUILD="$APP_DIR/build"
OUT="$APP_DIR/Web2Native.apk"
KEYSTORE="$APP_DIR/signing/debug.keystore"

for tool in aapt2 javac dx keytool zip apksigner; do
    command -v "$tool" >/dev/null 2>&1 || { echo "[!] missing tool: $tool" >&2; exit 1; }
done
[ -f "$ANDROID_JAR" ] || { echo "[!] missing $ANDROID_JAR" >&2; exit 1; }

echo "[1/7] preparing resources"
rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/obj" "$BUILD/res/drawable-nodpi" "$(dirname "$KEYSTORE")"
cp "$APP_DIR/assets/ic_launcher.png" "$BUILD/res/drawable-nodpi/ic_launcher.png"
cp "$APP_DIR/assets/ic_stat_notify.png" "$BUILD/res/drawable-nodpi/ic_stat_notify.png"
cp "$APP_DIR/assets/web2native-mark.png" "$BUILD/res/drawable-nodpi/web2native_logo.png"
cp "$APP_DIR/assets/web2native-mark.png" "$BUILD/res/drawable-nodpi/web2native_mark.png"
cp "$APP_DIR/assets/web2native-mark-white.png" "$BUILD/res/drawable-nodpi/web2native_mark_white.png"
cp -R "$APP_DIR/res/values" "$BUILD/res/values"
cp -R "$APP_DIR/res/drawable" "$BUILD/res/drawable"
# Stage the refresh vector explicitly so the manual control cannot lose its icon.
cp "$APP_DIR/res/drawable/ic_refresh.xml" "$BUILD/res/drawable/ic_refresh.xml"

echo "[2/7] compiling resources"
aapt2 compile --dir "$BUILD/res" -o "$BUILD/compiled.flata"

echo "[3/7] linking APK"
aapt2 link \
    -o "$BUILD/unsigned.apk" \
    -I "$ANDROID_JAR" \
    --manifest "$APP_DIR/AndroidManifest.xml" \
    --java "$BUILD/gen" \
    --min-sdk-version 21 \
    --target-sdk-version 33 \
    --version-code 2 \
    --version-name "1.1" \
    "$BUILD/compiled.flata"

echo "[4/7] compiling Java"
javac --release 8 -Xlint:-options \
    -cp "$ANDROID_JAR" \
    -d "$BUILD/obj" \
    "$BUILD/gen/com/web2native/fast/R.java" \
    $(find "$APP_DIR/src" -name '*.java' -type f)

echo "[5/7] creating DEX"
dx --dex --output="$BUILD/classes.dex" "$BUILD/obj"

(cd "$BUILD" && zip -q unsigned.apk classes.dex)

echo "[6/7] signing"
if [ ! -f "$KEYSTORE" ]; then
    keytool -genkeypair -v \
        -keystore "$KEYSTORE" \
        -alias androiddebugkey \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -storepass android -keypass android \
        -dname "CN=Ghazaly Abdulwaheed Abiodun, OU=Personal, O=Personal, L=NA, ST=NA, C=US" \
        >/dev/null 2>&1
fi

apksigner sign \
    --ks "$KEYSTORE" \
    --ks-pass pass:android \
    --key-pass pass:android \
    --v1-signing-enabled true \
    --v2-signing-enabled true \
    --out "$OUT" \
    "$BUILD/unsigned.apk"

echo "[7/7] verifying"
apksigner verify --verbose "$OUT" >/dev/null
ls -lh "$OUT"
echo "APK ready: $OUT"
