# Scooter Texts

<img alt="Scooter Texts icon" src="graphics/icon.svg" width="96" />

A personal SMS/MMS texting app for Android. It can be set as the phone's default messaging app.

## Download a test build

1. Open the **Actions** tab of this repo and pick **Build debug APK**.
2. Click **Run workflow** (or open the latest successful run).
3. When it finishes, download **scooter-texts-debug** under *Artifacts*, unzip it, and install the `.apk` on your phone.

The debug build installs as **Scooter Texts (debug)** with the app ID `com.scooter1084.texts.debug`, so it can sit next to any other messaging app.

## The Scooter look

Same look as Scooter Household, Weather and Alarm:
- **Colors:** tangerine orange `#FF7A1A` (icons, buttons, sent bubbles), cream `#FFF6EC` background, navy `#14213D`
  text. They are the defaults in `commons/src/main/res/values/colors.xml`; Material You (wallpaper colors) is off by
  default (`BaseConfig.isSystemThemeEnabled`). Customize colors in Settings still works.
- **Font:** Nunito (from the shared kit), turned on once on first run by `helpers/ScooterLook.kt`.
- **What's new:** the shared Scooter kit in `app/src/main/assets/whats-new/` (don't restyle it). For each update, add
  notes at the TOP of `whatsnew.html` with `update` = the new number and bump `WHATS_NEW_VERSION` in `ScooterLook.kt`.
  Each note shows once; a fresh install shows nothing; Settings › What's new shows all of them.

## The texting-app link (Scooter Household)

`link/TextLink.kt` is the Scooter Texts half of Household's texting-app link (contract:
`docs/texting-app-link.md` in the Household repo). Household finds it by the action `com.scooter.TEXT_LINK` and calls
`hello`, `draft` and `send`.
- Only `com.scooter.household(.test)` signed with Household's key, and only while Scooter Texts is the default
  texting app. At most 20 calls a minute and 10 sends an hour. The same `requestId` gets its first answer again for a day.
- `draft` uses the app's own draft store and never replaces a draft he typed (`hasDraft`). Household's drafts are
  recognised by a SHA-256 fingerprint, so the words are kept nowhere else.
- `send` uses the Send button's sending code (`sendMessageForOutcome` in `messaging/Messaging.kt`).
- The rules are in `link/TextLinkRules.java`, tested by `app/src/test/java/.../link/TextLinkRulesTest.java`.

## Building it yourself

Requires JDK 17 and the Android SDK.

```bash
./gradlew assembleFossDebug
```

The APK ends up in `app/build/outputs/apk/foss/debug/`.

Unit tests: `./gradlew testFossDebugUnitTest`.

## Credits and license

Scooter Texts is based on [Fossify Messages](https://github.com/FossifyOrg/Messages) and
[Fossify Commons](https://github.com/FossifyOrg/Commons) (copied into the `commons/` folder),
both licensed under the GNU General Public License v3.0.
Scooter Texts is also licensed under the [GPL-3.0](LICENSE).
