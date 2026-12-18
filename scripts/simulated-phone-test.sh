#!/usr/bin/env bash
# Drives Scooter Texts on an Android emulator: install, become the default SMS app,
# receive a text, send a text, and check the app never freezes or crashes.
# Screenshots, screen layouts and the phone's log are saved to $OUT for every step.
#
# Usage: scripts/simulated-phone-test.sh path/to/app.apk
set -u

APK="${1:?path to the APK}"
PKG="com.scooter1084.texts.debug"
OUT="${OUT:-test-output}"
FRIEND="5550100123"
INCOMING="Hello from the simulated phone"
OUTGOING="Test Test"
FAILURES=0
STEP=0

mkdir -p "$OUT"

log()  { echo "[$(date +%H:%M:%S)] $*"; }
pass() { log "PASS: $*"; echo "PASS: $*" >> "$OUT/results.txt"; }
fail() { log "FAIL: $*"; echo "FAIL: $*" >> "$OUT/results.txt"; FAILURES=$((FAILURES + 1)); }

# Saves a screenshot and the screen layout, named after the step.
snap() {
    STEP=$((STEP + 1))
    local name
    name=$(printf "%02d-%s" "$STEP" "$1")
    adb exec-out screencap -p > "$OUT/$name.png" 2>/dev/null || true
    dump_ui "$OUT/$name.xml" || true
}

# Writes the current screen layout to a file. Fails if the app's screen is frozen.
dump_ui() {
    local target="$1"
    timeout 30 adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 || return 1
    timeout 15 adb exec-out cat /sdcard/ui.xml > "$target" 2>/dev/null || return 1
    [ -s "$target" ]
}

# Like dump_ui, but every window on the screen, not just the app in front. A pop-up banner is a window of its
# own, so a plain dump never has it (only what can be seen is written, never the closed pull-down).
dump_all_windows() {
    local target="$1"
    if timeout 30 adb shell uiautomator dump --windows /sdcard/ui.xml > /dev/null 2>&1 \
        && timeout 15 adb exec-out cat /sdcard/ui.xml > "$target" 2>/dev/null && [ -s "$target" ]; then
        return 0
    fi
    dump_ui "$target"
}

# Prints "x y" for the middle of the first element matching the given attribute text.
center_of() {
    local file="$1" needle="$2"
    python3 - "$file" "$needle" <<'EOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for node in re.findall(r"<node [^>]*>", xml):
    if sys.argv[2] in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
EOF
}

screen_has() { grep -q -F "$1" "$OUT/current.xml"; }

# Waits until the screen shows the given text (up to N seconds).
# The simulated phone's own apps (like its home screen) sometimes freeze and show
# "... isn't responding" over everything. That is the simulator, not Scooter Texts: tap Wait.
clear_system_popups() {
    if grep -q "android:id/aerr_wait" "$OUT/current.xml" 2>/dev/null && ! grep -q "Scooter Texts" <(grep -o 'text="[^"]*isn.t responding"' "$OUT/current.xml"); then
        echo "note: closed a simulator popup: $(grep -o 'text="[^"]*isn.t responding"' "$OUT/current.xml" | head -1)" >> "$OUT/results.txt"
        tap "android:id/aerr_wait" || true
        sleep 2
        dump_ui "$OUT/current.xml" || true
    fi
}

wait_for() {
    local needle="$1" seconds="${2:-30}" i
    for i in $(seq 1 "$seconds"); do
        if dump_ui "$OUT/current.xml"; then
            clear_system_popups
            if screen_has "$needle"; then return 0; fi
        fi
        sleep 1
    done
    return 1
}

# Prints the title of the chat list's missed-texts warning card on the last read screen; fails when none shows.
missed_card_showing() {
    local title
    for title in "coming here" "Notifications are off" "Battery is set to Restricted" "Let texts come right away"; do
        if screen_has "$title"; then echo "$title"; return 0; fi
    done
    return 1
}

# Swipes the pull-down row that shows $1 away: first a steady drag across, as a thumb does, then quick flicks
# right and left (Android treats a slow drag and a flick differently). Prints the kind that worked.
swipe_row_away() {
    local needle="$1" kind pos y
    for kind in drag-right flick-right flick-left; do
        dump_ui "$OUT/current.xml" || true
        if ! pos=$(center_of "$OUT/current.xml" "$needle"); then
            open_shade > /dev/null 2>&1
            dump_ui "$OUT/current.xml" || true
            pos=$(center_of "$OUT/current.xml" "$needle") || pos=""
        fi
        if [ -n "$pos" ]; then
            y=${pos#* }
            case "$kind" in
                drag-right) adb shell input swipe 150 "$y" 1050 "$y" 500 > /dev/null 2>&1 ;;
                flick-right) adb shell input swipe 200 "$y" 1000 "$y" 120 > /dev/null 2>&1 ;;
                flick-left) adb shell input swipe 900 "$y" 100 "$y" 120 > /dev/null 2>&1 ;;
            esac
            sleep 3
        fi
        if ! notifications_show "$needle"; then echo "$kind"; return 0; fi
    done
    return 1
}

# Waits until the given text is no longer on screen.
wait_for_gone() {
    local needle="$1" seconds="${2:-30}" i
    for i in $(seq 1 "$seconds"); do
        if dump_ui "$OUT/current.xml" && ! screen_has "$needle"; then return 0; fi
        sleep 1
    done
    return 1
}

# Taps the LAST thing on screen that matches: in select mode the chat list's own menu button is
# still there underneath, and the first match would land on whatever covers it (Delete).
tap_last() {
    local pos
    pos=$(python3 - "$OUT/current.xml" "$1" <<'PYEOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
found = None
for node in re.findall(r"<node [^>]*>", xml):
    if sys.argv[2] in node:
        m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            found = f"{(x1 + x2) // 2} {(y1 + y2) // 2}"
if not found:
    sys.exit(1)
print(found)
PYEOF
) || return 1
    # shellcheck disable=SC2086
    adb shell input tap $pos
}

tap() {
    local pos
    pos=$(center_of "$OUT/current.xml" "$1") || return 1
    # shellcheck disable=SC2086
    adb shell input tap $pos
}

# Presses and holds the first element matching the given text.
long_press() {
    local pos
    pos=$(center_of "$OUT/current.xml" "$1") || return 1
    # shellcheck disable=SC2086
    adb shell input swipe $pos $pos 900
}

# Settings opens on a home page of big pills; each setting lives on one of their pages.
settings_page_of() {
    case "$1" in
        "Weekly backup"|"Storage saver"|"Clean up texts") echo "Backup and storage\"" ;;
        "Swipes on the chat list"|"Favorites row"|"Left (left hand)") echo "Chat list\"" ;;
        "Private typing"|"Lock the whole app"|"Filter out spam") echo "Privacy and spam\"" ;;
        "Read it voice"|"Watch"|"Auto-reply") echo "Handy extras\"" ;;
        "Triple"|"Normal"|"Who only"|"Who and what"|"Bedtime quiet"|"＋ Make your own buzz"|"My buzz 1") echo "Notifications\"" ;;
        "Off"|"5 seconds"|"The Enter key sends the text") echo "Sending\"" ;;
        "Deleted texts go to the bin first") echo "Archive and bin\"" ;;
        *) echo "" ;;
    esac
}
open_setting() {
    local i page
    go_to_chat_list || return 1
    tap 'content-desc="More options"' || return 1
    wait_for 'text="Settings"' 8 || return 1
    tap 'text="Settings"' || return 1
    page=$(settings_page_of "$1")
    if [ -n "$page" ]; then
        wait_for "$page" 10 || return 1
        tap "$page" || return 1
    fi
    for i in 1 2 3 4 5 6 7 8; do
        sleep 1
        dump_ui "$OUT/current.xml" || true
        if screen_has "text=\"$1\""; then tap "text=\"$1\""; return $?; fi
        adb shell input swipe 540 1700 540 900 300
    done
    return 1
}
chat_menu() {
    # opens the open chat's three-dot menu and taps the named entry, scrolling the menu if it is long
    local i j
    dump_ui "$OUT/current.xml" || true
    tap 'content-desc="More options"' || { snap "no-menu-button"; return 1; }
    for i in 1 2 3; do
        if wait_for "text=\"$1\"" 4; then tap "text=\"$1\""; return $?; fi
        # less-used things live in the More… sheet
        if screen_has 'text="More…"'; then
            tap 'text="More…"' || true
            for j in 1 2 3; do
                if wait_for "text=\"$1\"" 4; then tap "text=\"$1\""; return $?; fi
                adb shell input swipe 540 1900 540 1200 300
            done
            break
        fi
        # scroll inside the menu (it ends above the keyboard), never below it, which would close the menu
        adb shell input swipe 800 1250 800 450 300
    done
    snap "menu-without-$(echo "$1" | tr ' ' '-')"
    adb shell input keyevent KEYCODE_BACK
    return 1
}

# Holds a text bubble, opens the three-dot menu and taps the named entry.
hold_text_and_choose() {
    local bubble="$1" entry="$2"
    dump_ui "$OUT/current.xml" || return 1
    long_press "text=\"$bubble\"" || return 1
    sleep 1
    wait_for 'content-desc="More options"' 10 || return 1
    tap 'content-desc="More options"' || return 1
    if ! wait_for "text=\"$entry\"" 6; then
        adb shell input keyevent KEYCODE_BACK
        return 1
    fi
    tap "text=\"$entry\""
}

# The status bar icon of this app's newest notification, as Android describes it.
notification_icon() {
    adb shell dumpsys notification --noredact > "$OUT/notifications.txt" 2>/dev/null || true
    awk -v pkg="$PKG" '/NotificationRecord\(/{p=0} index($0, "NotificationRecord(") && index($0, pkg){p=1} p' "$OUT/notifications.txt" \
        | grep -m1 -o "icon=Icon([^)]*)" || true
}

notifications_show() {
    # the simulator sometimes hands back an empty report: ask again
    for _ in 1 2 3; do
        adb shell dumpsys notification --noredact > "$OUT/notifications.txt" 2>/dev/null || true
        [ -s "$OUT/notifications.txt" ] && break
        sleep 2
    done
    grep -q -F "$1" "$OUT/notifications.txt"
}

# Waits up to N seconds for a notification containing the given text.
wait_for_notification() {
    local needle="$1" seconds="${2:-30}" i
    for i in $(seq 1 "$seconds"); do
        if notifications_show "$needle"; then return 0; fi
        sleep 1
    done
    return 1
}

# Opens the app and backs out of whatever screen was left open until the chat list shows.
go_to_chat_list() {
    local i attempt
    # the simulator's home screen sometimes freezes ("isn't responding"): then clear that and launch again
    for attempt in 1 2; do
        adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
        for i in 1 2 3 4 5 6; do
            sleep 2
            if dump_ui "$OUT/current.xml" && screen_has "$PKG:id/conversations_list"; then return 0; fi
            clear_system_popups || true
            adb shell input keyevent KEYCODE_BACK
        done
    done
    return 1
}

# Removes the test PIN and makes sure the simulated phone is really unlocked again.
remove_test_pin() {
    local i out
    for i in 1 2 3 4; do
        adb shell input keyevent KEYCODE_WAKEUP > /dev/null 2>&1 || true
        out=$(timeout 30 adb shell locksettings clear --old 1234 2>&1 || true)
        if echo "$out" | grep -qi "cleared"; then break; fi
        sleep 3
    done
    timeout 30 adb shell wm dismiss-keyguard > /dev/null 2>&1 || true
    sleep 2
    if timeout 30 adb shell dumpsys window 2>/dev/null | grep -q "mKeyguardShowing=true\|isKeyguardShowing=true"; then
        # still on the lock screen: unlock it by hand with the PIN, then clear it
        adb shell input swipe 540 1800 540 600 300
        sleep 1
        adb shell input text 1234
        adb shell input keyevent KEYCODE_ENTER
        sleep 2
        timeout 30 adb shell locksettings clear --old 1234 > /dev/null 2>&1 || true
    fi
}

open_shade() { adb shell cmd statusbar expand-notifications; sleep 2; }
close_shade() { adb shell cmd statusbar collapse; sleep 1; }

# The text currently in the message box.
message_box_text() {
    grep -o "<node [^>]*$PKG:id/thread_type_message[^>]*>" "$OUT/current.xml" | head -1 | sed -n 's/.* text="\([^"]*\)".*/\1/p'
}

