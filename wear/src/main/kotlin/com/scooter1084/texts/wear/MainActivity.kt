package com.scooter1084.texts.wear

import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import kotlin.math.exp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableFloatStateOf
import android.widget.VideoView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.shape.CircleShape
import java.io.File
import android.os.SystemClock
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.onClick
import android.Manifest
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.isSpecified
import androidx.wear.compose.foundation.lazy.itemsIndexed
import android.app.Activity
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.format.DateUtils
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.CompactChip
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.PositionIndicator
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import androidx.wear.compose.material.Vignette
import androidx.wear.compose.material.VignettePosition
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import androidx.wear.input.RemoteInputIntentHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal val Orange = Color(0xFFFF7B1C)
private val OrangeDark = Color(0xFFB8520A)
internal val Surface = Color(0xFF2B2420)
private val PictureHeight = 110.dp
private const val MEDIA_PHOTO = "photo"
private const val MEDIA_VIDEO = "video"
private const val MEDIA_VOICE = "voice"
private const val KEY_TEXT = "text"
private const val MILLIS = 1000L
private const val SENT_SHOWN_MILLIS = 1500L

/** Picture zoom: up to 5x; a double-tap goes to 2.5x; a crown turn of this many pixels doubles or halves it (about). */
private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val NOT_ZOOMED = 1.01f
private const val CROWN_PIXELS_PER_ZOOM = 400f

/** A press on Talk this long or longer is "hold to talk"; shorter is a tap. */
private const val HOLD_TO_TALK_MILLIS = 400L

private object Screens {
    const val CHATS = "chats"
    const val THREAD = "thread"
    const val REPLY = "reply"
    const val CONFIRM = "confirm"
    const val NEW = "new"
    const val PICTURE = "picture"
    const val CHAT_MENU = "chat_menu"
    const val CALL = "call"
    val all = setOf(CHATS, THREAD, REPLY, CONFIRM, NEW)
}

class MainActivity : ComponentActivity() {
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // the phone hears straight away that new texts can come here (then its own copy stays off the watch)
        Bridging.update(this)
        if (granted) ViewModelProvider(this)[WatchModel::class.java].loadChats()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A test build can be opened with made-up chats, to look at the screens without a phone.
        val isTestBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val demo = isTestBuild && intent?.getBooleanExtra("demo", false) == true
        val first = intent?.getStringExtra("screen")?.takeIf { demo && it in Screens.all } ?: Screens.CHATS
        // opened from a new text's notification: that chat (and its reply screen, for Reply)
        val opened = intent?.getLongExtra(TextNotifications.EXTRA_THREAD, 0L)?.takeIf { it > 0 }?.let { id ->
            Chat(
                id = id,
                title = intent.getStringExtra(TextNotifications.EXTRA_TITLE).orEmpty(),
                snippet = "",
                date = 0L,
                unread = true,
                locked = intent.getBooleanExtra(TextNotifications.EXTRA_LOCKED, false),
                canReply = intent.getBooleanExtra(TextNotifications.EXTRA_CAN_REPLY, true),
            )
        }
        val reply = intent?.getBooleanExtra(TextNotifications.EXTRA_REPLY, false) == true
        if (savedInstanceState == null) {
            if (demo && intent?.getStringExtra("screen") == DEMO_NOTIFY) showDemoTexts()
            if (demo && intent?.getStringExtra("screen") == DEMO_READ_IT) {
                startActivity(ReadItActivity.intent(this, "Mom", "Mom says: Are you free this weekend? Dinner on Sunday?").putExtra("demo", true))
            }
            if (demo && intent?.getStringExtra("screen") == DEMO_LISTEN) {
                startActivity(
                    Intent(this, ListenActivity::class.java)
                        .putExtra("demo", true)
                        .putExtra(ListenActivity.EXTRA_PROMPT, getString(R.string.say_your_text))
                )
            }
            if (!demo) askForNotifications()
            if (!demo) Bridging.update(this)
        }
        setContent { ScooterWatchApp(demo, first, opened, reply) }
    }

    /**
     * New texts show in Scooter Alerts' cards (or, without it, this app's own notifications), which the watch has to
     * allow once. Scooter Alerts has no icon, so its question is asked from here.
     */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ScooterAlerts.isInstalled(this)) {
            if (!ScooterAlerts.isAllowed(this)) {
                try {
                    startActivity(ScooterAlerts.allowScreen(this, quiet = true))
                } catch (_: ActivityNotFoundException) {
                    // an older Scooter Alerts: the chat list's "Show new texts here" still works
                }
            }
            return
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Made-up new texts, to check the notifications in a test build. */
    private fun showDemoTexts() {
        val now = System.currentTimeMillis()
        val face = java.io.ByteArrayOutputStream().also { out ->
            Bitmap.createScaledBitmap(PhoneMedia.demoPicture(), DEMO_FACE, DEMO_FACE, true).compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()
        val items = JSONArray()
            .put(JSONObject().put("id", 31).put("sender", "Mom").put("words", "Are you free this weekend?").put("time", now - 60_000))
            .put(
                JSONObject().put("id", 32).put("sender", "Mom").put("words", "Photo").put("time", now - 30_000)
                    .put("media", "photo").put("picture", true)
            )
            .put(JSONObject().put("id", 33).put("sender", "Mom").put("words", "Dinner on Sunday?").put("time", now))
        TextNotifications.show(
            this,
            JSONObject().put("thread", 1).put("title", "Mom").put("sender", "Mom").put("words", "Dinner on Sunday?")
                .put("canReply", true).put("time", now).put("items", items)
                .put("photo", Base64.encodeToString(face, Base64.NO_WRAP)).put("demo", true),
        )
        TextNotifications.show(
            this,
            JSONObject().put("thread", 3).put("title", "Alex").put("sender", "Alex").put("words", "New message")
                .put("locked", true).put("canReply", false).put("time", now),
        )
        TextNotifications.showNotSent(this, JSONObject().put("thread", 2).put("title", "Sam").put("time", now))
    }

    private companion object {
        const val DEMO_NOTIFY = "notify"
        const val DEMO_LISTEN = "listen"
        const val DEMO_FACE = 96
        const val DEMO_READ_IT = "readit"
    }

    override fun onResume() {
        super.onResume()
        // a text that came for the open chat while the app was left (or the wrist was down) shows now
        ViewModelProvider(this)[WatchModel::class.java].appResumed()
    }

    override fun onPause() {
        // talking in a chat lets go of the microphone at once
        ViewModelProvider(this)[WatchModel::class.java].appPaused()
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        ViewModelProvider(this)[WatchModel::class.java].appShown = true
    }

    override fun onStop() {
        super.onStop()
        ViewModelProvider(this)[WatchModel::class.java].appShown = false
        // A text waiting its Undo time isn't touched: it still goes when the time is up (see WatchSends).
    }
}

@Composable
internal fun ScooterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = Colors(
            primary = Orange,
            primaryVariant = OrangeDark,
            secondary = Orange,
            secondaryVariant = OrangeDark,
            surface = Surface,
            onPrimary = Color.Black,
            onSecondary = Color.Black,
        ),
        content = content,
    )
}

