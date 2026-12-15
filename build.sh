#!/usr/bin/env bash
# Build APK YT Tube (com.yttube) dari source lokal.
#
# Pakai:  bash build.sh          (release :app:assembleRelease)
#         bash build.sh debug    (debug :app:assembleDebug)
#         bash build.sh clean    (hapus folder kerja, mulai dari nol)
#
# Source disalin ke folder kerja di cache lokal karena filesystem bersama
# (/storage) di Android/Termux tidak cocok untuk build Gradle. Hasil APK
# disalin kembali ke ./apk_output.
#
# API key Innertube: export YT_API_KEY=... sebelum build, atau loloskan
# -PytApiKey lewat YT_API_KEY. Tanpa itu aplikasi ter-build tapi search/
# player tidak akan bekerja. Signing release memakai keystore.properties
# + yttube-release.jks di root bila ada (lokal), sama seperti di CI.
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]:-$0}")" >/dev/null 2>&1 && pwd)"
if [ ! -f "$SCRIPT_DIR/gradlew" ]; then
    echo "ERROR: gradlew tidak ditemukan di $SCRIPT_DIR" >&2
    exit 1
fi

WORK_DIR="${YTTUBE_BUILD_WORK_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/yttube-build}"
OUT_DIR="$SCRIPT_DIR/apk_output"
BUILD_TYPE="Release"

for arg in "$@"; do
    case "$arg" in
        clean)
            echo "==> Menghapus cache build lama di $WORK_DIR..."
            rm -rf "$WORK_DIR"
            ;;
        debug) BUILD_TYPE="Debug" ;;
        release) BUILD_TYPE="Release" ;;
        *)
            echo "ERROR: argumen tidak dikenal: $arg (pakai: clean | debug | release)" >&2
            exit 1
            ;;
    esac
done

mkdir -p "$WORK_DIR"

TAR_EXCLUDES=(
    --exclude='./.git'
    --exclude='./.gradle'
    --exclude='./build'
    --exclude='./apk_output'
    --exclude='./dist'
    --exclude='*/build'
)
if command -v rsync >/dev/null 2>&1; then
    rsync -a --delete \
        --exclude='.git/' \
        --exclude='.gradle/' \
        --exclude='apk_output/' \
        --exclude='dist/' \
        --exclude='build/' \
        "$SCRIPT_DIR/" "$WORK_DIR/"
else
    # Fallback tanpa rsync: kosongkan folder kerja kecuali cache build
    # di app/build, lalu ekstrak source lewat tar.
    find "$WORK_DIR" -mindepth 1 -maxdepth 1 ! -name app ! -name build ! -name .gradle \
        -exec rm -rf {} +
    if [ -d "$WORK_DIR/app" ]; then
        find "$WORK_DIR/app" -mindepth 1 -maxdepth 1 ! -name build -exec rm -rf {} +
    fi
    tar "${TAR_EXCLUDES[@]}" -cf - -C "$SCRIPT_DIR" . | tar -xf - -C "$WORK_DIR"
fi

if [ -f "$SCRIPT_DIR/local.properties" ]; then
    cp "$SCRIPT_DIR/local.properties" "$WORK_DIR/local.properties"
fi

cd "$WORK_DIR"
chmod +x gradlew 2>/dev/null || true

GRADLE_ARGS=(":app:assemble${BUILD_TYPE}" "--no-daemon")
if [ -n "${YT_API_KEY:-}" ]; then
    GRADLE_ARGS+=("-PytApiKey=$YT_API_KEY")
fi
if [ -n "${YT_OAUTH_CLIENT_ID:-}" ] && [ -n "${YT_OAUTH_CLIENT_SECRET:-}" ]; then
    GRADLE_ARGS+=("-PytOauthClientId=$YT_OAUTH_CLIENT_ID" "-PytOauthClientSecret=$YT_OAUTH_CLIENT_SECRET")
fi
if [ -z "${YT_API_KEY:-}" ]; then
    echo "PERINGATAN: env YT_API_KEY kosong — APK tanpa kunci Innertube." >&2
fi

echo "==> Menjalankan Gradle :app:assemble${BUILD_TYPE}..."
# "bash ./gradlew" (bukan "./gradlew") agar jalan di Termux tanpa /usr/bin/env.
bash ./gradlew "${GRADLE_ARGS[@]}"

APK_SRC_DIR="$WORK_DIR/app/build/outputs/apk/$(echo "$BUILD_TYPE" | tr '[:upper:]' '[:lower:]')"
if [ ! -d "$APK_SRC_DIR" ]; then
    echo "ERROR: Folder APK tidak ditemukan: $APK_SRC_DIR" >&2
    exit 1
fi

echo "==> Menyalin hasil APK ke $OUT_DIR..."
mkdir -p "$OUT_DIR"
find "$APK_SRC_DIR" -maxdepth 1 -name '*.apk' -exec cp -v {} "$OUT_DIR/" \;
echo "==> Selesai! APK tersimpan di: $OUT_DIR"