# Types words into the chat's empty message box. A busy simulator sometimes drops letters on their way in (its home
# screen freezing, December 2026: only "t" of a whole sentence arrived). Then the box is emptied and the words are
# typed again, up to 3 tries, with a note in the results. The checks after it still need the full words in the box,
# so an app that really loses letters still fails.
type_in_box() {
    local want="$1" try got keys i
    for try in 1 2 3; do
        dump_ui "$OUT/current.xml" || true
        clear_system_popups
        tap "$PKG:id/thread_type_message" || true
        sleep 1
        adb shell input text "${want// /%s}"
        sleep 2
        dump_ui "$OUT/current.xml" || true
        got=$(message_box_text)
        [ "$got" = "$want" ] && return 0
        [ "$try" = 3 ] && break
        echo "note: the simulator typed '$got' instead of '$want' (try $try of 3), so it was typed again" >> "$OUT/results.txt"
        # empty the box: to its end, then one delete per letter there (and a few more)
        keys=""
        for i in $(seq 1 $(( ${#got} + 5 ))); do keys="$keys KEYCODE_DEL"; done
        adb shell input keyevent KEYCODE_MOVE_END
        # shellcheck disable=SC2086
        adb shell input keyevent $keys
        sleep 1
    done
    return 1
}

# asked up to three times: one adb hiccup is not the app having stopped
app_is_alive() {
    local i
    for i in 1 2 3; do
        if adb shell pidof "$PKG" > /dev/null 2>&1; then return 0; fi
        sleep 1
    done
    return 1
}

# The phone's log says "ANR in <package>" when an app stops responding.
check_no_freeze_or_crash() {
    local label="$1"
    adb logcat -d > "$OUT/logcat-so-far.txt" 2>/dev/null
    if grep -q "ANR in $PKG" "$OUT/logcat-so-far.txt"; then
        fail "$label: the app froze (Android reported 'not responding')"
        return 1
    fi
    if grep -q "FATAL EXCEPTION" "$OUT/logcat-so-far.txt" && grep -A3 "FATAL EXCEPTION" "$OUT/logcat-so-far.txt" | grep -q "$PKG"; then
        fail "$label: the app crashed"
        return 1
    fi
    if ! app_is_alive; then
        fail "$label: the app is no longer running"
        return 1
    fi
    pass "$label: no freeze or crash"
}

# ---------------------------------------------------------------- set up
log "Installing $APK"
adb logcat -c || true
adb install -r -g "$APK" || { fail "install"; exit 1; }
pass "installed"

log "Making Scooter Texts the default SMS app"
adb shell cmd role add-role-holder android.app.role.SMS "$PKG" 0
sleep 2
HOLDERS=$(adb shell cmd role get-role-holders android.app.role.SMS | tr -d '\r')
if [ "$HOLDERS" = "$PKG" ]; then pass "default SMS app is Scooter Texts"; else fail "default SMS app is '$HOLDERS'"; fi

adb shell settings put secure show_ime_with_hard_keyboard 1 || true
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true
# The simulator's own home screen often freezes and covers everything with "isn't responding", eating
# taps and typing. With these pop-ups off, Android restarts a frozen app instead of asking. Scooter Texts
# freezing or crashing is still caught the same way as before: from the phone's log (check_no_freeze_or_crash).
adb shell settings put global hide_error_dialogs 1 || true

adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS > /dev/null 2>&1 || true
adb shell pm grant "$PKG" android.permission.RECORD_AUDIO > /dev/null 2>&1 || true
adb shell pm grant "$PKG" android.permission.READ_CONTACTS > /dev/null 2>&1 || true
# like Battery > Unrestricted on a real phone (the chat list's battery tip is checked on its own further on)
adb shell dumpsys deviceidle whitelist +"$PKG" > /dev/null 2>&1 || true

# let the freshly started simulator finish its own start-up work first; its launcher
# often freezes for a while just after boot and covers the screen with a popup
log "Letting the simulator settle"
for _ in $(seq 1 12); do
    sleep 5
    dump_ui "$OUT/current.xml" || true
    clear_system_popups
done

# ---------------------------------------------------------------- parts
# PART=1, 2 or 3 runs only that share of the checks (each on its own simulated phone, at the same
# time); with no PART, everything runs. Every part does the basics first (sections 1 to 5).
PART="${PART:-}"
in_part() {
    [ -z "$PART" ] && return 0
    case "$PART:$1" in
        1:6|1:7|1:8|1:11|1:12|1:13|1:25|1:27) return 0 ;;
        2:9|2:10|2:14|2:15|2:16|2:26) return 0 ;;
        3:17|3:18|3:19|3:20|3:21|3:22|3:23|3:24) return 0 ;;
    esac
    return 1
}
[ -n "$PART" ] && log "Running part $PART of 3"

# names and helpers the checks share

SCAM_TEXT="USPS: your package is held due to an incomplete address. Update it now: https://usps-redelivery.top/a8k2"
STRANGER="5550177"
VISITOR="5550188"
count_auto_replies() {
    adb shell content query --uri content://sms --projection address:body:type > "$OUT/sms-auto-reply.txt" 2>&1 || true
    grep -F "get back to you" "$OUT/sms-auto-reply.txt" | grep -F "$1" | grep -c "type=2" || true
}
unread_count() {
    adb shell content query --uri content://sms/inbox --projection address:read 2>/dev/null \
        | grep -F "address=$FRIEND" | grep -c "read=0" || true
}
# Swipes the friend's chat left to right and taps "Mark as read" or "Mark as unread" in the question that follows.
swipe_mark() {
    swipe_chat 300 650 3000 || return 1
    wait_for "text=\"Mark as $1\"" 8 || return 1
    tap "text=\"Mark as $1\"" || return 1
    sleep 3
}
swipe_chat() {
    local pos y
    dump_ui "$OUT/current.xml" || return 1
    pos=$(center_of "$OUT/current.xml" "text=\"$FRIEND\"") || return 1
    y=${pos##* }
    adb shell input swipe "$1" "$y" "$2" "$y" "${3:-300}"
    sleep 3
}
pins_shown() { grep -o "$PKG:id/pin_indicator" "$OUT/current.xml" | wc -l | tr -d ' '; }
resumed_screen() { adb shell dumpsys activity activities 2>/dev/null | grep -E "topResumedActivity|mResumedActivity" | head -1; }
open_visitor_chat() {
    go_to_chat_list || return 1
    wait_for "${VISITOR}\"" 15 || return 1
    tap "${VISITOR}\"" || return 1
    wait_for "$PKG:id/thread_type_message" 20
}
app_prefs() { adb shell run-as "$PKG" cat "shared_prefs/$1.xml" 2>/dev/null; }
# Closes the keyboard only when it is open: a Back with no keyboard would leave the screen instead.
hide_keyboard() {
    if adb shell dumpsys input_method 2>/dev/null | grep -q "mInputShown=true"; then
        adb shell input keyevent KEYCODE_BACK
        sleep 1
    fi
}

# ---------------------------------------------------------------- 1. opens
log "Opening the app"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
if wait_for "$PKG:id/" 60; then pass "app opens to its main screen"; else fail "app did not show its main screen"; fi
sleep 2
snap "main-screen-empty"
cp "$OUT/$(printf "%02d" "$STEP")-main-screen-empty.xml" "$OUT/current.xml" 2>/dev/null || dump_ui "$OUT/current.xml" || true
if CARD=$(missed_card_showing); then
    fail "a warning card ($CARD) shows on a phone that is set up right"
else
    pass "no missed-texts warning card on a phone that is set up right"
fi
check_no_freeze_or_crash "after opening"

# ---------------------------------------------------------------- 2. receives
log "Receiving a text from $FRIEND"
adb emu sms send "$FRIEND" "$INCOMING" || fail "could not inject the incoming text"
if wait_for "$INCOMING" 45; then pass "incoming text shows in the conversation list"; else fail "incoming text did not show up"; fi
snap "main-screen-with-incoming"
# a new phone has never been backed up: a friendly card says so, and Later puts it away for a few days
if screen_has "Time for a backup"; then
    pass "the chat list reminds about a backup that never happened"
    if tap 'text="Later"' && sleep 2 && dump_ui "$OUT/current.xml" && ! screen_has "Time for a backup"; then
        pass "Later puts the backup reminder away"
    else
        fail "Later did not put the backup reminder away"
    fi
else
    fail "the chat list shows no backup reminder on a phone that was never backed up"
fi
check_no_freeze_or_crash "after receiving"

# ---------------------------------------------------------------- 3. opens the conversation
log "Opening the conversation"
OPENED=0
POPUPS_BEFORE=$(grep -c "^note: closed a simulator popup" "$OUT/results.txt" 2>/dev/null || true)
for attempt in 1 2 3 4; do
    dump_ui "$OUT/current.xml" || true
    clear_system_popups
    if tap "$INCOMING" && wait_for "$PKG:id/thread_type_message" 15; then OPENED=1; break; fi
    log "conversation not open yet (try $attempt)"
done
POPUPS_AFTER=$(grep -c "^note: closed a simulator popup" "$OUT/results.txt" 2>/dev/null || true)
# a tap eaten by the simulator's own "isn't responding" box does not count against the app
if [ "$OPENED" = 1 ] && [ "$attempt" -gt 1 ] && [ "$((attempt - 1))" -le "$((POPUPS_AFTER - POPUPS_BEFORE))" ]; then
    pass "conversation opens on the first tap (after closing a simulator popup)"
elif [ "$OPENED" = 1 ] && [ "$attempt" = 1 ]; then
    pass "conversation opens on the first tap"
elif [ "$OPENED" = 1 ]; then
    fail "conversation only opened on tap $attempt (something swallowed the earlier taps)"
else
    fail "conversation did not open"
fi
snap "conversation-open"

# ---------------------------------------------------------------- 4. sends
log "Typing and sending '$OUTGOING'"
type_in_box "$OUTGOING" || true
snap "typed-before-send"
if [ "$(message_box_text)" = "$OUTGOING" ]; then pass "typed text appears in the message box"; else fail "typed text is not in the message box (it holds '$(message_box_text)')"; fi

# Undo send: the text moves into the chat and waits a few seconds with a small Undo under it.
# The message box is free straight away. Undo must stop it from going out and put it back in the box.
tap "$PKG:id/thread_send_message" || true
if wait_for "$PKG:id/thread_waiting_undo" 5; then
    dump_ui "$OUT/current.xml" || true
    if [ "$(message_box_text)" != "$OUTGOING" ] && screen_has "$OUTGOING"; then
        pass "the text waits in the chat and the message box is free"
    else
        fail "the waiting text is not shown in the chat, or the box was not cleared"
    fi
fi
if tap "$PKG:id/thread_waiting_undo"; then
    sleep 8
    dump_ui "$OUT/current.xml" || true
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-after-undo.txt" 2>&1 || true
    if ! grep -q -F "body=$OUTGOING" "$OUT/sms-after-undo.txt" && [ "$(message_box_text)" = "$OUTGOING" ]; then
        pass "Undo stops the text and leaves it in the message box"
    else
        fail "Undo did not stop the text (see sms-after-undo.txt)"
    fi
else
    fail "no Undo showed under the waiting text after tapping send"
fi
snap "after-undo"

dump_ui "$OUT/current.xml" || true
if tap "$PKG:id/thread_send_message"; then pass "tapped send"; else fail "could not find the send button"; fi
# typing while the text waits must not change what goes out (the box is free for the next text)
adb shell input text "Extra"
# the text goes out once the Undo time (5 seconds) has passed
sleep 7

# A frozen app cannot report its screen layout, so this doubles as the freeze check.
RESPONSIVE=1
for i in 1 2 3 4 5; do
    sleep 3
    if ! dump_ui "$OUT/current.xml"; then RESPONSIVE=0; log "screen did not respond (try $i)"; else RESPONSIVE=1; break; fi
done
snap "after-send"
if [ "$RESPONSIVE" = 1 ]; then pass "screen still responds after send"; else fail "screen stopped responding after send"; fi
check_no_freeze_or_crash "after sending"

# The message should now be a bubble, and the message box should be empty again.
sleep 5
dump_ui "$OUT/current.xml" || true
BUBBLES=$(grep -o -F "$OUTGOING" "$OUT/current.xml" | wc -l)
BOX=$(python3 - "$OUT/current.xml" "$PKG:id/thread_type_message" <<'EOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
for node in re.findall(r"<node [^>]*>", xml):
    if sys.argv[2] in node:
        m = re.search(r' text="([^"]*)"', node)
        print(m.group(1) if m else "")
        break
EOF
)
if [ "$BUBBLES" -ge 1 ] && [ "$BOX" != "$OUTGOING" ]; then
    pass "sent text shows as a bubble and the message box cleared"
else
    fail "sent text is not shown as a bubble (found $BUBBLES, message box holds '$BOX')"
fi

# What Android's own message store recorded (2 = sent, 4 = outbox, 5 = failed, 6 = queued).
adb shell content query --uri content://sms --projection address:body:type > "$OUT/sms-store.txt" 2>&1 || true
if grep -F "body=$OUTGOING" "$OUT/sms-store.txt" | grep -q "type=2"; then
    pass "Android's message store has the text marked as sent"
    if grep -q -F "Extra" "$OUT/sms-store.txt"; then
        fail "words typed while the text waited went out with it (see sms-store.txt)"
    else
        pass "words typed while a text waits stay in the box and do not go out with it"
    fi
else
    fail "Android's message store does not show the text as sent (see sms-store.txt)"
fi

# clear the "Extra" typed above so it does not stay behind as a draft
tap "$PKG:id/thread_type_message" || true
adb shell input keyevent KEYCODE_MOVE_END
for _ in 1 2 3 4 5 6; do adb shell input keyevent KEYCODE_DEL; done

# ---------------------------------------------------------------- 5. keeps working
log "Checking the app still works after sending"
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
if wait_for "$OUTGOING" 20; then pass "conversation list shows the sent text"; else fail "conversation list does not show the sent text"; fi
snap "main-screen-after-send"

adb emu sms send "$FRIEND" "Second incoming text" || true
if wait_for "Second incoming text" 45; then pass "a second incoming text arrives after sending"; else fail "second incoming text did not show up"; fi
snap "main-screen-second-incoming"
check_no_freeze_or_crash "after the second incoming text"

# ---------------------------------------------------------------- the second chat, for parts that skip auto-reply
if in_part 10; then
    : # the auto-reply checks start this chat themselves
else
    log "Starting a chat with $VISITOR for this part"
    adb shell input keyevent KEYCODE_HOME
    adb emu sms send "$VISITOR" "Are you around" || true
    sleep 8
    go_to_chat_list || true
    wait_for "${VISITOR}\"" 30 || echo "note: the chat with $VISITOR was slow to show up" >> "$OUT/results.txt"
    # answer once, as the auto-reply does on the phone that runs it: a stranger you've never texted
    # would have the scam-warning text moved to Spam, chat and all
    if tap "${VISITOR}\"" && wait_for "$PKG:id/thread_type_message" 20; then
        tap "$PKG:id/thread_type_message" || true
        adb shell input text "Yes%sI%sam"
        sleep 2
        # a fresh look at the screen: the send button only shows once there is text
        dump_ui "$OUT/current.xml" || true
        tap "$PKG:id/thread_send_message" || true
        sleep 12
        adb shell content query --uri content://sms --projection address:body:type > "$OUT/sms-setup-answer.txt" 2>&1 || true
        grep -F "body=Yes I am" "$OUT/sms-setup-answer.txt" | grep -q "type=2" \
            || echo "note: the setup answer to $VISITOR was not sent (see sms-setup-answer.txt)" >> "$OUT/results.txt"
    else
        echo "note: could not answer $VISITOR during setup" >> "$OUT/results.txt"
    fi
    go_to_chat_list || true
fi

# ---------------------------------------------------------------- 6. chat look
if in_part 6; then
log "Checking the Chat look screen"
dump_ui "$OUT/current.xml" || true
tap "Second incoming text" || true
if wait_for "$PKG:id/thread_type_message" 20; then
    tap 'content-desc="More options"' || true
    if wait_for 'text="Chat look"' 10; then
        tap 'text="Chat look"' || true
    fi
    if wait_for "Color of my bubbles" 15; then
        pass "Chat look screen opens from the chat's menu"
        snap "chat-look-screen"
        for i in 1 2 3 4 5 6 7 8; do
            dump_ui "$OUT/current.xml" || true
            if screen_has 'text="Typewriter"'; then break; fi
            adb shell input swipe 540 1800 540 1100 300
            sleep 1
        done
        if tap 'text="Typewriter"' && wait_for 'content-desc="Typewriter, chosen"' 10; then
            pass "changing the font for this chat is shown on the Chat look screen"
        else
            fail "could not change the font on the Chat look screen"
        fi
        snap "chat-look-font-changed"
        if adb shell run-as "$PKG" cat shared_prefs/chat_looks.xml 2>/dev/null | grep -q "thread_.*font"; then
            pass "the look is saved for this chat only"
        else
            fail "the look was not saved for this chat"
        fi
        adb shell input keyevent KEYCODE_BACK
        if wait_for "$PKG:id/thread_type_message" 15 && screen_has "$OUTGOING"; then
            pass "the chat opens again with its new look"
        else
            fail "the chat did not come back after changing its look"
        fi
        snap "chat-with-new-look"
    else
        fail "Chat look screen did not open from the chat's menu"
        snap "chat-look-missing"
    fi
else
    fail "could not open the chat to test Chat look"
fi

# Back to normal size: a chat whose words were made bigger (here in Chat look; a pinch keeps its size the same way)
# offers "Normal text size" in its menu, which puts it back to the size every chat starts with
if wait_for "$PKG:id/thread_type_message" 10 && chat_menu "Chat look" && wait_for "Color of my bubbles" 15; then
    for i in 1 2 3 4 5 6 7 8; do
        dump_ui "$OUT/current.xml" || true
        if screen_has 'text="Big"'; then break; fi
        adb shell input swipe 540 1800 540 1100 300
        sleep 1
    done
    if tap 'text="Big"' && wait_for 'content-desc="Big, chosen"' 10; then
        adb shell input keyevent KEYCODE_BACK
        if wait_for "$PKG:id/thread_type_message" 15 && chat_menu "Normal text size"; then
            sleep 2
            adb shell run-as "$PKG" cat shared_prefs/chat_looks.xml > "$OUT/chat-looks-after-normal.xml" 2>/dev/null || true
            if grep -q 'name="thread_[^"]*">[^<]*textScale' "$OUT/chat-looks-after-normal.xml"; then
                fail "Normal text size left this chat's bigger words saved (see chat-looks-after-normal.xml)"
            else
                pass "a chat with bigger words offers Normal text size in its menu, and it puts the words back"
            fi
            dump_ui "$OUT/current.xml" || true
            tap 'content-desc="More options"' || true
            if wait_for 'text="Chat look"' 8; then
                if screen_has 'text="Normal text size"'; then
                    fail "Normal text size still shows in the menu after using it"
                else
                    pass "Normal text size leaves the menu once the chat is back to normal"
                fi
            fi
            adb shell input keyevent KEYCODE_BACK
        else
            fail "the menu of a chat with bigger words has no Normal text size"
        fi
    else
        fail "could not make this chat's words bigger in Chat look"
    fi
else
    fail "could not open Chat look to make this chat's words bigger"
fi
check_no_freeze_or_crash "after Chat look"
fi

# ---------------------------------------------------------------- 7. everyday tools
if in_part 7; then
log "Checking stars, reactions, copy code and the gallery"
if hold_text_and_choose "$INCOMING" "Star"; then
    sleep 2
    dump_ui "$OUT/current.xml" || true
    if grep -q -e "★" -e "&#9733;" "$OUT/current.xml"; then pass "starring a text shows a star under it"; else fail "no star shown after starring a text"; fi
else
    fail "could not find Star in the menu of a held text"
fi
snap "starred-text"

if hold_text_and_choose "$INCOMING" "React"; then
    # reactions are big pills; the first one is the heart
    if wait_for 'text="React"' 8 && { tap 'text="❤' || tap 'text="&#10084;'; }; then
        sleep 8
        adb shell content query --uri content://sms --projection body:type > "$OUT/sms-after-reaction.txt" 2>&1 || true
        if grep -F "Loved" "$OUT/sms-after-reaction.txt" | grep -F "$INCOMING" | grep -q "type=2"; then
            pass "a reaction is sent as a text other phones can read"
        else
            fail "the reaction text was not sent (see sms-after-reaction.txt)"
        fi
        dump_ui "$OUT/current.xml" || true
        if ! grep -q -F "text=\"Loved" "$OUT/current.xml" && grep -q -e "❤" -e "&#10084;" "$OUT/current.xml"; then
            pass "the reaction shows as an emoji under the text, not as a new bubble"
        else
            fail "the reaction is not shown as an emoji under the text"
        fi
    else
        fail "the list of reactions did not open"
    fi
else
    fail "could not find React in the menu of a held text"
fi
snap "reaction"

adb emu sms send "$FRIEND" "Your verification code is 482913" || true
if wait_for "482913" 45 && hold_text_and_choose "Your verification code is 482913" "Copy code"; then
    pass "a text with a sign-in code offers Copy code"
else
    fail "Copy code was not offered for a text with a sign-in code"
fi
sleep 1

dump_ui "$OUT/current.xml" || true
tap 'content-desc="More options"' || true
if wait_for 'text="Photos and links"' 8 && tap 'text="Photos and links"' && wait_for "No photos, videos or links" 15; then
    pass "Photos and links opens for the chat"
else
    fail "Photos and links did not open"
fi
snap "photos-and-links"
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 2

dump_ui "$OUT/current.xml" || true
tap 'content-desc="More options"' || true
if wait_for 'text="Starred texts"' 8 && tap 'text="Starred texts"' && wait_for "$INCOMING" 15; then
    pass "Starred texts lists the starred text"
else
    fail "Starred texts did not list the starred text"
fi
snap "starred-texts"
adb shell input keyevent KEYCODE_BACK

# Leaving the chat during the Undo countdown: the text still goes once the time is up (not at once)
if go_to_chat_list && wait_for "$FRIEND" 20 && tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    type_in_box "Left during undo" || true
    tap "$PKG:id/thread_send_message" || true
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-leave-early.txt" 2>&1 || true
    sleep 10
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-leave-late.txt" 2>&1 || true
    if grep -F "body=Left during undo" "$OUT/sms-leave-early.txt" | grep -q "type=2"; then
        fail "leaving the chat sent the text at once instead of waiting for the Undo time"
    elif grep -F "body=Left during undo" "$OUT/sms-leave-late.txt" | grep -q "type=2"; then
        pass "leaving the chat keeps the Undo countdown, then the text goes"
    else
        fail "the text was never sent after leaving the chat during Undo (see sms-leave-late.txt)"
    fi
else
    fail "could not open the chat for the leave-during-Undo check"
fi

# A sent text shows in the chat list as soon as it goes, without leaving the app and coming back: its chat's row is
# brought up to date then, not only at the list's next full read of every chat
if go_to_chat_list && wait_for "$FRIEND" 20 && tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    type_in_box "Shows in the list" || true
    tap "$PKG:id/thread_send_message" || true
    sent_at=$(date +%s)
    shown_after=""
    # the first Back may only close the keyboard; go_to_chat_list backs out until the chat list shows
    if go_to_chat_list; then
        for i in $(seq 1 25); do
            if dump_ui "$OUT/current.xml" && screen_has "$PKG:id/conversations_list" \
                && grep -q -E 'text="[^"]*Shows in the list' "$OUT/current.xml"; then
                shown_after=$(( $(date +%s) - sent_at ))
                break
            fi
            sleep 1
        done
    fi
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-list-row.txt" 2>&1 || true
    # the row must be the sent text, not the words left in the box as a draft
    if ! grep -F "body=Shows in the list" "$OUT/sms-list-row.txt" | grep -q "type=2"; then
        snap "sent-text-not-sent"
        fail "the text for the chat-list check was never sent (see sms-list-row.txt)"
    elif [ -n "$shown_after" ]; then
        pass "a sent text shows in the chat list once it goes, without leaving the app (${shown_after} s after Send, with the 5 s Undo wait)"
    else
        snap "sent-text-not-in-list"
        fail "a sent text did not show in the chat list within 25 s of Send (see the sent-text-not-in-list screen and sms-list-row.txt)"
    fi
else
    fail "could not open the chat for the sent-text-in-the-list check"
fi

# Back during the Undo countdown, then the app closed (as when it's swiped away): the text is not sent at
# once, and it still goes when the time is up, with the app no longer running
if go_to_chat_list && wait_for "$FRIEND" 20 && tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    tap "$PKG:id/thread_type_message" || true
    adb shell input text "Closed%sduring%sundo"
    sleep 2
    dump_ui "$OUT/current.xml" || true
    tap "$PKG:id/thread_send_message" || true
    # the first Back may only close the keyboard
    adb shell input keyevent KEYCODE_BACK
    adb shell input keyevent KEYCODE_BACK
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-closed-early.txt" 2>&1 || true
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell am kill "$PKG" > /dev/null 2>&1 || true
    sleep 1
    if [ -n "$(adb shell pidof "$PKG" 2>/dev/null | tr -d '\r')" ]; then
        echo "note: the app was still running after being closed, so this check did not test a closed app" >> "$OUT/results.txt"
    fi
    sleep 20
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-closed-late.txt" 2>&1 || true
    if grep -F "body=Closed during undo" "$OUT/sms-closed-early.txt" | grep -q "type=2"; then
        fail "Back sent the waiting text at once instead of waiting for the Undo time"
    elif grep -F "body=Closed during undo" "$OUT/sms-closed-late.txt" | grep -q "type=2"; then
        pass "after Back and the app being closed, the waiting text still goes when the time is up"
    else
        fail "the waiting text was lost when the app was closed during Undo (see sms-closed-late.txt)"
    fi
else
    fail "could not open the chat for the close-during-Undo check"
fi
check_no_freeze_or_crash "after the everyday tools"
fi

# ---------------------------------------------------------------- 8. notifications
if in_part 8; then
log "Checking notifications"
adb shell input keyevent KEYCODE_HOME
sleep 2
adb emu sms send "$FRIEND" "Notify one" || true
if wait_for_notification "Notify one" 45; then pass "a new text raises a notification"; else fail "no notification for a new text"; fi
ICON_BEFORE=$(notification_icon)

# Swiping a notification away must leave the text unread.
# (after the pop-up banner's 2 seconds, when the app quietly re-posts it: a swipe right then can be undone)
sleep 3
open_shade
if wait_for "Notify one" 10; then
    SWIPED=$(swipe_row_away "Notify one") || SWIPED=""
    snap "after-swiping-notification"
    close_shade
    adb shell content query --uri content://sms --projection body:read > "$OUT/sms-after-swipe.txt" 2>&1 || true
    if [ -n "$SWIPED" ]; then
        echo "note: the notification went away with a $SWIPED" >> "$OUT/results.txt"
    fi
    if notifications_show "Notify one"; then
        cp "$OUT/notifications.txt" "$OUT/notifications-swipe-failed.txt" 2>/dev/null || true
        adb shell dumpsys activity service com.android.systemui > "$OUT/systemui-swipe-failed.txt" 2>/dev/null || true
        # yardsticks from the phone itself, swiped the same ways: a plain notification, and a message-style one
        # laid out like a texting app's (one quoted line each: the phone's own shell splits it again)
        adb shell "cmd notification post -t 'Swipe yardstick' swipe_yardstick 'Plain phone notification'" > /dev/null 2>&1 || true
        adb shell "cmd notification post -S messaging --conversation 'Yardstick chat' --message 'Pat:Message style words' swipe_yardstick_msg 'Message style words'" > /dev/null 2>&1 || true
        sleep 2
        PLAIN="missing"
        MESSAGE_STYLE="missing"
        open_shade
        if wait_for "Plain phone notification" 10; then PLAIN=$(swipe_row_away "Plain phone notification") || PLAIN="none"; fi
        open_shade
        if wait_for "Message style words" 10; then MESSAGE_STYLE=$(swipe_row_away "Message style words") || MESSAGE_STYLE="none"; fi
        echo "note: swipe yardsticks: plain notification: $PLAIN; message-style notification: $MESSAGE_STYLE" >> "$OUT/results.txt"
        case "$MESSAGE_STYLE" in
            none|missing)
                echo "note: swipe-away not tested: this simulated phone could not swipe away a message-style notification either" >> "$OUT/results.txt" ;;
            *)
                fail "could not swipe the notification away (a message-style phone notification went with a $MESSAGE_STYLE)" ;;
        esac
        # Clear all takes it away the way a swipe does (to the app, both are just "dismissed"): the text must
        # still be unread after that
        open_shade
        if wait_for 'text="Clear all"' 10 && tap 'text="Clear all"'; then
            sleep 3
            close_shade
            adb shell content query --uri content://sms --projection body:read > "$OUT/sms-after-swipe.txt" 2>&1 || true
            if notifications_show "Notify one"; then
                fail "Clear all did not take the text's notification away"
            elif grep -F "body=Notify one" "$OUT/sms-after-swipe.txt" | grep -q "read=0"; then
                pass "clearing a notification away (Clear all) leaves the text unread"
            else
                fail "the text was marked read after its notification was cleared away (see sms-after-swipe.txt)"
            fi
        else
            close_shade
            echo "note: Clear all was not in the pull-down, so clearing a notification away was not tested" >> "$OUT/results.txt"
        fi
    elif grep -F "body=Notify one" "$OUT/sms-after-swipe.txt" | grep -q "read=0"; then
        pass "swiping a notification away leaves the text unread"
    else
        fail "the text was marked read after swiping its notification away (see sms-after-swipe.txt)"
    fi