@Composable
private fun ScooterWatchApp(demo: Boolean, first: String, opened: Chat?, reply: Boolean) {
    val model: WatchModel = viewModel()
    if (!model.started) model.start(demo)
    val nav = rememberSwipeDismissableNavController()
    val activity = LocalContext.current as? Activity

    // Opened from a new text's notification: its chat, with the chat list behind it. Reply shows the chat's draft
    // at the bottom, so what they said stays in view while you answer (Send still counts down with Undo). Only once.
    var openedHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (opened == null || openedHandled) return@LaunchedEffect
        openedHandled = true
        model.openThread(opened)
        if (reply && opened.canReply && !opened.locked) model.showDraft()
        nav.navigate(Screens.THREAD)
    }

    // If the watch closed the app in the background, a screen can come back without its chat or
    // person. Go back to the chat list rather than show something half empty.
    @Composable
    fun backToChatsIf(lost: Boolean) {
        LaunchedEffect(lost) {
            if (lost && !nav.popBackStack(Screens.CHATS, inclusive = false)) {
                nav.navigate(Screens.CHATS) { popUpTo(0) }
            }
        }
    }

    ScooterTheme {
        SwipeDismissableNavHost(navController = nav, startDestination = first) {
            composable(Screens.CHATS) {
                ChatsScreen(
                    model = model,
                    onOpen = {
                        model.openThread(it)
                        nav.navigate(Screens.THREAD)
                    },
                    onNew = {
                        model.loadPeople("")
                        nav.navigate(Screens.NEW)
                    },
                    onHold = {
                        model.menuChat = it
                        model.forgetChatDoProblem()
                        nav.navigate(Screens.CHAT_MENU)
                    },
                )
            }
            composable(Screens.CHAT_MENU) {
                backToChatsIf(model.menuChat == null)
                ChatMenuScreen(
                    model = model,
                    onDone = { nav.popBackStack() },
                    onCall = {
                        model.callChat = it
                        nav.navigate(Screens.CALL) { popUpTo(Screens.CHATS) }
                    },
                )
            }
            composable(Screens.THREAD) {
                backToChatsIf(model.openChat == null)
                ThreadScreen(
                    model,
                    onPicture = {
                        model.shownPicture = it
                        nav.navigate(Screens.PICTURE)
                    },
                    onCall = {
                        model.callChat = it
                        nav.navigate(Screens.CALL)
                    },
                )
            }
            composable(Screens.CALL) {
                backToChatsIf(model.callChat == null)
                CallScreen(model) { nav.popBackStack() }
            }
            composable(Screens.PICTURE) {
                backToChatsIf(model.openChat == null)
                PictureScreen(model)
            }
            composable(Screens.REPLY) {
                backToChatsIf(!model.hasTarget)
                ReplyScreen(model) {
                    model.resetSend()
                    model.draft = it
                    nav.navigate(Screens.CONFIRM)
                }
            }
            composable(Screens.CONFIRM) {
                backToChatsIf(!model.hasTarget || model.draft.isBlank())
                ConfirmScreen(
                    model = model,
                    onChange = { nav.popBackStack() },
                    onDone = {
                        model.resetSend()
                        val backTo = if (model.replyingInChat) Screens.THREAD else Screens.CHATS
                        if (model.replyingInChat) model.reloadThread()
                        // with nowhere to go back to, close the app instead of leaving an empty screen
                        if (!nav.popBackStack(backTo, inclusive = false) && !nav.popBackStack()) activity?.finish()
                    },
                )
            }
            composable(Screens.NEW) {
                NewTextScreen(model) {
                    model.startNew(it)
                    nav.navigate(Screens.REPLY)
                }
            }
        }
    }
}

