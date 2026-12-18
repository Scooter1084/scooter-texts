package com.scooter1084.texts.messaging

import android.content.Context
import android.telephony.SmsMessage
import android.util.Patterns
import android.widget.Toast.LENGTH_LONG
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.klinker.android.send_message.Settings
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getNameFromAddress
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagingUtils
import com.scooter1084.texts.extensions.shortcutHelper
import com.scooter1084.texts.helpers.ChatSends
import com.scooter1084.texts.helpers.refreshConversations
import com.scooter1084.texts.messaging.SmsException.Companion.EMPTY_DESTINATION_ADDRESS
import com.scooter1084.texts.messaging.SmsException.Companion.ERROR_PERSISTING_MESSAGE
import com.scooter1084.texts.messaging.SmsException.Companion.ERROR_SENDING_MESSAGE
import com.scooter1084.texts.models.Attachment

@Deprecated("TODO: Move/rewrite messaging config code into the app.")
fun Context.getSendMessageSettings(): Settings {
    val settings = Settings()
    settings.useSystemSending = true
    settings.deliveryReports = config.enableDeliveryReports
    settings.sendLongAsMms = config.sendLongMessageMMS
    settings.sendLongAsMmsAfter = 1
    settings.group = config.sendGroupMessageMMS
    return settings
}

fun Context.isLongMmsMessage(text: String, settings: Settings = getSendMessageSettings()): Boolean {
    val data = SmsMessage.calculateLength(text, false)
    val numPages = data.first()
    return numPages > settings.sendLongAsMmsAfter && settings.sendLongAsMms
}

/** Sends the message using the in-app SmsManager API wrappers if it's an SMS or using android-smsmms for MMS. */
fun Context.sendMessageCompat(
    text: String,
    addresses: List<String>,
    subId: Int?,
    attachments: List<Attachment>,
    messageId: Long? = null,
    throwOnError: Boolean = false,
) {
    sendMessageForOutcome(text, addresses, subId, attachments, messageId, showErrors = true, throwOnError)
}

/** How handing a text to the phone went (Scooter Texts: the texting-app link needs to know). */
enum class SendOutcome { HANDED_OFF, BAD_NUMBER, FAILED }

/**
 * How handing a text to the phone went, and what of it didn't go. When only part of it went, [outcome] is
 * HANDED_OFF (someone already has part of it, so it must never be sent again whole) and [partly] is true: the rest
 * says what didn't go.
 */
class SendReport(
    val outcome: SendOutcome,
    /** The photos and files that weren't handed over, by their place in the list given. */
    val filesNotSent: List<Int> = emptyList(),
    /** False when the words didn't go (they go with the last photo, so they don't when it doesn't). */
    val wordsSent: Boolean = outcome == SendOutcome.HANDED_OFF,
    /** A group text sent to each person separately didn't go to these people (their own chat shows it as not sent). */
    val notReached: List<String> = emptyList(),
    /** Members of a group text sent separately that aren't phone numbers (an email address): never tried. */
    val skipped: List<String> = emptyList(),
    /**
     * A group text sent separately that went to nobody: its copy in the group chat, shown as not sent. Sent again,
     * it should go in that place (as the resend), so it only goes to the people whose copy didn't go.
     */
    val retryIn: Long? = null,
) {
    /** Some of it went, but not all of it. */
    val partly: Boolean
        get() = outcome == SendOutcome.HANDED_OFF &&
            (filesNotSent.isNotEmpty() || notReached.isNotEmpty() || skipped.isNotEmpty())
}

/**
 * The same sending as [sendMessageCompat] (the Send button's path), but it says how it went. With
 * [showErrors] false it shows no toasts (the texting-app link answers Household instead). With [throwOnError]
 * an SMS error is thrown after the toast, as before, and so is a picture message that couldn't be handed over.
 * A picture, group or long text that couldn't be handed over (or nobody to send to) is FAILED, never HANDED_OFF.
 * One that only partly went is HANDED_OFF, so it is never sent again whole; with [showErrors] the user is told
 * what didn't go (use [sendMessageForReport] to keep what didn't go and send it again). Try again ([messageId]) only
 * goes while that text still shows as not sent; otherwise nothing goes, and it is FAILED.
 */
fun Context.sendMessageForOutcome(
    text: String,
    addresses: List<String>,
    subId: Int?,
    attachments: List<Attachment>,
    messageId: Long? = null,
    showErrors: Boolean = true,
    throwOnError: Boolean = false,
): SendOutcome {
    val report = sendMessageForReport(text, addresses, subId, attachments, messageId, showErrors, throwOnError)
    if (report.partly && showErrors) tellPartlySent(report, addresses)
    return report.outcome
}

