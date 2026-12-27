package com.scooter1084.texts.helpers

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.TextUtils
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.fossify.commons.extensions.getTimeFormat
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.models.Message
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Save as PDF (the chat's More… sheet): the chat's texts, with who wrote each, the day and time, and small copies
 * of the pictures, laid out as pages. The phone's own print screen opens with it, and "Save as PDF" there saves it
 * (or a printer prints it). All of it is made on the phone: nothing goes online.
 */
object ChatPdf {
    /** The most texts on the pages, and the most pictures shown (later ones are named, not shown). */
    private const val MOST_TEXTS = 20_000
    private const val MOST_PICTURES = 300
    private const val PICTURE_PX = 480
    private const val PICTURE_QUALITY = 70

    /** Makes the pages for [threadId]'s texts since [sinceMillis] (0: the whole chat), then opens the print screen. */
    fun save(activity: Activity, threadId: Long, title: String, sinceMillis: Long) {
        activity.toast(R.string.save_pdf_getting_ready)
        ensureBackgroundThread {
            val html = try {
                val texts = activity.getMessages(threadId, includeScheduledMessages = false, limit = MOST_TEXTS)
                    .filter { it.millis() >= sinceMillis }
                    .sortedWith(compareBy({ it.date }, { it.id }))
                if (texts.isEmpty()) null else page(activity, title, texts)
            } catch (_: Throwable) {
                null
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (html == null) {
                    activity.toast(R.string.save_pdf_nothing)
                } else {
                    print(activity, title, html)
                }
            }
        }
    }

    private fun print(activity: Activity, title: String, html: String) {
        val view = WebView(activity)
        // kept with the screen until the print screen is done with it
        activity.window.decorView.setTag(R.id.chat_pdf_printing, view)
        view.webViewClient = object : WebViewClient() {
            // the page never goes anywhere else (nothing on it is a link)
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            override fun onPageFinished(page: WebView, url: String?) {
                if (activity.isFinishing || activity.isDestroyed) return
                val job = activity.getString(R.string.save_pdf_job, title)
                try {
                    val printManager = activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
                    printManager.print(
                        job,
                        page.createPrintDocumentAdapter(job),
                        PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.NA_LETTER).build()
                    )
                } catch (_: Exception) {
                    activity.toast(R.string.save_pdf_failed)
                }
            }
        }
        view.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
    }

    private fun page(context: Context, title: String, texts: List<Message>): String {
        val timeFormat = SimpleDateFormat(context.getTimeFormat(), Locale.getDefault())
        val dayFormat = DateFormat.getDateInstance(DateFormat.FULL, Locale.getDefault())
        val shortDay = DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault())
        val me = context.getString(R.string.me)
        val out = StringBuilder()
        out.append("<!DOCTYPE html><html><head><meta charset=\"utf-8\"><style>")
            .append("body{font-family:sans-serif;font-size:12pt;color:#222;margin:0}")
            .append("h1{font-size:18pt;margin:0 0 4pt}")
            .append(".sub{color:#666;font-size:10pt;margin-bottom:10pt}")
            .append(".day{font-weight:bold;color:#444;margin:14pt 0 6pt;border-bottom:1px solid #ccc;padding-bottom:2pt}")
            .append(".t{margin:0 0 7pt;page-break-inside:avoid}")
            .append(".who{font-weight:bold}.me{color:#b35400}.time{color:#777;font-size:9.5pt;margin-left:6pt}")
            .append(".body{white-space:pre-wrap;margin-top:1pt}.att{color:#555;margin-top:2pt}")
            .append("img{max-width:240px;max-height:240px;border-radius:6px;margin-top:4px;display:block}")
            .append("</style></head><body>")
        out.append("<h1>").append(TextUtils.htmlEncode(title)).append("</h1>")
        val first = Date(texts.first().millis())
        val last = Date(texts.last().millis())
        out.append("<div class=\"sub\">")
            .append(TextUtils.htmlEncode(
                context.resources.getQuantityString(R.plurals.save_pdf_summary, texts.size, texts.size, shortDay.format(first), shortDay.format(last))
            ))
            .append(" ")
            .append(TextUtils.htmlEncode(context.getString(R.string.save_pdf_saved_on, shortDay.format(Date()))))
            .append("</div>")

        var pictures = 0
        var lastDay = -1
        val calendar = Calendar.getInstance()
        for (text in texts) {
            calendar.timeInMillis = text.millis()
            val day = calendar.get(Calendar.YEAR) * 1000 + calendar.get(Calendar.DAY_OF_YEAR)
            if (day != lastDay) {
                lastDay = day
                out.append("<div class=\"day\">").append(TextUtils.htmlEncode(dayFormat.format(Date(text.millis())))).append("</div>")
            }
            val mine = !text.isReceivedMessage()
            val who = if (mine) me else text.senderName.ifBlank { text.senderPhoneNumber }
            out.append("<div class=\"t\"><span class=\"who").append(if (mine) " me" else "").append("\">")
                .append(TextUtils.htmlEncode(who)).append("</span><span class=\"time\">")
                .append(TextUtils.htmlEncode(timeFormat.format(Date(text.millis())))).append("</span>")
            if (text.body.isNotBlank()) {
                out.append("<div class=\"body\">").append(TextUtils.htmlEncode(text.body)).append("</div>")
            }
            text.attachment?.attachments.orEmpty().forEach { attachment ->
                val type = attachment.mimetype.lowercase(Locale.US)
                val picture = if (type.startsWith("image/") && pictures < MOST_PICTURES) smallPicture(context, attachment.getUri()) else null
                when {
                    picture != null -> {
                        pictures++
                        out.append("<img src=\"data:image/jpeg;base64,").append(picture).append("\">")
                    }
                    type.startsWith("image/") -> out.append("<div class=\"att\">").append(TextUtils.htmlEncode(context.getString(R.string.save_pdf_picture))).append("</div>")
                    type.startsWith("video/") -> out.append("<div class=\"att\">").append(TextUtils.htmlEncode(context.getString(R.string.save_pdf_video))).append("</div>")
                    type.startsWith("audio/") -> out.append("<div class=\"att\">").append(TextUtils.htmlEncode(context.getString(R.string.save_pdf_voice))).append("</div>")
                    type.contains("vcard") || type.contains("x-vcard") -> out.append("<div class=\"att\">").append(TextUtils.htmlEncode(context.getString(R.string.save_pdf_contact))).append("</div>")
                    type.startsWith("text/plain") -> Unit // a picture text's words: already in the body
                    else -> out.append("<div class=\"att\">")
                        .append(TextUtils.htmlEncode(context.getString(R.string.save_pdf_file, attachment.filename.ifBlank { type })))
                        .append("</div>")
                }
            }
            out.append("</div>")
        }
        out.append("</body></html>")
        return out.toString()
    }

    /** A small copy of the picture at [uri], as JPEG in base64; null when it can't be read. */
    private fun smallPicture(context: Context, uri: Uri): String? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= PICTURE_PX && bounds.outHeight / (sample * 2) >= PICTURE_PX) sample *= 2
        val decoded = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        }
        decoded?.let { bitmap ->
            val scale = minOf(1f, PICTURE_PX.toFloat() / maxOf(bitmap.width, bitmap.height))
            val small = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            } else {
                bitmap
            }
            val bytes = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, bytes)
            if (small !== bitmap) small.recycle()
            bitmap.recycle()
            Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
        }
    } catch (_: Throwable) {
        null
    }
}
