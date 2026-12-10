#!/usr/bin/env bash
# Checks the Scooter Texts watch app on a simulated Wear OS watch.
# The simulated watch has no phone, so the app is opened with made-up chats ("demo").
# Usage: simulated-watch-test.sh <path to the watch APK>
set -u

APK="$1"
PKG="com.scooter1084.texts.debug"
ACTIVITY="com.scooter1084.texts.wear.MainActivity"
OUT="watch-test-output"
mkdir -p "$OUT"
: > "$OUT/results.txt"
FAILURES=0
SHOT=0

log() { echo "[$(date +%H:%M:%S)] $*"; }
pass() { echo "PASS: $1" | tee -a "$OUT/results.txt"; }
fail() { echo "FAIL: $1" | tee -a "$OUT/results.txt"; FAILURES=$((FAILURES + 1)); }

dump_ui() {
    adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 1
    adb pull /sdcard/ui.xml "$OUT/current.xml" > /dev/null 2>&1 || return 1
}
screen_has() { grep -q -F "$1" "$OUT/current.xml"; }
wait_for() {
    local needle="$1" seconds="${2:-20}" i
    for i in $(seq 1 "$seconds"); do
        if dump_ui && screen_has "$needle"; then return 0; fi
        sleep 1
    done
    return 1
}
snap() {
    SHOT=$((SHOT + 1))
    local name
    name=$(printf "%02d-%s" "$SHOT" "$1")
    adb exec-out screencap -p > "$OUT/$name.png" 2>/dev/null || true
    cp "$OUT/current.xml" "$OUT/$name.xml" 2>/dev/null || true
}
# Taps the middle of the first thing on screen showing exactly this text.
tap_text() {
    local pos
    pos=$(python3 - "$OUT/current.xml" "$1" <<'EOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8").read()
for node in re.findall(r"<node [^>]*>", xml):
    if 'text="%s"' % sys.argv[2] in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            a, b, c, d = map(int, m.groups())
            print((a + c) // 2, (b + d) // 2)
            sys.exit(0)
sys.exit(1)
EOF
    ) || return 1
    # shellcheck disable=SC2086
    adb shell input tap $pos
}
# Opens the watch app on one screen, and makes sure it really is in front (a freshly started
# simulated watch sometimes jumps back to its watch face).
open_screen() {
    local try
    for try in 1 2 3; do
        adb shell input keyevent KEYCODE_WAKEUP
        adb shell am force-stop "$PKG"
        sleep 1
        adb shell am start -n "$PKG/$ACTIVITY" --ez demo true --es screen "$1" > /dev/null 2>&1
        sleep 5
        if adb shell dumpsys activity activities | grep -E "topResumedActivity|ResumedActivity" | grep -q "$PKG"; then
            return 0
        fi
        log "the watch app was not in front (try $try), opening it again"
    done
}
sent_count() { adb logcat -d -s ScooterWatch:I 2>/dev/null | grep -c "demo text sent"; }
still_running() {
    if adb shell pidof "$PKG" > /dev/null 2>&1; then
        pass "$1: the watch app is still running"
    else
        fail "$1: the watch app stopped"
    fi
}

log "Installing the watch app"
if adb install -r "$APK" > "$OUT/install.txt" 2>&1; then pass "installed on the watch"; else fail "could not install (see install.txt)"; fi
adb logcat -c || true
# keep the simulated watch's screen on, and give it a moment to finish starting up
adb shell svc power stayon true || true
adb shell settings put system screen_off_timeout 1800000 || true
sleep 20

# ---------------------------------------------------------------- chat list
# The simulated watch shows its own "charging" screen over the first app opened after it starts,
# so open the app once, let that pass, and then open it for real.
open_screen chats
sleep 15
open_screen chats
if wait_for "Mom" 30; then pass "the chat list shows the chats"; else fail "the chat list did not show"; fi
snap "chats"
if screen_has "New text"; then pass "the chat list has a New text button"; else fail "no New text button on the chat list"; fi
# the locked chat is further down the list
adb shell input swipe 225 330 225 150 400
sleep 2
dump_ui || true
snap "chats-lower"
if screen_has "Locked chat"; then pass "a locked chat shows no text in the list"; else fail "the locked chat's row is missing"; fi
still_running "chat list"

# opening a chat from the list
adb shell input swipe 225 150 225 330 400
sleep 2
dump_ui || true
# unread chats start with a dot
if tap_text "● Mom" && wait_for "Dinner on Sunday?" 15 && wait_for "Reply" 5; then
    pass "tapping a chat opens it"
else
    fail "tapping a chat did not open it"
fi
snap "chat-opened-from-list"

# ---------------------------------------------------------------- one chat
open_screen thread
if wait_for "Dinner on Sunday?" 30; then pass "a chat shows its texts"; else fail "the chat did not show its texts"; fi
snap "thread"
if screen_has "Read it"; then
    fail "Read it showed before any text was tapped"
else
    pass "nothing offers to read until a text is tapped"
fi
if tap_text "Dinner on Sunday?" && wait_for "Read it" 10; then
    pass "tapping a text offers Read it"
else
    fail "tapping a text did not offer Read it"
fi
snap "read-it-offered"
still_running "chat"

# ---------------------------------------------------------------- reply choices
open_screen reply
if wait_for "Speak" 30 && screen_has "Type"; then pass "replying offers Speak and Type"; else fail "the reply screen is missing Speak or Type"; fi
snap "reply"
still_running "reply"

# ---------------------------------------------------------------- send only after Send, and Undo stops it
open_screen confirm
if wait_for "Yes, see you at six" 30 && screen_has "Send"; then
    pass "the text is shown with a Send button before anything goes"
else
    fail "the review screen did not show the text and Send"
fi
snap "confirm"
if tap_text "Send" && wait_for "Undo" 5; then
    pass "after Send, the watch counts down with an Undo button"
    snap "countdown"
    # tap Undo, then wait longer than the countdown to be sure nothing goes out afterwards
    if tap_text "Undo" && sleep 8 && wait_for "Yes, see you at six" 5 && [ "$(sent_count)" = "0" ]; then
        pass "Undo stops the text: nothing was sent, and it is shown again"
    else
        fail "Undo did not stop the text"
    fi
else
    fail "tapping Send did not start the countdown"
fi
dump_ui || true
if tap_text "Send"; then
    sleep 2
    if [ "$(sent_count)" = "0" ]; then pass "nothing is sent while the countdown runs"; else fail "the text went out before the countdown finished"; fi
    sleep 10
    if [ "$(sent_count)" = "1" ]; then
        pass "letting the countdown finish sends the text, once"
    else
        fail "after the countdown the text was sent $(sent_count) times"
    fi
else
    fail "could not tap Send the second time"
fi
snap "sent"
still_running "send"

# ---------------------------------------------------------------- new text
open_screen new
if wait_for "Say a name" 30 && screen_has "Alex"; then pass "New text lists people to pick"; else fail "the New text screen did not list people"; fi
snap "new-text"
still_running "new text"

# ---------------------------------------------------------------- wrap up
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
if grep -q "FATAL EXCEPTION" "$OUT/logcat.txt" && grep -A3 "FATAL EXCEPTION" "$OUT/logcat.txt" | grep -q "$PKG"; then
    fail "the watch app crashed (see logcat.txt)"
else
    pass "no crashes in the watch's log"
fi
rm -f "$OUT/current.xml"

echo
echo "================ RESULTS ================"
cat "$OUT/results.txt"
echo "========================================="
if [ "$FAILURES" -gt 0 ]; then
    echo "$FAILURES check(s) failed"
    exit 1
fi
echo "All checks passed"
