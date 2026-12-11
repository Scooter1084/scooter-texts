package com.scooter1084.texts.helpers

import android.content.Context
import android.provider.Telephony.Mms
import android.provider.Telephony.Sms
import com.scooter1084.texts.models.ExtrasBackup
import com.scooter1084.texts.models.StarBackup

/** Puts nicknames and stars into a backup, and brings them back when a backup is restored. */
object BackupExtras {
    /** The extras to add to a backup, or null when there are none. */
    fun collect(context: Context): ExtrasBackup? {
        val nicknames = Nicknames(context).all()
        val stars = Stars(context).all().map { star ->
            StarBackup(
                isMms = star.key.startsWith("mms_"),
                date = star.date,
                body = star.body,
                who = star.who,
                starredAt = star.starredAt,
            )
        }
        if (nicknames.isEmpty() && stars.isEmpty()) return null
        return ExtrasBackup(nicknames = nicknames, stars = stars)
    }

    /**
     * Restores nicknames (keeping existing ones) and stars the texts that match. Call after the texts are restored.
     * Returns how many nicknames and stars there were to bring back.
     */
    fun restore(context: Context, extras: ExtrasBackup): Int {
        Nicknames(context).restore(extras.nicknames)
        val stars = Stars(context)
        var starred = 0
        extras.stars.forEach { star ->
            val found = if (star.isMms) findMms(context, star) else findSms(context, star)
            found?.let { (key, threadId) ->
                stars.restore(key, threadId, star.body, star.who, star.date, star.starredAt)
                starred++
            }
        }
        return extras.nicknames.size + starred
    }

    /** The text sent or received in the same second with the same words. */
    private fun findSms(context: Context, star: StarBackup): Pair<String, Long>? = try {
        val from = star.date.toLong() * MILLIS
        context.contentResolver.query(
            Sms.CONTENT_URI,
            arrayOf(Sms._ID, Sms.THREAD_ID, Sms.BODY),
            "${Sms.DATE} >= ? AND ${Sms.DATE} < ?",
            arrayOf(from.toString(), (from + MILLIS).toString()),
            null
        )?.use { cursor ->
            var match: Pair<String, Long>? = null
            while (match == null && cursor.moveToNext()) {
                // stars keep only the start of long texts, so compare just that much
                if (cursor.getString(2).orEmpty().take(STAR_BODY) == star.body) match = "sms_${cursor.getLong(0)}" to cursor.getLong(1)
            }
            match
        }
    } catch (_: Exception) {
        null
    }

    /** Picture texts keep their time in seconds; the first one from that second is taken. */
    private fun findMms(context: Context, star: StarBackup): Pair<String, Long>? = try {
        context.contentResolver.query(
            Mms.CONTENT_URI,
            arrayOf(Mms._ID, Mms.THREAD_ID),
            "${Mms.DATE} = ?",
            arrayOf(star.date.toString()),
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) "mms_${cursor.getLong(0)}" to cursor.getLong(1) else null
        }
    } catch (_: Exception) {
        null
    }

    private const val MILLIS = 1000L
    private const val STAR_BODY = 500
}
