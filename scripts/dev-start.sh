#!/usr/bin/env bash
#
# dev-start.sh — one-command dev environment for the LewapCloud Android client.
#
# What it does, in order:
#   1. Makes sure the LewapCloud server is reachable at https://localhost:8082
#      (optionally starts it with --start-server).
#   2. Makes sure an emulator is running (boots one with --avd if not) and
#      waits until it has fully booted.
#   3. Applies `adb reverse tcp:8082 tcp:8082` so that connections to
#      localhost:8082 *inside the emulator* are tunneled through adb to
#      localhost:8082 *on the host*. This is what makes the app's default
#      server URL (https://localhost:8082) reach the host server while also
#      matching the server cert's SANs (localhost/127.0.0.1/::1).
#   4. Verifies the tunnel end-to-end from inside the emulator (if the guest
#      image has curl).
#   5. Optionally builds + installs the debug APK (--install).
#
# Usage:
#   scripts/dev-start.sh [options]
#     --avd NAME          AVD to boot if none is running (default: Medium_Phone_API_37.0)
#     --install           build and install the debug APK after the tunnel is up
#     --start-server      start the backend jar (https profile) if port 8082 is free
#     -h, --help          show this help
#
# Notes:
#   - adb reverse rules are volatile: they die with the emulator or with an
#     adb-server restart (`adb kill-server`). Re-run this script after either.
#   - The emulator is started detached (setsid) so it survives this script.

set -euo pipefail

# --- defaults / paths -------------------------------------------------------
ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
PLATFORM_TOOLS="$ANDROID_HOME/platform-tools"
EMULATOR_BIN="$ANDROID_HOME/emulator/emulator"
AVD_NAME="Medium_Phone_API_37.0"
SERVER_PORT=8082
SERVER_URL="https://localhost:$SERVER_PORT"
SERVER_JAR="${LEWAPCLOUD_SERVER_JAR:-$HOME/IdeaProjects/LewapCloud/backend/target/lewapcloud-backend-1.0.0.jar}"
SERVER_LOG="/tmp/opencode/lewapcloud-server.log"
DO_INSTALL=false
DO_START_SERVER=false

if [ ! -x "$PLATFORM_TOOLS/adb" ]; then
    echo "error: adb not found at $PLATFORM_TOOLS/adb (set ANDROID_HOME)" >&2
    exit 1
fi
ADB="$PLATFORM_TOOLS/adb"

while [ $# -gt 0 ]; do
    case "$1" in
        --avd)           AVD_NAME="$2"; shift 2 ;;
        --install)       DO_INSTALL=true; shift ;;
        --start-server)  DO_START_SERVER=true; shift ;;
        -h|--help)       sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "unknown option: $1 (see --help)" >&2; exit 1 ;;
    esac
done

step() { printf '\n==> %s\n' "$1"; }

# --- 1. server --------------------------------------------------------------
step "Checking server at $SERVER_URL"
server_alive() {
    # A 401 from the login endpoint proves the server is up and TLS works
    # (dummy credentials are rejected, which is exactly what we want to see).
    local code
    code=$(curl -sk -o /dev/null -w '%{http_code}' \
        -X POST "$SERVER_URL/api/auth/login" \
        -H 'Content-Type: application/json' \
        -d '{"username":"__probe__","password":"__probe__"}' 2>/dev/null || true)
    [ "$code" = "401" ] || [ "$code" = "400" ]
}

if server_alive; then
    echo "server is already running"
elif $DO_START_SERVER; then
    if [ ! -f "$SERVER_JAR" ]; then
        echo "error: server jar not found at $SERVER_JAR (build the server first, or set LEWAPCLOUD_SERVER_JAR)" >&2
        exit 1
    fi
    echo "starting server: java -jar $SERVER_JAR --spring.profiles.active=https"
    mkdir -p "$(dirname "$SERVER_LOG")"
    setsid nohup java -jar "$SERVER_JAR" --spring.profiles.active=https \
        >> "$SERVER_LOG" 2>&1 < /dev/null &
    for i in $(seq 1 40); do
        server_alive && break
        sleep 2
    done
    if server_alive; then
        echo "server is up (log: $SERVER_LOG)"
    else
        echo "error: server did not come up; see $SERVER_LOG" >&2
        exit 1
    fi
else
    echo "error: no server answering at $SERVER_URL" >&2
    echo "       start it manually, or re-run with --start-server" >&2
    exit 1
fi

# --- 2. emulator ------------------------------------------------------------
step "Checking for a running emulator"
device_state() { adb get-state 2>/dev/null || true; }

if [ "$(device_state)" != "device" ]; then
    if [ ! -x "$EMULATOR_BIN" ]; then
        echo "error: emulator binary not found at $EMULATOR_BIN" >&2
        exit 1
    fi
    echo "no emulator running — booting AVD '$AVD_NAME' (detached)"
    setsid nohup "$EMULATOR_BIN" -avd "$AVD_NAME" -no-snapshot-save \
        > /tmp/opencode/emulator.log 2>&1 &
    disown || true
    "$ADB" wait-for-device
    echo "waiting for boot to complete..."
    for i in $(seq 1 90); do
        boot=$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)
        [ "$boot" = "1" ] && break
        sleep 2
    done
    if [ "${boot:-}" != "1" ]; then
        echo "error: emulator did not finish booting (see /tmp/opencode/emulator.log)" >&2
        exit 1
    fi
fi
echo "emulator ready: $("$ADB" devices | awk 'NR==2 {print $1, $2}')"

# --- 3. reverse tunnel ------------------------------------------------------
step "Applying adb reverse tcp:$SERVER_PORT tcp:$SERVER_PORT"
"$ADB" reverse tcp:$SERVER_PORT tcp:$SERVER_PORT
"$ADB" reverse --list | sed 's/^/    /'

# --- 4. verify from inside the emulator -------------------------------------
step "Verifying the tunnel from inside the emulator"
if "$ADB" shell 'command -v curl >/dev/null 2>&1'; then
    code=$("$ADB" shell "curl -sk -o /dev/null -w '%{http_code}' -X POST $SERVER_URL/api/auth/login -H 'Content-Type: application/json' -d '{\"username\":\"__probe__\",\"password\":\"__probe__\"}'" | tr -d '\r')
    if [ "$code" = "401" ] || [ "$code" = "400" ]; then
        echo "OK: emulator -> $SERVER_URL reachable (HTTP $code)"
    else
        echo "warning: unexpected response from inside the emulator (HTTP ${code:-none})" >&2
    fi
else
    echo "note: guest image has no curl; skipping in-guest check (the app itself will verify on login)"
fi

# --- 5. optional install ----------------------------------------------------
if $DO_INSTALL; then
    step "Building + installing debug APK"
    "$PWD/gradlew" :app:assembleDebug
    "$ADB" install -r app/build/outputs/apk/debug/app-debug.apk
fi

step "Done"
echo "Run the app from Android Studio (pick the emulator), or:"
echo "  adb shell am start -n com.lewapcloud.client/.MainActivity"