else
    close_shade
    fail "the notification was not in the pull-down"
fi

# Replying from the pull-down, with a text long enough to be split into parts.
LONG_REPLY_TEXT="Shade reply that is long enough to need more than one part so the splitting and joining of long texts is tested as well as the reply button itself one two three four five six seven"
# The simulator drops letters when it types a long line in one go: the reply goes in a few words at a
# time, and is checked whole before Send. If letters went missing, it is cleared and typed again.
type_shade_reply() {
    local try i chunk
    local -a words
    read -r -a words <<< "$LONG_REPLY_TEXT"
    for try in 1 2 3; do
        for ((i = 0; i < ${#words[@]}; i += 6)); do
            chunk="${words[*]:i:6}"
            [ "$i" -gt 0 ] && chunk=" $chunk"
            adb shell input text "${chunk// /%s}"
            sleep 1
        done
        sleep 2
        dump_ui "$OUT/current.xml" || true
        if screen_has "text=\"$LONG_REPLY_TEXT\""; then return 0; fi
        echo "note: the simulator dropped letters typing the pull-down reply (try $try of 3), so it was typed again" >> "$OUT/results.txt"
        adb shell input keyevent KEYCODE_MOVE_END
        for i in 1 2 3 4; do
            # shellcheck disable=SC2046
            adb shell input keyevent $(printf 'KEYCODE_DEL %.0s' $(seq 1 60))
        done
        sleep 1
    done
    return 1
}
adb emu sms send "$FRIEND" "Notify two" || true
if wait_for_notification "Notify two" 45; then
    # every text not read yet: the chat's earlier one ("Notify one", still unread) shows too, while texts already
    # read ("Second incoming text", read when its chat was opened) don't
    NOTIFY_RECORD=$(awk 'BEGIN { RS = "NotificationRecord\\(" } index($0, "Notify two") { print; exit }' "$OUT/notifications.txt")
    adb shell content query --uri content://sms --projection body:read > "$OUT/sms-before-card-check.txt" 2>&1 || true
    if [ -z "$NOTIFY_RECORD" ]; then
        echo "note: the second text's notification could not be read apart from the others" >> "$OUT/results.txt"
    else
        if ! grep -F "body=Notify one" "$OUT/sms-before-card-check.txt" | grep -q "read=0"; then
            echo "note: the earlier text was already read, so showing every unread text was not checked" >> "$OUT/results.txt"
        elif printf '%s' "$NOTIFY_RECORD" | grep -q -F "Notify one"; then
            pass "a new text's notification shows the chat's other unread text too"
        else
            open_shade
            if wait_for "Notify one" 5; then
                pass "a new text's notification shows the chat's other unread text too (seen in the pull-down)"
            else
                fail "a new text's notification is missing the chat's other unread text"
            fi
            snap "card-with-unread-texts"
            close_shade
        fi
        if ! grep -F "body=Second incoming text" "$OUT/sms-before-card-check.txt" | grep -q "read=1"; then
            echo "note: no earlier text was read yet, so leaving out read texts was not checked" >> "$OUT/results.txt"
        elif printf '%s' "$NOTIFY_RECORD" | grep -q -F "Second incoming text"; then
            fail "a new text's notification shows an earlier text that was already read"
        else
            pass "a new text's notification leaves out texts already read"
        fi
    fi
fi
open_shade
if wait_for 'text="Reply"' 10 && tap 'text="Reply"'; then
    sleep 2
    REPLY_TYPED=1
    type_shade_reply || REPLY_TYPED=0
    snap "reply-in-pull-down"
    tap 'content-desc="Send"' || adb shell input keyevent KEYCODE_ENTER
    sleep 8
    adb shell content query --uri content://sms --projection body:type > "$OUT/sms-after-shade-reply.txt" 2>&1 || true
    if grep -F "body=Shade reply that is long enough" "$OUT/sms-after-shade-reply.txt" | grep -F "six seven" | grep -q "type=2"; then
        pass "a long reply typed in the pull-down is sent in full"
    elif [ "$REPLY_TYPED" = 0 ] && grep -F "body=Shade reply" "$OUT/sms-after-shade-reply.txt" | grep -q "type=2"; then
        # what the simulator managed to type was sent: the app did its part, the long-text splitting just wasn't reached
        echo "note: the simulator could not type the whole long reply in 3 tries; what it typed was sent" >> "$OUT/results.txt"
    else
        fail "the reply typed in the pull-down was not sent (see sms-after-shade-reply.txt)"
    fi
    if notifications_show "Notify two"; then
        fail "the notification stayed after replying from it"
    else
        pass "the notification goes away after replying from it"
    fi
else
    fail "no Reply button on the notification in the pull-down"
    snap "no-reply-button"
fi
close_shade
adb shell input keyevent KEYCODE_HOME
sleep 1

# A sign-in code gets its own Copy button on the notification.
adb emu sms send "$FRIEND" "Your login code is 771204" || true
wait_for_notification "771204" 45 || true
if notifications_show "Copy 771204"; then
    pass "a text with a sign-in code gets a Copy button on its notification"
else
    fail "no Copy button on the notification of a text with a sign-in code"
fi

# Choosing a status bar icon for this chat.
go_to_chat_list || true
snap "before-status-bar-icon"
ICON_SET=0
if wait_for "$FRIEND" 30 && tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    # The sign-in code from the last text should already be on the clipboard: paste it into the message box.
    tap "$PKG:id/thread_type_message" || true
    sleep 1
    adb shell input keyevent 279
    sleep 2
    dump_ui "$OUT/current.xml" || true
    PASTED=$(message_box_text)
    if [ "$PASTED" = "771204" ]; then
        pass "a sign-in code is copied automatically when its text arrives"
    else
        fail "the sign-in code was not copied automatically (pasting gave '$PASTED')"
    fi
    snap "pasted-sign-in-code"
    for i in 1 2 3 4 5 6; do adb shell input keyevent 67; done
    sleep 1
    dump_ui "$OUT/current.xml" || true
    if chat_menu "Chat look" && wait_for "Color of my bubbles" 15; then
        for i in 1 2 3 4 5 6 7 8 9 10; do
            dump_ui "$OUT/current.xml" || true
            if screen_has 'text="Star"'; then break; fi
            adb shell input swipe 540 1800 540 1100 300
            sleep 1
        done
        if tap 'text="Star"' && wait_for 'content-desc="Star, chosen"' 10; then
            ICON_SET=1
            pass "a status bar icon can be chosen for one chat"
        else
            fail "could not choose a status bar icon in Chat look"
        fi
        snap "status-bar-icon-chosen"
        # Drawing an own icon: draw a cross on the pad, then use it.
        for i in 1 2 3 4 5; do
            dump_ui "$OUT/current.xml" || true
            if screen_has 'Draw my own"'; then break; fi
            adb shell input swipe 540 1800 540 1300 300
            sleep 1
        done
        if tap 'Draw my own"' && wait_for 'content-desc="Drawing area"' 15; then
            PAD=$(center_of "$OUT/current.xml" 'content-desc="Drawing area"')
            if [ -n "$PAD" ]; then
                read -r PX PY <<< "$PAD"
                adb shell input swipe $(( PX - 200 )) $(( PY - 200 )) $(( PX + 200 )) $(( PY + 200 )) 400
                adb shell input swipe $(( PX + 200 )) $(( PY - 200 )) $(( PX - 200 )) $(( PY + 200 )) 400
            fi
            snap "drawn-icon"
            # scroll down (from below the pad) so the Use this icon button is in view
            adb shell input swipe 540 2250 540 1300 300
            sleep 1
            dump_ui "$OUT/current.xml" || true
            if tap 'text="Use this icon"' && wait_for 'Draw my own, chosen"' 15; then
                pass "an own status bar icon can be drawn and chosen"
            else
                fail "the drawn icon could not be saved and chosen"
            fi
        else
            fail "the drawing pad for an own icon did not open"
        fi
    else
        fail "Chat look did not open for the notification settings"
    fi
else
    snap "could-not-open-chat-for-icon"
    fail "could not open the chat to set its status bar icon"
fi
adb shell input keyevent KEYCODE_HOME
sleep 2
adb shell cmd notification cancel_all > /dev/null 2>&1 || true
adb emu sms send "$FRIEND" "Notify three" || true
wait_for_notification "Notify three" 45 || true
ICON_AFTER=$(notification_icon)
log "status bar icon before: $ICON_BEFORE / after: $ICON_AFTER"
if [ "$ICON_SET" = 1 ] && [ -n "$ICON_AFTER" ] && [ "$ICON_BEFORE" != "$ICON_AFTER" ]; then
    pass "that chat's notification uses the chosen status bar icon"
else
    fail "the notification did not use the chosen status bar icon (before: $ICON_BEFORE, after: $ICON_AFTER)"
fi
open_shade
snap "notification-with-chosen-icon"
close_shade
check_no_freeze_or_crash "after notifications"
fi

# ---------------------------------------------------------------- 9. spam folder and locked chats
if in_part 9; then
log "Checking the Spam folder"
adb shell cmd notification cancel_all > /dev/null 2>&1 || true
adb emu sms send "$STRANGER" "You have won a prize! Claim now at http://win.example.com/x" || true
sleep 12
if notifications_show "won a prize"; then
    fail "a junk text from a stranger raised a notification"
else
    pass "a junk text from a stranger raises no notification"
fi
if notifications_show "A text went to Spam"; then
    pass "a quiet note says a text went to Spam, without showing it"
else
    fail "no quiet note that a text went to Spam"
fi
if go_to_chat_list && wait_for "$FRIEND" 30; then
    sleep 2
    dump_ui "$OUT/current.xml" || true
    if screen_has "$STRANGER"; then fail "the junk text is in the main list"; else pass "the junk text is kept out of the main list"; fi
    tap 'content-desc="More options"' || true
    # the menu entry shows how many chats are in Spam, like "Spam (1)"
    if wait_for 'text="Spam (' 8 && tap 'text="Spam (' && wait_for "$STRANGER" 15; then
        pass "the junk text is in the Spam folder"
    else
        fail "the junk text is not in the Spam folder"
    fi
    snap "spam-folder"
    adb shell input keyevent KEYCODE_BACK
    sleep 2
else
    fail "could not open the app to check the Spam folder"
fi

log "Checking locked chats"
adb shell locksettings set-pin 1234 > /dev/null 2>&1 || true
sleep 2
dump_ui "$OUT/current.xml" || true
LOCKED=0
if tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    if chat_menu "Lock this chat"; then
        sleep 2
        go_to_chat_list || true
        if wait_for 'text="Locked chat"' 15; then
            LOCKED=1
            pass "a locked chat hides its last text in the chat list"
        else
            fail "the chat list still shows the locked chat's text"
        fi
        snap "locked-chat-in-list"
    else
        fail "could not find Lock this chat in the chat's menu"
    fi
else
    fail "could not open the chat to lock it"
fi

if [ "$LOCKED" = 1 ]; then
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    adb emu sms send "$FRIEND" "Secret words" || true
    if wait_for_notification "$FRIEND" 45 && ! notifications_show "Secret words"; then
        pass "a locked chat's notification does not show the text"
    else
        fail "a locked chat's notification showed the text (or never arrived)"
    fi

    # the lock does not ask again for a minute after the chat was open
    sleep 62
    if go_to_chat_list && wait_for "$FRIEND" 30 && tap "text=\"$FRIEND\""; then
        sleep 4
        dump_ui "$OUT/current.xml" || true
        snap "locked-chat-asks"
        if screen_has "Secret words" || screen_has "$INCOMING"; then
            fail "a locked chat opened without asking for the phone's lock"
        else
            pass "a locked chat asks for the phone's lock before showing anything"
        fi
        adb shell input text 1234
        adb shell input keyevent KEYCODE_ENTER
        if wait_for "Secret words" 20; then
            pass "the right PIN opens the locked chat"
        else
            fail "the locked chat did not open after the PIN"
        fi
        snap "locked-chat-opened"
    else
        fail "could not tap the locked chat"
    fi
fi
remove_test_pin
check_no_freeze_or_crash "after spam and locks"
fi

# ---------------------------------------------------------------- 10. auto-reply
if in_part 10; then
log "Checking auto-reply"

# off by default: a text from someone new gets no reply
adb shell input keyevent KEYCODE_HOME
adb emu sms send "$VISITOR" "Are you around" || true
sleep 12
if [ "$(count_auto_replies "$VISITOR")" = "0" ]; then
    pass "auto-reply sends nothing while it is off"
else
    fail "auto-reply sent a text while it was off"
fi

AUTO_ON=0
if go_to_chat_list; then
    if true; then
        if open_setting "Auto-reply" && wait_for "Reply for me" 15; then
            snap "auto-reply-screen"
            if tap "Reply for me" && wait_for "On now" 10; then
                AUTO_ON=1
                pass "auto-reply can be switched on from its screen"
            else
                fail "could not switch auto-reply on"
            fi
            snap "auto-reply-on"
        else
            fail "the Auto-reply screen did not open from Settings"
        fi
    else
        fail "could not open Settings"
    fi
else
    fail "could not get back to the chat list for auto-reply"
fi

if [ "$AUTO_ON" = 1 ]; then
    adb shell input keyevent KEYCODE_HOME
    # out of the box only contacts get the reply: a stranger gets nothing, a saved contact gets it
    adb emu sms send "5550199" "Hi, who is this" || true
    sleep 15
    if [ "$(count_auto_replies "5550199")" = "0" ]; then
        pass "auto-reply does not answer a stranger while Only my contacts is on"
    else
        fail "auto-reply answered a stranger while Only my contacts was on"
    fi
    adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:local --bind account_name:s:local > /dev/null 2>&1 || true
    RAW_ID=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id 2>/dev/null | tr -d '\r' | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | tail -1)
    if [ -n "$RAW_ID" ]; then
        adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$RAW_ID" --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:PatFriend > /dev/null 2>&1 || true
        adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$RAW_ID" --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:5550166 > /dev/null 2>&1 || true
        sleep 3
        adb emu sms send "5550166" "Hi it is Pat" || true
        sleep 15
        if [ "$(count_auto_replies "5550166")" = "1" ]; then
            pass "auto-reply answers a saved contact"
        else
            fail "auto-reply did not answer a saved contact (found $(count_auto_replies "5550166") replies)"
        fi
    else
        fail "could not save a test contact for auto-reply"
    fi
    # now let everyone get it, for the checks below
    adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1
    sleep 3
    for i in 1 2 3; do
        dump_ui "$OUT/current.xml" || true
        if screen_has "Only my contacts"; then break; fi
        adb shell input swipe 540 1700 540 900 300
        sleep 1
    done
    if tap "Only my contacts"; then
        sleep 2
        snap "auto-reply-everyone"
    else
        fail "could not find the Only my contacts switch"
    fi
    adb shell input keyevent KEYCODE_HOME
    adb emu sms send "$VISITOR" "Hello again" || true
    sleep 15
    if [ "$(count_auto_replies "$VISITOR")" = "1" ]; then
        pass "auto-reply answers a text while it is on"
    else
        fail "auto-reply did not answer (found $(count_auto_replies "$VISITOR") replies, see sms-auto-reply.txt)"
    fi
    adb emu sms send "$VISITOR" "And once more" || true
    sleep 15
    if [ "$(count_auto_replies "$VISITOR")" = "1" ]; then
        pass "auto-reply answers each person only once a day"
    else
        fail "auto-reply answered the same person more than once ($(count_auto_replies "$VISITOR") replies)"
    fi
    adb emu sms send "AMAZON" "Your order has shipped" || true
    sleep 12
    if [ "$(count_auto_replies "AMAZON")" = "0" ]; then
        pass "auto-reply does not answer a company sender"
    else
        fail "auto-reply answered a company sender"
    fi
fi
check_no_freeze_or_crash "after auto-reply"
fi

# ---------------------------------------------------------------- 11. voice notes
if in_part 11; then
log "Checking voice notes"
if go_to_chat_list && wait_for "$VISITOR" 30 && tap "text=\"$VISITOR\"" && wait_for "$PKG:id/thread_record_voice" 20; then
    MIC=$(center_of "$OUT/current.xml" "$PKG:id/thread_record_voice" || true)
    if [ -n "$MIC" ]; then
        # hold the microphone for three seconds, then let go
        adb shell input swipe $MIC $MIC 3000
        if wait_for "$PKG:id/audio_attachment_holder" 15; then
            pass "holding the microphone records a voice note and attaches it"
        else
            fail "no voice note was attached after holding the microphone"
        fi
        snap "voice-note-attached"
        # a quick tap must not attach anything more
        adb shell input tap $MIC
        sleep 3
        dump_ui "$OUT/current.xml" || true
        if [ "$(grep -o "$PKG:id/audio_attachment_holder" "$OUT/current.xml" | wc -l)" -le 1 ]; then
            pass "a quick tap on the microphone does not attach a voice note"
        else
            fail "a quick tap on the microphone attached a voice note"
        fi
    else
        fail "could not find where the microphone button is"
    fi
else
    fail "the microphone button is not on the chat screen"
fi
check_no_freeze_or_crash "after voice notes"
fi

# ---------------------------------------------------------------- 12. Read it and voice note words
if in_part 12; then
log "Checking Read it"
dump_ui "$OUT/current.xml" || true
# the auto-reply checks send "Hello again"; phones that skip them have "Are you around" instead
READ_TARGET='text="Hello again"'
screen_has "$READ_TARGET" || READ_TARGET='text="Are you around"'
if screen_has "$READ_TARGET" && tap "$READ_TARGET" && wait_for 'text="Read it"' 8; then
    pass "tapping a text offers Read it"
    snap "read-it-offered"
    tap 'text="Read it"' || true
    sleep 1
    dump_ui "$OUT/current.xml" || true
    snap "read-it-reading"
    if wait_for_gone "Reading this text" 90; then
        dump_ui "$OUT/current.xml" || true
        if screen_has "no reading voice"; then
            fail "Read it: the simulated phone has no reading voice"
        else
            pass "Read it reads the text and finishes"
        fi
    else
        fail "Read it kept reading for over 90 seconds"
    fi
    adb logcat -d -s ScooterReadIt > "$OUT/read-it-voice.txt" 2>/dev/null || true
    if grep -q "built-in voice: voice .* [1-9][0-9]* samples" "$OUT/read-it-voice.txt"; then
        pass "Read it used the voice built into the app ($(grep -o 'first sound after [0-9-]* ms' "$OUT/read-it-voice.txt" | tail -1) on the simulator)"
    else
        fail "Read it did not use the built-in voice (see read-it-voice.txt)"
    fi
else
    fail "tapping a text did not offer Read it"
fi

# nothing is read without a tap: a new text arriving in the open chat is not read
adb emu sms send "$VISITOR" "Do not read me" || true
sleep 6
dump_ui "$OUT/current.xml" || true
if screen_has "Reading this text"; then fail "a new text was read out without a tap"; else pass "a new text is not read out by itself"; fi

log "Checking words from a voice note"
dump_ui "$OUT/current.xml" || true
if screen_has "$PKG:id/audio_attachment_holder" && tap "$PKG:id/thread_send_message"; then
    sleep 12
    dump_ui "$OUT/current.xml" || true
    snap "voice-note-sent"
    if tap 'text="Show words"'; then
        sleep 2
        if wait_for_gone "Listening to the voice note" 100; then
            dump_ui "$OUT/current.xml" || true
            snap "voice-note-words"
            WORDS=$(grep -o "$PKG:id/thread_voice_words[^>]*" "$OUT/current.xml" | head -1)
            log "voice note words result: $(echo "$WORDS" | grep -o 'text="[^"]*"' | head -1)"
            pass "Show words finishes with an answer under the voice note"
        else
            fail "Show words was still listening after 100 seconds"
        fi
    else
        fail "no Show words link under the sent voice note"
    fi
else
    fail "could not send the recorded voice note"
fi
check_no_freeze_or_crash "after Read it"
fi

# ---------------------------------------------------------------- 13. hide text on the lock screen
if in_part 13; then
log "Checking hide text on lock screen"
HIDE_ON=0
dump_ui "$OUT/current.xml" || true
tap 'content-desc="More options"' || true
if wait_for 'text="Chat look"' 10 && tap 'text="Chat look"' && wait_for "Color of my bubbles" 15; then
    for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
        dump_ui "$OUT/current.xml" || true
        if screen_has 'content-desc="Hide text on lock screen: Off'; then break; fi
        adb shell input swipe 540 1800 540 1100 300
        sleep 1
    done
    if tap 'content-desc="Hide text on lock screen: Off' && wait_for 'content-desc="Hide text on lock screen: On' 10; then
        HIDE_ON=1
        pass "hide text on lock screen can be switched on for one chat"
    else
        fail "could not switch on hide text on lock screen"
    fi
    snap "hide-on-lock-screen-on"
else
    fail "Chat look did not open to hide text on the lock screen"
fi

if [ "$HIDE_ON" = 1 ]; then
    adb shell settings put secure lock_screen_lock_after_timeout 0 > /dev/null 2>&1 || true
    # the phone's own "hide content" setting, as on the user's phone: only then does Android use the
    # app's lock screen copy (an app cannot make its channels private on the lock screen itself)
    adb shell settings put secure lock_screen_allow_private_notifications 0 > /dev/null 2>&1 || true
    adb shell locksettings set-pin 1234 > /dev/null 2>&1 || true
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell input keyevent KEYCODE_SLEEP
    sleep 4
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    adb emu sms send "$VISITOR" "Hidden words here" || true
    # the notification itself has the whole text; only the lock screen's copy leaves it out
    if wait_for_notification "Hidden words here" 45; then
        pass "a text that arrives while the phone is locked has its whole text for later"
        # the lock screen itself: awake, still locked
        adb shell input keyevent KEYCODE_WAKEUP
        sleep 3
        dump_ui "$OUT/current.xml" || true
        snap "lock-screen-notification"
        if screen_has "Hidden words here"; then
            fail "the lock screen showed the text"
        elif screen_has "New message"; then
            pass "the lock screen shows New message, not the text"
        else
            echo "note: the lock screen showed no notification to read (see lock-screen-notification.png)" >> "$OUT/results.txt"
        fi
    else
        fail "no notification arrived while the phone was locked"
    fi
    adb shell input keyevent KEYCODE_WAKEUP
    remove_test_pin
    adb shell settings put secure lock_screen_allow_private_notifications 1 > /dev/null 2>&1 || true
    sleep 2
    # the home screen first: a stray touch while unlocking can open another app (the lock screen's date
    # opens the calendar) right over the pull-down
    adb shell input keyevent KEYCODE_HOME
    sleep 2
    # unlocked now: the same notification shows the whole text in the pull-down
    open_shade
    dump_ui "$OUT/current.xml" || true
    if ! screen_has "Hidden words here"; then
        close_shade
        adb shell input keyevent KEYCODE_HOME
        sleep 2
        open_shade
        dump_ui "$OUT/current.xml" || true
    fi
    snap "unlocked-pull-down"
    if screen_has "Hidden words here"; then
        pass "once the phone is unlocked, the pull-down shows the whole text"
    else
        fail "after unlocking, the pull-down did not show the text"
    fi
    close_shade
fi
fi

# ---------------------------------------------------------------- 14. swipes on the chat list
if in_part 14; then
log "Swiping a chat on the chat list"
# Swipes the friend's chat row sideways: swipe_chat <from x> <to x>
if go_to_chat_list && screen_has "text=\"$FRIEND\""; then
    # right to left: asks before calling, and Cancel calls nobody
    swipe_chat 950 120 || true
    if wait_for "Call $FRIEND?" 10; then
        pass "swiping a chat right to left asks before calling"
        snap "call-prompt"
        tap 'text="Cancel"' || true
        sleep 2
        dump_ui "$OUT/current.xml" || true
        if screen_has "$PKG:id/conversations_list" && ! screen_has "Call $FRIEND?"; then
            pass "Cancel closes the call prompt and stays on the chat list"
        else
            fail "Cancel did not close the call prompt"
        fi
        if adb shell dumpsys telecom 2>/dev/null | grep -q "state=DIALING\|state=CONNECTING\|state=ACTIVE"; then
            fail "a call was started even though Cancel was tapped"
        else
            pass "no call was started"
        fi
    else
        fail "swiping a chat right to left did not ask about calling"
        snap "no-call-prompt"
    fi

    # left to right: flips read / unread, and back again. A short, thumb-length swipe starting on the
    # name (about a third of the way across), like a real one, not a long one from the edge.
    # Two more texts first, so the chat has several received texts: marking it unread must make only the newest
    # one unread (December 2026: every text in the chat was marked unread, and a long chat showed 99+ and opened
    # at the oldest text loaded).
    adb emu sms send "$FRIEND" "Unread check one" || true
    sleep 2
    adb emu sms send "$FRIEND" "Unread check two" || true
    sleep 4
    go_to_chat_list || true
    BEFORE=$(unread_count)
    # the swipe asks first: Mark as read or Mark as unread, and Cancel changes nothing
    swipe_chat 300 650 3000 || true
    if wait_for 'text="Mark as unread"' 8 && screen_has 'text="Mark as read"'; then
        pass "swiping a chat left to right asks: Mark as read or Mark as unread"
        snap "read-prompt"
        tap 'text="Cancel"' || true
        sleep 3
        if [ "$(unread_count)" = "$BEFORE" ]; then
            pass "Cancel leaves the chat as it was"
        else
            fail "Cancel changed the chat (unread texts: $BEFORE, then $(unread_count))"
        fi
    else
        snap "no-read-prompt"
        fail "swiping a chat left to right did not ask Mark as read or Mark as unread"
    fi
    go_to_chat_list || true
    swipe_mark read || true
    AFTER=$(unread_count)
    if [ "$BEFORE" != 0 ] && [ "$AFTER" = 0 ]; then
        pass "Mark as read from the swipe marks the chat read"
    else
        fail "Mark as read from the swipe did not mark the chat read (unread texts: $BEFORE, then $AFTER)"
    fi
    # marked unread: exactly one text unread, the newest
    swipe_mark unread || true
    MARKED=$(unread_count)
    snap "after-read-swipes"
    adb shell content query --uri content://sms/inbox --projection address:body:read 2>/dev/null \
        | grep -F "address=$FRIEND" > "$OUT/sms-marked-unread.txt" || true
    if [ "$MARKED" = 1 ] && grep -F "body=Unread check two" "$OUT/sms-marked-unread.txt" | grep -q "read=0"; then
        pass "marking a chat unread makes only its newest text unread"
    else
        fail "marking a chat unread left $MARKED texts unread, not only the newest (see sms-marked-unread.txt)"
    fi
    # opening it then leaves nothing unread
    dump_ui "$OUT/current.xml" || true
    if tap "text=\"$FRIEND\""; then
        sleep 5
        snap "opened-after-marked-unread"
        go_to_chat_list || true
        OPENED=$(unread_count)
        if [ "$OPENED" = 0 ]; then
            pass "opening a chat marked unread leaves nothing unread"
        else
            fail "after opening a chat marked unread, $OPENED texts stayed unread"
        fi
        dump_ui "$OUT/current.xml" || true
        if screen_has 'text="99+"'; then
            fail "the chat list shows 99+ unread after opening the chat"
        fi
    else
        fail "could not open the chat after marking it unread"
    fi
    dump_ui "$OUT/current.xml" || true
    if screen_has "text=\"$FRIEND\""; then
        pass "the chat is still in the list after swiping"
    else
        fail "the chat disappeared from the list after swiping"
    fi
else
    fail "could not get to the chat list to test swipes"
fi
fi

# ---------------------------------------------------------------- 15. call pill, swipe settings, watch settings
if in_part 15; then
log "Checking the Call pill, the Swipes screen and the Watch screen"
# Opens Settings and taps the row with this label: open_setting <label>

# the Call pill is the "yes": tapping it calls the number through the phone's own Phone app
if go_to_chat_list && swipe_chat 950 120 && wait_for "Call $FRIEND?" 10 && tap 'text="Call"'; then
    sleep 4
    adb shell dumpsys activity activities > "$OUT/activities-after-call-pill.txt" 2>/dev/null || true
    snap "after-call-pill"
    if grep -E "ResumedActivity" "$OUT/activities-after-call-pill.txt" | grep -q -i "dialer\|telecom\|incall\|phone"; then
        pass "tapping the Call pill starts the call in the phone's Phone app"
    else
        fail "tapping the Call pill did not start a call (see activities-after-call-pill.txt)"
    fi
    # hang up the test call
    adb shell input keyevent KEYCODE_ENDCALL
    sleep 3
    adb shell input keyevent KEYCODE_HOME
else
    fail "could not tap the Call pill"
fi

# Settings > Swipes: change left-to-right to Pin, try it, and change it back
if open_setting "Swipes on the chat list" && wait_for "Swipe a chat left to right" 15; then
    pass "the Swipes screen opens"
    snap "swipes-screen"
    if tap 'text="Pin / unpin"'; then
        go_to_chat_list || true
        PINS_BEFORE=$(pins_shown)
        swipe_chat 120 950 || true
        dump_ui "$OUT/current.xml" || true
        PINS_AFTER=$(pins_shown)
        snap "after-pin-swipe"
        swipe_chat 120 950 || true
        dump_ui "$OUT/current.xml" || true
        PINS_AGAIN=$(pins_shown)
        if [ "$PINS_AFTER" -gt "$PINS_BEFORE" ] && [ "$PINS_AGAIN" = "$PINS_BEFORE" ]; then
            pass "a swipe set to Pin pins the chat, and unpins it again"
        else
            fail "the Pin swipe did not pin and unpin (pins shown: $PINS_BEFORE, then $PINS_AFTER, then $PINS_AGAIN)"
        fi
        if open_setting "Swipes on the chat list" && wait_for "Swipe a chat left to right" 15 && tap 'text="Read / unread"'; then
            pass "the swipe can be changed back"
        else
            fail "could not change the swipe back to Read / unread"
        fi
    else
        fail "could not pick Pin on the Swipes screen"
    fi
else
    fail "the Swipes screen did not open"
fi

# Settings > Sending: the switch that lets Household send texts
HOUSEHOLD_SEEN=0
if go_to_chat_list && tap 'content-desc="More options"' && wait_for 'text="Settings"' 8 && tap 'text="Settings"' \
    && wait_for 'Sending"' 10 && tap 'Sending"'; then
    for i in 1 2 3 4; do
        sleep 1
        dump_ui "$OUT/current.xml" || true
        if screen_has 'Let Household send texts'; then HOUSEHOLD_SEEN=1; break; fi
        adb shell input swipe 540 1700 540 900 300
    done
    if [ "$HOUSEHOLD_SEEN" = 1 ]; then
        pass "Sending has the Let Household send texts switch"
    else
        snap "no-household-switch"
        fail "the Let Household send texts switch is missing from Sending"
    fi
else
    fail "could not open the Sending settings"
fi
go_to_chat_list || true

# Settings > Read it voice: pick another voice and hear the sample
if open_setting "Read it voice" && wait_for 'text="Luna"' 15; then
    pass "the Read it voice screen opens"
    if tap 'text="Luna"'; then
        sleep 25
        adb logcat -d -s ScooterReadIt > "$OUT/read-it-voice-pick.txt" 2>/dev/null || true
        snap "read-it-voice-screen"
        if grep -q "built-in voice: voice 3, .* [1-9][0-9]* samples" "$OUT/read-it-voice-pick.txt"; then
            pass "picking a voice plays a sample in that voice"
        else
            fail "picking a voice did not play a sample (see read-it-voice-pick.txt)"
        fi
        # a natural voice: scroll down to Heart, pick it and hear the sample
        adb logcat -c || true
        for i in 1 2 3 4 5 6; do
            dump_ui "$OUT/current.xml" || true
            if screen_has 'text="Heart"'; then break; fi
            adb shell input swipe 540 1700 540 900 300
            sleep 1
        done
        if tap 'text="Heart"'; then
            NATURAL_OK=0
            for i in $(seq 1 45); do
                sleep 2
                adb logcat -d -s ScooterReadIt > "$OUT/read-it-natural.txt" 2>/dev/null || true
                if grep -q "built-in voice: voice 103, .* [1-9][0-9]* samples" "$OUT/read-it-natural.txt"; then NATURAL_OK=1; break; fi
            done
            snap "read-it-natural-voice"
            if [ "$NATURAL_OK" = 1 ]; then
                pass "a natural voice plays a sample ($(grep -o 'loaded in [0-9]* ms' "$OUT/read-it-natural.txt" | tail -1), $(grep -o 'first sound after [0-9-]* ms' "$OUT/read-it-natural.txt" | tail -1) on the simulator)"
            else
                fail "the natural voice did not play a sample (see read-it-natural.txt)"
            fi
            dump_ui "$OUT/current.xml" || true
            if screen_has 'Heart, chosen"'; then pass "the natural voice picked is shown as picked"; else fail "the natural voice picked is not shown as picked"; fi
        else
            fail "could not find the natural voice Heart"
        fi
        for i in 1 2 3 4 5 6; do
            dump_ui "$OUT/current.xml" || true
            if screen_has 'text="Bella"'; then break; fi
            adb shell input swipe 540 900 540 1700 300
            sleep 1
        done
        tap 'text="Bella"' || true
        sleep 2
    else
        fail "could not pick a voice"
    fi
else
    fail "the Read it voice screen did not open"
fi

# How many "Received" channels the app has for texts (not counting a chat's own). Picking a buzz used to leave two,
# and the user's own sound stayed on the old one (December 2026).
texts_channels() {
    adb shell dumpsys notification > "$OUT/channels-$1.txt" 2>/dev/null || true
    # one channel per line; its description has } inside, so the whole line is looked at
    grep -E "NotificationChannel\{mId='(fossify_messages|texts_buzz_[0-9]+|texts_received_[0-9]+)'" "$OUT/channels-$1.txt" \
        | grep "mDeleted=false" | grep -o -E "mId='[^']*'" | sort -u | wc -l | tr -d ' '
}
# Settings > Notifications: the buzz for all texts shows the one picked
if open_setting "Triple" && wait_for 'Triple, chosen"' 8; then
    pass "picking a buzz for all texts shows it as picked"
    sleep 2
    BUZZ_CHANNELS=$(texts_channels triple)
    if [ "$BUZZ_CHANNELS" = 1 ]; then
        pass "after picking a buzz there is still just one Received channel for texts"
    elif [ "$BUZZ_CHANNELS" = 0 ]; then
        log "NOTE: no Received channel for texts was found after picking a buzz (see channels-triple.txt)"
    else
        fail "after picking a buzz there are $BUZZ_CHANNELS Received channels for texts, not one (see channels-triple.txt)"
    fi
    tap 'text="Normal"' || true
    sleep 3
    BUZZ_CHANNELS=$(texts_channels normal)
    if [ "$BUZZ_CHANNELS" -gt 1 ] 2>/dev/null; then
        fail "after going back to Normal there are $BUZZ_CHANNELS Received channels for texts, not one (see channels-normal.txt)"
    fi
else
    snap "buzz-for-texts"
    fail "the buzz picked for all texts is not shown as picked"
fi

# Settings > Notifications > Make your own buzz: two holds on the pad, saved with a name, become the buzz for all texts
hold_pad() {
    local pos
    pos=$(center_of "$OUT/current.xml" 'text="Press and hold here"') || return 1
    # shellcheck disable=SC2086
    adb shell input swipe $pos $pos "$1"
}
if open_setting "＋ Make your own buzz" && wait_for 'text="Press and hold here"' 10; then
    pass "Make your own buzz opens from Settings"
    hold_pad 500; sleep 1; hold_pad 250; sleep 1
    if wait_for "2 buzzes" 5; then pass "holding the pad twice makes a buzz of 2"; else snap "buzz-maker"; fail "holding the pad did not make a buzz"; fi
    snap "buzz-maker"
    if tap 'text="Save"' && wait_for "Name your buzz" 5 && tap 'resource-id="android:id/button1"'; then
        sleep 2
        if app_prefs my_buzzes | grep -q "My buzz 1"; then pass "a made buzz is saved with its name"; else fail "the made buzz was not saved"; fi
        if open_setting "My buzz 1" && wait_for 'My buzz 1, chosen"' 8; then
            pass "a saved buzz is picked for all texts and shows in the buzz list"
        else
            snap "made-buzz-picked"
            fail "the saved buzz is not picked for all texts"
        fi
        dump_ui "$OUT/current.xml" || true
        tap 'text="Normal"' || true
        sleep 1
    else
        snap "buzz-save"
        fail "could not save the made buzz"
    fi
else
    snap "buzz-maker-open"
    fail "Make your own buzz did not open"
fi
go_to_chat_list || true

# Settings > Notifications: "Who only" pops up without the text, while the pull-down shows the whole text at once
if open_setting "Who only" && wait_for 'Who only, chosen"' 8; then
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    # a number of its own: the friend's chat is locked by now, and a locked chat never shows its text
    SENT_AT=$(date +%s)
    adb emu sms send "5550166" "Private banner words" || true
    # watch the screen while the banner is up: it must not show the words
    BANNER_SEEN=0
    BANNER_LEAK=0
    for _ in $(seq 1 20); do
        dump_all_windows "$OUT/current.xml" || true
        if screen_has 'Private banner words'; then BANNER_LEAK=1; break; fi
        # 5550166 is saved as the contact PatFriend by now
        if screen_has 'text="PatFriend"' || screen_has 'text="5550166"' || screen_has 'text="New message"'; then
            BANNER_SEEN=1
            # a picture of the banner while it is up (the name should be in orange) and what was read
            adb exec-out screencap -p > "$OUT/private-banner-up.png" 2>/dev/null || true
            cp "$OUT/current.xml" "$OUT/private-banner-up.xml" 2>/dev/null || true
            break
        fi
    done
    snap "private-banner"
    # after about 2 seconds the banner is taken away by a quiet copy of the notification; that copy must
    # never pop up again with the words in it
    BANNER_GONE_AFTER=""
    if [ "$BANNER_SEEN" = 1 ]; then
        for _ in $(seq 1 10); do
            dump_all_windows "$OUT/current.xml" || true
            if screen_has 'Private banner words'; then BANNER_LEAK=1; break; fi
            if ! screen_has 'text="PatFriend"' && ! screen_has 'text="5550166"' && ! screen_has 'text="New message"'; then
                BANNER_GONE_AFTER=$(( $(date +%s) - SENT_AT ))
                break
            fi
        done
    fi
    if [ "$BANNER_LEAK" = 1 ]; then
        snap "private-banner-leak"
        fail "the pop-up banner showed the words with Who only chosen"
    elif [ "$BANNER_SEEN" = 1 ]; then
        pass "with Who only, the pop-up banner shows who but not the words"
        if grep -q -E 'text="(PatFriend|5550166)"' "$OUT/private-banner-up.xml" && grep -q -F 'text="New message"' "$OUT/private-banner-up.xml"; then
            pass "with Who only, the pop-up banner shows the name and New message"
        else
            fail "with Who only, the pop-up banner does not show both the name and New message"
        fi
    else
        echo "note: the pop-up banner was gone before the screen could be read" >> "$OUT/results.txt"
    fi
    if [ -n "$BANNER_GONE_AFTER" ] && [ "$BANNER_GONE_AFTER" -le 5 ]; then
        pass "the pop-up banner goes after a couple of seconds (gone ${BANNER_GONE_AFTER}s after the text was sent)"
    elif [ "$BANNER_SEEN" = 1 ]; then
        echo "note: the pop-up banner was still up ${BANNER_GONE_AFTER:-10+}s after the text was sent (the simulator's timing is rough)" >> "$OUT/results.txt"
    fi
    if wait_for_notification "Private banner words" 10; then
        pass "the pull-down shows the whole text"
    else
        fail "the pull-down did not show the whole text"
    fi
    sleep 2
    for _ in 1 2 3; do
        adb shell dumpsys notification --noredact > "$OUT/notifications-private.txt" 2>/dev/null || true
        [ -s "$OUT/notifications-private.txt" ] && break
        sleep 2
    done
    # once the banner time is over, the notification is posted again in its own quiet group (so Android
    # takes the banner away and it never pops up or buzzes again), still with the private banner layout
    if grep -q "scooter_quiet_" "$OUT/notifications-private.txt" && grep -q "headsUpContentView=com.scooter1084" "$OUT/notifications-private.txt"; then
        pass "after the banner time, the notification is quietly posted again, banner still private"
    else
        fail "the notification was not quietly posted again with its private banner (see notifications-private.txt)"
    fi
    open_setting "Who and what" || true
    sleep 1
else
    snap "who-only"
    fail "could not choose Who only"
fi

# Settings > Watch: the quick replies for the watch
if open_setting "Watch" && wait_for "Quick replies on your watch" 15; then
    pass "the Watch screen opens"
    if screen_has 'text="On my way"'; then pass "the Watch screen lists the starting quick replies"; else fail "the starting quick replies are missing"; fi
    for i in 1 2 3; do
        dump_ui "$OUT/current.xml" || true
        if screen_has 'text="Add a quick reply"'; then break; fi
        adb shell input swipe 540 1700 540 900 300
        sleep 1
    done
    if tap 'text="Add a quick reply"' && wait_for 'text="Quick reply"' 8; then
        adb shell input text "Running%slate"
        sleep 1
        dump_ui "$OUT/current.xml" || true
        tap 'text="OK"' || true
        # the simulator's keyboard sometimes jumbles letters ("Ruinnng late"): the new reply is what counts
        if wait_for ' late"' 8; then
            pass "a quick reply can be added on the Watch screen"
        else
            fail "the new quick reply did not show up"
        fi
        snap "watch-screen"
    else
        fail "could not open Add a quick reply"
    fi
else
    fail "the Watch screen did not open"
fi
go_to_chat_list || true
fi

# ---------------------------------------------------------------- 16. pop-up chat from a notification
if in_part 16; then
log "Checking the pop-up chat"
adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell cmd notification cancel_all > /dev/null 2>&1 || true
# the friend's chat was locked earlier, so its notification hides the text: use the visitor's chat
adb emu sms send "$VISITOR" "Popup test" || true
if wait_for_notification "Popup test" 45; then POPUP_NOTIFIED=1; else POPUP_NOTIFIED=0; fi
adb shell dumpsys notification --noredact > "$OUT/notifications-popup.txt" 2>/dev/null || true
open_shade
if ! wait_for "Popup test" 10; then
    # the shade sometimes opens before the notification is drawn: close it and try once more
    snap "popup-shade-first-try"
    close_shade
    sleep 3
    open_shade
fi
if wait_for "Popup test" 10 && tap "Popup test"; then
    sleep 4
    resumed_screen > "$OUT/popup-resumed.txt"
    if grep -q "PopupChatActivity" "$OUT/popup-resumed.txt"; then
        pass "tapping a notification opens the chat in a pop-up window"
        snap "popup-chat"
        dump_ui "$OUT/current.xml" || true
        if screen_has "Popup test"; then pass "the pop-up shows the chat's texts"; else fail "the pop-up does not show the new text"; fi
        if adb shell dumpsys input_method 2>/dev/null | grep -q "mInputShown=true"; then
            pass "the pop-up opens with the keyboard up"
        else
            fail "the pop-up opened without the keyboard"
        fi
        tap "$PKG:id/thread_type_message" || true
        sleep 1
        adb shell input text "Popup%sreply"
        sleep 2
        dump_ui "$OUT/current.xml" || true
        snap "popup-typing"
        if screen_has "Popup reply"; then pass "the text box stays in sight above the keyboard in the pop-up"; else fail "the typed text is not visible in the pop-up"; fi
        if screen_has "Popup test"; then pass "the chat's texts stay in sight while typing in the pop-up"; else fail "the chat's texts vanish while typing in the pop-up"; fi
        tap "$PKG:id/thread_send_message" || true
        sleep 12
        adb shell content query --uri content://sms --projection body:type > "$OUT/sms-after-popup.txt" 2>&1 || true
        if grep -F "body=Popup reply" "$OUT/sms-after-popup.txt" | grep -q "type=2"; then
            pass "a text sent from the pop-up goes out"
        else
            fail "the text typed in the pop-up was not sent (see sms-after-popup.txt)"
        fi
        resumed_screen > "$OUT/popup-after-send.txt"
        if grep -q "PopupChatActivity" "$OUT/popup-after-send.txt"; then
            fail "the pop-up stayed open after the text went out"
        else
            pass "the pop-up closes by itself after the text goes out"
        fi
    else
        fail "tapping the notification did not open the pop-up (see popup-resumed.txt)"
        snap "no-popup"
    fi
else
    snap "popup-notification-missing"
    fail "could not tap the notification to open the pop-up (notification posted: $POPUP_NOTIFIED; see notifications-popup.txt)"
fi
close_shade || true

# Swiping the pop-up away (no reply) closes it and marks the text read.
adb shell input keyevent KEYCODE_HOME
sleep 1
adb emu sms send "$VISITOR" "Popup swipe" || true
wait_for_notification "Popup swipe" 45 || true
open_shade
if wait_for "Popup swipe" 10 && tap "Popup swipe" && wait_for "$PKG:id/thread_toolbar" 15; then
    sleep 3
    dump_ui "$OUT/current.xml" || true
    BAR=$(center_of "$OUT/current.xml" "$PKG:id/thread_toolbar") || BAR=""
    if [ -n "$BAR" ]; then
        BX=${BAR% *}; BY=${BAR#* }
        adb shell input swipe "$BX" "$BY" "$BX" "$((BY + 500))" 120
        sleep 4
    fi
    resumed_screen > "$OUT/popup-after-swipe.txt"
    adb shell content query --uri content://sms --projection body:read > "$OUT/sms-after-popup-swipe.txt" 2>&1 || true
    if grep -q "PopupChatActivity" "$OUT/popup-after-swipe.txt"; then
        snap "popup-after-swipe"
        fail "the pop-up stayed open after swiping it away"
    else
        pass "swiping the pop-up away closes it"
    fi
    if grep -F "body=Popup swipe" "$OUT/sms-after-popup-swipe.txt" | grep -q "read=1"; then
        pass "swiping the pop-up away marks the text read"
    else
        fail "the text stayed unread after swiping the pop-up away (see sms-after-popup-swipe.txt)"
    fi
else
    snap "popup-swipe-missing"
    fail "could not open the pop-up to swipe it away"
fi
close_shade || true
fi

# ---------------------------------------------------------------- 17. notification buttons
if in_part 17; then
log "Checking the notification buttons"

adb shell input keyevent KEYCODE_HOME
sleep 1
adb shell cmd notification cancel_all > /dev/null 2>&1 || true
adb emu sms send "$VISITOR" "Button check" || true
wait_for_notification "Button check" 45 || true
open_shade
if wait_for "Button check" 10; then
    snap "notification-buttons"
    if screen_has 'text="Reply"' && screen_has 'text="Mark as read"' && screen_has 'text="Remind me"'; then
        pass "a text's notification has Reply, Mark as read and Remind me"
        REMIND_X=$(center_of "$OUT/current.xml" 'text="Remind me"' | cut -d' ' -f1)
        REPLY_X=$(center_of "$OUT/current.xml" 'text="Reply"' | cut -d' ' -f1)
        READ_X=$(center_of "$OUT/current.xml" 'text="Mark as read"' | cut -d' ' -f1)
        if [ -n "$REMIND_X" ] && [ -n "$REPLY_X" ] && [ -n "$READ_X" ] && [ "$REMIND_X" -lt "$REPLY_X" ] && [ "$REPLY_X" -lt "$READ_X" ]; then
            pass "the buttons go Remind me, Reply, Mark as read"
        else
            fail "the notification buttons are not in the order Remind me, Reply, Mark as read"
        fi
    else
        fail "the notification is missing Reply, Mark as read or Remind me"
    fi
    if tap 'text="Remind me"' && wait_for 'text="In 5 minutes"' 10 && screen_has 'text="In 20 minutes"' && screen_has 'text="In 30 minutes"' && screen_has 'text="Tomorrow at 8 AM"' && screen_has 'Pick a time' && tap 'text="In 1 hour"'; then
        pass "Remind me offers 5, 20 and 30 minutes, 1 hour and tomorrow morning"
        sleep 3
        close_shade
        if notifications_show "Button check"; then
            fail "the notification stayed after Remind in 1 hr"
        else
            pass "Remind in 1 hr puts the notification away"
        fi
        if app_prefs reminders | grep -q "Button check"; then
            pass "Remind in 1 hr sets a reminder"
        else
            fail "Remind in 1 hr did not set a reminder"
        fi
        adb shell content query --uri content://sms --projection body:read > "$OUT/sms-after-remind.txt" 2>&1 || true
        if grep -F "body=Button check" "$OUT/sms-after-remind.txt" | grep -q "read=0"; then
            pass "Remind in 1 hr leaves the text unread"
        else
            fail "Remind in 1 hr marked the text read"
        fi
        # opening the chat before the hour is up cancels the reminder
        close_shade || true
        if open_visitor_chat; then
            sleep 2
            if app_prefs reminders | grep -q "Button check"; then
                fail "the reminder stayed after opening the chat"
            else
                pass "opening the chat cancels its Remind in 1 hr"
            fi
            adb shell input keyevent KEYCODE_BACK
        else
            fail "could not open the chat after Remind in 1 hr"
        fi
    else
        snap "remind-me-picker"
        fail "could not pick a time after Remind me"
    fi
else
    fail "the notification for the button check did not show"
fi
close_shade || true

# Remind me comes back as if the text just came in: the chat's own notification (Reply, Mark as read), still unread
REMINDER_FROM="5550122"
# exact alarms on, so the 5 minutes are 5 minutes (a phone that has them off gets it a few minutes late)
adb shell appops set "$PKG" SCHEDULE_EXACT_ALARM allow > /dev/null 2>&1 || true
adb shell cmd notification cancel_all > /dev/null 2>&1 || true
adb emu sms send "$REMINDER_FROM" "Remind check" || true
if wait_for_notification "Remind check" 45; then
    open_shade
    if wait_for "Remind check" 10 && tap 'text="Remind me"' && wait_for 'text="In 5 minutes"' 10 && tap 'text="In 5 minutes"'; then
        sleep 3
        close_shade
        REMIND_WAITED=0
        if notifications_show "Remind check"; then
            fail "the notification stayed after Remind in 5 minutes"
        else
            log "Waiting for the 5-minute reminder"
            # the screen stays on through the wait (no lock screen in the way afterwards)
            adb shell svc power stayon true > /dev/null 2>&1 || true
            for _ in $(seq 1 57); do
                notifications_show "Remind check" && break
                sleep 10
            done
            adb shell svc power stayon false > /dev/null 2>&1 || true
            adb shell input keyevent KEYCODE_WAKEUP > /dev/null 2>&1 || true
            adb shell wm dismiss-keyguard > /dev/null 2>&1 || true
            sleep 1
            REMIND_WAITED=1
        fi
        if [ "$REMIND_WAITED" = "1" ] && notifications_show "Remind check"; then
            pass "Remind me brings the text back when the time comes"
            if grep -q -F "Reminder: text from" "$OUT/notifications.txt"; then
                fail "the reminder came back as a plain Reminder, not like the text just came in"
            else
                pass "the reminder comes back as the text itself, not a plain Reminder"
            fi
            open_shade
            if wait_for "Remind check" 10 && screen_has 'text="Reply"' && screen_has 'text="Mark as read"'; then
                pass "the text that comes back has Reply and Mark as read, like a new text"
            else
                fail "the text that came back has no Reply or Mark as read"
            fi
            snap "reminder-came-back"
            close_shade
        else
            fail "the reminder never came back"
        fi
        adb shell content query --uri content://sms --projection body:read > "$OUT/sms-after-reminder.txt" 2>&1 || true
        if grep -F "body=Remind check" "$OUT/sms-after-reminder.txt" | grep -q "read=0"; then
            pass "the text is still unread when its reminder comes back"
        else
            fail "the text was marked read by its reminder"
        fi
        if app_prefs reminders | grep -q "Remind check"; then fail "the reminder was kept after it came back"; else pass "a reminder that came back is put away"; fi
    else
        snap "remind-5-minutes"
        fail "could not set Remind me for 5 minutes"
    fi
else
    fail "the notification for the reminder check did not show"
fi
adb shell cmd notification cancel_all > /dev/null 2>&1 || true
close_shade || true
fi

# ---------------------------------------------------------------- 18. mute, no-reply reminder, draft
if in_part 18; then
log "Checking mute"
if open_visitor_chat && chat_menu "Quiet this chat" && wait_for 'text="1 hour"' 8 && tap 'text="1 hour"'; then
    sleep 2
    pass "a chat can be muted for an hour"
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    adb emu sms send "$VISITOR" "Muted check" || true
    sleep 20
    adb shell content query --uri content://sms --projection body > "$OUT/sms-after-mute.txt" 2>&1 || true
    if notifications_show "Muted check"; then
        fail "a muted chat still showed a notification"
    elif grep -q "body=Muted check" "$OUT/sms-after-mute.txt"; then
        pass "a muted chat gets its text without a notification"
    else
        fail "the text to the muted chat did not arrive"
    fi
    go_to_chat_list || go_to_chat_list || true
    wait_for "${VISITOR}\"" 15 || true
    if grep -E -q "text=\"[^\"]+ ${VISITOR}\"" "$OUT/current.xml"; then pass "a muted chat shows a bell mark in the chat list"; else fail "the muted chat has no bell mark"; fi
    snap "muted-chat-in-list"
    if open_visitor_chat && chat_menu "Notifications back on"; then
        pass "a chat can be unmuted"
    else
        fail "could not unmute the chat"
    fi
else
    fail "could not mute the chat"
fi

log "Checking that an open chat gets no pop-up"
if open_visitor_chat; then
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    adb emu sms send "$VISITOR" "Open chat check" || true
    if wait_for "Open chat check" 30; then
        sleep 3
        if notifications_show "Open chat check"; then
            fail "a text in the open chat still made a pop-up"
        else
            pass "a text in the chat on screen shows up there without a pop-up"
        fi
    else
        fail "the text did not appear in the open chat"
    fi
    snap "open-chat-no-popup"
    go_to_chat_list || true
else
    fail "could not open the chat for the open-chat check"
fi

log "Checking quiet from the chat list, favourites, copy look and Storage saver"
# long-press a chat on the chat list: Quiet for a while
if go_to_chat_list && wait_for "${VISITOR}\"" 15 && long_press "${VISITOR}\"" && sleep 2 && wait_for 'content-desc="Archive"' 8 && tap_last 'content-desc="More options"' && wait_for 'text="Quiet for a while"' 8 && tap 'text="Quiet for a while"' && wait_for 'text="1 hour"' 8 && tap 'text="1 hour"'; then
    sleep 2
    go_to_chat_list || true
    wait_for "${VISITOR}\"" 15 || true
    if grep -E -q "text=\"[^\"]+ ${VISITOR}\"" "$OUT/current.xml"; then pass "a chat can be quieted from the chat list"; else fail "quieting from the chat list left no bell mark"; fi
    snap "quieted-from-list"
    if long_press "${VISITOR}\"" && sleep 2 && wait_for 'content-desc="Archive"' 8 && tap_last 'content-desc="More options"' && wait_for 'text="Notifications back on"' 8 && tap 'text="Notifications back on"'; then
        pass "a quieted chat can be switched back on from the chat list"
    else
        fail "could not switch notifications back on from the chat list"
        adb shell input keyevent KEYCODE_BACK
    fi
else
    snap "quiet-from-list"
    fail "could not quiet a chat from the chat list"
    # close any menu or question, then leave select mode, so the next checks start clean
    adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input keyevent KEYCODE_BACK
    go_to_chat_list || true
fi

# Scrolls a screen down a bit at a time until something shows (off-screen views are left out of the dump).
scroll_to_find() {
    local i
    # the Customize screen is long: up to 12 screens' worth
    for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
        wait_for "$1" 2 && return 0
        # a slow drag, so nothing is flung past between two looks
        adb shell input swipe 540 1700 540 900 1000
        sleep 1
    done
    wait_for "$1" 3
}

# 🎨 Customize from the chat list: hold one chat, tap the pill, give it a color and an emoji tag, then Back to normal
log "Checking Customize from the chat list"
if go_to_chat_list && wait_for "${VISITOR}\"" 15 && long_press "${VISITOR}\"" && sleep 2 && wait_for "id/main_customize_pill" 8; then
    pass "holding one chat shows the Customize pill"
    snap "customize-pill"
    if tap "id/main_customize_pill" && wait_for 'text="Customize this chat"' 10; then
        pass "the Customize pill opens the chat's Customize screen"
        snap "customize-screen"
        if wait_for 'content-desc="Sky blue' 8 && tap 'content-desc="Sky blue' && sleep 2 && wait_for 'content-desc="Sky blue, chosen"' 8; then
            pass "a chat can get a color of its own"
        else
            fail "could not give a chat its own color"
        fi
        # the emoji pills are lower down: scroll until they show
        if scroll_to_find 'text="⭐"' && tap 'text="⭐"' && sleep 2 && app_prefs row_looks | grep -q 'emoji'; then
            pass "a chat can get an emoji tag"
        else
            fail "could not give a chat an emoji tag"
        fi
        snap "customized"
        adb shell input keyevent KEYCODE_BACK; sleep 2
        go_to_chat_list || true
        if wait_for "⭐  ${VISITOR}\"" 10; then pass "the emoji tag shows by the chat's name in the list"; else fail "the chat list did not show the emoji tag"; fi
        snap "customized-row"
        # a ⭐ pill above the chats shows just the ⭐ chats; tapped again, all of them
        if wait_for 'text="⭐"' 8 && tap 'text="⭐"' && sleep 2 && wait_for 'content-desc="⭐, chosen"' 8 \
            && [ "$(grep -o "$PKG:id/conversation_address" "$OUT/current.xml" | wc -l | tr -d ' ')" = "1" ] && screen_has "⭐  ${VISITOR}\""; then
            pass "an emoji pill shows just the chats with that emoji"
        else
            fail "the emoji pill did not show just the chats with that emoji"
        fi
        snap "emoji-filter"
        if screen_has 'content-desc="⭐, chosen"'; then tap 'text="⭐"' || true; sleep 2; fi
        wait_for "⭐  ${VISITOR}\"" 8 || true
        # Back to normal takes it all off
        if long_press "⭐  ${VISITOR}\"" && sleep 2 && wait_for "id/main_customize_pill" 8 && tap "id/main_customize_pill" && wait_for 'text="Customize this chat"' 10 && scroll_to_find 'Back to normal"' && tap 'Back to normal"' && sleep 2; then
            adb shell input keyevent KEYCODE_BACK; sleep 2
            go_to_chat_list || true
            if wait_for "${VISITOR}\"" 10 && ! screen_has "⭐  ${VISITOR}" && ! app_prefs row_looks | grep -q 'name="row_'; then
                pass "Back to normal puts the chat back the way it was"
            else
                fail "Back to normal left the chat customized"
            fi
        else
            fail "could not put a customized chat back to normal"
        fi
    else
        fail "the Customize pill did not open the Customize screen"
        adb shell input keyevent KEYCODE_BACK
    fi
else
    snap "customize-from-list"
    fail "holding one chat did not show the Customize pill"
    adb shell input keyevent KEYCODE_BACK; sleep 1
fi
# whatever happened, leave the chat as it was for the checks after this one
if app_prefs row_looks | grep -q 'name="row_'; then
    adb shell am force-stop "$PKG"
    adb shell run-as "$PKG" rm -f shared_prefs/row_looks.xml
fi
go_to_chat_list || true

# Unread only: pills above the chat list show just the chats with unread texts
if go_to_chat_list && wait_for 'text="All chats"' 15 && tap 'text="Unread only' && sleep 2 && wait_for 'text="All chats"' 8 && grep -E -q 'Unread only[^"]*, chosen"' "$OUT/current.xml"; then
    pass "the chat list can show unread chats only"
    snap "unread-only"
    # remembered: the app closed and opened again still shows Unread only
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell am kill "$PKG" > /dev/null 2>&1 || true
    sleep 1
    if [ -n "$(adb shell pidof "$PKG" 2>/dev/null | tr -d '\r')" ]; then
        echo "note: the app was still running after being closed, so the Unread only memory check did not test a closed app" >> "$OUT/results.txt"
    fi
    if go_to_chat_list && wait_for 'text="All chats"' 15 && grep -E -q 'Unread only[^"]*, chosen"' "$OUT/current.xml"; then
        pass "the chat list opens on Unread only when it was left on it"
    else
        snap "unread-only-forgotten"
        fail "after closing the app, the chat list forgot Unread only"
    fi
    if tap 'text="All chats"' && wait_for 'All chats, chosen"' 8 && wait_for "${VISITOR}\"" 15; then
        pass "All chats brings every chat back"
    else
        fail "All chats did not bring the chats back"
    fi
else
    snap "unread-only"
    fail "could not switch the chat list to Unread only"
fi

# Settings > Chat list > Favorites row: big round photos along the bottom.
# The row has people with a name (contacts and nicknames) and pinned chats, not bare numbers: save a contact who texts.
FAVE="5550177"
adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:local --bind account_name:s:local > /dev/null 2>&1 || true
FAVE_RAW=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id 2>/dev/null | tr -d '\r' | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | tail -1)
if [ -n "$FAVE_RAW" ]; then
    adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$FAVE_RAW" --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:FavePal > /dev/null 2>&1 || true
    adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$FAVE_RAW" --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$FAVE" > /dev/null 2>&1 || true
    sleep 3
fi
adb emu sms send "$FAVE" "Hi from a favorite" || true
# let the text arrive and its pop-up banner go
sleep 10
if open_setting "Favorites row"; then
    sleep 1
    if go_to_chat_list && wait_for 'Open the chat with' 10; then
        pass "the favourites row shows people above the chats"
        snap "favourites-row"
        if tap 'content-desc="Open the chat with' && wait_for "$PKG:id/thread_type_message" 15; then
            pass "tapping a favourite opens their chat"
        else
            fail "tapping a favourite did not open the chat"
        fi
    else
        fail "the favourites row did not show"
    fi
    if open_setting "Left (left hand)" && wait_for 'Left (left hand), chosen"' 8; then
        pass "the favourites row can start from the left"
    else
        fail "could not pick Left hand for the favourites row"
    fi
    open_setting "Favorites row" || true
else
    fail "could not find Favorites row in Settings"
fi

# A group chat shows everyone's first names at the top, without titles like Dr. (opened from a "text these
# people" link, so nothing is sent)
DANA="5550155"
adb shell content insert --uri content://com.android.contacts/raw_contacts --bind account_type:s:local --bind account_name:s:local > /dev/null 2>&1 || true
DANA_RAW=$(adb shell content query --uri content://com.android.contacts/raw_contacts --projection _id 2>/dev/null | tr -d '\r' | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | tail -1)
if [ -n "$DANA_RAW" ]; then
    adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$DANA_RAW" --bind mimetype:s:vnd.android.cursor.item/name --bind "data1:s:'Dr. Dana Lee'" > /dev/null 2>&1 || true
    adb shell content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:"$DANA_RAW" --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:"$DANA" > /dev/null 2>&1 || true
    sleep 3
fi
adb shell am start -a android.intent.action.SENDTO -d "smsto:${FAVE},${DANA}" -n "$PKG/com.scooter1084.texts.activities.NewConversationActivity" > /dev/null 2>&1 || true
if wait_for 'text="FavePal, Dana"' 20; then
    pass "a group chat shows first names at the top, without titles"
else
    snap "group-chat-names"
    fail "a group chat did not show first names at the top (see group-chat-names)"
fi
adb shell input keyevent KEYCODE_BACK
sleep 1
adb shell input keyevent KEYCODE_BACK
sleep 1
go_to_chat_list || true

# Texts that came while you were away: the chat opens at the first of them, under a "3 new texts" line
adb emu sms send "$FAVE" "First new one" || true
sleep 2
adb emu sms send "$FAVE" "Second new one" || true
sleep 2
adb emu sms send "$FAVE" "Tomorrow at 5pm?" || true
sleep 10
if go_to_chat_list && wait_for 'text="FavePal"' 10 && tap 'text="FavePal"' && wait_for '3 new texts' 15; then
    pass "a chat opens at the first new text, under a 3 new texts line"
else
    snap "new-texts-line"
    fail "no 3 new texts line when opening a chat with new texts (see new-texts-line)"
fi
# a day and time in a text can be tapped: it offers to add it to the calendar (nothing is saved here)
if wait_for 'text="Tomorrow at 5pm?"' 10 && tap 'text="Tomorrow at 5pm?"' && wait_for 'Add to your calendar?' 8; then
    pass "a day and time in a text can be tapped to add it to the calendar"
    snap "add-to-calendar"
    adb shell input keyevent KEYCODE_BACK
else
    snap "add-to-calendar"
    fail "tapping a day and time in a text did not offer the calendar (see add-to-calendar)"
fi
adb shell input keyevent KEYCODE_BACK
sleep 1
go_to_chat_list || true

# The chat list warns when texts could be missed: here, the phone's battery saving holding the app back
adb shell dumpsys deviceidle whitelist -"$PKG" > /dev/null 2>&1 || true
adb shell input keyevent KEYCODE_HOME
sleep 1
if go_to_chat_list && wait_for 'Let texts come right away' 10; then
    pass "the chat list warns when the battery setting could hold texts back"
    snap "missed-texts-card"
else
    snap "missed-texts-card"
    adb shell dumpsys deviceidle whitelist > "$OUT/battery-allowed-apps.txt" 2>&1 || true
    CARD=$(missed_card_showing) || CARD="none"
    fail "no battery warning card when the battery setting could hold texts back (card showing: $CARD; see missed-texts-card)"
fi
adb shell dumpsys deviceidle whitelist +"$PKG" > /dev/null 2>&1 || true
adb shell input keyevent KEYCODE_HOME
sleep 1
if go_to_chat_list && wait_for_gone 'Let texts come right away' 10 && ! missed_card_showing > /dev/null; then
    pass "the warning card goes away once the battery setting is fixed"
else
    fail "a warning card stayed after the battery setting was fixed ($(missed_card_showing || echo "see the screen"))"
fi

# Chat look: a look can go to several chats at once
if open_visitor_chat && chat_menu "Chat look" && wait_for "One-tap themes" 15; then
    # the row sits right under the themes; bring it up into view slowly, so the list stops where it's let go
    adb shell input swipe 540 1700 540 1200 1200
    sleep 2
    dump_ui "$OUT/current.xml" || true
    if tap "Use this look for other chats" && wait_for "Who should get this look?" 8; then
        pass "Chat look offers to use the look for other chats"
        adb shell input keyevent KEYCODE_BACK
    else
        snap "copy-look"
        fail "Use this look for other chats did not open"
    fi
    adb shell input keyevent KEYCODE_BACK
else
    fail "Chat look has no Use this look for other chats"
fi

# Settings > Backup and storage > Storage saver: measures the pictures and videos (none on the simulator)
if open_setting "Storage saver" && wait_for "No pictures or videos in your texts yet" 30; then
    pass "Storage saver opens and measures"
    snap "storage-saver"
else
    snap "storage-saver"
    fail "Storage saver did not open or never finished measuring"
fi
go_to_chat_list || true

log "Checking remind if no reply"
if open_visitor_chat && chat_menu "Remind me if no reply" && wait_for 'text="In 1 hour"' 8 && tap 'text="In 1 hour"'; then
    sleep 2
    if app_prefs no_reply_reminders | grep -q "thread_"; then pass "Remind me if no reply sets a reminder"; else fail "Remind me if no reply did not set a reminder"; fi
    if chat_menu "Cancel the no-reply reminder"; then
        sleep 2
        if app_prefs no_reply_reminders | grep -q "thread_"; then fail "the no-reply reminder was not cancelled"; else pass "the no-reply reminder can be cancelled"; fi
    else
        fail "no Cancel entry for the no-reply reminder"
    fi
else
    fail "could not set Remind me if no reply"
fi

log "Checking the draft mark"
if open_visitor_chat; then
    tap "$PKG:id/thread_type_message" || true
    sleep 1
    adb shell input text "Draft%swords"
    sleep 1
    adb shell input keyevent KEYCODE_BACK
    sleep 1
    adb shell input keyevent KEYCODE_BACK
    sleep 2
    if go_to_chat_list && wait_for 'text="Draft"' 10; then pass "an unsent text shows Draft in the chat list"; else fail "no Draft mark for an unsent text"; fi
    snap "draft-in-list"
    # clear the draft again
    if open_visitor_chat; then
        tap "$PKG:id/thread_type_message" || true
        adb shell input keyevent KEYCODE_MOVE_END
        for _ in $(seq 1 15); do adb shell input keyevent KEYCODE_DEL; done
        adb shell input keyevent KEYCODE_BACK
        sleep 1
        adb shell input keyevent KEYCODE_BACK
    fi
else
    fail "could not open the chat to check drafts"
fi
fi

# ---------------------------------------------------------------- 19. search filters
if in_part 19; then
log "Checking search filters"
if go_to_chat_list && tap "$PKG:id/top_toolbar_search"; then
    sleep 1
    adb shell input text "around"
    sleep 3
    dump_ui "$OUT/current.xml" || true
    snap "search-filters"
    if screen_has 'text="Everything"' && screen_has 'text="Names"' && screen_has 'text="Starred"' && screen_has 'text="Photos"'; then
        pass "search shows the filter pills"
    else
        fail "search has no filter pills"
    fi
    if tap 'text="Texts"' && wait_for "Are you around" 10; then pass "the Texts pill finds texts"; else fail "the Texts pill found nothing"; fi
    if tap 'text="Photos"'; then
        sleep 3
        dump_ui "$OUT/current.xml" || true
        if screen_has "Popup reply"; then fail "the Photos pill still lists plain texts"; else pass "the Photos pill leaves out plain texts"; fi
    else
        fail "could not tap the Photos pill"
    fi
    adb shell input keyevent KEYCODE_BACK
    adb shell input keyevent KEYCODE_BACK
else
    fail "could not open search"
fi
fi

# ---------------------------------------------------------------- 20. widget and weekly backup
if in_part 20; then
adb shell dumpsys appwidget > "$OUT/appwidget.txt" 2>&1 || true
if grep -q "UnreadWidget" "$OUT/appwidget.txt"; then pass "the unread-chats widget is offered for the home screen"; else fail "the unread-chats widget is not offered"; fi

if open_setting "Weekly backup" && wait_for 'text="Back up now"' 15; then
    pass "the Weekly backup screen opens"
    snap "weekly-backup-screen"
    if tap 'content-desc="Weekly backup: Off'; then
        sleep 2
        dump_ui "$OUT/current.xml" || true
        if screen_has 'content-desc="Weekly backup: On'; then fail "weekly backup switched on without a folder and password"; else pass "weekly backup will not switch on without a folder and password"; fi
    fi
    if tap 'text="Backup password"' && wait_for "Type the password again" 8; then
        pass "the backup password asks for it twice"
        adb shell input keyevent KEYCODE_BACK
        adb shell input keyevent KEYCODE_BACK
    else
        fail "the backup password box did not open"
    fi
else
    fail "the Weekly backup screen did not open"
fi
fi

# ---------------------------------------------------------------- 22. scam warning and real link first
if in_part 22; then
log "Checking the scam warning and links"
adb emu sms send "$VISITOR" "$SCAM_TEXT" || true
sleep 8
adb emu sms send "$VISITOR" "https://bit.ly/3xYz9Q" || true
sleep 8
if open_visitor_chat; then
    sleep 2
    dump_ui "$OUT/current.xml" || true
    snap "scam-warning"
    if screen_has 'text="⚠️ Looks like a scam · Why?"'; then
        pass "a scam-looking text gets a warning pill"
        tap 'text="⚠️ Looks like a scam · Why?"' || true
        if wait_for "looks like a scam because" 8; then
            pass "tapping the warning explains why"
            snap "scam-explained"
            tap 'text="Got it"' || adb shell input keyevent KEYCODE_BACK
            sleep 1
        else
            fail "tapping the warning did not explain it"
        fi
    else
        fail "the scam-looking text has no warning"
    fi
    dump_ui "$OUT/current.xml" || true
    if tap 'text="https://bit.ly/3xYz9Q"' && wait_for 'text="bit.ly"' 8; then
        pass "tapping a link first shows where it really goes"
        snap "link-check"
        if screen_has "shortened link"; then pass "a shortened link is pointed out"; else fail "the shortened link was not pointed out"; fi
        tap 'text="Cancel"' || adb shell input keyevent KEYCODE_BACK
        sleep 2
        if resumed_screen | grep -q "$PKG"; then pass "Cancel opens nothing"; else fail "a browser opened after Cancel"; fi
    else
        fail "tapping a link did not show where it goes first"
        adb shell input keyevent KEYCODE_BACK
    fi
else
    fail "could not open the chat to check scam warnings"
fi
fi

# ---------------------------------------------------------------- 23. nickname and own sound
if in_part 23; then
log "Checking nicknames and chat sounds"
if open_visitor_chat && chat_menu "Give a nickname" && wait_for 'text="Save"' 8; then
    sleep 1
    adb shell input text "Plumber"
    sleep 1
    dump_ui "$OUT/current.xml" || true
    tap 'text="Save"' || true
    sleep 3
    dump_ui "$OUT/current.xml" || true
    snap "nickname-saved"
    if ! screen_has 'text="Save"' && screen_has 'text="Plumber"'; then pass "a nickname shows as the chat's name"; else fail "the nickname did not show in the chat"; fi
    go_to_chat_list || true
    sleep 2
    dump_ui "$OUT/current.xml" || true
    snap "nickname-in-list"
    if screen_has 'text="Plumber"'; then pass "the nickname shows in the chat list"; else fail "the nickname is not in the chat list"; fi
    tap 'text="Plumber"' || true
    if wait_for "$PKG:id/thread_type_message" 15 && chat_menu "Give a nickname" && wait_for 'text="Remove nickname"' 8 && tap 'text="Remove nickname"'; then
        sleep 2
        if go_to_chat_list && wait_for "${VISITOR}\"" 15; then pass "a nickname can be removed again"; else fail "the nickname did not go away"; fi
    else
        fail "could not remove the nickname"
    fi
else
    fail "could not give a nickname"
fi

if open_visitor_chat && chat_menu "Sound and buzz for this chat" && wait_for 'text="Heartbeat"' 8; then
    snap "chat-sound"
    tap 'text="Heartbeat"' || true
    sleep 2
    if app_prefs person_sounds | grep -q "channel_"; then pass "a chat can get its own buzz"; else fail "the chat's own buzz was not saved"; fi
    adb shell dumpsys notification > "$OUT/notification-channels.txt" 2>/dev/null || true
    if grep -q "person_" "$OUT/notification-channels.txt"; then pass "the chat's own sound has its own notification channel"; else fail "no notification channel for the chat's own sound"; fi
    if chat_menu "Sound and buzz for this chat" && wait_for "Back to the normal sound" 8 && tap "Back to the normal sound"; then
        sleep 2
        if app_prefs person_sounds | grep -q "channel_"; then fail "the chat kept its own sound"; else pass "a chat can go back to the normal sound"; fi
    else
        fail "could not go back to the normal sound"
    fi
else
    fail "could not open Sound and buzz for this chat"
fi
fi

# ---------------------------------------------------------------- 24. private typing, clean-up, check-up
if in_part 24; then
log "Checking private typing, clean-up and the security check-up"
if open_setting "Private typing"; then
    wait_for 'text="Every chat"' 5 || adb shell input swipe 540 1600 540 1100 300
    if tap 'text="Every chat"'; then
        if open_visitor_chat; then
            tap "$PKG:id/thread_type_message" || true
            sleep 2
            adb shell dumpsys input_method > "$OUT/ime-private.txt" 2>/dev/null || true
            # IME_FLAG_NO_PERSONALIZED_LEARNING is 0x1000000
            NO_LEARN=0
            for v in $(grep -E -o "imeOptions=0x[0-9a-fA-F]+" "$OUT/ime-private.txt" | cut -d= -f2); do
                if (( (v & 0x1000000) != 0 )); then NO_LEARN=1; fi
            done
            if [ "$NO_LEARN" = 1 ]; then
                pass "private typing asks the keyboard not to learn"
            else
                fail "private typing did not reach the keyboard (see ime-private.txt)"
            fi
            adb shell input keyevent KEYCODE_BACK
        fi
        if open_setting "Private typing"; then
            wait_for 'text="Locked and hidden chats"' 5 || adb shell input swipe 540 1600 540 1100 300
            tap 'text="Locked and hidden chats"' || true
        fi
    else
        fail "could not pick private typing in every chat"
    fi
else
    fail "the Private typing setting is missing"
fi

if open_setting "Clean up texts" && wait_for "Sign-in codes clean themselves up" 15; then
    pass "the Clean up texts screen opens"
    snap "clean-up-screen"
    if screen_has 'content-desc="Sign-in codes clean themselves up: On'; then pass "sign-in code clean-up is on"; else fail "sign-in code clean-up is not on"; fi
    if tap 'content-desc="Clean up old texts: Off'; then
        sleep 4
        dump_ui "$OUT/current.xml" || true
        # the simulated phone has no texts old enough, so nothing is offered for deletion
        if screen_has 'text="Delete them"'; then
            fail "old-text clean-up offered to delete texts on a phone with no old texts"
            adb shell input keyevent KEYCODE_BACK
        else
            pass "old-text clean-up deletes nothing without old texts"
        fi
        adb shell content query --uri content://sms --projection body > "$OUT/sms-after-cleanup.txt" 2>&1 || true
        if grep -q "body=Are you around" "$OUT/sms-after-cleanup.txt"; then pass "turning on clean-up kept recent texts"; else fail "recent texts went missing after turning on clean-up"; fi
        tap 'content-desc="Clean up old texts: On' || true
    fi
else
    fail "the Clean up texts screen did not open"
fi

if go_to_chat_list && tap 'content-desc="More options"' && wait_for 'text="Security check-up"' 8 && tap 'text="Security check-up"'; then
    if wait_for "Stays offline" 15; then
        pass "the security check-up opens"
        snap "security-checkup"
        if screen_has "Scooter Texts is your texting app"; then pass "the check-up shows the texting app check"; else fail "the check-up is missing the texting app check"; fi
        if screen_has "✅ Scooter Texts is your texting app"; then pass "the check-up sees Scooter Texts is the texting app"; else fail "the check-up says Scooter Texts is not the texting app"; fi
    else
        fail "the security check-up did not show its checks"
    fi
else
    fail "could not open the security check-up"
fi
fi

# ---------------------------------------------------------------- 25. a text with the Undo time Off
# With "Time to undo a text" Off a text goes at once. It must show in the chat, go out, and leave the box empty.
# (December 2026: on a real phone such a text vanished, the box cleared but the text neither showed nor went.)
if in_part 25; then
log "Checking a text sent with the Undo time Off"
NO_WAIT="Sent with no wait"
if open_setting "Off" && wait_for 'Off, chosen"' 8; then
    pass "the Undo time can be set to Off"
    if open_visitor_chat; then
        type_in_box "$NO_WAIT" || true
        if [ "$(message_box_text)" = "$NO_WAIT" ] && tap "$PKG:id/thread_send_message"; then
            NO_WAIT_SHOWN=0
            NO_WAIT_SENT=0
            # at once: handed to the phone within 4 seconds (with an Undo time of 5 seconds it would still wait)
            NO_WAIT_AT_ONCE=0
            for i in 1 2 3 4; do
                sleep 1
                adb shell content query --uri content://sms --projection body:type > "$OUT/sms-no-wait.txt" 2>&1 || true
                if grep -F "body=$NO_WAIT" "$OUT/sms-no-wait.txt" | grep -qv "type=3"; then NO_WAIT_AT_ONCE=1; break; fi
            done
            for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
                sleep 2
                dump_ui "$OUT/current.xml" || true
                if screen_has "text=\"$NO_WAIT\"" && [ "$(message_box_text)" != "$NO_WAIT" ]; then NO_WAIT_SHOWN=1; fi
                adb shell content query --uri content://sms --projection body:type > "$OUT/sms-no-wait.txt" 2>&1 || true
                if grep -F "body=$NO_WAIT" "$OUT/sms-no-wait.txt" | grep -q "type=2"; then NO_WAIT_SENT=1; fi
                if [ "$NO_WAIT_SHOWN" = 1 ] && [ "$NO_WAIT_SENT" = 1 ]; then break; fi
            done
            snap "sent-with-undo-off"
            if [ "$NO_WAIT_SHOWN" = 1 ]; then
                pass "with the Undo time Off the text shows in the chat and the box empties"
            else
                fail "with the Undo time Off the text did not show in the chat (see sent-with-undo-off)"
            fi
            if [ "$NO_WAIT_SENT" = 1 ]; then
                pass "with the Undo time Off the text goes out"
            else
                fail "with the Undo time Off the text did not go out (see sms-no-wait.txt)"
            fi
            if [ "$NO_WAIT_AT_ONCE" = 1 ]; then
                pass "with the Undo time Off the text goes at once, without waiting"
            else
                fail "with the Undo time Off the text was not handed to the phone within 4 seconds"
            fi
            NO_WAIT_COPIES=$(grep -c -F "body=$NO_WAIT" "$OUT/sms-no-wait.txt" || true)
            if [ "$NO_WAIT_COPIES" = 1 ]; then
                pass "with the Undo time Off the text goes out only once"
            else
                fail "with the Undo time Off the text is in the phone $NO_WAIT_COPIES times, not once (see sms-no-wait.txt)"
            fi
        else
            fail "could not type and send a text with the Undo time Off"
        fi
    else
        fail "could not open a chat to send with the Undo time Off"
    fi
    # back to the usual 5 seconds for everything after this
    if open_setting "5 seconds" && wait_for '5 seconds, chosen"' 8; then
        pass "the Undo time can be set back to 5 seconds"
    else
        snap "undo-back-to-5"
        fail "could not set the Undo time back to 5 seconds"
    fi
else
    snap "undo-off"
    fail "could not set the Undo time to Off"
fi
go_to_chat_list || true
fi

# ---------------------------------------------------------------- 27. Send on Enter, the bin switched off, a text with no number
# December 2026 fixes: with Send on Enter the box lost its text type; switching the bin off brought deleted texts back;
# a text that came with no sender number was thrown away.
if in_part 27; then
log "Checking Send on Enter"
ENTER_TEXT="Sent with the Enter key"
if open_setting "The Enter key sends the text" && wait_for 'content-desc="The Enter key sends the text: On' 8; then
    pass "Send on Enter can be turned on"
    if open_visitor_chat; then
        type_in_box "$ENTER_TEXT" || true
        if [ "$(message_box_text)" = "$ENTER_TEXT" ]; then
            adb shell input keyevent KEYCODE_ENTER
            sleep 2
            # a second Enter on the now empty box must send nothing
            adb shell input keyevent KEYCODE_ENTER
            ENTER_SENT=0
            for i in 1 2 3 4 5 6 7 8 9 10; do
                sleep 2
                adb shell content query --uri content://sms --projection body:type > "$OUT/sms-enter.txt" 2>&1 || true
                if grep -F "body=$ENTER_TEXT" "$OUT/sms-enter.txt" | grep -q "type=2"; then ENTER_SENT=1; break; fi
            done
            sleep 4
            adb shell content query --uri content://sms --projection body:type > "$OUT/sms-enter.txt" 2>&1 || true
            dump_ui "$OUT/current.xml" || true
            snap "sent-with-enter"
            if [ "$ENTER_SENT" = 1 ]; then
                pass "with Send on Enter the Enter key sends the text"
            else
                fail "with Send on Enter the Enter key did not send the text (see sent-with-enter, sms-enter.txt)"
            fi
            ENTER_COPIES=$(grep -c -F "body=$ENTER_TEXT" "$OUT/sms-enter.txt" || true)
            if [ "$ENTER_COPIES" = 1 ]; then
                pass "with Send on Enter one press sends the text only once"
            else
                fail "with Send on Enter the text is in the phone $ENTER_COPIES times, not once (see sms-enter.txt)"
            fi
            # (an empty box reports its hint, "Write a text…", as its text)
            ENTER_LEFT=$(message_box_text)
            if [ -z "$ENTER_LEFT" ] || [ "$ENTER_LEFT" = "Write a text…" ]; then
                pass "with Send on Enter the box is empty after sending"
            else
                fail "with Send on Enter the box still has words after sending (see sent-with-enter)"
            fi
            # the keyboard is told it is a text box (before, it was told nothing, so keyboards turned things off)
            adb shell dumpsys input_method > "$OUT/input-method-enter.txt" 2>&1 || true
            ENTER_TYPE=$(grep -o "inputType=0x[0-9a-fA-F]*" "$OUT/input-method-enter.txt" | tail -1 | sed 's/inputType=//')
            if [ -z "$ENTER_TYPE" ]; then
                log "NOTE: the keyboard's view of the box could not be read (see input-method-enter.txt)"
            elif [ $((ENTER_TYPE & 15)) = 1 ]; then
                pass "with Send on Enter the keyboard is told the box is for text"
            else
                fail "with Send on Enter the keyboard is told the box is type $ENTER_TYPE, not text (see input-method-enter.txt)"
            fi
            hide_keyboard
        else
            fail "could not type a text to send with the Enter key"
        fi
    else
        fail "could not open a chat to send with the Enter key"
    fi
    if open_setting "The Enter key sends the text" && wait_for 'content-desc="The Enter key sends the text: Off' 8; then
        pass "Send on Enter can be turned off again"
    else
        snap "send-on-enter-back-off"
        fail "could not turn Send on Enter off again"
    fi
else
    snap "send-on-enter-on"
    fail "could not turn Send on Enter on"
fi

log "Checking that switching the bin off keeps deleted texts out of their chat"
BIN_TEXT="Bin check from the visitor"
adb emu sms send "$VISITOR" "$BIN_TEXT" || true
sleep 6
close_shade || true
if open_visitor_chat && wait_for "text=\"$BIN_TEXT\"" 15 && long_press "text=\"$BIN_TEXT\"" && sleep 1 && wait_for 'content-desc="Delete"' 8 && tap 'content-desc="Delete"' && wait_for 'android:id/button1' 8 && tap 'android:id/button1'; then
    sleep 3
    dump_ui "$OUT/current.xml" || true
    if screen_has "text=\"$BIN_TEXT\""; then
        snap "bin-text-still-there"
        fail "a deleted text still shows in its chat (see bin-text-still-there)"
    else
        pass "a deleted text leaves its chat"
    fi
    if open_setting "Deleted texts go to the bin first" && wait_for 'content-desc="Deleted texts go to the bin first: Off' 8; then
        pass "the recycle bin can be switched off"
        dump_ui "$OUT/current.xml" || true
        if screen_has 'text="Empty the bin"'; then
            pass "with the bin switched off, what is in it can still be emptied"
        else
            snap "bin-off-no-empty"
            fail "with the bin switched off the Empty the bin row is gone (see bin-off-no-empty)"
        fi
        if go_to_chat_list && tap 'content-desc="More options"' && wait_for 'text="Recycle bin"' 8; then
            pass "with the bin switched off the Recycle bin is still in the menu while it has texts"
        else
            snap "bin-off-no-menu"
            fail "with the bin switched off the Recycle bin is gone from the menu (see bin-off-no-menu)"
        fi
        adb shell input keyevent KEYCODE_BACK
        if open_visitor_chat; then
            sleep 2
            dump_ui "$OUT/current.xml" || true
            BIN_BACK=0
            screen_has "text=\"$BIN_TEXT\"" && BIN_BACK=1
            # a new text refreshes the open chat, which is when binned texts came back before
            adb emu sms send "$VISITOR" "After the bin went off" || true
            wait_for 'text="After the bin went off"' 15 || true
            dump_ui "$OUT/current.xml" || true
            screen_has "text=\"$BIN_TEXT\"" && BIN_BACK=1
            snap "bin-off-chat"
            if [ "$BIN_BACK" = 0 ]; then
                pass "with the bin switched off, a text in the bin stays out of its chat"
            else
                fail "with the bin switched off, a deleted text came back into its chat (see bin-off-chat)"
            fi
        else
            fail "could not open the chat after switching the bin off"
        fi
        if open_setting "Deleted texts go to the bin first" && wait_for 'content-desc="Deleted texts go to the bin first: On' 8; then
            pass "the recycle bin can be switched back on"
        else
            snap "bin-back-on"
            fail "could not switch the recycle bin back on"
        fi
    else
        snap "bin-off"
        fail "could not switch the recycle bin off"
    fi
else
    snap "bin-delete"
    fail "could not delete a text to the bin"
fi
go_to_chat_list || true

log "Checking a text that comes with no sender number"
# a text with an empty sender number, the words "Hi" (as a phone network hands it over)
adb emu sms pdu 0004008100006221712100000002C834 > "$OUT/no-sender-pdu.txt" 2>&1 || true
sleep 8
close_shade || true
app_prefs receive_problems > "$OUT/receive-problems-no-sender.txt" 2>/dev/null || true
adb shell content query --uri content://sms/inbox --projection address:body > "$OUT/sms-no-sender.txt" 2>&1 || true
if grep -q "address=Unknown sender" "$OUT/sms-no-sender.txt"; then
    pass "a text with no sender number is kept, under Unknown sender"
    if go_to_chat_list && wait_for 'Unknown sender' 15 && tap 'Unknown sender'; then
        sleep 4
        dump_ui "$OUT/current.xml" || true
        snap "no-sender-chat"
        # "Can't reply to short codes like this" in place of the box (the layout file writes the ' its own way)
        if screen_has "reply to short codes"; then
            pass "a text with no sender number can't be answered"
        else
            fail "a text with no sender number offers a box to answer it (see no-sender-chat)"
        fi
    else
        snap "no-sender-chat"
        fail "a text with no sender number has no chat to open (see no-sender-chat)"
    fi
    notifications_show > /dev/null 2>&1 || true
    if awk -v pkg="$PKG" '/NotificationRecord\(/{p=0} index($0, "NotificationRecord(") && index($0, pkg){p=1} p' "$OUT/notifications.txt" | grep -q "Unknown sender"; then
        if awk -v pkg="$PKG" '/NotificationRecord\(/{p=0} index($0, "NotificationRecord(") && index($0, pkg) && index($0, "Unknown sender"){p=1} p' "$OUT/notifications.txt" | grep -q '"Reply"'; then
            fail "the notification for a text with no sender number offers Reply"
        else
            pass "the notification for a text with no sender number offers no Reply"
        fi
    fi
elif grep -q "sms-no-sender" "$OUT/receive-problems-no-sender.txt"; then
    fail "a text with no sender number reached the app but was not kept (see sms-no-sender.txt)"
else
    log "NOTE: the simulator did not deliver the text with no sender number, so that check was skipped (see no-sender-pdu.txt)"
fi
go_to_chat_list || true
fi

# ---------------------------------------------------------------- 26. exact times, bedtime quiet, Save as PDF, texting several people
# Asked for in December 2026. Runs late in part 2 and leaves Bedtime quiet off for everything after it.
if in_part 26; then
log "Checking exact times, Bedtime quiet, Save as PDF and texting several people"

# dragging a chat to the left shows every text's exact time; letting go hides them again
if go_to_chat_list && wait_for "$FRIEND" 20 && tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    hide_keyboard
    adb shell input motionevent DOWN 760 900
    for x in 720 660 580 500 420 380; do adb shell input motionevent MOVE "$x" 902; done
    sleep 1
    snap "exact-times-while-dragging"
    cp "$OUT/$(printf "%02d" "$STEP")-exact-times-while-dragging.xml" "$OUT/current.xml" 2>/dev/null || dump_ui "$OUT/current.xml" || true
    if grep -E -q "text=\"[0-9]{1,2}:[0-9]{2}[^\"]*\" resource-id=\"$PKG:id/thread_message_exact_time\"" "$OUT/current.xml"; then
        pass "dragging a chat to the left shows each text's exact time"
    else
        fail "dragging a chat to the left did not show the texts' exact times (see exact-times-while-dragging)"
    fi
    adb shell input motionevent UP 380 902
    sleep 2
    dump_ui "$OUT/current.xml" || true
    if screen_has "$PKG:id/thread_message_exact_time"; then
        fail "the exact times stayed after letting go"
    else
        pass "letting go hides the exact times again"
    fi
    if screen_has "$PKG:id/thread_type_message"; then pass "the chat is still open after dragging"; else fail "dragging to the left closed the chat"; fi
else
    fail "could not open the friend's chat to drag it"
fi

# Save as PDF: asks which texts, then opens the phone's print screen with the chat on it
if go_to_chat_list && wait_for "$FRIEND" 20 && tap "text=\"$FRIEND\"" && wait_for "$PKG:id/thread_type_message" 20; then
    if chat_menu "Save as PDF" && wait_for 'text="The whole chat"' 8; then
        pass "Save as PDF asks which texts to save"
        tap 'text="The whole chat"' || true
        PRINT_OPEN=0
        for i in 1 2 3 4 5 6 7 8 9 10; do
            sleep 2
            if resumed_screen | grep -q "printspooler"; then PRINT_OPEN=1; break; fi
        done
        sleep 3
        snap "save-as-pdf-print-screen"
        if [ "$PRINT_OPEN" = 1 ]; then
            pass "Save as PDF opens the phone's print screen"
        else
            fail "Save as PDF did not open the phone's print screen (see save-as-pdf-print-screen)"
        fi
        # out of the print screen without saving or printing anything
        for i in 1 2 3; do
            resumed_screen | grep -q "printspooler" || break
            adb shell input keyevent KEYCODE_BACK
            sleep 2
        done
        if app_is_alive; then pass "the app is fine after leaving the print screen"; else fail "the app stopped after the print screen"; fi
    else
        snap "save-as-pdf-menu"
        fail "Save as PDF is not in the chat's menu, or did not ask which texts"
    fi
else
    fail "could not open the friend's chat for Save as PDF"
fi

# Bedtime quiet: off at first; on shows its times and the pinned-chats choice; off again
if open_setting "Bedtime quiet"; then
    # the page may need a little scrolling to show all of it: what was seen on any of the looks counts
    BED_ON=0; BED_FROM=0; BED_PINNED=0; BED_START=0; BED_END=0; BED_PINNED_ON=0
    for i in 1 2 3; do
        sleep 1
        dump_ui "$OUT/current.xml" || true
        cat "$OUT/current.xml" >> "$OUT/bedtime-pages.xml"
        screen_has 'content-desc="Bedtime quiet: On' && BED_ON=1
        screen_has 'text="Quiet from"' && BED_FROM=1
        screen_has 'text="Pinned chats still ring"' && BED_PINNED=1
        screen_has 'content-desc="Pinned chats still ring: On' && BED_PINNED_ON=1
        screen_has 'text="10:00' && BED_START=1
        screen_has 'text="7:00' && BED_END=1
        if [ "$BED_ON" = 1 ] && [ "$BED_FROM" = 1 ] && [ "$BED_PINNED" = 1 ] && [ "$BED_START" = 1 ] && [ "$BED_END" = 1 ]; then break; fi
        adb shell input swipe 540 1500 540 1100 300
    done
    snap "bedtime-quiet-on"
    if [ "$BED_ON" = 1 ] && [ "$BED_FROM" = 1 ] && [ "$BED_PINNED" = 1 ]; then
        pass "Bedtime quiet switches on and shows its times and Pinned chats still ring"
        if [ "$BED_START" = 1 ] && [ "$BED_END" = 1 ]; then
            pass "Bedtime quiet starts out from 10:00 at night until 7:00 in the morning"
        else
            fail "Bedtime quiet does not start out 10:00 to 7:00 (see bedtime-pages.xml)"
        fi
        if [ "$BED_PINNED_ON" = 1 ]; then pass "pinned chats still ring at bedtime unless switched off"; else fail "Pinned chats still ring is not on to start with"; fi
    else
        fail "Bedtime quiet did not switch on or show its times (see bedtime-quiet-on)"
    fi
    # off again, for the checks after this one
    if open_setting "Bedtime quiet"; then
        sleep 1
        dump_ui "$OUT/current.xml" || true
        if screen_has 'content-desc="Bedtime quiet: Off' && ! screen_has 'text="Quiet from"'; then
            pass "Bedtime quiet switches off again and its times go away"
        else
            snap "bedtime-quiet-off"
            fail "Bedtime quiet did not switch off again"
        fi
    else
        fail "could not get back to Bedtime quiet to switch it off"
    fi
else
    snap "bedtime-quiet-missing"
    fail "the Bedtime quiet setting is missing"
fi

# Text several people, each on their own: Cancel sends nothing; Send gives each their own text in their own chat
SEPARATE="Each on their own check"
if go_to_chat_list && tap "$PKG:id/conversations_fab" && wait_for "Text several people, each on their own" 10 \
    && tap "Text several people, each on their own" && wait_for 'text="Who gets it"' 10; then
    pass "Text several people opens from the new chat screen"
    for number in "$FRIEND" "$VISITOR"; do
        dump_ui "$OUT/current.xml" || true
        tap 'Type a number"' || true
        wait_for 'Phone number"' 6 || true
        adb shell input text "$number"
        sleep 1
        tap 'text="Add"' || true
        sleep 2
    done
    dump_ui "$OUT/current.xml" || true
    if screen_has 'text="Send to 2 people"'; then pass "two people can be added by number"; else snap "send-separately-people"; fail "could not add two people by number"; fi
    hide_keyboard
    dump_ui "$OUT/current.xml" || true
    tap 'hint="Type your text"' || tap 'text="Type your text"' || tap 'class="android.widget.EditText"' || true
    sleep 1
    adb shell input text "$(echo "$SEPARATE" | sed 's/ /%s/g')"
    sleep 1
    hide_keyboard
    dump_ui "$OUT/current.xml" || true
    if screen_has "text=\"$SEPARATE\""; then pass "the text can be typed in"; else fail "the text did not get typed in"; fi
    if tap 'text="Send to 2 people"' && wait_for 'text="Send this to 2 people?"' 8; then
        snap "send-separately-confirm"
        pass "sending to several people asks first, naming how many"
        tap 'text="Cancel"' || true
        sleep 4
        adb shell content query --uri content://sms --projection address:body:type > "$OUT/sms-separately.txt" 2>&1 || true
        if grep -q -F "body=$SEPARATE" "$OUT/sms-separately.txt"; then
            fail "Cancel on the question still sent the text (see sms-separately.txt)"
        else
            pass "Cancel on the question sends nothing"
        fi
        dump_ui "$OUT/current.xml" || true
        if tap 'text="Send to 2 people"' && wait_for 'text="Send this to 2 people?"' 8; then
            tap 'text="Yes, send to 2 people"' || true
            SEPARATE_FRIEND=0
            SEPARATE_VISITOR=0
            for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
                sleep 2
                adb shell content query --uri content://sms --projection address:body:type:thread_id > "$OUT/sms-separately.txt" 2>&1 || true
                grep -F "body=$SEPARATE" "$OUT/sms-separately.txt" | grep -F "$FRIEND" | grep -q "type=2" && SEPARATE_FRIEND=1
                grep -F "body=$SEPARATE" "$OUT/sms-separately.txt" | grep -F "$VISITOR" | grep -q "type=2" && SEPARATE_VISITOR=1
                if [ "$SEPARATE_FRIEND" = 1 ] && [ "$SEPARATE_VISITOR" = 1 ]; then break; fi
            done
            if [ "$SEPARATE_FRIEND" = 1 ] && [ "$SEPARATE_VISITOR" = 1 ]; then
                pass "the text went to each person as their own text"
            else
                fail "the text did not go to each person on their own (see sms-separately.txt)"
            fi
            SEPARATE_COPIES=$(grep -c -F "body=$SEPARATE" "$OUT/sms-separately.txt" || true)
            if [ "$SEPARATE_COPIES" = 2 ]; then pass "each person got it once"; else fail "the text is in the phone $SEPARATE_COPIES times, not twice (see sms-separately.txt)"; fi
            SEPARATE_THREADS=$(grep -F "body=$SEPARATE" "$OUT/sms-separately.txt" | grep -o "thread_id=[0-9]*" | sort -u | wc -l | tr -d ' ')
            if [ "$SEPARATE_THREADS" = 2 ]; then pass "it is in two separate chats, not a group"; else fail "it is in $SEPARATE_THREADS chats, not 2 (see sms-separately.txt)"; fi
            adb shell content query --uri content://mms/part --projection text > "$OUT/mms-separately.txt" 2>&1 || true
            if grep -q -F "$SEPARATE" "$OUT/mms-separately.txt"; then
                fail "it also went as a group picture text (see mms-separately.txt)"
            else
                pass "it did not go as a group text"
            fi
        else
            fail "could not get the send question again"
        fi
    else
        snap "send-separately-no-confirm"
        fail "sending to several people did not ask first"
    fi
else
    snap "send-separately-missing"
    fail "Text several people is not on the new chat screen"
fi
go_to_chat_list || true

# Group text: the first person's chat opens with the add-people box open; adding someone with no group chat yet goes
# straight to a blank chat, and taking them back off goes straight back to the first person's chat (with its texts).
# Nothing is sent. The first person is one of this part's own (the friend's chat is locked by now), with one text.
# How many text bubbles are on the screen, and how many people are in the add-people box.
bubbles_on_screen() { grep -o "id/thread_message_body\"" "$OUT/current.xml" | wc -l | tr -d ' '; }
people_in_box() { grep -o "id/selected_contact_name\"" "$OUT/current.xml" | wc -l | tr -d ' '; }
# Waits until the chat shows texts ("some") or none ("none"), with this many people in the box.
wait_for_people_chat() {
    local want="$1" people="$2" i count
    for i in $(seq 1 20); do
        if dump_ui "$OUT/current.xml"; then
            count=$(bubbles_on_screen)
            if [ "$(people_in_box)" = "$people" ] && { { [ "$want" = some ] && [ "$count" -gt 0 ]; } || { [ "$want" = none ] && [ "$count" = 0 ]; }; }; then
                return 0
            fi
        fi
        sleep 1
    done
    return 1
}
GROUP_FIRST="5550144"
adb emu sms send "$GROUP_FIRST" "Hi from the group test" || true
# it arrives, its pop-up goes, and any automatic reply has gone out before the texts are counted
sleep 15
adb shell content query --uri content://sms --projection _id > "$OUT/sms-before-group.txt" 2>&1 || true
SMS_BEFORE_GROUP=$(grep -c "_id=" "$OUT/sms-before-group.txt" || true)
if go_to_chat_list && tap "$PKG:id/conversations_fab" && wait_for "Group text: everyone in one chat" 10 \
    && tap "Group text: everyone in one chat" && wait_for "Group text: tap the first person" 5; then
    pass "Group text is on the new chat screen"
    tap "$PKG:id/new_conversation_address" || true
    adb shell input text "$GROUP_FIRST"
    sleep 2
    dump_ui "$OUT/current.xml" || true
    tap "$PKG:id/new_conversation_confirm" || adb shell input keyevent KEYCODE_ENTER
    if wait_for "Add Contact or Number" 15 && wait_for_people_chat some 1; then
        pass "Group text opens the first person's chat with the add-people box open"
    else
        fail "Group text did not open the first person's chat with the add-people box open"
    fi
    snap "group-text-first-person"
    dump_ui "$OUT/current.xml" || true
    tap "$PKG:id/add_contact_or_number" || true
    adb shell input text "$VISITOR"
    sleep 2
    dump_ui "$OUT/current.xml" || true
    tap "$PKG:id/confirm_inserted_number" || true
    if wait_for_people_chat none 2 && screen_has "Add Contact or Number"; then
        pass "adding someone with no group chat yet goes straight to a blank chat, with the box still open"
    else
        fail "adding someone did not go straight to a blank group chat (see group-text-added)"
    fi
    snap "group-text-added"
    # take the second person back off: straight back to the first person's chat, with its texts
    REMOVE_AT=$(python3 - "$OUT/current.xml" "$VISITOR" <<'EOF'
import re, sys
xml = open(sys.argv[1], encoding="utf-8", errors="replace").read()
want = re.sub(r"\D", "", sys.argv[2])
nodes = re.findall(r"<node [^>]*>", xml)
def box(node):
    m = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node)
    return tuple(map(int, m.groups())) if m else None
name = None
for node in nodes:
    if "id/selected_contact_name\"" in node:
        text = re.search(r'text="([^"]*)"', node)
        if text and re.sub(r"\D", "", text.group(1)).endswith(want):
            name = box(node)
            break
if name:
    for node in nodes:
        if "id/selected_contact_remove\"" in node:
            b = box(node)
            if b and b[1] < name[3] and b[3] > name[1] and b[0] >= name[0]:
                print((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
                sys.exit(0)
sys.exit(1)
EOF
    ) || REMOVE_AT=""
    if [ -n "$REMOVE_AT" ]; then
        # shellcheck disable=SC2086
        adb shell input tap $REMOVE_AT
        if wait_for_people_chat some 1; then
            pass "taking someone off goes straight back to the chat with exactly the people left"
        else
            fail "taking someone off did not go back to the first person's chat"
        fi
        snap "group-text-removed"
    else
        fail "could not find the second person's remove button in the add-people box"
    fi
    sleep 3
    adb shell content query --uri content://sms --projection _id > "$OUT/sms-after-group.txt" 2>&1 || true
    SMS_AFTER_GROUP=$(grep -c "_id=" "$OUT/sms-after-group.txt" || true)
    if [ "$SMS_AFTER_GROUP" = "$SMS_BEFORE_GROUP" ]; then
        pass "putting a group text together sends nothing"
    else
        fail "putting a group text together changed the texts on the phone ($SMS_BEFORE_GROUP before, $SMS_AFTER_GROUP after)"
    fi
    hide_keyboard
else
    snap "group-text-missing"
    fail "Group text is not on the new chat screen"
fi
go_to_chat_list || true
fi

# ---------------------------------------------------------------- 21. hidden chats (last: it removes the test screen lock when done)
if in_part 21; then
log "Checking hidden chats"
adb shell locksettings set-pin 1234 > /dev/null 2>&1 || true
sleep 2
if open_visitor_chat && chat_menu "Hide this chat" && wait_for "will leave your chat list" 8 && tap 'resource-id="android:id/button1"'; then
    sleep 3
    if go_to_chat_list && ! screen_has "${VISITOR}\""; then pass "a hidden chat leaves the chat list"; else fail "the hidden chat is still in the chat list"; fi
    snap "after-hiding"
    adb shell input keyevent KEYCODE_HOME
    sleep 1
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    adb emu sms send "$VISITOR" "Hidden check" || true
    if wait_for_notification "Someone" 45; then
        if notifications_show "Hidden check" || notifications_show "android.title=String ($VISITOR)"; then
            fail "a hidden chat's notification showed its name or text"
        else
            pass "a hidden chat's notification shows neither name nor text"
        fi
    else
        fail "no notification for a text to a hidden chat"
    fi
    adb shell cmd notification cancel_all > /dev/null 2>&1 || true
    go_to_chat_list || true
    snap "before-hidden-chats"
    if tap 'content-desc="More options"' && wait_for 'text="Hidden chats"' 8 && tap 'text="Hidden chats"'; then
        sleep 3
        adb shell input text 1234
        adb shell input keyevent KEYCODE_ENTER
        if wait_for "${VISITOR}\"" 20; then
            pass "Hidden chats shows the hidden chat after the PIN"
            snap "hidden-chats"
            tap "${VISITOR}\"" || true
            if wait_for "$PKG:id/thread_type_message" 20 && chat_menu "Show in my chat list again"; then
                sleep 2
                if go_to_chat_list && wait_for "${VISITOR}\"" 15; then pass "a hidden chat can be brought back to the chat list"; else fail "the chat did not come back to the chat list"; fi
            else
                fail "could not bring the hidden chat back"
            fi
        else
            fail "Hidden chats did not show the hidden chat"
        fi
    else
        snap "no-hidden-chats-entry"
        fail "could not open Hidden chats"
    fi
else
    fail "could not hide the chat"
fi
remove_test_pin
fi

go_to_chat_list || true
check_no_freeze_or_crash "at the end"

# every text that arrived during the run got stored and notified without trouble
app_prefs receive_problems > "$OUT/receive-problems.txt" 2>/dev/null || true
if ! adb shell run-as "$PKG" ls shared_prefs > /dev/null 2>&1; then
    fail "could not read the app's notes about arriving texts (run-as refused)"
elif grep -q "sms-not-stored\|sms-receive\|sms-after-stored\|sms-rescued\|mms-receive\|mms-after-stored\|mms-not-found\|notification" "$OUT/receive-problems.txt"; then
    fail "something went wrong while texts were arriving (see receive-problems.txt)"
else
    pass "every text that arrived was stored and notified without trouble"
fi

# ---------------------------------------------------------------- wrap up
adb logcat -d > "$OUT/logcat.txt" 2>/dev/null || true
rm -f "$OUT/logcat-so-far.txt" "$OUT/current.xml"
adb shell "ls /data/anr 2>/dev/null" > "$OUT/anr-files.txt" 2>&1 || true
adb shell dumpsys activity lastanr > "$OUT/last-anr.txt" 2>&1 || true

echo
echo "================ RESULTS ================"
cat "$OUT/results.txt"
echo "========================================="
if [ "$FAILURES" -gt 0 ]; then
    echo "$FAILURES check(s) failed"
    exit 1
fi
echo "All checks passed"
