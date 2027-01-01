#!/usr/bin/env bash
#
# deploy-client.sh — build the LewapCloud Android client and get it onto a
# physical phone.
#
# Two install methods:
#   adb   (default) — installs via adb over USB, or over the network after
#                     `adb connect` (wireless debugging). Needs USB/network
#                     debugging enabled on the phone.
#   serve           — serves the APK (and the CA certificate for the browser
#                     GUI) over plain HTTP from this machine. Open the printed
#                     URL on the phone and sideload; no adb needed.
#
# Usage:
#   scripts/deploy-client.sh [--method adb|serve] [options]
#
# Options:
#   --method <m>            adb (default) or serve
#   --serial <serial>       adb: target device serial (default: the single
#                           connected device)
#   --connect <ip[:port]>   adb: run `adb connect <ip[:port]>` first
#                           (wireless debugging; default port 5555)
#   --pair <ip:port>        adb: run `adb pair <ip:port>` — one-time
#                           wireless-debugging pairing (prompts for the
#                           6-digit code shown on the phone)
#   --port <n>              serve: HTTP port to listen on (default: 8000)
#   --no-build              skip the Gradle build; use the existing APK
#   -h, --help              show this help
#
# Notes:
#   - Wireless debugging (Android 11+) needs a one-time `--pair` before
#     `--connect` will succeed; the pairing port differs from the connect
#     port shown on the phone's Wireless debugging screen.
#   - Builds the *debug* APK — the release build is unsigned and cannot be
#     installed as-is. Add a signing config before shipping a release.
#   - The app bundles the private CA (app/src/main/res/raw/lewapca.crt), so
#     it needs NO certificate installation. The ca.crt served with --method
#     serve is only for trusting the server in the phone's *browser*
#     (Settings -> Security -> Install a certificate -> CA certificate).
#   - After installing: open the app -> Settings -> Server URL ->
#     https://<server-phone-ip>:8082 -> log in.
#   - The server's CA must match the one bundled here. If the server repo's
#     CA was ever recreated, copy its ca.crt to
#     app/src/main/res/raw/lewapca.crt and rebuild.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(dirname "$SCRIPT_DIR")"
APK_PATH="$REPO_ROOT/app/build/outputs/apk/debug/app-debug.apk"
CA_CRT="${HOME}/.lewapcloud/certs/ca.crt"
STAGE_DIR="/tmp/opencode/lewapcloud-client-serve"

METHOD="adb"
SERIAL=""
CONNECT=""
PAIR=""
PORT=8000
DO_BUILD=true

usage() { awk 'NR==1 { next } /^#/ { sub(/^#[ ]?/, ""); print; next } { exit }' "$0"; }

while [ $# -gt 0 ]; do
    case "$1" in
        --method)   METHOD="$2"; shift 2 ;;
        --serial)   SERIAL="$2"; shift 2 ;;
        --connect)  CONNECT="$2"; shift 2 ;;
        --pair)     PAIR="$2"; shift 2 ;;
        --port)     PORT="$2"; shift 2 ;;
        --no-build) DO_BUILD=false; shift ;;
        -h|--help)  usage; exit 0 ;;
        *) echo "error: unknown option: $1 (see --help)" >&2; exit 1 ;;
    esac
done

case "$METHOD" in adb|serve) ;; *) echo "error: --method must be adb or serve" >&2; exit 1 ;; esac

step() { printf '\n==> %s\n' "$1"; }

resolve_adb() {
    if command -v adb >/dev/null 2>&1; then
        ADB="$(command -v adb)"
    elif [ -x "${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb" ]; then
        ADB="${ANDROID_HOME:-$HOME/Android/Sdk}/platform-tools/adb"
    else
        echo "error: adb not found (install platform-tools or set ANDROID_HOME)" >&2
        exit 1
    fi
}

# --- wireless-debugging pairing (one-time, Android 11+) ---------------------
if [ -n "$PAIR" ]; then
    [ "$METHOD" = "adb" ] || { echo "error: --pair requires --method adb" >&2; exit 1; }
    resolve_adb
    step "Pairing with $PAIR — enter the 6-digit code shown on the phone"
    "$ADB" pair "$PAIR"
    echo
    echo "Paired (one-time). Now connect and install:"
    echo
    echo "    $0 --connect <ip>:<connect-port>"
    echo
    echo "The connect port is shown under Settings -> Developer options ->"
    echo "Wireless debugging; it differs from the pairing port you just used."
    exit 0
