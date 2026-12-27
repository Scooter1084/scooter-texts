package com.scooter1084.texts.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import com.google.gson.Gson
import com.reddit.indicatorfastscroll.FastScrollItemIndicator
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getColorStateList
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getMyContactsCursor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.maybeShowNumberPickerDialog
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.MyContactsContentProvider
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.SimpleContact
import com.scooter1084.texts.R
import com.scooter1084.texts.adapters.ContactsAdapter
import com.scooter1084.texts.databinding.ActivityNewConversationBinding
import com.scooter1084.texts.databinding.ItemSuggestedContactBinding
import com.scooter1084.texts.extensions.getSuggestedContacts
import com.scooter1084.texts.extensions.getThreadId
import com.scooter1084.texts.helpers.KEEP_ADDING_PEOPLE
import com.scooter1084.texts.helpers.PillUi
import com.scooter1084.texts.helpers.SmsIntentParser
import com.scooter1084.texts.helpers.THREAD_ATTACHMENT_URI
import com.scooter1084.texts.helpers.THREAD_ATTACHMENT_URIS
import com.scooter1084.texts.helpers.THREAD_ID
import com.scooter1084.texts.helpers.THREAD_NUMBER
import com.scooter1084.texts.helpers.THREAD_TEXT
import com.scooter1084.texts.helpers.THREAD_TITLE
import com.scooter1084.texts.messaging.isShortCodeWithLetters
import java.net.URLDecoder
import java.util.Locale

class NewConversationActivity : SimpleActivity() {
    private var allContacts = ArrayList<SimpleContact>()
    private var privateContacts = ArrayList<SimpleContact>()
    /** Group text was tapped: the first person picked opens their chat with the "add people" box open. */
    private var startingGroup = false

    /** The Suggestions bubbles, each with its person, so typing can hide the ones that don't match. */
    private var suggestionBubbles: List<Pair<SimpleContact, android.view.View>> = emptyList()

