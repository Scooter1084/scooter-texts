package com.scooter1084.texts.activities

/**
 * One chat shown in Android's floating chat bubble. It is the normal chat screen with two
 * differences: opening it does not clear the notification (that would close the bubble), and once
 * a text has really gone out the bubble closes itself. Nothing is sent any other way than in the
 * normal chat: Send, then the Undo time.
 */
class BubbleChatActivity : ThreadActivity() {
    override val isBubble = true
}