/** A scrolling watch screen with the time on top and a scroll bar on the side. */
@Composable
internal fun WatchList(
    scrollTo: Int = -1,
    scrollKey: Any? = scrollTo,
    modifier: Modifier = Modifier,
    state: ScalingLazyListState = rememberScalingLazyListState(),
    stayPut: () -> Boolean = { false },
    content: ScalingLazyListScope.() -> Unit,
) {
    // scrolls when [scrollKey] changes (by default, when [scrollTo] does), unless [stayPut] says not to
    LaunchedEffect(scrollKey) {
        if (!stayPut() && scrollTo >= 0) state.scrollToItem(scrollTo)
    }
    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = state) },
    ) {
        ScalingLazyColumn(
            modifier = modifier.fillMaxSize(),
            state = state,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
internal fun Note(text: String) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.body2,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/** A big button: its words in the middle and bold, black on the orange one and orange on the dark ones. */
@Composable
internal fun BigChip(label: String, primary: Boolean = false, second: String? = null, onClick: () -> Unit) {
    val wordsColor = if (primary) Color.Black else Orange
    val secondLabel: (@Composable RowScope.() -> Unit)? = if (second.isNullOrEmpty()) {
        null
    } else {
        {
            Text(
                text = second,
                color = wordsColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    Chip(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = if (primary) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
        label = {
            Text(
                text = label,
                color = wordsColor,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        secondaryLabel = secondLabel,
    )
}

/** What to show when something is loading or the phone can't be reached. Returns true if it drew something. */
private fun ScalingLazyListScope.loadStatus(load: Load, loadingText: String, retry: () -> Unit): Boolean {
    when (load) {
        Load.LOADING -> item {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                Note(loadingText)
            }
        }

        Load.NO_PHONE, Load.FAILED, Load.APP_LOCK -> {
            val why = when (load) {
                Load.NO_PHONE -> R.string.no_phone
                Load.APP_LOCK -> R.string.app_lock_on
                else -> R.string.failed
            }
            item { Note(stringResource(why)) }
            item { BigChip(stringResource(R.string.try_again), primary = true, onClick = retry) }
        }

        Load.READY -> return false
    }
    return true
}

private fun timeAgo(seconds: Long): String = DateUtils.getRelativeTimeSpanString(
    seconds * MILLIS,
    System.currentTimeMillis(),
    DateUtils.MINUTE_IN_MILLIS,
    DateUtils.FORMAT_ABBREV_ALL,
).toString()

// ------------------------------------------------------------------ chats

@Composable
private fun ChatsScreen(model: WatchModel, onOpen: (Chat) -> Unit, onNew: () -> Unit, onHold: (Chat) -> Unit) {
    LaunchedEffect(Unit) { model.loadChats() }
    val gettingChats = stringResource(R.string.loading)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // starts as yes, so "Show new texts here" doesn't flash up while the watch is asked (it asks Scooter Alerts)
    var canNotify by remember { mutableStateOf(true) }
    val checkNotify: () -> Unit = {
        scope.launch { canNotify = withContext(Dispatchers.IO) { TextNotifications.canShow(context, fresh = true) } }
    }
    LaunchedEffect(Unit) { checkNotify() }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        checkNotify()
        Bridging.update(context)
        if (granted) model.loadChats()
    }
    // Scooter Alerts' own question (or its settings, if the watch already said no)
    val askAlerts = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        checkNotify()
        Bridging.update(context)
    }
    val allowNotifications: () -> Unit = allow@{
        if (ScooterAlerts.isInstalled(context)) {
            try {
                askAlerts.launch(ScooterAlerts.allowScreen(context, quiet = false))
                return@allow
            } catch (_: ActivityNotFoundException) {
                // an older Scooter Alerts: this app's own notifications instead
            }
        }
        val asked = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (asked) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            } catch (_: ActivityNotFoundException) {
                // this watch has no such screen
            }
        }
    }
    WatchList {
        item { ListHeader { Text(stringResource(R.string.app_name), color = Orange) } }
        item { BigChip(stringResource(R.string.new_text), primary = true, onClick = onNew) }
        val showedStatus = if (model.chats.isEmpty() || model.chatsLoad != Load.LOADING) {
            loadStatus(model.chatsLoad, gettingChats) { model.loadChats() }
        } else {
            false
        }
        if (!showedStatus && model.chats.isEmpty()) item { Note(stringResource(R.string.no_chats)) }
        items(model.chats, key = { it.id }) { chat ->
            ChatRow(chat, model.draftFor(chat), onOpen = { onOpen(chat) }, onHold = { onHold(chat) })
        }
        // new texts come in this app's own notifications: a way back in if they were turned off
        if (!canNotify) {
            item { Note(stringResource(R.string.allow_notifications_note)) }
            item { BigChip(stringResource(R.string.allow_notifications), primary = true, onClick = allowNotifications) }
        }
    }
}

/** How strongly a chat's own color shows behind its name (white words stay easy to read). */
private const val OWN_COLOR_ALPHA = 0.5f

// ------------------------------------------------------------------ one chat

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ThreadScreen(model: WatchModel, onPicture: (Long) -> Unit, onCall: (Chat) -> Unit) {
    val chat = model.openChat
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // one sound at a time: a voice note or Read it
    val sound = remember { SoundPlayer(context) }
    val reader = remember { Reader(context, scope, sound, model.isDemo) }
    // talking right in the chat: the words go on the end of the draft
    val listener = remember { InChatListener(context).also { if (model.isDemo) it.pretend() } }
    DisposableEffect(Unit) {
        // the microphone is let go as soon as the watch app is left
        model.onAppPaused = { listener.release() }
        model.chatOnScreen(true)
        onDispose {
            model.chatOnScreen(false)
            model.onAppPaused = null
            model.leavingChatSend()
            listener.release()
            reader.shutdown()
            sound.stop()
            model.leaveChat()
        }
    }
    var picked by remember { mutableStateOf<Long?>(null) }
    var reactingTo by remember { mutableStateOf<Long?>(null) }
    var showSizes by remember { mutableStateOf(false) }
    var showPhrases by remember { mutableStateOf(false) }
    var clearAsked by remember { mutableStateOf(false) }
    var noListening by remember { mutableStateOf(false) }
    val messages = model.messages
    val stage = model.sendStage
    val scale = model.wordScale
    val canWrite = chat != null && chat.canReply && !model.threadLocked
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val draftBox = remember { FocusRequester() }
    // the draft box keeps where the typing spot is. Words added another way (talking, a quick reply, Try again, the
    // phone) put it at the end, so the keyboard picks up after the last word and shows it at its top.
    var typed by remember { mutableStateOf(TextFieldValue(model.chatDraft, TextRange(model.chatDraft.length))) }
    val boxWords = if (typed.text == model.chatDraft) typed else TextFieldValue(model.chatDraft, TextRange(model.chatDraft.length))

    // the full-screen listening screen, when the watch can't listen inside the chat
    val listenScreen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) model.addToDraft(said.trim())
    }
    val sayPrompt = stringResource(R.string.say_your_text)
    val listenFullScreen: () -> Unit = {
        try {
            listenScreen.launch(Intent(context, ListenActivity::class.java).putExtra(ListenActivity.EXTRA_PROMPT, sayPrompt))
        } catch (_: ActivityNotFoundException) {
            noListening = true
        }
    }
    val startTalking: () -> Unit = {
        if (!listener.start { model.addToDraft(it) }) listenFullScreen()
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // no microphone for Scooter Texts: the listening screen falls back to Google's own pop-up
        if (granted) startTalking() else listenFullScreen()
    }
    val talk: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
        noListening = false
        if (model.isDemo || context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startTalking()
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val type: () -> Unit = {
        listener.pause()
        try {
            draftBox.requestFocus()
            keyboard?.show()
        } catch (_: IllegalStateException) {
            // the draft box isn't on screen yet
        }
    }

    // a sent text or reaction: a buzz, "Sent" for a moment, then the chat again with it in
    val othersSending = stage != SendStage.REVIEW && !model.sendingFromChat && model.reactionFor == null
    LaunchedEffect(stage, model.sendingFromChat, model.reactionFor) {
        if (stage == SendStage.SENT) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(SENT_SHOWN_MILLIS)
            model.finishChatSend()
        }
    }
    LaunchedEffect(clearAsked) {
        if (clearAsked) {
            delay(CLEAR_ASK_MILLIS)
            clearAsked = false
        }
    }

    // header, tools, tip, texts, then the draft: the chat opens at the "New" line (else the newest text) in the
    // middle, or at the draft for Reply
    val firstUnread = messages.indexOfFirst { it.unread }
    val draftItem = FIRST_TEXT_ITEM + messages.size
    val scrollTo = when {
        messages.isEmpty() -> -1
        model.scrollToDraft && canWrite -> draftItem
        // it came while the chat was open: straight to it, not back up to the "New" line
        model.newTextLanded -> FIRST_TEXT_ITEM + messages.size - 1
        firstUnread >= 0 -> FIRST_TEXT_ITEM + firstUnread
        else -> FIRST_TEXT_ITEM + messages.size - 1
    }
    // A text that comes while the chat is open scrolls into view only when the end of the chat is on screen: not while
    // reading further up, talking, or counting down (Undo must not move from under a finger).
    val listState = rememberScalingLazyListState()
    val newest = messages.lastOrNull()?.id
    val newestBefore = remember(chat?.id) { mutableStateOf<Long?>(null) }
    val stayPut: () -> Boolean = {
        val before = newestBefore.value
        newestBefore.value = newest
        val justLanded = model.newTextLanded && before != null && before != newest
        justLanded && (
            listener.listening || stage == SendStage.COUNTDOWN ||
                listState.layoutInfo.visibleItemsInfo.none { it.key == before || it.key == DRAFT_KEY }
            )
    }
    WatchList(
        scrollTo = scrollTo,
        // the newest text, not how many there are: a long chat always shows the same number
        scrollKey = Triple(chat?.id, newest, model.draftScrolls),
        state = listState,
        stayPut = stayPut,
        modifier = Modifier.pinchToZoom { zoom -> model.setWordSize(model.wordScale * zoom) },
    ) {
        item { ListHeader { Text(chat?.title.orEmpty(), color = Orange, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (model.threadLocked) {
            item { Note(stringResource(R.string.locked_on_watch)) }
            return@WatchList
        }
        // 📞 Call and Aa (word size)
        item {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                    if (chat != null && chat.number.isNotBlank()) {
                        CompactChip(onClick = { onCall(chat) }, label = { Text(stringResource(R.string.call_short)) })
                    }
                    CompactChip(onClick = { showSizes = !showSizes }, label = { Text(stringResource(R.string.word_size)) })
                }
                if (showSizes) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        CompactChip(onClick = { model.setWordSize(scale - WordSize.STEP) }, label = { Text(stringResource(R.string.smaller)) })
                        CompactChip(onClick = { model.setWordSize(scale + WordSize.STEP) }, label = { Text(stringResource(R.string.bigger)) })
                    }
                    if (scale != WordSize.USUAL) {
                        CompactChip(
                            onClick = { model.setWordSize(WordSize.USUAL) },
                            label = { Text(stringResource(R.string.usual_size)) },
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }
        }
        if (loadStatus(model.threadLoad, "") { model.reloadThread() }) return@WatchList
        item {
            Note(
                stringResource(
                    when {
                        messages.isEmpty() -> R.string.no_texts
                        canWrite -> R.string.tap_or_hold
                        else -> R.string.tap_to_hear
                    }
                )
            )
        }

        itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
            Column(modifier = Modifier.fillMaxWidth()) {
                if (index == firstUnread) NewLine()
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (message.mine) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    val canReact = canWrite && message.body.isNotBlank()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (message.mine) Orange else Surface)
                            .then(if (message.failed) Modifier.border(2.dp, NotSentRed, RoundedCornerShape(18.dp)) else Modifier)
                            .combinedClickable(
                                onClick = {
                                    picked = if (picked == message.id) null else message.id
                                    reactingTo = null
                                },
                                onLongClick = if (canReact) {
                                    {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        reactingTo = if (reactingTo == message.id) null else message.id
                                        picked = null
                                    }
                                } else {
                                    null
                                },
                            )
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        val ink = if (message.mine) Color.Black else Color.White
                        if (message.sender.isNotEmpty()) {
                            Text(message.sender, color = if (message.mine) Color.Black else Orange, style = MaterialTheme.typography.caption2.scaled(scale))
                        }
                        val isPicture = message.media == MEDIA_PHOTO || message.media == MEDIA_VIDEO
                        if (isPicture && chat != null) ChatPicture(model, chat.id, message, ink) { onPicture(message.id) }
                        if (message.body.isNotEmpty()) Text(message.body, color = ink, style = MaterialTheme.typography.body1.scaled(scale))
                        if (message.extra.isNotEmpty() && !isPicture && message.media != MEDIA_VOICE) {
                            Text(
                                text = stringResource(R.string.on_phone, message.extra),
                                color = ink,
                                style = MaterialTheme.typography.caption1.scaled(scale),
                            )
                        }
                        Text(timeAgo(message.date), color = ink.copy(alpha = 0.7f), style = MaterialTheme.typography.caption3)
                    }
                }
                // the reactions to it, under it on its side
                if (message.badge.isNotBlank()) {
                    Text(
                        text = message.badge,
                        textAlign = if (message.mine) TextAlign.End else TextAlign.Start,
                        style = MaterialTheme.typography.body1.scaled(scale),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                    )
                }
                // one of yours that didn't go: its words go back in the draft, to send again (with Undo, like any text)
                if (message.failed) {
                    CompactChip(
                        onClick = { if (canWrite && !model.chatSendRunning()) model.tryAgain(message) },
                        colors = ChipDefaults.chipColors(backgroundColor = NotSentRed, contentColor = Color.White),
                        label = { Text(stringResource(if (canWrite && message.body.isNotBlank()) R.string.not_sent_try_again else R.string.not_sent_short)) },
                        modifier = Modifier.align(Alignment.End),
                    )
                }
                if (message.media == MEDIA_VOICE && chat != null) VoiceNote(model, chat.id, message, sound)
                // "Read it" only shows after a text is tapped, and only reads when it is tapped too (in the voice
                // picked on the phone, or the watch's own when the phone can't be reached)
                if (picked == message.id && message.body.isNotBlank()) {
                    CompactChip(
                        onClick = { reader.toggle(message.body) },
                        label = {
                            Text(
                                stringResource(
                                    when {
                                        reader.preparing == message.body -> R.string.getting_voice
                                        reader.speaking == message.body -> R.string.stop_reading
                                        else -> R.string.read_it
                                    }
                                )
                            )
                        },
                    )
                    if (reader.noVoice) Note(stringResource(R.string.no_voice))
                }
                // touch and hold a text: pick a reaction. It counts down with Undo, like any text.
                val reaction = model.reactionFor
                if (reaction != null && reaction.first == message.id) {
                    SendingStatus(stage, model.secondsLeft, reaction.second, onUndo = { model.undoSend() }, onOk = { model.finishChatSend() })
                } else if (reactingTo == message.id && stage == SendStage.REVIEW) {
                    ReactionPills(model.reactions) { emoji ->
                        reactingTo = null
                        model.sendReaction(message, emoji)
                    }
                }
            }
        }

        if (chat?.canReply == false) {
            item { Note(stringResource(R.string.cannot_reply)) }
            return@WatchList
        }
        if (!canWrite) return@WatchList

        // the draft: talk, type, or both; it waits here (and on the phone) until it's sent or cleared. Its key keeps
        // the typing going when a new text lands above it.
        item(key = DRAFT_KEY) {
            // tapped Send: the text shows as a bubble in the chat right away, in place of the box, until it went
            if (model.chatSendRunning()) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    Text(
                        text = model.sendingText,
                        color = Color.Black,
                        style = MaterialTheme.typography.body1.scaled(scale),
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Orange)
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    )
                }
                return@item
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                val draftWords = stringResource(R.string.your_text)
                BasicTextField(
                    value = boxWords,
                    onValueChange = {
                        typed = it
                        if (it.text != model.chatDraft) model.changeChatDraft(it.text)
                    },
                    enabled = stage == SendStage.REVIEW || model.reactionFor != null,
                    textStyle = MaterialTheme.typography.body1.scaled(scale).copy(color = Color.White),
                    cursorBrush = SolidColor(Orange),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(draftBox)
                        // typing (or deleting) in the box stops the listening, keeping what was heard
                        .onFocusChanged { if (it.isFocused) listener.pause() }
                        .semantics { contentDescription = draftWords },
                    decorationBox = { box ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Surface)
                                .border(1.5.dp, Orange, RoundedCornerShape(18.dp))
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                        ) {
                            if (model.chatDraft.isEmpty()) {
                                Text(draftWords, color = Color.White.copy(alpha = 0.5f), style = MaterialTheme.typography.body1.scaled(scale))
                            }
                            box()
                        }
                    },
                )
                // what's being said, before it goes into the draft
                if (listener.listening) {
                    Text(
                        text = "🎤 " + listener.heard.ifEmpty { stringResource(if (listener.ready) R.string.listening else R.string.getting_ready) },
                        color = Orange,
                        style = MaterialTheme.typography.caption1.scaled(scale),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                if (listener.stoppedByItself) Note(stringResource(R.string.listening_stopped))
                if (noListening) Note(stringResource(R.string.no_input))
            }
        }
        item {
            if (model.chatSendRunning()) {
                // calm, like the chat on the phone: "Sending…" and a small Undo under the bubble
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.sending), style = MaterialTheme.typography.caption1)
                    if (stage == SendStage.COUNTDOWN) {
                        CompactChip(
                            onClick = { model.undoSend() },
                            colors = ChipDefaults.primaryChipColors(),
                            label = { Text(stringResource(R.string.undo), color = Color.Black) },
                        )
                    }
                }
            } else if (model.sendingFromChat || othersSending) {
                SendingStatus(
                    stage, model.secondsLeft, null,
                    to = if (othersSending) model.sendingName.ifBlank { null } else null,
                    onUndo = { model.undoSend() },
                    onOk = { model.finishChatSend() },
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                        if (listener.listening) {
                            CompactChip(
                                onClick = { listener.pause() },
                                colors = ChipDefaults.primaryChipColors(),
                                label = { Text(stringResource(R.string.pause), color = Color.Black) },
                            )
                        } else {
                            TalkButton(
                                onTalk = talk,
                                onHold = { listener.hold() },
                                onLetGo = { long -> listener.letGo(long) },
                            )
                        }
                        CompactChip(onClick = type, label = { Text(stringResource(R.string.type_short)) })
                    }
                    if ((model.chatDraft.isNotBlank() || listener.heard.isNotBlank()) && model.reactionFor == null) {
                        Spacer(modifier = Modifier.height(4.dp))
                        BigChip(stringResource(R.string.send), primary = true) {
                            // what's still being said goes into the draft first; then exactly that is sent
                            listener.pause()
                            focusManager.clearFocus()
                            keyboard?.hide()
                            model.sendFromChat()
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                if (model.phrases.isNotEmpty() && !model.sendingFromChat) {
                    CompactChip(onClick = { showPhrases = !showPhrases }, label = { Text(stringResource(R.string.quick_replies_short)) })
                }
                if (model.chatDraft.isNotBlank() && !model.sendingFromChat) {
                    CompactChip(
                        onClick = {
                            if (clearAsked) {
                                clearAsked = false
                                listener.release()
                                model.changeChatDraft("")
                            } else {
                                clearAsked = true
                            }
                        },
                        label = { Text(stringResource(if (clearAsked) R.string.clear_sure else R.string.clear)) },
                    )
                }
            }
        }
        // a quick reply goes into the draft (never sent by itself)
        if (showPhrases && !model.sendingFromChat) {
            items(model.phrases) { phrase ->
                BigChip(phrase) {
                    showPhrases = false
                    model.addToDraft(phrase)
                }
            }
        }
    }
}

