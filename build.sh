#!/usr/bin/env bash
# Build APK YT Tube (com.yttube) — client YouTube untuk HP, turunan SyTube/SmartTube.
#
# Pakai:  bash build.sh            (release, task :smarttubetv:assembleStmobileRelease)
#         bash build.sh debug      (debug, untuk tes di HP; applicationId + ".debug")
#         bash build.sh clean      (hapus cache build lama di folder kerja, lalu release)
#         bash build.sh clean debug
#         ./build.sh               (juga bisa; shebang env lintas platform)
#
# Script menyalin source ke folder kerja di cache lokal ($HOME/.cache)
# karena filesystem bersama (/storage) di Android/Termux tidak cocok untuk
# build Gradle (permission eksekusi, symlink, file lock). Hasil APK disalin
# kembali ke ./apk_output di folder repo ini.
#
# Bedanya dengan build.sh lama (POS Kelontong): proyek ini multi-modul dengan
# product flavor "stmobile", jadi task-nya :smarttubetv:assembleStmobile*, dan
# APK hasil rename ada di smarttubetv/build/outputs/renamed_apks/<varian>/.
set -euo pipefail

# Lokasi repo ditentukan dari path script ini sendiri — bukan dari pwd
# pemanggil — jadi aman dijalankan sebagai "bash path/build.sh" dari mana pun.
SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]:-$0}")" >/dev/null 2>&1 && pwd)"
if [ ! -f "$SCRIPT_DIR/gradlew" ]; then
    echo "ERROR: gradlew tidak ditemukan di $SCRIPT_DIR" >&2
    echo "Jalankan script ini dari folder repository YT Tube." >&2
    exit 1
fi

# Folder kerja di cache pengguna. Override dengan YTTUBE_BUILD_WORK_DIR bila perlu.
WORK_DIR="${YTTUBE_BUILD_WORK_DIR:-${XDG_CACHE_HOME:-$HOME/.cache}/yt-tube-build}"
OUT_DIR="$SCRIPT_DIR/apk_output"

# --- Signing YT Tube (keystore khusus com.yttube) ---
# Kredensial TIDAK disimpan di repo publik: GitHub push protection menolak
# push yang mengandung password dan file .jks. Sumber kebenaran adalah
# GitHub Secrets repo Syuhadak27/YT-Tube (KEYSTORE_BASE64,
# KEYSTORE_PASSWORD, KEY_PASSWORD, KEY_ALIAS). Workflow CI menulisnya
# menjadi yttube-release.jks + keystore.properties sebelum build; untuk
# build lokal, set env dengan nama yang sama atau pakai file lokal
# yttube-release.jks + keystore.properties (keduanya di-ignore git).
KEYSTORE_ALIAS="${KEY_ALIAS:-${KEYSTORE_ALIAS:-yttube}}"
KEYSTORE_PASSWORD="${KEYSTORE_PASSWORD:-}"
KEY_PASSWORD="${KEY_PASSWORD:-$KEYSTORE_PASSWORD}"
KEYSTORE_DNAME="CN=YT Tube, OU=YT Tube, O=YT Tube, C=ID"
KEYSTORE_BASE64="${KEYSTORE_BASE64:-}"

BUILD_TYPE="Release"
for arg in "$@"; do
    case "$arg" in
        clean)
            echo "==> Menghapus cache build lama di $WORK_DIR..."
            rm -rf "$WORK_DIR"
            ;;
        debug)
            BUILD_TYPE="Debug"
            ;;
        release)
            BUILD_TYPE="Release"
            ;;
        *)
            echo "ERROR: argumen tidak dikenal: $arg (pakai: clean | debug | release)" >&2
            exit 1
            ;;
    esac
done
GRADLE_TASK=":smarttubetv:assembleStmobile${BUILD_TYPE}"
VARIANT_DIR="stmobile${BUILD_TYPE}"

# Pastikan keystore + keystore.properties ada di root repo (file lokal,
# di-ignore git). Urutan: decode dari KEYSTORE_BASE64, atau buat baru dari
# env KEYSTORE_PASSWORD. Jangan buat ulang keystore yang sudah terpakai
# merilis APK: fingerprint baru = instalasi lama tidak bisa di-update.
if [ ! -f "$SCRIPT_DIR/yttube-release.jks" ] && [ -n "$KEYSTORE_BASE64" ]; then
    echo "==> Memulihkan yttube-release.jks dari KEYSTORE_BASE64..."
    printf %s "$KEYSTORE_BASE64" | base64 -d > "$SCRIPT_DIR/yttube-release.jks"
fi
if [ ! -f "$SCRIPT_DIR/yttube-release.jks" ] && [ -n "$KEYSTORE_PASSWORD" ]; then
    echo "==> Keystore belum ada, membuat yttube-release.jks (alias $KEYSTORE_ALIAS)..."
    keytool -genkeypair -alias "$KEYSTORE_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
        -keystore "$SCRIPT_DIR/yttube-release.jks" \
        -storepass "$KEYSTORE_PASSWORD" -keypass "$KEY_PASSWORD" \
        -dname "$KEYSTORE_DNAME"
fi
if [ ! -f "$SCRIPT_DIR/keystore.properties" ] && [ -n "$KEYSTORE_PASSWORD" ]; then
    printf 'storeFile=../yttube-release.jks\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' \
        "$KEYSTORE_PASSWORD" "$KEYSTORE_ALIAS" "$KEY_PASSWORD" > "$SCRIPT_DIR/keystore.properties"
    echo "==> keystore.properties dibuat dari env KEYSTORE_*"
