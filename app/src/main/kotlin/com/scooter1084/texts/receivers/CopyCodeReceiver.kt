package com.scooter1084.texts.receivers

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import com.scooter1084.texts.R

/** The "Copy 123456" button on a notification: puts the sign-in code on the clipboard. Does not mark the text read. */
class CopyCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = intent.getStringExtra(CODE) ?: return
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.verification_code), code))
            // Android 13 and newer show their own "copied" note
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, R.string.code_copied, Toast.LENGTH_SHORT).show()
            }
        } catch (_: Exception) {
            Toast.makeText(context, org.fossify.commons.R.string.unknown_error_occurred, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        const val CODE = "code"
    }
}