/** The orange "New" line above the first text that wasn't read before the chat opened. */
@Composable
private fun NewLine() {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Box(modifier = Modifier.weight(1f).height(1.5.dp).background(Orange))
        Text(stringResource(R.string.new_line), color = Orange, style = MaterialTheme.typography.caption1, modifier = Modifier.padding(horizontal = 6.dp))
        Box(modifier = Modifier.weight(1f).height(1.5.dp).background(Orange))
    }
}

/** The reactions to pick from, in rows of three. */
@Composable
private fun ReactionPills(emojis: List<String>, onPick: (String) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        emojis.chunked(REACTIONS_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
                row.forEach { emoji -> CompactChip(onClick = { onPick(emoji) }, label = { Text(emoji) }) }
            }
        }
    }
}

/** A text or reaction from the chat on its way: the Undo countdown, then Sending, Sent, or why it may not have gone. */
@Composable
private fun SendingStatus(stage: SendStage, left: Int, emoji: String?, to: String? = null, onUndo: () -> Unit, onOk: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        when (stage) {
            SendStage.COUNTDOWN -> {
                Note(
                    when {
                        emoji != null -> stringResource(R.string.sending_reaction_in, emoji, left)
                        to != null -> stringResource(R.string.sending_to_in, to, left)
                        else -> stringResource(R.string.sending_in, left)
                    }
                )
                BigChip(stringResource(R.string.undo), primary = true, onClick = onUndo)
            }
            SendStage.SENDING -> {
                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                Note(stringResource(R.string.sending))
            }
            SendStage.SENT -> Text(
                text = stringResource(R.string.sent),
                color = Orange,
                style = MaterialTheme.typography.title3,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            SendStage.APP_LOCK -> {
                Note(stringResource(R.string.not_sent_app_lock))
                BigChip(stringResource(R.string.ok), primary = true, onClick = onOk)
            }
            SendStage.NOT_SURE -> {
                Note(stringResource(R.string.not_sure_sent))
                BigChip(stringResource(R.string.ok), primary = true, onClick = onOk)
            }
            SendStage.PARTLY_SENT -> {
                Note(stringResource(R.string.partly_sent))
                BigChip(stringResource(R.string.ok), primary = true, onClick = onOk)
            }
            SendStage.REVIEW -> Unit
        }
    }
}

