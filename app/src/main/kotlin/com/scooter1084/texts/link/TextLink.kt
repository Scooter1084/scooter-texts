package com.scooter1084.texts.link

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.draftsDB
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.messagesDB
import com.scooter1084.texts.extensions.removeDiacriticsIfNeeded
import com.scooter1084.texts.extensions.subscriptionManagerCompat
import com.scooter1084.texts.extensions.updateLastConversationMessage
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.helpers.refreshMessages
import com.scooter1084.texts.messaging.SendOutcome
import com.scooter1084.texts.messaging.sendMessageForOutcome
import com.scooter1084.texts.models.Draft
import org.fossify.commons.helpers.ensureBackgroundThread
import java.security.MessageDigest

/**
 * The texting-app link: lets Scooter Household save a text said to the watch or the locked phone as a real draft in
 * that person's conversation, and send it after Scooter says "yes" to "Send it?". Household finds it by the action
 * com.scooter.TEXT_LINK. It answers only through call(): hello, draft, send (docs/texting-app-link.md, Household repo).
 *
 * Only Household (signed with Household's key) may call it, and only while this is the default texting app. It never
 * logs the words and sends nothing to any server.
 */
class TextLink : ContentProvider() {

    private val limits = TextLinkRules.Limits()
    private var answerMemory: TextLinkRules.Answers? = null
    private val lock = Any()

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val context = context ?: return no(TextLinkRules.FAILED)
        if (!callerMayUseLink(context)) return no(TextLinkRules.NOT_ALLOWED)

