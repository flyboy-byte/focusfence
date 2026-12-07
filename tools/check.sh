#!/bin/sh
# Everything to run before pushing to main (AGENTS.md, "How changes land").
# Needs ANDROID_HOME and JDK 17 or 21 (JAVA_HOME if the default JDK is another one).
set -e
cd "$(dirname "$0")/.."
python3 tools/check_docs.py
python3 tools/check_release.py
sh server/deploy/test_install.sh
node --test server/src/test/js/*.test.cjs
python3 -m unittest discover -s tools/tests
./gradlew testGithubDebugUnitTest assembleGithubDebug lintGithubDebug assembleFdroidRelease
tools/check-fdroid.sh
./gradlew -p server test