/** Bigger or smaller words with two fingers, without getting in the way of scrolling with one. */
private fun Modifier.pinchToZoom(onZoom: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val zoom = event.calculateZoom()
                if (zoom != 1f) onZoom(zoom)
                event.changes.forEach { if (it.positionChanged()) it.consume() }
            }
        } while (event.changes.any { it.pressed })
    }
}

/** A text style with its letters (and line height) made bigger or smaller. */
private fun TextStyle.scaled(scale: Float): TextStyle = if (scale == 1f) {
    this
} else {
    copy(
        fontSize = if (fontSize.isSpecified) fontSize * scale else fontSize,
        lineHeight = if (lineHeight.isSpecified) lineHeight * scale else lineHeight,
    )
}

private const val FIRST_TEXT_ITEM = 3

/** The draft box's key in the chat's list. */
private const val DRAFT_KEY = "draft"
private const val REACTIONS_PER_ROW = 3
private const val CLEAR_ASK_MILLIS = 5000L
private val NotSentRed = Color(0xFFD93025)

/** What a text's picture is doing: on its way from the phone, not to be had, or here. */
private sealed interface Pic {
    data object Loading : Pic
    data object Missing : Pic
    class Ready(val bitmap: Bitmap) : Pic
}

/**
 * Talk: a tap listens until you stop talking; pressed and held, it listens only while your finger is on it (the
 * best way to keep other people's voices out). It looks like the other chips.
 */
@Composable
private fun TalkButton(onTalk: () -> Unit, onHold: () -> Unit, onLetGo: (Boolean) -> Unit) {
    val label = stringResource(R.string.talk)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(ChipDefaults.CompactChipHeight)
            .clip(RoundedCornerShape(50))
            .background(Orange)
            .semantics(mergeDescendants = true) {
                onClick(label) {
                    onTalk()
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        val pressedAt = SystemClock.uptimeMillis()
                        onTalk()
                        onHold()
                        tryAwaitRelease()
                        onLetGo(SystemClock.uptimeMillis() - pressedAt >= HOLD_TO_TALK_MILLIS)
                    },
                )
            }
            .padding(horizontal = 14.dp),
    ) {
        Text(label, color = Color.Black, style = MaterialTheme.typography.button)
    }
}