/**
 * The sending itself: the same as [sendMessageForOutcome], but the answer also says what of it didn't go when only
 * part of it went. Then nothing is thrown, even with [throwOnError] (something went), and nothing is said here: the
 * caller tells the user (see [partlySentNote]).
 */
fun Context.sendMessageForReport(
    text: String,
    addresses: List<String>,
    subId: Int?,
    attachments: List<Attachment>,
    messageId: Long? = null,
    showErrors: Boolean = true,
    throwOnError: Boolean = false,
): SendReport {
    // nobody to send to (e.g. the chat's people hadn't loaded yet): nothing goes, and the caller keeps the words
    if (addresses.none { it.isNotBlank() }) {
        if (showErrors) toast(id = R.string.empty_destination_address, length = LENGTH_LONG)
        if (throwOnError) throw SmsException(EMPTY_DESTINATION_ADDRESS)
        return SendReport(SendOutcome.FAILED)
    }
    // a sender that can't take a reply (letters, like a company's name, or "Unknown sender" for a text that came
    // with no number): nothing is ever sent to it, from anywhere (the chat, a reaction, a notification, the watch)
    if (addresses.any { isShortCodeWithLetters(it) }) {
        if (showErrors) toast(id = R.string.invalid_short_code, length = LENGTH_LONG)
        if (throwOnError) throw SmsException(EMPTY_DESTINATION_ADDRESS)
        return SendReport(SendOutcome.FAILED)
    }

    var report = SendReport(SendOutcome.HANDED_OFF)
    val settings = getSendMessageSettings()
    if (subId != null) {
        settings.subscriptionId = subId
    }

    val messagingUtils = messagingUtils
    val isMms = attachments.isNotEmpty() || isLongMmsMessage(text, settings)
            || addresses.size > 1 && settings.group
    if (isMms) {
        // A plain text that failed is sent again in its own place only as a plain text: its number means nothing
        // among picture texts (the one with that number would be deleted), so a picture text always goes as new.
        // Every photo and file is read first: if any can't be, nothing of the text is sent (not the words without it).
        val media = attachments.map { messagingUtils.readMmsMedia(it, showErrors) }
        report = when {
            media.any { it == null } -> SendReport(SendOutcome.FAILED)
            media.isEmpty() -> {
                val handedOff = messagingUtils.sendMmsMessage(text, addresses, null, settings, null, showErrors)
                SendReport(if (handedOff) SendOutcome.HANDED_OFF else SendOutcome.FAILED)
            }
            else -> {
                // each attachment goes as its own picture message (fewer hit the carrier's size limit), the words
                // with the last one; if one can't be handed over, the rest aren't tried
                val firstNotSent = media.indices.firstOrNull { index ->
                    val words = if (index == media.lastIndex) text else ""
                    !messagingUtils.sendMmsMessage(words, addresses, media[index], settings, null, showErrors)
                } ?: -1
                when {
                    firstNotSent < 0 -> SendReport(SendOutcome.HANDED_OFF)
                    firstNotSent == 0 -> SendReport(SendOutcome.FAILED)
                    // some went: only that one and the ones after it didn't, and the words (they go with the last)
                    else -> SendReport(
                        SendOutcome.HANDED_OFF,
                        filesNotSent = (firstNotSent until media.size).toList(),
                        wordsSent = false,
                    )
                }
            }
        }
        if (report.outcome != SendOutcome.HANDED_OFF) {
            // reported, so the caller keeps the words (as a draft or back in the box) and says it wasn't sent
            if (throwOnError) throw SmsException(ERROR_SENDING_MESSAGE)
        }
    } else {
        try {
            val sent = messagingUtils.sendSmsMessage(
                text = text,
                addresses = addresses.toSet(),
                subId = settings.subscriptionId,
                requireDeliveryReport = settings.deliveryReports,
                messageId = messageId
            )
            report = SendReport(SendOutcome.HANDED_OFF, notReached = sent.notReached, skipped = sent.skipped)
        } catch (e: SmsException) {
            report = SendReport(
                if (e.errorCode == EMPTY_DESTINATION_ADDRESS) SendOutcome.BAD_NUMBER else SendOutcome.FAILED,
                retryIn = messagingUtils.groupCopyNotSent,
            )
            if (showErrors) {
                when (e.errorCode) {
                    EMPTY_DESTINATION_ADDRESS -> toast(
                        id = R.string.empty_destination_address,
                        length = LENGTH_LONG
                    )

                    ERROR_PERSISTING_MESSAGE -> toast(
                        id = R.string.unable_to_save_message,
                        length = LENGTH_LONG
                    )

                    ERROR_SENDING_MESSAGE -> toast(
                        msg = getString(
                            R.string.sms_preparation_error_details,
                            getString(R.string.message_not_sent_short),
                            e.errorCode
                        ),
                        length = LENGTH_LONG
                    )

                    // Try again on a text that went, or is going, from somewhere else meanwhile (or was deleted)
                    MessagingUtils.NOT_FAILED_ANY_MORE -> toast(
                        id = R.string.resend_not_failed_any_more,
                        length = LENGTH_LONG
                    )

                    // Try again on a group text when who already got it isn't known
                    MessagingUtils.GROUP_NOT_KNOWN -> toast(
                        id = R.string.resend_group_not_known,
                        length = LENGTH_LONG
                    )
                }
            }
            if (throwOnError) throw e
        } catch (e: Exception) {
            report = SendReport(SendOutcome.FAILED, retryIn = messagingUtils.groupCopyNotSent)
            if (showErrors) {
                showErrorToast(e)
            }
            if (throwOnError) throw e
        }
    }
    val handedOff = report.outcome == SendOutcome.HANDED_OFF
    ensureBackgroundThread {
        val threadId = getThreadId(addresses.toSet())
        shortcutHelper.reportSendMessageUsage(threadId)
        // the chat's row in the chat list shows the text just sent straight away, as a new text's row does (see
        // SmsReceiver.updateChatList): the list otherwise waited for its next full read of every chat on the phone
        if (handedOff && threadId > 0L) {
            try {
                getConversations(threadId).firstOrNull()?.let { insertOrUpdateConversation(it) }
            } catch (_: Exception) {
                // the list's full read brings it up to date instead
            }
            refreshConversations()
        }
    }
    return report
}