        return synchronized(lock) {
            try {
                answer(context, method, extras)
            } catch (_: Exception) {
                // Never let an error reach Household as a crash; it keeps its note instead.
                no(TextLinkRules.FAILED)
            }
        }
    }

    private fun answer(context: Context, method: String, extras: Bundle?): Bundle {
        val now = System.currentTimeMillis()
        if (method == TextLinkRules.HELLO) {
            return if (limits.allowCall(now)) hello(context) else no(TextLinkRules.BUSY)
        }
        if (method != TextLinkRules.DRAFT && method != TextLinkRules.SEND) {
            return no(TextLinkRules.FAILED)
        }

        val requestId = extras?.getString(EXTRA_REQUEST_ID)
        val memory = rememberedAnswers(context, now)
        memory.get(method, requestId, now)?.let { return fromCode(it) }

        if (!limits.allowCall(now)) return no(TextLinkRules.BUSY)

        val code = if (method == TextLinkRules.DRAFT) {
            draft(context, extras)
        } else {
            send(context, extras, now)
        }
        // "busy" isn't kept, so the same request may try again once the limit has passed.
        if (code != TextLinkRules.BUSY) {
            memory.put(method, requestId, code, now)
            prefs(context).edit().putString(PREF_ANSWERS, memory.save()).apply()
        }
        return fromCode(code)
    }

    private fun hello(context: Context) = Bundle().apply {
        putBoolean(KEY_OK, true)
        putBoolean(TextLinkRules.DRAFT, true)
        // "Let Household send texts" in Settings, Handy extras
        putBoolean(TextLinkRules.SEND, context.config.householdMaySend)
        putString(KEY_APP, TextLinkRules.APP_NAME)
    }

    // ---- draft ----

    private fun draft(context: Context, extras: Bundle?): String {
        val number = TextLinkRules.cleanNumber(extras?.getString(EXTRA_NUMBER)) ?: return TextLinkRules.BAD_NUMBER
        val body = TextLinkRules.cleanBody(extras?.getString(EXTRA_BODY)) ?: return TextLinkRules.FAILED

        // Makes the conversation if there isn't one yet.
        val threadId = context.getThreadId(number)
        if (threadId == 0L) return TextLinkRules.FAILED
        if (isPrivateOrSpam(context, threadId)) return TextLinkRules.NOT_ALLOWED

        val existing = context.draftsDB.getDraftById(threadId)?.body.orEmpty()
        val marks = prefs(context)
        val householdFingerprint = marks.getString(markKey(threadId), null)
        if (!TextLinkRules.maySaveDraft(existing, householdFingerprint)) {
            // He typed that draft himself: leave it alone.
            marks.edit().remove(markKey(threadId)).apply()
            return TextLinkRules.HAS_DRAFT
        }

        context.draftsDB.insertOrUpdate(Draft(threadId = threadId, body = body, date = System.currentTimeMillis()))
        markHouseholdDraft(context, threadId, body)
        refreshConversations()
        return TextLinkRules.OK
    }

    // ---- send ----

    @SuppressLint("MissingPermission")
    private fun send(context: Context, extras: Bundle?, now: Long): String {
        // Sending only while "Let Household send texts" is on (Settings, Handy extras); drafts always work.
        if (!context.config.householdMaySend) return TextLinkRules.NOT_ALLOWED
        val number = TextLinkRules.cleanNumber(extras?.getString(EXTRA_NUMBER)) ?: return TextLinkRules.BAD_NUMBER
        val body = TextLinkRules.cleanBody(extras?.getString(EXTRA_BODY)) ?: return TextLinkRules.FAILED
        // A locked, hidden or spam chat: the same as the watch's send, nothing goes there from outside the app.
        if (isPrivateOrSpam(context, context.getThreadId(number))) return TextLinkRules.NOT_ALLOWED
        if (!limits.allowSend(now)) return TextLinkRules.BUSY

        // The same choices the notification's Reply makes: his "simple characters" setting and the SIM he picked
        // for this number.
        val text = context.removeDiacriticsIfNeeded(body)
        var subscriptionId: Int? = null
        val sims = try {
            context.subscriptionManagerCompat().activeSubscriptionInfoList
        } catch (_: SecurityException) {
            null
        }
        if ((sims?.size ?: 0) > 1) {
            sims?.getOrNull(context.config.getUseSIMIdAtNumber(number))?.let { subscriptionId = it.subscriptionId }
        }

        // It waits for his Undo time first, with an Undo button on a notification (none set: it goes now).
        if (HouseholdSends.hold(context, number, text, subscriptionId, said = body)) return TextLinkRules.OK
        // no Undo button could be shown: it waits as a draft instead of going unseen
        if (!HouseholdSends.undoCanShow(context)) return draft(context, extras).let { TextLinkRules.NOT_ALLOWED }

        // The Send button's own sending code: SMS, or MMS when his settings say so (long texts).
        val outcome = context.sendMessageForOutcome(
            text = text,
            addresses = listOf(number),
            subId = subscriptionId,
            attachments = emptyList(),
            showErrors = false
        )
        return when (outcome) {
            SendOutcome.HANDED_OFF -> {
                afterSent(context, number, body)
                TextLinkRules.OK
            }

            SendOutcome.BAD_NUMBER -> TextLinkRules.BAD_NUMBER
            SendOutcome.FAILED -> TextLinkRules.FAILED
        }
    }

    private fun isPrivateOrSpam(context: Context, threadId: Long): Boolean {
        if (threadId == 0L) return false
        val flags = context.chatFlags
        return flags.isLocked(threadId) || flags.isHidden(threadId) || flags.isSpam(threadId)
    }

    // ---- who may call ----

    private fun callerMayUseLink(context: Context): Boolean {
        val caller = try {
            callingPackage
        } catch (_: SecurityException) {
            null
        }
        if (!TextLinkRules.isHouseholdPackage(caller)) return false
        return TextLinkRules.mayCall(caller, isSignedByHousehold(context, caller!!), isDefaultTextingApp(context))
    }

    @Suppress("DEPRECATION")
    @SuppressLint("PackageManagerGetSignatures")
    private fun isSignedByHousehold(context: Context, pkg: String): Boolean {
        val pm = context.packageManager
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.hasSigningCertificate(
                    pkg,
                    TextLinkRules.hexToBytes(TextLinkRules.HOUSEHOLD_CERT_SHA256),
                    PackageManager.CERT_INPUT_SHA256
                )
            } else {
                val signatures = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures.orEmpty()
                val digest = signatures.map { MessageDigest.getInstance("SHA-256").digest(it.toByteArray()) }
                TextLinkRules.anyIsHouseholdCert(digest)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isDefaultTextingApp(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roles = context.getSystemService(RoleManager::class.java)
                roles != null && roles.isRoleAvailable(RoleManager.ROLE_SMS) && roles.isRoleHeld(RoleManager.ROLE_SMS)
            } else {
                Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
            }
        } catch (_: Exception) {
            false
        }
    }

    // ---- small helpers ----

    private fun rememberedAnswers(context: Context, now: Long): TextLinkRules.Answers {
        return answerMemory ?: TextLinkRules.Answers.load(prefs(context).getString(PREF_ANSWERS, null), now)
            .also { answerMemory = it }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun markKey(threadId: Long) = PREF_MARK_PREFIX + threadId

    private fun fromCode(code: String) =
        if (code == TextLinkRules.OK) Bundle().apply { putBoolean(KEY_OK, true) } else no(code)

    private fun no(reason: String) = Bundle().apply {
        putBoolean(KEY_OK, false)
        putString(KEY_REASON, reason)
    }

    // It answers only through call().
    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        private const val EXTRA_NUMBER = "number"
        private const val EXTRA_BODY = "body"
        private const val EXTRA_REQUEST_ID = "requestId"
        private const val KEY_OK = "ok"
        private const val KEY_REASON = "reason"
        private const val KEY_APP = "app"

        /** Request ids with their answers, and which drafts Household saved (by fingerprint, never the words). */
        private const val PREFS = "scooter_text_link"
        private const val PREF_ANSWERS = "answers"
        private const val PREF_MARK_PREFIX = "household_draft_"

        /** After a Household text was handed to the phone: its draft goes, and it shows in the chat. */
        fun afterSent(context: Context, number: String, sentBody: String) {
            val threadId = context.getThreadId(number)
            removeHouseholdDraft(context, threadId, sentBody)
            ensureBackgroundThread { showInConversation(context, threadId) }
        }

        /** Remembers that Household saved this draft (by fingerprint, never the words). */
        fun markHouseholdDraft(context: Context, threadId: Long, body: String) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(PREF_MARK_PREFIX + threadId, TextLinkRules.fingerprint(body)).apply()
        }

        private fun removeHouseholdDraft(context: Context, threadId: Long, sentBody: String) {
            if (threadId == 0L) return
            val marks = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val fingerprint = marks.getString(PREF_MARK_PREFIX + threadId, null) ?: return
            val draft = context.draftsDB.getDraftById(threadId)?.body
            if (TextLinkRules.removeDraftAfterSend(draft, fingerprint, sentBody)) {
                context.draftsDB.delete(threadId)
                marks.edit().remove(PREF_MARK_PREFIX + threadId).apply()
            }
        }

        /** Like the notification's Reply: the sent text shows in the conversation and the list like any he sent. */
        private fun showInConversation(context: Context, threadId: Long) {
            try {
                if (threadId != 0L) {
                    context.getMessages(threadId = threadId, includeScheduledMessages = false, limit = 1)
                        .lastOrNull()?.let { context.messagesDB.insertOrUpdate(it) }
                    context.updateLastConversationMessage(threadId)
                }
            } catch (_: Exception) {
                // The text is already on its way; the list catches up the next time it opens.
            }
            refreshMessages()
            refreshConversations()
        }

        /** Is this the draft Household saved in that conversation? (Used when a conversation opens.) */
        fun isHouseholdDraft(context: Context, threadId: Long, draftBody: String?): Boolean {
            val fingerprint = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(PREF_MARK_PREFIX + threadId, null)
            return TextLinkRules.isHouseholdDraft(draftBody, fingerprint)
        }
    }
}
