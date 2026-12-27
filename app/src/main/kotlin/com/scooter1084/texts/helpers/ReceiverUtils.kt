package com.scooter1084.texts.helpers

import android.content.Context
import com.scooter1084.texts.extensions.config

object ReceiverUtils {

    fun isMessageFilteredOut(context: Context, body: String): Boolean {
        for (blockedKeyword in context.config.blockedKeywords) {
            // an empty word (from a list with ",," in it, or only spaces typed) is in every text: it blocks nothing
            if (blockedKeyword.isBlank()) continue
            if (body.contains(blockedKeyword, ignoreCase = true)) {
                return true
            }
        }

        return false
    }
}
