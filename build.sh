#!/usr/bin/env bash
# aftercast APKのビルド（現在は第9段階：ダウンロードフォルダのAPKから更新）。
#
# このVMでは Java のTCP接続が遮断されていて Gradle が依存関係を取得できないため、
# Kotlinコンパイラと Android SDK の道具（aapt2 / d8 / zipalign / apksigner）で
# 直接APKを組み立てる。道具は ~/workspace/tools 以下に置いたものを使う。
# 外部ライブラリは使わず、Android標準機能だけで作る。
set -euo pipefail
cd "$(dirname "$0")"

TOOLS="${TOOLS:-$HOME/workspace/tools}"
export JAVA_HOME="${JAVA_HOME:-$TOOLS/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
ANDROID_HOME="${ANDROID_HOME:-$TOOLS/android-sdk}"
PLATFORM="$ANDROID_HOME/platforms/android-34"
BUILD_TOOLS="$ANDROID_HOME/build-tools/34.0.0"
KOTLINC="$TOOLS/kotlinc/bin/kotlinc"
KOTLIN_STDLIB="$TOOLS/kotlinc/lib/kotlin-stdlib.jar"

PACKAGE="com.balloonstat.aftercast"
VERSION_CODE=41
VERSION_NAME="0.9-step9k"
OUTPUT="aftercast-step9.apk"

WORK=build/manual
rm -rf "$WORK"
mkdir -p "$WORK/res-compiled" "$WORK/gen" "$WORK/classes" "$WORK/dex"

# 1. リソースのコンパイルとリンク（R.java と resources.apk を生成）
# aapt2 は manifest の package 属性を要求するため、ビルド用に足したコピーを作る。
sed "s|<manifest |<manifest package=\"$PACKAGE\" |" \
    app/src/main/AndroidManifest.xml > "$WORK/AndroidManifest.xml"
"$BUILD_TOOLS/aapt2" compile --dir app/src/main/res -o "$WORK/res-compiled"
"$BUILD_TOOLS/aapt2" link \
    -I "$PLATFORM/android.jar" \
    --manifest "$WORK/AndroidManifest.xml" \
    --java "$WORK/gen" \
    --min-sdk-version 26 \
    --target-sdk-version 34 \
    --version-code "$VERSION_CODE" \
    --version-name "$VERSION_NAME" \
    -o "$WORK/resources.apk" \
    "$WORK"/res-compiled/*.flat

# 2. R.java と Kotlin ソースのコンパイル
"$JAVA_HOME/bin/javac" -cp "$PLATFORM/android.jar" -d "$WORK/classes" \
    $(find "$WORK/gen" -name '*.java')
"$KOTLINC" -cp "$PLATFORM/android.jar:$WORK/classes" -d "$WORK/classes" \
    $(find app/src/main/java -name '*.kt')

# 3. dex 化（kotlin-stdlib も含める）
"$BUILD_TOOLS/d8" --lib "$PLATFORM/android.jar" --min-api 26 \
    --output "$WORK/dex" \
    $(find "$WORK/classes" -name '*.class') "$KOTLIN_STDLIB"

# 4. APK に classes.dex を入れて整列し、署名する
# 鍵（aftercast.keystore）はプロジェクト直下に置いて残す（Gitには入れない）。
# 鍵が変わると上書きインストールできないため、同じ鍵を使い続ける。
cp "$WORK/resources.apk" "$WORK/unsigned.apk"
(cd "$WORK/dex" && zip -q ../unsigned.apk classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 "$WORK/unsigned.apk" "$WORK/aligned.apk"

KEYSTORE="$(pwd)/aftercast.keystore"
if [ ! -f "$KEYSTORE" ]; then
    "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" \
        -storepass android -keypass android -alias aftercast \
        -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=aftercast,O=balloon-stat,C=JP" >/dev/null 2>&1
fi
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" \
    --ks-pass pass:android --key-pass pass:android \
    --out "$OUTPUT" "$WORK/aligned.apk"

# 配布名は aftercast.apk に固定する（ダウンロードフォルダで上書きされ、
# アプリの更新機能がこの名前のファイルを探すため）
cp "$OUTPUT" aftercast.apk

echo "APK: $(pwd)/$OUTPUT"
echo "APK: $(pwd)/aftercast.apk"
