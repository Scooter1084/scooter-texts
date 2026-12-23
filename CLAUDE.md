# Scooter Texts: notes for Claude

Scooter Texts is an Android texting app (SMS/MMS) forked from Fossify Messages. Its parts:

- `app/`: the phone app (Kotlin), package `com.scooter1084.texts`.
- `wear/`: the Galaxy Watch app (Compose for Wear OS).
- `wear-alerts/`: the watch alerts module.
- `commons/`: the Fossify commons library, kept in the repo.

The owner is Scooter. Write to him in plain, everyday words.

## How Scooter works

- **Commit or push only when he asks.** Sometimes he says "don't push yet" for a change; keep it local until he says so.
- **Explain changes in what he will see on the phone**, not in code terms.
- **Add a What's new card for every change he'll notice.** The cards live in
  `app/src/main/assets/whats-new/whatsnew.html` as entries `{ id, update, icon, text }`, newest first. For a new
  release, raise `WHATS_NEW_VERSION` in `helpers/ScooterLook.kt` so the card shows. Also add a line to `CHANGELOG.md`
  under Unreleased.
- **The app is called "Scooter Texts" in every build.** Not "Scooter", and not "debug".
- **Reactions and comments must make sense to people without Scooter Texts.** Anything sent goes out as ordinary
  text or pictures that any phone shows sensibly.

## Building

- JDK 17. The build needs the "Read it" voices in `app/src/main/assets/tts*`. They are not in git:
  `bash scripts/fetch-voice.sh` downloads them, which is what CI does. For a compile-only check you can instead create
  empty stand-ins, `app/src/main/assets/tts/model.onnx` and `app/src/main/assets/tts-natural/model.onnx`, then delete
  them afterwards.
- Phone checks: `./gradlew :app:compileFossDebugKotlin :app:testFossDebugUnitTest`.
- Phone builds: `assembleFossDebug`, and `assembleFossFast` (the fast, non-debuggable build Scooter installs).
- Watch builds: `:wear:assembleDebug` and `:wear:assembleFast`.
- **Only GitHub's builds can be installed on Scooter's phone and watch.** They are signed with the permanent key from
  the repo secrets `SIGNING_*`. Local builds use the debug key, which his devices refuse.
- `wear/build` and `wear-alerts/build` are not git-ignored, so never use `git add -A`. Add files by name.

## CI (`.github/workflows`)

- Three workflows, which run on pull requests to `main` and on pushes to `main`:
  - Build debug APK;
  - Simulated phone test (`scripts/simulated-phone-test.sh`);
  - Simulated watch test (`scripts/simulated-watch-test.sh`).
- The simulated tests search the screen for button wording. If you change wording on screen, update the script's
  search words too.
- Artifacts:
  - `scooter-texts-fast`: the phone app Scooter installs.
  - `scooter-texts-debug`.
  - `scooter-texts-watch-quick`: the watch app he installs.
  - `scooter-texts-watch-debug`.
  - `scooter-alerts-watch-debug`.
- Every build uses the same app id and signing key.

## Installing

- **Phone:** Scooter downloads `scooter-texts-fast` from the GitHub run and installs it himself.
- **Watch (SM-L310):** this is done from his Windows PC with adb over Wireless debugging. He pairs the watch himself and
  types the code. Then `scooter-texts-watch-quick` is installed with `adb install -r -g`.
- To open the app after an install, use `am start`, not `monkey` (monkey rotated the watch face once).

## Where things stand (2026-12-20)

- `test/simulated-phone` has pull request #2 open and is what Scooter's installed app comes from. It already has:
  - stickers;
  - reactions, including sticker reactions and reactions to pictures and videos;
  - the watch's picture zoom, video playback and listening fixes;
  - the picture viewers (tap to hide the bars, swipe between pictures).
- `wip/new-chat-and-comment`, started from `test/simulated-phone`, adds two changes Scooter hasn't tried on his phone yet:
  - **New chat screen:** Group text and Several people sit side by side, each a two-line pill. The Suggestions bubbles
    follow what's typed, and the whole row goes when none match. People with a hidden chat are never suggested.
  - **Comment** (touch and hold a message, then ⋮, then Comment): it goes out as a regular text whose first line quotes
    what it answers, `↪ “words”`, or `↪ your picture from Tuesday` for a picture or video. Here that line shows as a
    small box at the top of the bubble, and tapping the box jumps to the quoted text. The code is in
    `helpers/Comments.kt` and `helpers/CommentQuoteSpan.kt`.
  - Both have passed the compile and unit tests. Neither has been tried on a real phone yet.
- Ideas still open:
  - Scooter Keyboard keeps voice typing on after a send. That fix belongs in Scooter Keyboard. This app already calls
    `restartInput` when the box is cleared.
