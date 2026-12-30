#!/bin/bash
# Builds and tests the app: build.sh [gradle tasks]. Uses a short PATH, because a stray quotation mark in this PC's PATH breaks Java's test runner.
cd "$(dirname "$0")"; export JAVA_HOME='C:\Program Files\Java\jdk-17.0.4.1' PATH="/c/Windows/System32:/c/Windows:/usr/bin:/bin"
./gradlew.bat -q ${@:-:app:testDebugUnitTest :app:assembleDebug}
