#!/usr/bin/env bash
# Runs ./gradlew with the given arguments, for the GitHub test runs.
# A download from Google's or Gradle's servers sometimes fails for a moment (twice in December 2026, one part of
# the phone test each time: "could not resolve plugin artifact"). Then it tries again after a pause, 3 tries in
# all. Any other failure, like a real build error, stops at once.
set -o pipefail
log="${RUNNER_TEMP:-/tmp}/gradle-build.log"
for try in 1 2 3; do
    if ./gradlew "$@" 2>&1 | tee "$log"; then
        exit 0
    fi
    if ! grep -qiE "could not resolve plugin artifact|could not resolve [a-z0-9._-]+:|could not (get|head) '|read timed out|connect timed out|connection reset|remote host terminated" "$log"; then
        exit 1
    fi
    if [ "$try" -lt 3 ]; then
        echo "::warning::A download failed (try $try of 3), trying again in 30 seconds"
        sleep 30
    fi
done
exit 1
