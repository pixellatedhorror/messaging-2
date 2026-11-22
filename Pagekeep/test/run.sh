#!/usr/bin/env bash
# Runs the off-device MHTML parser checks: test/run.sh [file.mhtml [dumpDir]]
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
javac -nowarn -encoding UTF-8 -d "$out" src/com/pagekeep/app/Mhtml.java test/MhtmlTest.java
java -cp "$out" com.pagekeep.app.MhtmlTest "$@"
