package com.scooter1084.texts.activities

import com.scooter1084.texts.R

/**
 * One chat in a pop-up window over whatever is on screen, opened by tapping a text's notification.
 * It is the normal chat screen (same Send, Undo time and lock). It closes once a text has really
 * gone out, or when its title bar is swiped away.
 */
class PopupChatActivity : ThreadActivity() {
    override val isPopup = true

    // the app sets its colour theme while starting; the pop-up look is laid on top of it each time
    override fun setTheme(resid: Int) {
        super.setTheme(resid)
        theme.applyStyle(R.style.PopupChatOverlay, true)
    }
}