fi

mkdir -p "$WORK_DIR"

# Folder MASTER/ adalah referensi SyTube asli (±513 MB) dan TIDAK ikut di-build.
TAR_EXCLUDES=(
    --exclude='./.git'
    --exclude='./.gradle'
    --exclude='./.kotlin'
    --exclude='./MASTER'
    --exclude='./apk_output'
    --exclude='./dist'
    --exclude='*/build'
    --exclude='./build'
)
if command -v rsync >/dev/null 2>&1; then
    rsync -a --delete \
        --exclude='.git/' \
        --exclude='.gradle/' \
        --exclude='.kotlin/' \
        --exclude='MASTER/' \
        --exclude='apk_output/' \
        --exclude='dist/' \
        --exclude='build/' \
        "$SCRIPT_DIR/" "$WORK_DIR/"
else
    # Fallback tanpa rsync: bersihkan isi folder kerja kecuali cache build
    # per-modul (*/build, .gradle), lalu ekstrak source lewat tar.
    MODULES_WITH_BUILD=(smarttubetv common filepicker-lib \
        doubletapplayerview-media3 slidableactivity sabr-media3 macrobenchmark \
        MediaServiceCore SharedModules)
    for entry in "$WORK_DIR"/* "$WORK_DIR"/.[!.]*; do
        [ -e "$entry" ] || continue
        case "$(basename "$entry")" in
            build|.gradle) ;;  # cache build root: pertahankan
            *)
                skip=0
                for mod in "${MODULES_WITH_BUILD[@]}"; do
                    [ "$(basename "$entry")" = "$mod" ] && skip=1
                done
                if [ "$skip" = 1 ]; then
                    find "$entry" -mindepth 1 -maxdepth 1 ! -name 'build' -exec rm -rf {} +
                else
                    rm -rf "$entry"
                fi
                ;;
        esac
    done
    tar "${TAR_EXCLUDES[@]}" -cf - -C "$SCRIPT_DIR" . | tar -xf - -C "$WORK_DIR"
fi

# local.properties berisi sdk.dir mesin ini; ikutkan supaya build di folder
# cache tetap menemukan Android SDK (atau andalkan env ANDROID_HOME).
if [ -f "$SCRIPT_DIR/local.properties" ]; then
    cp "$SCRIPT_DIR/local.properties" "$WORK_DIR/local.properties"
fi

# Signing: yttube-release.jks + keystore.properties (lokal dari env, atau
# dari GitHub Secrets di CI) ikut ter-sync — keduanya harus sampai di folder kerja.
if [ ! -f "$WORK_DIR/keystore.properties" ] || [ ! -f "$WORK_DIR/yttube-release.jks" ]; then
    echo "ERROR: file signing tidak ikut ter-sync ke $WORK_DIR" >&2
    exit 1
fi

cd "$WORK_DIR"
chmod +x gradlew

# Innertube API keys: source repo berisi placeholder __YT_API_KEY_N__
# (nilai asli hanya di GitHub Secrets). Lokal: export YT_API_KEY_1..3.
if [ -n "${YT_API_KEY_1:-}" ]; then
    for n in 1 2 3; do
        case "$n" in
            1) v="${YT_API_KEY_1:-}" ;;
            2) v="${YT_API_KEY_2:-}" ;;
            3) v="${YT_API_KEY_3:-}" ;;
        esac
        [ -n "$v" ] || continue
        grep -rl "__YT_API_KEY_${n}__" "$WORK_DIR/MediaServiceCore" --include='*.kt' 2>/dev/null | while read -r f; do
            sed -i "s/__YT_API_KEY_${n}__/$v/g" "$f"
        done
    done
    echo "==> Innertube API keys injected from env YT_API_KEY_*"
else
    echo "PERINGATAN: YT_API_KEY_1..3 tidak di-set — placeholder API key tidak diganti (API Innertube akan gagal di build lokal ini)." >&2
fi

echo "==> Menjalankan Gradle $GRADLE_TASK (Inkremental)..."
# Tanpa pengecualian lint: lintVitalRelease ikut berjalan sebagai gerbang kualitas.
# Dipanggil via "bash ./gradlew" (bukan "./gradlew") agar jalan di Termux yang
# tidak punya /usr/bin/env untuk shebang gradlew.
bash ./gradlew "$GRADLE_TASK" --no-daemon

APK_SRC_DIR="$WORK_DIR/smarttubetv/build/outputs/renamed_apks/$VARIANT_DIR"
if [ ! -d "$APK_SRC_DIR" ]; then
    # Fallback: output standar AGP bila task rename tidak jalan.
    APK_SRC_DIR="$WORK_DIR/smarttubetv/build/outputs/apk/$VARIANT_DIR"
fi
if [ ! -d "$APK_SRC_DIR" ]; then
    echo "ERROR: Folder APK tidak ditemukan: $APK_SRC_DIR" >&2
    exit 1
fi
APK_COUNT="$(find "$APK_SRC_DIR" -maxdepth 1 -name '*.apk' | wc -l | tr -d ' ')"
if [ "$APK_COUNT" -eq 0 ]; then
    echo "ERROR: Tidak ada APK yang dihasilkan di $APK_SRC_DIR" >&2
    exit 1
fi

echo "==> Menyalin hasil APK ke $OUT_DIR..."
mkdir -p "$OUT_DIR"
find "$APK_SRC_DIR" -maxdepth 1 -name '*.apk' -exec cp -v {} "$OUT_DIR/" \;

echo "==> Selesai! File APK tersimpan di: $OUT_DIR"