fi

# --- build ------------------------------------------------------------------
if $DO_BUILD; then
    step "Building debug APK (Gradle)"
    (cd "$REPO_ROOT" && ./gradlew :app:assembleDebug -q)
fi
if [ ! -f "$APK_PATH" ]; then
    echo "error: APK not found at $APK_PATH (build first, or drop --no-build)" >&2
    exit 1
fi
echo "apk: $APK_PATH ($(du -h "$APK_PATH" | cut -f1))"

if [ "$METHOD" = "adb" ]; then
    # --- adb install ----------------------------------------------------------
    step "Installing via adb"
    resolve_adb

    if [ -n "$CONNECT" ]; then
        case "$CONNECT" in *:*) ;; *) CONNECT="$CONNECT:5555" ;; esac
        echo "connecting to $CONNECT ..."
        "$ADB" connect "$CONNECT"
    fi

    DEVICES="$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1}')"
    if [ -z "$DEVICES" ]; then
        echo "error: no adb device online." >&2
        echo "  USB:      enable USB debugging, accept the RSA prompt, re-run." >&2
        echo "  Wireless: pair ONCE first (Android 11+):" >&2
        echo "                $0 --pair <ip>:<pairing-port>" >&2
        echo "    then re-run with --connect <ip>:<connect-port>. The pairing" >&2
        echo "    and connect ports differ; both are under Developer options" >&2
        echo "    -> Wireless debugging." >&2
        exit 1
    fi
    if [ -n "$SERIAL" ]; then
        echo "$DEVICES" | grep -qx "$SERIAL" || {
            echo "error: serial '$SERIAL' not among connected devices: $DEVICES" >&2
            exit 1
        }
    elif [ "$(echo "$DEVICES" | wc -l)" -gt 1 ]; then
        echo "error: multiple devices connected ($DEVICES) — pass --serial <serial>" >&2
        exit 1
    else
        SERIAL="$DEVICES"
    fi

    "$ADB" -s "$SERIAL" install -r "$APK_PATH"
    step "Done"
    echo "Installed on $SERIAL."
    echo "Open the app -> Settings -> Server URL -> https://<server-phone-ip>:8082"
    exit 0
fi

# --- serve (sideload over HTTP) ---------------------------------------------
step "Staging APK$( [ -f "$CA_CRT" ] && echo ' + CA certificate' )"
mkdir -p "$STAGE_DIR"
cp "$APK_PATH" "$STAGE_DIR/lewapcloud-client-debug.apk"
if [ -f "$CA_CRT" ]; then
    cp "$CA_CRT" "$STAGE_DIR/ca.crt"
else
    echo "note: $CA_CRT not found — serving the APK only (the app bundles its own CA;" >&2
    echo "      ca.crt here would only be needed for the phone's browser)." >&2
fi

PC_IP="$(ip -4 route get 1.1.1.1 2>/dev/null | awk '{for(i=1;i<=NF;i++) if($i=="src"){print $(i+1); exit}}')"
[ -n "$PC_IP" ] || PC_IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
[ -n "$PC_IP" ] || { echo "error: could not determine this machine's LAN IP" >&2; exit 1; }

command -v python3 >/dev/null 2>&1 || { echo "error: python3 is required for --method serve" >&2; exit 1; }

step "Serving on port $PORT — open these URLs on the phone (same Wi-Fi)"
cat <<EOF

  APK (sideload):     http://$PC_IP:$PORT/lewapcloud-client-debug.apk
  CA cert (browser):  http://$PC_IP:$PORT/ca.crt

  On the phone:
    1. Open the APK URL in the browser, download, tap the file.
    2. Allow "install unknown apps" for the browser when prompted, then install.
    3. (Optional, browser GUI only) Open the ca.crt URL, then
       Settings -> Security -> Install a certificate -> CA certificate.
       The app itself needs NO certificate installation — it bundles the CA.

  Press Ctrl+C to stop serving.
EOF

exec python3 -m http.server "$PORT" --directory "$STAGE_DIR"