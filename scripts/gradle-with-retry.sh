#!/usr/bin/env bash
# Runs ./gradlew with the given arguments, for the GitHub test runs.
# A download from Google's or Gradle's servers sometimes fails for a moment (twice in December 2026, one part of
# the phone test each time: "could not resolve plugin artifact"; once more on 12-15, when 3 tries a few seconds
# apart all failed). Then it tries again after a longer and longer pause, 5 tries over about 6 minutes. Any other
# failure, like a real build error, stops at once.
set -o pipefail
log="${RUNNER_TEMP:-/tmp}/gradle-build.log"
for try in 1 2 3 4 5; do
    if ./gradlew "$@" 2>&1 | tee "$log"; then
        exit 0
    fi
    if ! grep -qiE "could not resolve plugin artifact|could not resolve [a-z0-9._-]+:|could not (get|head) '|read timed out|connect timed out|connection reset|remote host terminated" "$log"; then
        exit 1
    fi
    if [ "$try" -lt 5 ]; then
        pause=$(( try == 1 ? 30 : try == 2 ? 60 : 120 ))
        echo "::warning::A download failed (try $try of 5), trying again in $pause seconds"
        sleep "$pause"
    fi
done
exit 1
