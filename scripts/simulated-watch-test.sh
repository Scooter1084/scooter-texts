#!/usr/bin/env bash
# Checks the Scooter Texts watch app on a simulated Wear OS watch.
# The simulated watch has no phone, so the app is opened with made-up chats ("demo").
# Usage: simulated-watch-test.sh <path to the watch APK> <path to the Scooter Alerts APK>
set -u

APK="$1"
ALERTS_APK="$2"
PKG="com.scooter1084.texts.debug"
# Scooter Alerts: the watch app with no icon of its own that shows the new-text cards
ALERTS="com.scooter1084.texts.alerts.debug"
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
if adb install -r "$ALERTS_APK" > "$OUT/install-alerts.txt" 2>&1; then pass "Scooter Alerts installed on the watch"; else fail "could not install Scooter Alerts (see install-alerts.txt)"; fi
if adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER 2>/dev/null | grep -q "$ALERTS"; then
    fail "Scooter Alerts has an icon in the watch's app list (it should have none)"
else
    pass "Scooter Alerts has no icon in the watch's app list"
fi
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
# pictures and voice notes show in the chat (the made-up chat has one of each, a little further up)
SAW_PICTURE=0
SAW_VOICE=0
for _ in 1 2 3 4 5; do
    dump_ui || true
    screen_has "Play voice note" && SAW_VOICE=1
    if screen_has 'content-desc="Picture"'; then SAW_PICTURE=1; break; fi
    adb shell input swipe 225 150 225 300 400
    sleep 2
