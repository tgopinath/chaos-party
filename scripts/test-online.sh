#!/bin/sh
# Runs the online-room tests against a local Firestore emulator (no live Firebase): the rules in
# firebase/chaos-party.rules and the app's REST room client, end to end.
#   JDK for the emulator: $EMULATOR_JAVA_HOME, else ~/.local/jdk-21, else $JAVA_HOME (Java 11+).
#   Emulator jar: $FIRESTORE_EMULATOR_JAR, else the newest ~/.cache/firebase/emulators/cloud-firestore-emulator-*.jar
#   (installed by `npx firebase-tools setup:emulators:firestore`).
set -e
cd "$(dirname "$0")/.."
EJAVA="${EMULATOR_JAVA_HOME:-$HOME/.local/jdk-21/Contents/Home}"
[ -x "$EJAVA/bin/java" ] || EJAVA="$JAVA_HOME"
JAR="${FIRESTORE_EMULATOR_JAR:-$(ls -t "$HOME"/.cache/firebase/emulators/cloud-firestore-emulator-*.jar 2>/dev/null | head -1)}"
[ -f "$JAR" ] || { echo "Firestore emulator jar not found (npx firebase-tools setup:emulators:firestore)"; exit 1; }
PORT="${CP_EMULATOR_PORT:-8181}"
"$EJAVA/bin/java" -jar "$JAR" --host 127.0.0.1 --port "$PORT" --project_id demo-chaos-party > build/firestore-emulator.log 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null' EXIT
for i in $(seq 1 60); do curl -s "http://127.0.0.1:$PORT/" >/dev/null 2>&1 && break; sleep 0.5; done
CP_FIRESTORE_EMULATOR="127.0.0.1:$PORT" ./gradlew :app:testDebugUnitTest --tests 'com.chaosparty.app.online.Emulator*' "$@"
