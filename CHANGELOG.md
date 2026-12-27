# Changelog

## Unreleased
- Fix: a text sent from the watch with an Undo time set still goes when the watch app is left or the wrist is lowered
  during the wait (it used to be cancelled without a word). In a chat it shows as a bubble at once, with a small Undo.
  Leaving the chat for another screen doesn't stop it either. If the phone doesn't confirm it, or the watch closes the
  app part-way, a card shows the words; nothing is sent again by itself.
- Fix: a new text shows in its chat while that chat is open on the watch (it used to wait until you backed out and
  went in again). One that comes while the watch app is out of sight shows, and is marked read, when you're back.
- Watch: a short buzz when it starts listening, for Talk in a chat and the listening screen. The buzz was in the code
  but the watch app lacked the vibrate permission, so it never happened. A chat says "Getting ready…" until then.
- Watch: with the Undo time Off, a text goes at the tap on Send, also when the watch app was just opened from a new
  text's card (it used to count down 5 seconds until the phone had answered), and lowering the wrist doesn't stop it.
  If the phone doesn't confirm it after the app is left, a card says so. "Sent" shows before the phone updates its lists.
- Notification reply: the reply shows as soon as the text is handed over, before the chat list is updated.
- Comment: touch and hold a text, picture or video, then Comment (in the ⋮ menu). It goes out as an ordinary text
  whose first line quotes what it answers (↪ “words”, cut at about 60 letters on a whole word; or ↪ your/my/Name's
  picture from Tuesday). That line shows as a small tinted box at the top of the bubble; tapping it scrolls to the
  quoted text and blinks it. A "Commenting on …" strip with ✕ sits above the box while writing; Undo puts the comment
  back as a comment. Reactions to a comment quote only its own words.
- New chat: Group text and Several people sit side by side on one line, each a two-line pill (name, then what it
  does). The Suggestions bubbles follow what's typed (name, or number when only digits are typed); with none matching,
  the row and its title go. Suggestions (here and in Add people) never include people whose chat is hidden.
- Picture viewer (phone): one tap hides Close, the counter, Open with and the system bars (a swipe from the edge
  shows the bars for a moment); another tap brings them back. The chat hands the viewer the pictures and videos it is
  showing, in order, so swiping between them works at once; the chat's older ones are added only when the full list
  has all of those in it.
- Watch: the big picture screen swipes between the chat's pictures and videos (a watch pager, so a swipe right on the
  first one still goes back), with a 2 / 5 counter that a tap hides. Zoomed in, a swipe moves the picture instead.
- Scooter Keyboard stickers (and other keyboard pictures and GIFs) can be sent from the message box, and pasted
  pictures go in as attachments.
- React shows the Scooter stickers (the same 23 as Scooter Keyboard). A sticker reaction goes out as the sticker
  itself, a small picture, so everyone sees the real sticker; here it shows under the text it is about.
- Reactions to pictures, videos and other attachments, sent the way other phones write them (Loved an image). Theirs
  show under the newest picture or video of that kind; yours under the one you picked.
- Watch: a picture opened big zooms with the crown or a double-tap (up to 5x) and pans when zoomed. A video's ▶ asks
  the phone for it (up to 15 MB; never from locked, hidden or Spam chats); it is streamed over the watch's own
  connection with a one-time ticket and plays on the watch. The last two are kept so playing again is instant.
- Watch listening: Talk in a chat and the full listening screen stop about 1.3 s after you stop talking (3 s after
  "to", "and"…; it used to wait 12-15 s of quiet). Press and hold Talk or the mic to listen only while your finger is
  on it. Tapping the draft box stops listening. The listening screen has ⌫ (remove the last word) and ⌨ (keyboard).
- Watch speed: a quick watch app (built for speed, same pairing) alongside the test build; a chat opened before shows
  its texts straight away while the newest come; the phone answers before marking a chat read; name searches reuse the
  address book for 5 minutes.
- After a send clears the message box, the keyboard is told the box starts over (so a keyboard can stop voice typing).
- Fix: pictures in a chat show whole instead of having their right side cut off.
- Fix: a scheduled text to someone new is sent even after their chat gets its real thread.
- Fix: a scheduled text that didn't go out stays in the chat (Send now, Change, Delete) instead of disappearing.
- Fix: the weekly backup fails instead of "saving" an empty backup when texts can't be read, and keeps the older
  backups when a new one is much smaller.
- Fix: Copy code picks the number nearest the word "code" (not "card ending 4321"), and finds codes like "G-582914".
- The texting-app link for Scooter Household: a text said to Hey Scooter on the watch or the locked phone is saved as
  a draft in that person's conversation (never over a draft you typed), and sent after you say "yes" to "Send it?".
  Only Scooter Household may use it, only while Scooter Texts is your default texting app.
- First version of Scooter Texts, based on Fossify Messages 1.10.2 and Fossify Commons 7.1.3.
- New name, app ID (`com.scooter1084.texts`), icon and default blue color.
- The Scooter look, like Household, Weather and Alarm: tangerine orange, cream background, navy text, the Nunito font,
  and the shared Scooter "What's new" card (once per update, all of them in Settings › What's new).
- Removed Fossify's modified-app warning, donation/rating prompts and Fossify links from the About screen.