/** A text's picture (or a still of its video) in its bubble. Tap it to see it big. */
@Composable
private fun ChatPicture(model: WatchModel, thread: Long, message: Msg, ink: Color, onOpen: () -> Unit) {
    val picture by produceState<Pic>(Pic.Loading, thread, message.id) {
        value = model.picture(thread, message.id)?.let { Pic.Ready(it) } ?: Pic.Missing
    }
    val isVideo = message.media == MEDIA_VIDEO
    val pictureWord = stringResource(R.string.picture)
    when (val shown = picture) {
        is Pic.Ready -> {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 4.dp)) {
                Image(
                    bitmap = shown.bitmap.asImageBitmap(),
                    contentDescription = pictureWord,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(PictureHeight)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onOpen),
                )
                if (isVideo) Text("▶", color = Color.White, style = MaterialTheme.typography.title1)
            }
            if (isVideo) Text(stringResource(R.string.video_on_phone), color = ink, style = MaterialTheme.typography.caption1)
        }
        // the picture's room is kept while it loads, so the texts under it don't jump down when it shows up
        Pic.Loading -> Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(vertical = 4.dp).fillMaxWidth().height(PictureHeight),
        ) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp))
        }
        Pic.Missing -> Text(
            text = stringResource(R.string.on_phone, message.extra.ifBlank { pictureWord }),
            color = ink,
            style = MaterialTheme.typography.caption1,
        )
    }
}

/**
 * The chat's pictures on the whole screen: swipe left or right for the chat's other pictures and videos, turn the
 * crown or double-tap to zoom in, then drag to look around (zoomed, a swipe moves the picture instead). One tap hides
 * the "2 / 5" counter; another brings it back. A swipe right on the first one goes back to the chat. A video shows
 * its still with ▶, which gets the video from the phone and plays it here.
 */
@Composable
private fun PictureScreen(model: WatchModel) {
    val chat = model.openChat
    val tapped = model.shownPicture
    if (chat == null || tapped == null) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val inChat = model.messages.filter { it.media == MEDIA_PHOTO || it.media == MEDIA_VIDEO }
    // the one tapped is always there, even if the chat changed under it
    val shown = if (inChat.any { it.id == tapped }) inChat else listOfNotNull(model.messages.firstOrNull { it.id == tapped })
    if (shown.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black))
        return
    }
    val pages = rememberPagerState(initialPage = shown.indexOfFirst { it.id == tapped }.coerceAtLeast(0)) { shown.size }
    var zoomed by remember { mutableStateOf(false) }
    var showCount by remember { mutableStateOf(true) }
    var playing by remember { mutableStateOf<File?>(null) }
    val video = playing
    if (video != null) {
        VideoPlayer(video)
        return
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(
            state = pages,
            modifier = Modifier.fillMaxSize(),
            // zoomed in, a drag moves the picture; the crown zooms rather than turning pages
            userScrollEnabled = !zoomed,
            rotaryScrollableBehavior = null,
        ) { page ->
            val message = shown[page]
            val active = page == pages.currentPage
            ChatPicturePage(
                model = model,
                thread = chat.id,
                message = message,
                active = active,
                onZoomed = { if (active) zoomed = it },
                onTap = { showCount = !showCount },
                onPlay = { playing = it },
            )
        }
        if (showCount && shown.size > 1) {
            Text(
                text = "${pages.currentPage + 1} / ${shown.size}",
                color = Color.White,
                style = MaterialTheme.typography.caption2,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

/** One page: a picture to zoom, or a video's still with ▶. */
@Composable
private fun ChatPicturePage(
    model: WatchModel,
    thread: Long,
    message: Msg,
    active: Boolean,
    onZoomed: (Boolean) -> Unit,
    onTap: () -> Unit,
    onPlay: (File) -> Unit,
) {
    val isVideo = message.media == MEDIA_VIDEO
    val picture by produceState<Bitmap?>(null, thread, message.id) { value = model.picture(thread, message.id) }
    var video by remember(message.id) { mutableStateOf<VideoState>(VideoState.Still) }
    val scope = rememberCoroutineScope()
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val still = picture
        when {
            still == null && !isVideo -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
            isVideo -> {
                if (still != null) {
                    Image(
                        bitmap = still.asImageBitmap(),
                        contentDescription = stringResource(R.string.picture_big),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (video == VideoState.Getting) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(Orange)
                                .clickable {
                                    video = VideoState.Getting
                                    scope.launch {
                                        val got = model.video(thread, message.id)
                                        video = got
                                        if (got is VideoState.Ready) onPlay(got.file)
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("▶", color = Color.Black)
                        }
                    }
                    val why = when (video) {
                        VideoState.TooBig -> R.string.video_too_big
                        VideoState.Missing -> R.string.video_cant_get
                        else -> null
                    }
                    if (why != null) Note(stringResource(why))
                }
            }
            else -> ZoomablePicture(still!!, active, onZoomed, onTap)
        }
    }
}

/** Where a video is: its still, being fetched from the phone, ready to play, or not to be had. */
sealed interface VideoState {
    data object Still : VideoState
    data object Getting : VideoState
    data class Ready(val file: File) : VideoState
    data object TooBig : VideoState
    data object Missing : VideoState
}

/** The picture, as big as fits. Turn the crown or double-tap to zoom in, then drag to look around. */
@Composable
private fun ZoomablePicture(shown: Bitmap, active: Boolean, onZoomed: (Boolean) -> Unit, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val focus = remember { FocusRequester() }

    // keeps the picture's edges from moving past the screen's edges
    fun limited(wanted: Offset, zoom: Float): Offset {
        val maxX = size.width * (zoom - 1f) / 2f
        val maxY = size.height * (zoom - 1f) / 2f
        return Offset(wanted.x.coerceIn(-maxX, maxX), wanted.y.coerceIn(-maxY, maxY))
    }

    fun zoomTo(wanted: Float) {
        scale = wanted.coerceIn(1f, MAX_ZOOM)
        offset = limited(offset, scale)
        onZoomed(scale > NOT_ZOOMED)
    }

    val zoomed = scale > NOT_ZOOMED
    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .onRotaryScrollEvent {
                zoomTo(scale * exp(it.verticalScrollPixels / CROWN_PIXELS_PER_ZOOM))
                true
            }
            .focusRequester(focus)
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { zoomTo(if (scale > NOT_ZOOMED) 1f else DOUBLE_TAP_ZOOM) },
                )
            }
            .then(
                if (zoomed) {
                    Modifier.pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            zoomTo(scale * zoom)
                            offset = limited(offset + pan, scale)
                        }
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = shown.asImageBitmap(),
            contentDescription = stringResource(R.string.picture_big),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
        )
    }
    // the picture on screen gets the crown; one swiped away goes back to its normal size
    LaunchedEffect(active) {
        if (active) {
            focus.requestFocus()
        } else {
            scale = 1f
            offset = Offset.Zero
        }
    }
}