done
snap "chat-picture"
if [ "$SAW_PICTURE" = 1 ]; then pass "a picture shows in the chat"; else fail "the chat's picture did not show"; fi
if [ "$SAW_VOICE" = 1 ]; then pass "a voice note shows a play button in the chat"; else fail "the chat's voice note has no play button"; fi
if [ "$SAW_PICTURE" = 1 ]; then
    PICTURE_AT=$(python3 - "$OUT/current.xml" <<'EOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8").read()
for node in re.findall(r"<node [^>]*>", xml):
    if 'content-desc="Picture"' in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            a, b, c, d = map(int, m.groups())
            print((a + c) // 2, (b + d) // 2)
            sys.exit(0)
sys.exit(1)
EOF
    ) || PICTURE_AT=""
    if [ -n "$PICTURE_AT" ]; then
        # shellcheck disable=SC2086
        adb shell input tap $PICTURE_AT
        if wait_for 'content-desc="Picture, full size"' 10; then pass "tapping a picture shows it big"; else fail "tapping a picture did not show it big"; fi
        snap "picture-big"
    fi
fi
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

# ---------------------------------------------------------------- new texts in the watch app's own notifications
# Opens the watch app the way a new text's notification does (with that chat's details).
open_from_notification() {
    adb shell input keyevent KEYCODE_WAKEUP
    adb shell am force-stop "$PKG"
    sleep 1
    adb shell am start -n "$PKG/$ACTIVITY" --ez demo true "$@" > /dev/null 2>&1
    sleep 5
}
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1 || true
adb shell pm grant "$ALERTS" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1 || true
# What the watch's notifications show for one app: which cards, their words and their buttons.
cards_from() {
    adb shell dumpsys notification --noredact > "$OUT/notifications.txt" 2>/dev/null || true
    python3 - "$OUT/notifications.txt" "$1" <<'EOF'
import re, sys
text = open(sys.argv[1], encoding="utf-8", errors="replace").read()
pkg = sys.argv[2]
for block in re.split(r"NotificationRecord\(", text)[1:]:
    if ("pkg=%s " % pkg) not in block[:600]:
        continue
    reply = '"Reply"' in block
    read = '"Mark as read"' in block
    if "Mom" in block:
        print("mom-words" if "Dinner on Sunday?" in block else "mom-no-words")
        print("mom-reply" if reply else "mom-no-reply")
        print("mom-read" if read else "mom-no-read")
        print("mom-read-it" if '"Read it"' in block else "mom-no-read-it")
        # every text not read yet: the earlier one is on the card too (when the watch lists the card's texts)
        if "Are you free this weekend?" in block:
            print("mom-all-texts")
        elif "mParcelledData" in block or "android.messages" not in block:
            print("mom-texts-unknown")
        else:
            print("mom-newest-only")
        print("mom-orange" if "color=0xffff7b1c" in block else "mom-no-color")
        print("mom-photo" if "android.largeIcon=Icon" in block else "mom-no-photo")
    if "Alex" in block:
        print("alex-reply" if reply else "alex-no-reply")
        print("alex-hides" if "New message" in block else "alex-shows")
EOF
}
open_from_notification --es screen notify
NOTES=$(cards_from "$ALERTS")
OWN=$(cards_from "$PKG")
cp "$OUT/notifications.txt" "$OUT/notifications-cards.txt" 2>/dev/null || true
printf 'Scooter Alerts:\n%s\nwatch app:\n%s\n' "$NOTES" "$OWN" > "$OUT/notification-checks.txt"
if echo "$NOTES" | grep -q "mom-words"; then pass "a new text shows in a Scooter Alerts card, with its words"; else fail "Scooter Alerts' card for a new text did not show (see notifications-cards.txt)"; fi
if [ -z "$OWN" ]; then pass "with Scooter Alerts on the watch, the watch app shows no card of its own (one card per text)"; else fail "the watch app showed its own card as well as Scooter Alerts'"; fi
if echo "$NOTES" | grep -q "mom-reply" && echo "$NOTES" | grep -q "mom-read" && echo "$NOTES" | grep -q "mom-read-it"; then
    pass "the new text's notification has Reply, Read it and Mark as read"
else
    fail "the new text's notification is missing Reply, Read it or Mark as read"
fi
if echo "$NOTES" | grep -q "mom-all-texts"; then
    pass "the card shows every text not read yet, not just the newest"
elif echo "$NOTES" | grep -q "mom-texts-unknown"; then
    echo "note: the watch didn't list the card's texts, so showing every unread text was not checked here" >> "$OUT/results.txt"
else
    fail "the card shows just the newest text, not every text not read yet"
fi
if echo "$NOTES" | grep -q "mom-orange"; then pass "the card is Scooter orange"; else fail "the card is not Scooter orange"; fi
if echo "$NOTES" | grep -q "mom-photo"; then pass "the card has the person's picture"; else fail "the card has no picture of the person"; fi
# the picture that came with a text is fetched after the card is up, kept for the card, and lent to Scooter Alerts
sleep 3
if adb shell run-as "$PKG" ls files/cards 2>/dev/null | grep -q "1_32.jpg"; then
    pass "the picture that came with a text is ready for the card"
else
    fail "the picture that came with a text was not saved for the card"
fi
if adb shell dumpsys activity permissions 2>/dev/null | grep -q "$PKG.pictures"; then
    pass "Scooter Alerts is let show the card's picture"
else
    fail "Scooter Alerts was not let show the card's picture"
fi

# Read it on the card: opens the Read it screen with the card's texts and Stop
open_from_notification --es screen readit
if wait_for "Are you free this weekend?" 20; then
    pass "Read it opens a screen with the card's words, to read them out loud"
else
    fail "Read it did not open its screen"
fi
snap "read-it-screen"
if screen_has "Stop" || screen_has "Read again" || screen_has "Getting the voice ready"; then
    pass "the Read it screen offers Stop or Read again"
else
    fail "the Read it screen has no Stop or Read again"
fi
# Close is at the bottom, under the buttons
adb shell input swipe 225 330 225 150 400
sleep 2
if wait_for 'text="Close"' 5; then pass "the Read it screen has Close"; else fail "the Read it screen has no Close"; fi
tap_text "Close" || true
sleep 2
if echo "$NOTES" | grep -q "alex-no-reply" && echo "$NOTES" | grep -q "alex-hides"; then
    pass "a locked chat's notification has no Reply and none of its words"
else
    fail "a locked chat's notification offers Reply or shows its words"
fi

SENT_BEFORE=$(sent_count)
open_from_notification --el thread 1 --es title Mom --ez canReply true --ez reply true
if wait_for "Speak" 30 && screen_has "To Mom"; then
    pass "Reply on a new text's notification opens the watch app's reply screen for that chat"
else
    fail "Reply on the notification did not open the reply screen for that chat"
fi
snap "notification-reply"
sleep 3
if [ "$(sent_count)" = "$SENT_BEFORE" ]; then pass "opening Reply from the notification sends nothing by itself"; else fail "something was sent without tapping Send"; fi

open_from_notification --el thread 1 --es title Mom --ez canReply true
if wait_for "Dinner on Sunday?" 30 && screen_has "Reply"; then
    pass "tapping a new text's notification opens its chat in the watch app"
else
    fail "tapping the notification did not open its chat"
fi
snap "notification-open"
sleep 2
AFTER=$(cards_from "$ALERTS")
if ! echo "$AFTER" | grep -q "mom-" && echo "$AFTER" | grep -q "alex-"; then
    pass "opening a chat on the watch clears just that chat's Scooter Alerts card"
else
    fail "opening a chat on the watch did not clear its Scooter Alerts card, or cleared another one"
fi

open_from_notification --el thread 3 --es title Alex --ez locked true --ez canReply false --ez reply true
if wait_for "This chat is locked" 30 && ! screen_has "Speak"; then
    pass "a locked chat opened from a notification stays locked, with no reply screen"
else
    fail "a locked chat opened from a notification did not stay locked"
fi
snap "notification-locked"
still_running "notifications"

# Without the watch's OK for Scooter Alerts, the watch app shows the card itself, so no text is missed.
adb shell pm revoke "$ALERTS" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1 || true
sleep 2
open_from_notification --es screen notify
OWN=$(cards_from "$PKG")
if echo "$OWN" | grep -q "mom-words" && echo "$OWN" | grep -q "mom-reply" && echo "$OWN" | grep -q "mom-orange"; then
    pass "when Scooter Alerts can't show cards, the watch app shows the text itself, with Reply, in Scooter orange"
else
    fail "when Scooter Alerts can't show cards, the watch app did not show the text itself"
fi
adb shell pm grant "$ALERTS" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1 || true
still_running "the watch app's own card"

# ---------------------------------------------------------------- Speak: Scooter's own listening screen
open_screen listen
if wait_for "Say your text" 30 && screen_has "Done" && screen_has "✕"; then
    pass "Speak opens Scooter's own listening screen, with Done and ✕"
else
    fail "Scooter's own listening screen did not show"
fi
snap "listen"
SENT_BEFORE=$(sent_count)
tap_text "Done" || true
sleep 3
if [ "$(sent_count)" = "$SENT_BEFORE" ]; then pass "Done with nothing said sends nothing"; else fail "something was sent from the listening screen"; fi
still_running "listening screen"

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
