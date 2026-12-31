#!/bin/sh
# Online rooms against a local Realtime Database emulator (demo namespace, never live Firebase):
#   1. builds firebase/.build/database.rules.json = stand-in shared rules + our CHAOS PARTY block,
#   2. tests the rules splicer (node --test),
#   3. starts the Database emulator, loads those rules and runs EmulatorRoomTest (the rules and the app's REST room
#      client end to end, including the event stream).
# Needs Node 20+ and Java 11+ for the emulator ($EMULATOR_JAVA_HOME, else ~/.local/jdk-21, else $JAVA_HOME).
# Emulator jar: $DATABASE_EMULATOR_JAR, else the newest ~/.cache/firebase/emulators/firebase-database-emulator-*.jar
# (installed by `npx firebase-tools setup:emulators:database`).
set -e
cd "$(dirname "$0")/.."
node scripts/rules/build-test-rules.mjs
node --test scripts/rules/rules-lib.test.mjs
EJAVA="${EMULATOR_JAVA_HOME:-$HOME/.local/jdk-21/Contents/Home}"
[ -x "$EJAVA/bin/java" ] || EJAVA="$JAVA_HOME"
JAR="${DATABASE_EMULATOR_JAR:-$(ls -t "$HOME"/.cache/firebase/emulators/firebase-database-emulator-*.jar 2>/dev/null | head -1)}"
[ -f "$JAR" ] || { echo "Database emulator jar not found (npx firebase-tools setup:emulators:database)"; exit 1; }
PORT="${CP_EMULATOR_PORT:-9123}"
mkdir -p build
"$EJAVA/bin/java" -jar "$JAR" --host 127.0.0.1 --port "$PORT" > build/database-emulator.log 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null' EXIT
for i in $(seq 1 60); do curl -s "http://127.0.0.1:$PORT/.json?ns=x" >/dev/null 2>&1 && break; sleep 0.5; done
CP_DATABASE_EMULATOR="127.0.0.1:$PORT" ./gradlew :app:testDebugUnitTest --tests 'com.chaosparty.app.online.Emulator*' "$@"