/** The video, paused on its first frame. Tap to play or pause; swipe right to go back. */
@Composable
private fun VideoPlayer(file: File) {
    var player by remember { mutableStateOf<VideoView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var broken by remember { mutableStateOf(false) }
    DisposableEffect(file) { onDispose { player?.stopPlayback() } }

    if (broken) {
        WatchList { item { Note(stringResource(R.string.video_cant_play)) } }
        return
    }
    val playLabel = stringResource(if (playing) R.string.pause else R.string.play)
    Box(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { context ->
                VideoView(context).apply {
                    keepScreenOn = true
                    setOnPreparedListener {
                        ready = true
                        // it starts at once: the ▶ was already tapped to get here
                        start()
                        playing = true
                    }
                    setOnCompletionListener { playing = false }
                    setOnErrorListener { _, _, _ ->
                        broken = true
                        true
                    }
                    setVideoPath(file.path)
                    player = this
                }
            },
        )
        // taps anywhere play or pause; swipes still go back
        Box(
            modifier = Modifier
                .matchParentSize()
                .semantics { contentDescription = playLabel }
                .pointerInput(Unit) {
                    detectTapGestures {
                        val shown = player ?: return@detectTapGestures
                        if (!ready) return@detectTapGestures
                        if (shown.isPlaying) {
                            shown.pause()
                            playing = false
                        } else {
                            shown.start()
                            playing = true
                        }
                    }
                },
        )
        if (!playing) {
            Box(
                modifier = Modifier.size(56.dp).clip(CircleShape).background(if (ready) Orange else Surface),
                contentAlignment = Alignment.Center,
            ) {
                if (ready) Text("▶", color = Color.Black) else CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
        }
    }
}

/** A voice note: play it on the watch (its speaker, or earbuds connected to it). */
@Composable
private fun VoiceNote(model: WatchModel, thread: Long, message: Msg, sound: SoundPlayer) {
    val scope = rememberCoroutineScope()
    val name = "note:${message.id}"
    var getting by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    val playing = sound.playing == name
    CompactChip(
        onClick = {
            if (playing) {
                sound.stop()
            } else if (!getting) {
                getting = true
                missing = false
                scope.launch {
                    val file = model.voiceNote(thread, message.id)
                    getting = false
                    if (file == null || !sound.play(name, file)) missing = true
                }
            }
        },
        label = {
            Text(
                stringResource(
                    when {
                        playing -> R.string.stop_reading
                        getting -> R.string.getting_voice_note
                        else -> R.string.play_voice_note
                    }
                )
            )
        },
    )
    if (missing) Note(stringResource(R.string.voice_note_missing))
}

// ------------------------------------------------------------------ writing a text

/** Opens the watch's voice typing or keyboard and hands back what was said or typed. */
@Composable
private fun rememberTextInput(prompt: String, onText: (String) -> Unit, onMissing: () -> Unit): Pair<() -> Unit, () -> Unit> {
    val context = LocalContext.current
    val speakLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) onText(said.trim())
    }
    val typeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val typed = result.data?.let { RemoteInput.getResultsFromIntent(it)?.getCharSequence(KEY_TEXT)?.toString() }
        if (!typed.isNullOrBlank()) onText(typed.trim())
    }
    val speak: () -> Unit = {
        try {
            // Scooter's own listening screen (like Household's); it falls back to Google's pop-up by itself
            speakLauncher.launch(Intent(context, ListenActivity::class.java).putExtra(ListenActivity.EXTRA_PROMPT, prompt))
        } catch (_: ActivityNotFoundException) {
            onMissing()
        }
    }
    val type: () -> Unit = {
        try {
            val input = RemoteInput.Builder(KEY_TEXT).build()
            val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
            RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
            typeLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            onMissing()
        }
    }
    return speak to type
}

@Composable
private fun ReplyScreen(model: WatchModel, onText: (String) -> Unit) {
    var missing by remember { mutableStateOf(false) }
    val (speak, type) = rememberTextInput(stringResource(R.string.say_your_text), onText) { missing = true }
    WatchList {
        item { ListHeader { Text(stringResource(R.string.to_person, model.targetName), color = Orange, maxLines = 1) } }
        item { BigChip(stringResource(R.string.speak), primary = true, onClick = speak) }
        item { BigChip(stringResource(R.string.type), onClick = type) }
        if (missing) item { Note(stringResource(R.string.no_input)) }
        if (model.phrases.isNotEmpty()) item { ListHeader { Text(stringResource(R.string.quick_replies)) } }
        // a quick reply is never sent straight away: it goes to the next screen, which has the Send button
        items(model.phrases) { phrase -> BigChip(phrase) { onText(phrase) } }
        if (model.phrases.isNotEmpty()) item { Note(stringResource(R.string.quick_replies_note)) }
    }
}