/**
 * In plain words, what of a text didn't go when only part of it went (names, not numbers, where the contact is
 * known). [filesKept]: the photos and files that didn't go, and the words with them, were put back in the chat's
 * message box (otherwise nothing of them was kept).
 */
fun Context.partlySentNote(report: SendReport, filesKept: Boolean): String {
    val notes = mutableListOf<String>()
    if (report.filesNotSent.isNotEmpty()) {
        notes.add(getString(if (filesKept) R.string.partly_sent_files_kept else R.string.partly_sent_files_lost))
    }
    if (report.notReached.isNotEmpty()) {
        val one = report.notReached.size == 1
        notes.add(getString(if (one) R.string.partly_sent_not_to_one else R.string.partly_sent_not_to_many, namesOf(report.notReached)))
    }
    if (report.skipped.isNotEmpty()) {
        val one = report.skipped.size == 1
        notes.add(getString(if (one) R.string.partly_sent_skipped_one else R.string.partly_sent_skipped_many, namesOf(report.skipped)))
    }
    return notes.joinToString(" ")
}

private fun Context.namesOf(addresses: List<String>): String = addresses.joinToString(", ") {
    try {
        getNameFromAddress(it)
    } catch (_: Exception) {
        it
    }
}

/**
 * Only part of a text went, and nothing of it was kept to send again (a scheduled text, a reply from a notification):
 * the user is told what didn't go, on the screen when the app is showing, otherwise in a notification.
 */
private fun Context.tellPartlySent(report: SendReport, addresses: List<String>) {
    try {
        val note = partlySentNote(report, filesKept = false)
        val showing = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        if (showing) {
            toast(msg = note, length = LENGTH_LONG)
        } else {
            ChatSends.tellPartlySent(this, addresses, getThreadId(addresses.toSet()), note)
        }
    } catch (_: Throwable) {
        // never stops the sending: what went, went
    }
}

/**
 * Check if a given "address" is a short code.
 * There's not much info available on these special numbers, even the wikipedia page (https://en.wikipedia.org/wiki/Short_code)
 * contains outdated information regarding max number of digits. The exact parameters for short codes can vary by country and by carrier.
 */
fun isShortCodeWithLetters(address: String): Boolean {
    if (Patterns.EMAIL_ADDRESS.matcher(address).matches()) {
        // emails are not short codes: https://github.com/FossifyOrg/Messages/issues/115
        return false
    }

    return address.any { it.isLetter() }
}
