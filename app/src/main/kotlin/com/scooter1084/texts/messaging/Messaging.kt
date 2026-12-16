package com.scooter1084.texts.messaging

import android.content.Context
import android.telephony.SmsMessage
import android.util.Patterns
import android.widget.Toast.LENGTH_LONG
import com.klinker.android.send_message.Settings
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.getConversations
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.extensions.insertOrUpdateConversation
import com.scooter1084.texts.extensions.messagingUtils
import com.scooter1084.texts.extensions.shortcutHelper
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
 * The same sending as [sendMessageCompat] (the Send button's path), but it says how it went. With
 * [showErrors] false it shows no toasts (the texting-app link answers Household instead). With [throwOnError]
 * an SMS error is thrown after the toast, as before, and so is a picture message that couldn't be handed over.
 * A picture, group or long text that couldn't be handed over (or nobody to send to) is FAILED, never HANDED_OFF.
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
    // nobody to send to (e.g. the chat's people hadn't loaded yet): nothing goes, and the caller keeps the words
    if (addresses.none { it.isNotBlank() }) {
        if (showErrors) toast(id = R.string.empty_destination_address, length = LENGTH_LONG)
        if (throwOnError) throw SmsException(EMPTY_DESTINATION_ADDRESS)
        return SendOutcome.FAILED
    }

    var outcome = SendOutcome.HANDED_OFF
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
        val handedOff = when {
            media.any { it == null } -> false
            media.isEmpty() -> messagingUtils.sendMmsMessage(text, addresses, null, settings, null, showErrors)
            // each attachment goes as its own picture message (fewer hit the carrier's size limit), the words with
            // the last one; if one can't be handed over, the rest aren't tried
            else -> media.withIndex().all { (index, part) ->
                val words = if (index == media.lastIndex) text else ""
                messagingUtils.sendMmsMessage(words, addresses, part, settings, null, showErrors)
            }
        }
        if (!handedOff) {
            // reported, so the caller keeps the words (as a draft or back in the box) and says it wasn't sent
            outcome = SendOutcome.FAILED
            if (throwOnError) throw SmsException(ERROR_SENDING_MESSAGE)
        }
    } else {
        try {
            messagingUtils.sendSmsMessage(
                text = text,
                addresses = addresses.toSet(),
                subId = settings.subscriptionId,
                requireDeliveryReport = settings.deliveryReports,
                messageId = messageId
            )
        } catch (e: SmsException) {
            outcome = if (e.errorCode == EMPTY_DESTINATION_ADDRESS) {
                SendOutcome.BAD_NUMBER
            } else {
                SendOutcome.FAILED
            }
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
                }
            }
            if (throwOnError) throw e
        } catch (e: Exception) {
            outcome = SendOutcome.FAILED
            if (showErrors) {
                showErrorToast(e)
            }
            if (throwOnError) throw e
        }
    }
    val handedOff = outcome == SendOutcome.HANDED_OFF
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
    return outcome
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
