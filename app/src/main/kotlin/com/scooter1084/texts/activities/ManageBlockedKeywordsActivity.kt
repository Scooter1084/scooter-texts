package com.scooter1084.texts.activities

import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import org.fossify.commons.extensions.copyToClipboard
import org.fossify.commons.extensions.getTempFile
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.ExportResult
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ActivityManageBlockedKeywordsBinding
import com.scooter1084.texts.dialogs.AddBlockedKeywordDialog
import com.scooter1084.texts.dialogs.ExportBlockedKeywordsDialog
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.toArrayList
import com.scooter1084.texts.helpers.BlockedKeywordsExporter
import com.scooter1084.texts.helpers.BlockedKeywordsImporter
import com.scooter1084.texts.helpers.PillSheet
import com.scooter1084.texts.helpers.PillUi
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Blocked words, as a card of big rows like the other settings pages. A stranger's text with one of these
 * words goes to Spam. Tap a word to change, copy or remove it.
 */
class ManageBlockedKeywordsActivity : SimpleActivity() {

    private val binding by viewBinding(ActivityManageBlockedKeywordsBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupOptionsMenu()

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.manageBlockedKeywordsScrollview))
        setupMaterialScrollListener(
            scrollingView = binding.manageBlockedKeywordsScrollview,
            topAppBar = binding.blockKeywordsAppbar
        )
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.blockKeywordsAppbar, NavigationIcon.Arrow)
        build()
    }

    private fun build() {
        val ui = PillUi(this)
        val holder = binding.manageBlockedKeywordsHolder
        holder.removeAllViews()
        val keywords = config.blockedKeywords.sorted()
        val card = ui.card(holder)
        if (keywords.isEmpty()) ui.note(card, getString(R.string.not_blocking_keywords))
        keywords.forEach { word ->
            ui.row(card, word) { wordTapped(word) }
        }
        ui.row(card, getString(R.string.add_a_blocked_keyword), value = "+") { addOrEditBlockedKeyword() }
        if (keywords.isNotEmpty()) ui.note(holder, getString(R.string.blocked_words_note))
    }

    /** A small sheet of what can be done with one blocked word. */
    private fun wordTapped(word: String) {
        val actions = listOf(R.string.blocked_word_change, R.string.blocked_word_copy, R.string.blocked_word_remove)
        PillSheet.pickRow(this, word, actions.map { getString(it) }) { picked ->
            when (picked) {
                0 -> addOrEditBlockedKeyword(word)
                1 -> copyToClipboard(word)
                else -> {
                    config.removeBlockedKeyword(word)
                    build()
                }
            }
        }
    }

    private fun setupOptionsMenu() {
        binding.blockKeywordsToolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.add_blocked_keyword -> {
                    addOrEditBlockedKeyword()
                    true
                }

                R.id.export_blocked_keywords -> {
                    tryExportBlockedNumbers()
                    true
                }

                R.id.import_blocked_keywords -> {
                    tryImportBlockedKeywords()
                    true
                }

                else -> false
            }
        }
    }

    private val createDocument =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            try {
                val outputStream = uri?.let { contentResolver.openOutputStream(it) }
                if (outputStream != null) {
                    exportBlockedKeywordsTo(outputStream)
                }
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }

    private val getContent =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            try {
                if (uri != null) {
                    tryImportBlockedKeywordsFromFile(uri)
                }
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }

    private fun tryImportBlockedKeywords() {
        val mimeType = "text/plain"
        try {
            getContent.launch(mimeType)
        } catch (_: ActivityNotFoundException) {
            toast(org.fossify.commons.R.string.system_service_disabled, Toast.LENGTH_LONG)
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    private fun tryImportBlockedKeywordsFromFile(uri: Uri) {
        when (uri.scheme) {
            "file" -> importBlockedKeywords(uri.path!!)
            "content" -> {
                val tempFile = getTempFile("blocked", "blocked_keywords.txt")
                if (tempFile == null) {
                    toast(org.fossify.commons.R.string.unknown_error_occurred)
                    return
                }

                try {
                    val inputStream = contentResolver.openInputStream(uri)
                    val out = FileOutputStream(tempFile)
                    inputStream!!.copyTo(out)
                    importBlockedKeywords(tempFile.absolutePath)
                } catch (e: Exception) {
                    showErrorToast(e)
                }
            }

            else -> toast(org.fossify.commons.R.string.invalid_file_format)
        }
    }

    private fun importBlockedKeywords(path: String) {
        ensureBackgroundThread {
            val result = BlockedKeywordsImporter(this).importBlockedKeywords(path)
            toast(
                when (result) {
                    BlockedKeywordsImporter.ImportResult.IMPORT_OK -> org.fossify.commons.R.string.importing_successful
                    BlockedKeywordsImporter.ImportResult.IMPORT_FAIL -> org.fossify.commons.R.string.no_items_found
                }
            )
            runOnUiThread { if (!isDestroyed) build() }
        }
    }

    private fun exportBlockedKeywordsTo(outputStream: OutputStream?) {
        ensureBackgroundThread {
            val blockedKeywords = config.blockedKeywords.toArrayList()
            if (blockedKeywords.isEmpty()) {
                toast(org.fossify.commons.R.string.no_entries_for_exporting)
            } else {
                BlockedKeywordsExporter.exportBlockedKeywords(blockedKeywords, outputStream) {
                    toast(
                        when (it) {
                            ExportResult.EXPORT_OK -> org.fossify.commons.R.string.exporting_successful
                            else -> org.fossify.commons.R.string.exporting_failed
                        }
                    )
                }
            }
        }
    }

    private fun tryExportBlockedNumbers() {
        ExportBlockedKeywordsDialog(
            activity = this,
            path = config.lastBlockedKeywordExportPath,
            hidePath = true
        ) { file ->
            try {
                createDocument.launch(file.name)
            } catch (_: ActivityNotFoundException) {
                toast(
                    org.fossify.commons.R.string.system_service_disabled,
                    Toast.LENGTH_LONG
                )
            } catch (e: Exception) {
                showErrorToast(e)
            }
        }
    }

    private fun addOrEditBlockedKeyword(keyword: String? = null) {
        AddBlockedKeywordDialog(this, keyword) {
            build()
        }
    }
}