    private val binding by viewBinding(ActivityNewConversationBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        title = getString(R.string.new_conversation)
        updateTextColors(binding.newConversationHolder)

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.contactsList))
        setupMaterialScrollListener(
            scrollingView = binding.contactsList,
            topAppBar = binding.newConversationAppbar
        )

        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        binding.newConversationAddress.requestFocus()

        // READ_CONTACTS permission is not mandatory, but without it we won't be able to show any suggestions during typing
        handlePermission(PERMISSION_READ_CONTACTS) {
            initContacts()
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.newConversationAppbar, NavigationIcon.Arrow)
        binding.noContactsPlaceholder2.setTextColor(getProperPrimaryColor())
        binding.noContactsPlaceholder2.underlineText()
        binding.suggestionsLabel.setTextColor(getProperPrimaryColor())
    }

    private fun initContacts() {
        if (isThirdPartyIntent()) {
            return
        }

        addPills()
        fetchContacts()
        binding.newConversationAddress.onTextChangeListener { searchString ->
            val filteredContacts = ArrayList<SimpleContact>()
            allContacts.forEach { contact ->
                if (contact.phoneNumbers.any { it.normalizedNumber.contains(searchString, true) } ||
                    contact.name.contains(searchString, true) ||
                    contact.name.contains(searchString.normalizeString(), true) ||
                    contact.name.normalizeString().contains(searchString, true)) {
                    filteredContacts.add(contact)
                }
            }

            filteredContacts.sortWith(compareBy { !it.name.startsWith(searchString, true) })
            setupAdapter(filteredContacts)
            showMatchingSuggestions(searchString)

            binding.newConversationConfirm.beVisibleIf(searchString.length > 2)
        }

        binding.newConversationConfirm.applyColorFilter(getProperTextColor())
        binding.newConversationConfirm.setOnClickListener {
            val number = binding.newConversationAddress.value
            if (isShortCodeWithLetters(number)) {
                binding.newConversationAddress.setText("")
                toast(R.string.invalid_short_code, length = Toast.LENGTH_LONG)
                return@setOnClickListener
            }
            launchThreadActivity(number, number)
        }

        binding.noContactsPlaceholder2.setOnClickListener {
            handlePermission(PERMISSION_READ_CONTACTS) {
                if (it) {
                    fetchContacts()
                }
            }
        }

        val properPrimaryColor = getProperPrimaryColor()
        binding.contactsLetterFastscroller.textColor = getProperTextColor().getColorStateList()
        binding.contactsLetterFastscroller.pressedTextColor = properPrimaryColor
        binding.contactsLetterFastscrollerThumb.setupWithFastScroller(binding.contactsLetterFastscroller)
        binding.contactsLetterFastscrollerThumb.textColor = properPrimaryColor.getContrastColor()
        binding.contactsLetterFastscrollerThumb.thumbColor = properPrimaryColor.getColorStateList()
    }

    /**
     * Under the box, side by side on one line: "Group text" (the first person picked opens with the "add people" box
     * open, so more can be added at once) and "Several people, each on their own" (opens that screen). The second not
     * while sharing from another app; then Group text has the line to itself.
     */
    private fun addPills() {
        if (findViewById<android.view.View>(R.id.new_conversation_group) != null) return
        val ui = PillUi(this)
        val side = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.activity_margin)
        val row = LinearLayout(this).apply {
            id = R.id.new_conversation_pills
            orientation = LinearLayout.HORIZONTAL
        }
        val group = twoLinePill(ui, getString(R.string.new_chat_group_title), getString(R.string.new_chat_group_detail), filled = false).apply {
            id = R.id.new_conversation_group
            setOnClickListener { setStartingGroup(!startingGroup) }
        }
        row.addView(group, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) {
            val separately = twoLinePill(ui, getString(R.string.new_chat_several_title), getString(R.string.new_chat_several_detail), filled = false).apply {
                id = R.id.new_conversation_separately
                setOnClickListener { startActivity(Intent(this@NewConversationActivity, SendSeparatelyActivity::class.java)) }
            }
            row.addView(separately, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = side / 2 })
        }
        binding.newConversationHolder.addView(
            row,
            RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                addRule(RelativeLayout.BELOW, R.id.add_contact_divider)
                marginStart = side
                marginEnd = side
                topMargin = side / 2
            },
        )
        (binding.suggestionsLabel.layoutParams as? RelativeLayout.LayoutParams)?.addRule(RelativeLayout.BELOW, row.id)
    }

    /** A pill half the screen wide: its name in bold, and what it does in smaller letters under it. */
    private fun twoLinePill(ui: PillUi, title: String, detail: String, filled: Boolean): TextView =
        ui.bigPill("", filled).apply {
            typeface = android.graphics.Typeface.DEFAULT
            text = twoLines(title, detail)
            maxLines = 2
            val pad = resources.getDimensionPixelSize(org.fossify.commons.R.dimen.small_margin)
            setPadding(paddingLeft, pad, paddingRight, pad)
            // a long word or a big font size makes the letters a little smaller rather than cutting them off
            try {
                val smallest = android.util.TypedValue.applyDimension(
                    android.util.TypedValue.COMPLEX_UNIT_SP, PILL_MIN_SP, resources.displayMetrics,
                ).toInt()
                androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                    this, smallest, textSize.toInt().coerceAtLeast(smallest + 1), 1, android.util.TypedValue.COMPLEX_UNIT_PX,
                )
            } catch (_: IllegalArgumentException) {
                // the size it has stays
            }
        }

    private fun twoLines(title: String, detail: String): CharSequence {
        val text = android.text.SpannableString("$title\n$detail")
        text.setSpan(android.text.style.RelativeSizeSpan(DETAIL_SIZE), title.length + 1, text.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, title.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return text
    }

    /** Group text on or off: the pill fills in and says to tap the first person. */
    private fun setStartingGroup(on: Boolean) {
        startingGroup = on
        val old = findViewById<TextView>(R.id.new_conversation_group) ?: return
        val detail = getString(if (on) R.string.new_chat_group_detail_first else R.string.new_chat_group_detail)
        val fresh = PillUi(this).bigPill("", filled = on)
        old.text = twoLines(getString(R.string.new_chat_group_title), detail)
        old.setTextColor(fresh.currentTextColor)
        old.background = fresh.background
    }

    private fun isThirdPartyIntent(): Boolean {
        val result = SmsIntentParser.parse(intent)

        if (result != null && (result.first.isNotEmpty() || result.second.isNotEmpty())) {
            val (body, recipients) = result
            launchThreadActivity(
                phoneNumber = URLDecoder.decode(recipients.replace("+", "%2b").trim()),
                name = "",
                body = body
            )
            finish()
            return true
        }
        return false
    }

    private fun fetchContacts() {
        fillSuggestedContacts {
            SimpleContactsHelper(this).getAvailableContacts(false) {
                allContacts = it

                if (privateContacts.isNotEmpty()) {
                    allContacts.addAll(privateContacts)
                    allContacts.sort()
                }

                runOnUiThread {
                    setupAdapter(allContacts)
                }
            }
        }
    }

    private fun setupAdapter(contacts: ArrayList<SimpleContact>) {
        val hasContacts = contacts.isNotEmpty()
        binding.contactsList.beVisibleIf(hasContacts)
        binding.noContactsPlaceholder.beVisibleIf(!hasContacts)
        binding.noContactsPlaceholder2.beVisibleIf(
            !hasContacts && !hasPermission(
                PERMISSION_READ_CONTACTS
            )
        )

        if (!hasContacts) {
            val placeholderText = if (hasPermission(PERMISSION_READ_CONTACTS)) {
                org.fossify.commons.R.string.no_contacts_found
            } else {
                org.fossify.commons.R.string.no_access_to_contacts
            }

            binding.noContactsPlaceholder.text = getString(placeholderText)
        }

        val currAdapter = binding.contactsList.adapter
        if (currAdapter == null) {
            ContactsAdapter(this, contacts, binding.contactsList) {
                hideKeyboard()
                val contact = it as SimpleContact
                maybeShowNumberPickerDialog(contact.phoneNumbers) { number ->
                    launchThreadActivity(number.normalizedNumber, contact.name)
                }
            }.apply {
                binding.contactsList.adapter = this
            }

            if (areSystemAnimationsEnabled) {
                binding.contactsList.scheduleLayoutAnimation()
            }
        } else {
            (currAdapter as ContactsAdapter).updateContacts(contacts)
        }

        setupLetterFastscroller(contacts)
    }

    /**
     * The Suggestions bubbles follow what's typed: only the ones whose name (or number) has it stay, and with none left
     * the whole row and its title go, leaving the room for the names being looked for. An empty box shows them all.
     */
    private fun showMatchingSuggestions(typed: String) {
        if (suggestionBubbles.isEmpty()) return
        val wanted = typed.trim()
        val digits = wanted.filter { it.isDigit() }
        var any = false
        suggestionBubbles.forEach { (contact, bubble) ->
            val matches = wanted.isEmpty() ||
                contact.name.contains(wanted, true) ||
                contact.name.normalizeString().contains(wanted.normalizeString(), true) ||
                (digits.isNotEmpty() && digits.length == wanted.replace(Regex("[\\s()+-]"), "").length &&
                    contact.phoneNumbers.any { it.normalizedNumber.contains(digits) })
            bubble.beVisibleIf(matches)
            if (matches) any = true
        }
        binding.suggestionsLabel.beVisibleIf(any)
        binding.suggestionsScrollview.beVisibleIf(any)
        if (any) binding.suggestionsScrollview.scrollTo(0, 0)
    }

    private fun fillSuggestedContacts(callback: () -> Unit) {
        val privateCursor = getMyContactsCursor(false, true)
        ensureBackgroundThread {
            privateContacts = MyContactsContentProvider.getSimpleContacts(this, privateCursor)
            val suggestions = getSuggestedContacts(privateContacts)
            runOnUiThread {
                binding.suggestionsHolder.removeAllViews()
                suggestionBubbles = emptyList()
                if (suggestions.isEmpty()) {
                    binding.suggestionsLabel.beGone()
                    binding.suggestionsScrollview.beGone()
                } else {
                    binding.suggestionsLabel.beVisible()
                    binding.suggestionsScrollview.beVisible()
                    suggestions.forEach {
                        val contact = it
                        ItemSuggestedContactBinding.inflate(layoutInflater).apply {
                            suggestedContactName.text = contact.name
                            suggestedContactName.setTextColor(getProperTextColor())

                            if (!isDestroyed) {
                                SimpleContactsHelper(this@NewConversationActivity).loadContactImage(
                                    contact.photoUri,
                                    suggestedContactImage,
                                    contact.name
                                )
                                binding.suggestionsHolder.addView(root)
                                suggestionBubbles = suggestionBubbles + (contact to root)
                                root.setOnClickListener {
                                    launchThreadActivity(
                                        contact.phoneNumbers.first().normalizedNumber,
                                        contact.name
                                    )
                                }
                            }
                        }
                    }
                }
                // something may already be typed by the time the bubbles arrive
                showMatchingSuggestions(binding.newConversationAddress.value)
                callback()
            }
        }
    }

    private fun setupLetterFastscroller(contacts: ArrayList<SimpleContact>) {
        binding.contactsLetterFastscroller.setupWithRecyclerView(binding.contactsList, { position ->
            try {
                val name = contacts[position].name
                val character = if (name.isNotEmpty()) name.substring(0, 1) else ""
                FastScrollItemIndicator.Text(
                    character.uppercase(Locale.getDefault()).normalizeString()
                )
            } catch (e: Exception) {
                FastScrollItemIndicator.Text("")
            }
        })
    }

    private fun launchThreadActivity(phoneNumber: String, name: String, body: String = "") {
        hideKeyboard()
        val numbers = phoneNumber.split(";").toSet()
        val number = if (numbers.size == 1) phoneNumber else Gson().toJson(numbers)
        Intent(this, ThreadActivity::class.java).apply {
            putExtra(THREAD_ID, getThreadId(numbers))
            putExtra(THREAD_TITLE, name)
            putExtra(THREAD_TEXT, body.ifEmpty { intent.getStringExtra(Intent.EXTRA_TEXT) })
            putExtra(THREAD_NUMBER, number)
            // Group text: the chat opens with the "add people" box open
            if (startingGroup) putExtra(KEEP_ADDING_PEOPLE, true)

            if (intent.action == Intent.ACTION_SEND && intent.extras?.containsKey(Intent.EXTRA_STREAM) == true) {
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                putExtra(THREAD_ATTACHMENT_URI, uri?.toString())
            } else if (intent.action == Intent.ACTION_SEND_MULTIPLE && intent.extras?.containsKey(
                    Intent.EXTRA_STREAM
                ) == true
            ) {
                val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                putExtra(THREAD_ATTACHMENT_URIS, uris)
            }

            startActivity(this)
        }
    }
}

/** The smallest the letters on the New chat pills may get before a long word is cut. */
private const val PILL_MIN_SP = 12f

/** How big the "what it does" line on a New chat pill is, next to its name. */
private const val DETAIL_SIZE = 0.8f
