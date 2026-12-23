package com.scooter1084.texts.activities

import android.text.format.Formatter
import org.fossify.commons.dialogs.ConfirmationDialog
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.chatFlags
import com.scooter1084.texts.extensions.conversationsDB
import com.scooter1084.texts.helpers.PillSheet
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.StorageSaver
import java.util.concurrent.TimeUnit

/**
 * Storage saver: which chats' pictures and videos take the most room, with a way to clear out old
 * ones. The texts always stay; only pictures and videos older than the age picked are removed.
 */
class StorageSaverActivity : PillScreenActivity() {
    override val screenTitle = R.string.storage_saver

    private val saver by lazy { StorageSaver(applicationContext) }
    private var chats: List<StorageSaver.Chat>? = null
    private var names: Map<Long, String> = emptyMap()
    private var measured = 0
    private var busy = false

    override fun onResume() {
        super.onResume()
        if (chats == null) scan() else build()
    }

    private fun scan() {
        busy = true
        build()
        ensureBackgroundThread {
            val found = try {
                saver.scan { count -> measured = count; runOnUiThread { if (!isDestroyed) build() } }
            } catch (_: Exception) {
                emptyList()
            }
            // hidden chats stay hidden here too
            val hidden = chatFlags.hiddenThreads
            val titles = try {
                (conversationsDB.getNonArchived() + conversationsDB.getAllArchived()).associate { it.threadId to it.title }
            } catch (_: Exception) {
                emptyMap()
            }
            runOnUiThread {
                chats = found.filter { it.threadId !in hidden }
                names = titles
                busy = false
                if (!isDestroyed) build()
            }
        }
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.scooterCardsHolder
        holder.removeAllViews()
        val list = chats
        if (busy || list == null) {
            val card = ui.card(holder)
            ui.row(card, getString(R.string.storage_saver_looking), if (measured > 0) getString(R.string.storage_saver_measured, measured) else null, arrow = false)
            return
        }
        if (list.isEmpty()) {
            ui.note(holder, getString(R.string.storage_saver_nothing))
            return
        }
        val total = list.sumOf { it.bytes }
        ui.note(holder, getString(R.string.storage_saver_total, size(total)))
        val card = ui.card(holder, getString(R.string.storage_saver_biggest))
        list.take(MAX_CHATS).forEach { chat ->
            val name = names[chat.threadId] ?: getString(R.string.storage_saver_unknown_chat)
            ui.row(card, name, getString(R.string.storage_saver_counts, chat.pictures, chat.videos), size(chat.bytes)) { askHowOld(chat, name) }
        }
        ui.note(holder, getString(R.string.storage_saver_note))
    }

    private fun askHowOld(chat: StorageSaver.Chat, name: String) {
        val now = System.currentTimeMillis()
        val ages = AGES_MONTHS.map { months -> months to now - TimeUnit.DAYS.toMillis(months * DAYS_IN_MONTH) }
        val labels = ages.map { (months, cutoff) ->
            val old = chat.olderThan(cutoff)
            getString(R.string.storage_saver_older_than, ageName(months), size(old.sumOf { it.bytes }))
        }
        PillSheet.pickRow(this, getString(R.string.storage_saver_pick_age, name), labels) { index ->
            val (months, cutoff) = ages[index]
            val old = chat.olderThan(cutoff)
            if (old.isEmpty()) {
                toast(R.string.storage_saver_none_that_old)
                return@pickRow
            }
            val question = getString(R.string.storage_saver_confirm, old.size, ageName(months), name, size(old.sumOf { it.bytes }))
            ConfirmationDialog(this, question, positive = R.string.storage_saver_remove, negative = org.fossify.commons.R.string.cancel) {
                ensureBackgroundThread {
                    val removed = saver.remove(chat.threadId, old)
                    runOnUiThread {
                        toast(getString(R.string.storage_saver_removed, removed))
                        chats = null
                        scan()
                    }
                }
            }
        }
    }

    private fun ageName(months: Long) = if (months >= MONTHS_IN_YEAR) {
        resources.getQuantityString(R.plurals.storage_saver_years, (months / MONTHS_IN_YEAR).toInt(), (months / MONTHS_IN_YEAR).toInt())
    } else {
        resources.getQuantityString(R.plurals.storage_saver_months, months.toInt(), months.toInt())
    }

    private fun size(bytes: Long) = Formatter.formatShortFileSize(this, bytes)

    companion object {
        private const val MAX_CHATS = 30
        private val AGES_MONTHS = listOf(24L, 12L, 6L, 3L)
        private const val DAYS_IN_MONTH = 30L
        private const val MONTHS_IN_YEAR = 12L
    }
}