/** Shows the text before it goes. Nothing is sent without tapping Send here, and Undo stops it in time. */
@Composable
private fun ConfirmScreen(model: WatchModel, onChange: () -> Unit, onDone: () -> Unit) {
    // the countdown and the sending themselves happen in the model; this screen only shows them
    val stage = model.sendStage
    val left = model.secondsLeft
    val haptics = LocalHapticFeedback.current
    DisposableEffect(Unit) {
        model.reviewShowing = true
        onDispose { model.reviewShowing = false }
    }

    LaunchedEffect(stage) {
        if (stage == SendStage.SENT) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            delay(SENT_SHOWN_MILLIS)
            onDone()
        }
    }

    WatchList {
        when (stage) {
            SendStage.REVIEW -> {
                item { ListHeader { Text(stringResource(R.string.to_person, model.targetName), color = Orange, maxLines = 1) } }
                item {
                    Text(
                        text = model.draft,
                        color = Color.Black,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(Orange)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
                item { BigChip(stringResource(R.string.send), primary = true) { model.beginSend() } }
                item { BigChip(stringResource(R.string.change), onClick = onChange) }
            }

            SendStage.COUNTDOWN -> {
                item { Note(stringResource(R.string.sending_in, left)) }
                item { BigChip(stringResource(R.string.undo), primary = true) { model.undoSend() } }
            }

            SendStage.SENDING -> item {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Note(stringResource(R.string.sending))
                }
            }

            SendStage.SENT -> item {
                Text(
                    text = stringResource(R.string.sent),
                    color = Orange,
                    style = MaterialTheme.typography.title2,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SendStage.APP_LOCK -> {
                item { Note(stringResource(R.string.not_sent_app_lock)) }
                item { BigChip(stringResource(R.string.back_to_chat), primary = true, onClick = onDone) }
            }
            SendStage.NOT_SURE -> {
                item { Note(stringResource(R.string.not_sure_sent)) }
                item { BigChip(stringResource(R.string.back_to_chat), primary = true, onClick = onDone) }
            }
            SendStage.PARTLY_SENT -> {
                item { Note(stringResource(R.string.partly_sent)) }
                item { BigChip(stringResource(R.string.back_to_chat), primary = true, onClick = onDone) }
            }
        }
    }
}

// ------------------------------------------------------------------ a new text

@Composable
private fun NewTextScreen(model: WatchModel, onPick: (Person) -> Unit) {
    var missing by remember { mutableStateOf(false) }
    val (speak, type) = rememberTextInput(stringResource(R.string.say_a_name), { model.loadPeople(it) }) { missing = true }
    val query = model.peopleQuery
    val digits = query.filter { it.isDigit() || it == '+' }
    val finding = stringResource(R.string.finding_people)

    WatchList {
        item { ListHeader { Text(stringResource(R.string.find_person), color = Orange) } }
        item { BigChip(stringResource(R.string.say_a_name), primary = true, onClick = speak) }
        item { BigChip(stringResource(R.string.type_a_name), onClick = type) }
        if (missing) item { Note(stringResource(R.string.no_input)) }
        // a phone number that was typed in can be texted directly
        if (digits.length >= 7 && digits.length >= query.count { !it.isWhitespace() } - 2) {
            item { BigChip(stringResource(R.string.text_number, digits)) { onPick(Person("", digits)) } }
        }
        if (loadStatus(model.peopleLoad, finding) { model.loadPeople(query) }) return@WatchList
        if (model.people.isEmpty()) item { Note(stringResource(R.string.no_people)) }
        items(model.people) { person -> BigChip(person.name, second = person.number) { onPick(person) } }
    }
}

/** One chat in the list: tap to open it, touch and hold for its menu. Its own color or picture from the phone shows here too. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatRow(chat: Chat, draft: String, onOpen: () -> Unit, onHold: () -> Unit) {
    val ownColor = chat.color
    val ownPicture = remember(chat.picture) { chat.picture?.asImageBitmap() }
    val surface = MaterialTheme.colors.surface
    val haptics = LocalHapticFeedback.current
    val menuLabel = stringResource(R.string.chat_menu)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ChatRowHeight)
            .clip(RoundedCornerShape(ChatRowHeight / 2))
            .background(
                // a chat with its own color glows in that color, fading out to the right
                if (ownColor != null && ownPicture == null) {
                    Brush.horizontalGradient(listOf(Color(ownColor).copy(alpha = OWN_COLOR_ALPHA).compositeOver(surface), surface))
                } else {
                    SolidColor(surface)
                }
            )
            .combinedClickable(
                onClick = onOpen,
                onLongClickLabel = menuLabel,
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onHold()
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        // a chat with its own picture shows it behind the words, shaded so they read well
        if (ownPicture != null) {
            Image(bitmap = ownPicture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = PICTURE_SHADE_START), Color.Black.copy(alpha = PICTURE_SHADE_END))))
            )
        }
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(
                // a dot in front makes unread chats easy to spot; then 📌 for a pinned chat, its emoji, and 🔕 for a quiet one
                text = (if (chat.unread) "● " else "") + (if (chat.pinned) "📌 " else "") +
                    (if (chat.emoji.isNotBlank()) "${chat.emoji} " else "") + chat.title + (if (chat.quiet) " 🔕" else ""),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = if (chat.unread) FontWeight.Bold else FontWeight.Normal,
                color = if (chat.unread && ownColor == null && ownPicture == null) Orange else Color.White,
                style = MaterialTheme.typography.button,
            )
            Text(
                text = if (draft.isNotBlank()) stringResource(R.string.draft_line, draft) else "${timeAgo(chat.date)} · ${chat.snippet}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Color.White.copy(alpha = SECOND_LINE_ALPHA),
                style = MaterialTheme.typography.caption2,
            )
        }
    }
}

private val ChatRowHeight = 52.dp
private const val PICTURE_SHADE_START = 0.75f
private const val PICTURE_SHADE_END = 0.45f
private const val SECOND_LINE_ALPHA = 0.75f

// ------------------------------------------------------------------ the chat list's touch-and-hold menu

/** Big pills for one chat: read or unread, pin, quiet for a while, call. Nothing here sends or deletes anything. */
@Composable
private fun ChatMenuScreen(model: WatchModel, onDone: () -> Unit, onCall: (Chat) -> Unit) {
    val chat = model.menuChat ?: return
    var quietOpen by remember { mutableStateOf(false) }
    WatchList {
        item { ListHeader { Text(chat.title, color = Orange, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (model.chatDoLoad == Load.LOADING) {
            item { CircularProgressIndicator(modifier = Modifier.size(28.dp)) }
            return@WatchList
        }
        when (model.chatDoLoad) {
            Load.NO_PHONE -> item { Note(stringResource(R.string.no_phone)) }
            Load.APP_LOCK -> item { Note(stringResource(R.string.app_lock_on)) }
            Load.FAILED -> item { Note(stringResource(R.string.failed)) }
            else -> Unit
        }
        val doIt: (String, String) -> Unit = { what, forHow -> model.chatDo(chat, what, forHow, onDone) }
        item {
            BigChip(stringResource(if (chat.unread) R.string.menu_mark_read else R.string.menu_mark_unread)) {
                doIt(if (chat.unread) "read" else "unread", "")
            }
        }
        item { BigChip(stringResource(if (chat.pinned) R.string.menu_unpin else R.string.menu_pin)) { doIt(if (chat.pinned) "unpin" else "pin", "") } }
        if (chat.quiet) {
            item { BigChip(stringResource(R.string.menu_unquiet)) { doIt("unquiet", "") } }
        } else {
            item { BigChip(stringResource(R.string.menu_quiet)) { quietOpen = !quietOpen } }
            // the same choices as the phone's "Quiet for a while"
            if (quietOpen) QUIET_CHOICES.forEach { (key, words) -> item { BigChip(stringResource(words)) { doIt("quiet", key) } } }
        }
        if (chat.number.isNotBlank() && !chat.locked) item { BigChip(stringResource(R.string.call_short)) { onCall(chat) } }
        item { Note(stringResource(R.string.menu_note)) }
    }
}

private val QUIET_CHOICES = listOf(
    "hour" to R.string.quiet_hour,
    "8hours" to R.string.quiet_8_hours,
    "tomorrow" to R.string.quiet_tomorrow,
    "always" to R.string.quiet_always,
)

// ------------------------------------------------------------------ calling

/** "Call Mom?" first. Then the watch calls through the phone (or, if the watch can't, the phone calls). */
@Composable
private fun CallScreen(model: WatchModel, onDone: () -> Unit) {
    val chat = model.callChat ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var trying by remember { mutableStateOf(false) }
    var couldNot by remember { mutableStateOf(false) }
    val fromPhone: () -> Unit = {
        trying = true
        scope.launch {
            val started = model.callFromPhone(chat)
            trying = false
            if (started) onDone() else couldNot = true
        }
    }
    val askCalls = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && callHere(context, chat.number)) onDone() else fromPhone()
    }
    WatchList {
        item {
            ListHeader {
                Text(stringResource(R.string.call_who, chat.title), color = Orange, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            }
        }
        if (trying) {
            item { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
            item { Note(stringResource(R.string.calling)) }
            return@WatchList
        }
        if (couldNot) item { Note(stringResource(R.string.call_on_phone)) }
        item {
            BigChip(stringResource(R.string.call_short), primary = true) {
                when {
                    // a test build's made-up chats never call anyone
                    model.isDemo -> {
                        Log.i(DEMO_TAG, "demo call")
                        onDone()
                    }
                    context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED ->
                        if (callHere(context, chat.number)) onDone() else fromPhone()
                    else -> askCalls.launch(Manifest.permission.CALL_PHONE)
                }
            }
        }
        item { BigChip(stringResource(R.string.cancel), onClick = onDone) }
    }
}

/** Calls with the watch's own phone app (which calls through the phone). False when the watch can't. */
private fun callHere(context: Context, number: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}

private const val DEMO_TAG = "ScooterWatch"
