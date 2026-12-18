package com.scooter1084.texts.wear

import android.Manifest
import android.app.Activity
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.BitmapFactory
import android.widget.VideoView
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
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
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.exp

private val Orange = Color(0xFFFF7B1C)
private val OrangeDark = Color(0xFFB8520A)
private val Surface = Color(0xFF2B2420)
private const val KEY_TEXT = "text"
private const val MILLIS = 1000L
private const val SENT_SHOWN_MILLIS = 1500L
private const val MAX_ZOOM = 5f
private const val DOUBLE_TAP_ZOOM = 2.5f
private const val NOT_ZOOMED = 1.01f

/** A press on the mic this long or longer is "hold to talk"; shorter is a tap. */
private const val HOLD_MILLIS = 400L
private const val MIC_GROWS_BY = 0.25f

/** How far the crown turns (in its own pixels) to zoom in by about 2.7 times. */
private const val CROWN_PIXELS_PER_ZOOM = 400f

private object Screens {
    const val CHATS = "chats"
    const val THREAD = "thread"
    const val REPLY = "reply"
    const val CONFIRM = "confirm"
    const val NEW = "new"
    const val MEDIA = "media"
    const val LISTEN = "listen"
    val all = setOf(CHATS, THREAD, REPLY, CONFIRM, NEW)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A test build can be opened with made-up chats, to look at the screens without a phone.
        val isTestBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val demo = isTestBuild && intent?.getBooleanExtra("demo", false) == true
        // "See picture" / "Play video" on a text's alert opens scootertexts://watch/media?thread=…&mms=…
        val alertMedia = intent?.data
            ?.takeIf { it.scheme == "scootertexts" && it.host == "watch" && it.path == "/media" }
            ?.let { (it.getQueryParameter("thread")?.toLongOrNull() ?: 0L) to (it.getQueryParameter("mms")?.toLongOrNull() ?: 0L) }
            ?.takeIf { it.first > 0 && it.second > 0 }
        val first = when {
            alertMedia != null -> Screens.MEDIA
            else -> intent?.getStringExtra("screen")?.takeIf { demo && it in Screens.all } ?: Screens.CHATS
        }
        setContent { ScooterWatchApp(demo, first, alertMedia) }
    }

    override fun onStop() {
        super.onStop()
        // Leaving the watch app while a text counts down cancels it. It is never sent later by surprise.
        ViewModelProvider(this)[WatchModel::class.java].undoSend()
    }
}

@Composable
private fun ScooterTheme(content: @Composable () -> Unit) {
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
private fun ScooterWatchApp(demo: Boolean, first: String, alertMedia: Pair<Long, Long>?) {
    val model: WatchModel = viewModel()
    if (!model.started) {
        model.start(demo)
        alertMedia?.let { (thread, mms) -> model.openMedia(thread, mmsId = mms) }
    }
    val nav = rememberSwipeDismissableNavController()
    val activity = LocalContext.current as? Activity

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
                )
            }
            composable(Screens.THREAD) {
                backToChatsIf(model.openChat == null)
                ThreadScreen(
                    model = model,
                    onMedia = { message ->
                        model.openChat?.let { model.openMedia(it.id, message = message.id) }
                        nav.navigate(Screens.MEDIA)
                    },
                    onReply = {
                        model.startReply()
                        nav.navigate(Screens.REPLY)
                    },
                )
            }
            composable(Screens.MEDIA) {
                // nothing is kept on the watch once the picture or video is left
                DisposableEffect(Unit) { onDispose { model.closeMedia() } }
                MediaScreen(model)
            }
            composable(Screens.REPLY) {
                backToChatsIf(!model.hasTarget)
                ReplyScreen(
                    model = model,
                    onListen = {
                        model.listenFor = ListenFor.REPLY
                        nav.navigate(Screens.LISTEN)
                    },
                ) {
                    model.resetSend()
                    model.draft = it
                    nav.navigate(Screens.CONFIRM)
                }
            }
            composable(Screens.LISTEN) {
                val forName = model.listenFor == ListenFor.NAME
                if (!forName) backToChatsIf(!model.hasTarget)
                ListenScreen(
                    title = if (forName) stringResource(R.string.find_person) else stringResource(R.string.to_person, model.targetName),
                    onDone = { text ->
                        if (forName) {
                            model.loadPeople(text)
                            nav.popBackStack()
                        } else {
                            model.resetSend()
                            model.draft = text
                            nav.navigate(Screens.CONFIRM) { popUpTo(Screens.LISTEN) { inclusive = true } }
                        }
                    },
                    onCancel = { nav.popBackStack() },
                )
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
                NewTextScreen(
                    model = model,
                    onListen = {
                        model.listenFor = ListenFor.NAME
                        nav.navigate(Screens.LISTEN)
                    },
                ) {
                    model.startNew(it)
                    nav.navigate(Screens.REPLY)
                }
            }
        }
    }
}

/** A scrolling watch screen with the time on top and a scroll bar on the side. */
@Composable
private fun WatchList(scrollTo: Int = -1, content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState()
    if (scrollTo >= 0) {
        LaunchedEffect(scrollTo) { state.scrollToItem(scrollTo) }
    }
    Scaffold(
        timeText = { TimeText() },
        vignette = { Vignette(vignettePosition = VignettePosition.TopAndBottom) },
        positionIndicator = { PositionIndicator(scalingLazyListState = state) },
    ) {
        ScalingLazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text = text,
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.body2,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun BigChip(label: String, primary: Boolean = false, second: String? = null, onClick: () -> Unit) {
    val secondLabel: (@Composable RowScope.() -> Unit)? = if (second.isNullOrEmpty()) {
        null
    } else {
        { Text(second, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
    Chip(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = if (primary) ChipDefaults.primaryChipColors() else ChipDefaults.secondaryChipColors(),
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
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
private fun ChatsScreen(model: WatchModel, onOpen: (Chat) -> Unit, onNew: () -> Unit) {
    LaunchedEffect(Unit) { model.loadChats() }
    val gettingChats = stringResource(R.string.loading)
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
            Chip(
                onClick = { onOpen(chat) },
                modifier = Modifier.fillMaxWidth(),
                colors = ChipDefaults.secondaryChipColors(),
                label = {
                    Text(
                        // a dot in front makes unread chats easy to spot at a glance
                        text = if (chat.unread) "● ${chat.title}" else chat.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (chat.unread) FontWeight.Bold else FontWeight.Normal,
                        color = if (chat.unread) Orange else Color.White,
                    )
                },
                secondaryLabel = {
                    Text("${timeAgo(chat.date)} · ${chat.snippet}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            )
        }
    }
}

// ------------------------------------------------------------------ one chat

@Composable
private fun ThreadScreen(model: WatchModel, onMedia: (Msg) -> Unit, onReply: () -> Unit) {
    val chat = model.openChat
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    DisposableEffect(Unit) { onDispose { speaker.shutdown() } }
    var picked by remember { mutableStateOf<Long?>(null) }
    val messages = model.messages

    // header + texts + the reply button: start at the newest text
    WatchList(scrollTo = if (messages.isEmpty()) -1 else messages.size) {
        item { ListHeader { Text(chat?.title.orEmpty(), color = Orange, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (model.threadLocked) {
            item { Note(stringResource(R.string.locked_on_watch)) }
            return@WatchList
        }
        if (loadStatus(model.threadLoad, "") { model.reloadThread() }) return@WatchList
        if (messages.isEmpty()) item { Note(stringResource(R.string.no_texts)) } else item { Note(stringResource(R.string.tap_to_hear)) }

        items(messages, key = { it.id }) { message ->
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (message.mine) Alignment.CenterEnd else Alignment.CenterStart,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth(0.9f)
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (message.mine) Orange else Surface)
                            .clickable { picked = if (picked == message.id) null else message.id }
                            .padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        val ink = if (message.mine) Color.Black else Color.White
                        if (message.sender.isNotEmpty()) {
                            Text(message.sender, color = Orange, style = MaterialTheme.typography.caption2)
                        }
                        if (message.body.isNotEmpty()) Text(message.body, color = ink)
                        if (message.media.isNotEmpty()) {
                            if (message.extra.isNotEmpty()) Text(message.extra, color = ink, style = MaterialTheme.typography.caption1)
                        } else if (message.extra.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.on_phone, message.extra),
                                color = ink,
                                style = MaterialTheme.typography.caption1,
                            )
                        }
                        Text(timeAgo(message.date), color = ink.copy(alpha = 0.7f), style = MaterialTheme.typography.caption3)
                    }
                }
                // pictures and videos open on the watch itself
                if (message.media.isNotEmpty()) {
                    CompactChip(
                        onClick = { onMedia(message) },
                        label = { Text(stringResource(if (message.media == Media.VIDEO) R.string.play_video else R.string.see_picture)) },
                        modifier = Modifier.align(if (message.mine) Alignment.End else Alignment.Start),
                    )
                }
                // "Read it" only shows after a text is tapped, and only reads when it is tapped too
                if (picked == message.id && message.body.isNotBlank()) {
                    CompactChip(
                        onClick = { speaker.toggle(message.body) },
                        label = {
                            Text(stringResource(if (speaker.speaking == message.body) R.string.stop_reading else R.string.read_it))
                        },
                    )
                    if (speaker.noVoice) Note(stringResource(R.string.no_voice))
                }
            }
        }

        item {
            if (chat?.canReply == false) {
                Note(stringResource(R.string.cannot_reply))
            } else {
                BigChip(stringResource(R.string.reply), primary = true, onClick = onReply)
            }
        }
    }
}

// ------------------------------------------------------------------ pictures and videos

/** A picture or video from a text, fetched from the phone and shown on the whole watch screen. */
@Composable
private fun MediaScreen(model: WatchModel) {
    val media = model.media
    val gettingIt = stringResource(R.string.getting_media)
    when {
        media != null && media.isVideo -> VideoPlayer(media.file)
        media != null -> PictureViewer(media.file)
        else -> WatchList {
            val problem = when (model.mediaProblem) {
                PhoneLink.TOO_BIG -> R.string.media_too_big
                PhoneLink.GONE -> R.string.media_gone
                else -> null
            }
            if (model.mediaLoad == Load.FAILED && problem != null) {
                item { Note(stringResource(problem)) }
            } else {
                loadStatus(model.mediaLoad, gettingIt) { model.retryMedia() }
            }
        }
    }
}

/**
 * The picture, as big as fits. Turn the crown or double-tap to zoom in, then drag to look
 * around. Swiping right goes back while it isn't zoomed (zoomed, a drag moves the picture).
 */
@Composable
private fun PictureViewer(file: File) {
    val picture by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }
    }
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
    }

    val zoomed = scale > NOT_ZOOMED
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onSizeChanged { size = it }
            .onRotaryScrollEvent {
                zoomTo(scale * exp(it.verticalScrollPixels / CROWN_PIXELS_PER_ZOOM))
                true
            }
            .focusRequester(focus)
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { zoomTo(if (scale > NOT_ZOOMED) 1f else DOUBLE_TAP_ZOOM) })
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
        val shown = picture
        if (shown == null) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        } else {
            Image(
                bitmap = shown,
                contentDescription = stringResource(R.string.picture_description),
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
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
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
                        // shows the first frame instead of black
                        seekTo(1)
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
                        val video = player ?: return@detectTapGestures
                        if (!ready) return@detectTapGestures
                        if (video.isPlaying) {
                            video.pause()
                            playing = false
                        } else {
                            video.start()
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

// ------------------------------------------------------------------ writing a text

/** Opens the watch's voice typing or keyboard and hands back what was said or typed. */
@Composable
private fun rememberTextInput(
    onText: (String) -> Unit,
    onMissing: () -> Unit,
    onListen: (() -> Unit)? = null,
): Pair<() -> Unit, () -> Unit> {
    val context = LocalContext.current
    val speakLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!said.isNullOrBlank()) onText(said.trim())
    }
    val typeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val typed = result.data?.let { RemoteInput.getResultsFromIntent(it)?.getCharSequence(KEY_TEXT)?.toString() }
        if (!typed.isNullOrBlank()) onText(typed.trim())
    }
    val speak: () -> Unit = speak@{
        // Scooter Texts' own listening when the watch has a speech engine for it; otherwise the watch's voice typing
        if (onListen != null && Listener.available(context)) {
            onListen()
            return@speak
        }
        try {
            speakLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            )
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
private fun ReplyScreen(model: WatchModel, onListen: () -> Unit, onText: (String) -> Unit) {
    var missing by remember { mutableStateOf(false) }
    val (speak, type) = rememberTextInput(onText, onMissing = { missing = true }, onListen = onListen)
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

// ------------------------------------------------------------------ listening

/**
 * Listening, run by Scooter Texts itself. Your words show as you talk. The mic closes about a
 * second after you stop, or the moment any button is tapped. Hold the mic to talk only while
 * your finger is on it. Swiping back (or ✕) throws the words away.
 */
@Composable
private fun ListenScreen(title: String, onDone: (String) -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    val listener = remember { Listener(context) }
    DisposableEffect(Unit) { onDispose { listener.release() } }

    var micRefused by remember { mutableStateOf(false) }
    val askForMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        micRefused = !allowed
        if (allowed && !listener.holdToTalk) listener.start(hold = false)
    }
    LaunchedEffect(Unit) {
        when {
            !Listener.micAllowed(context) -> askForMic.launch(Manifest.permission.RECORD_AUDIO)
            // used as "hold to talk" last time: wait for the finger instead of listening to the room
            !listener.holdToTalk -> listener.start(hold = false)
        }
    }
    // without the mic allowed here, the watch's own voice typing still works
    val (watchVoiceTyping, _) = rememberTextInput(onText = onDone, onMissing = {})
    val keyboard = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.let { RemoteInput.getResultsFromIntent(it)?.getCharSequence(KEY_TEXT)?.toString() }?.let { listener.add(it) }
    }
    val openKeyboard = {
        try {
            val input = RemoteInput.Builder(KEY_TEXT).build()
            val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
            RemoteInputIntentHelper.putRemoteInputsExtra(intent, listOf(input))
            // shows what was said, so the typing carries on from it
            if (listener.said.isNotBlank()) RemoteInputIntentHelper.putTitleExtra(intent, listener.said)
            keyboard.launch(intent)
        } catch (_: ActivityNotFoundException) {
        }
    }
    val haveWords = listener.said.isNotBlank() || listener.hearing.isNotBlank()

    WatchList {
        item { ListHeader { Text(title, color = Orange, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
        if (micRefused) {
            item { Note(stringResource(R.string.mic_not_allowed)) }
            item { BigChip(stringResource(R.string.use_watch_voice_typing), primary = true, onClick = watchVoiceTyping) }
            return@WatchList
        }
        item {
            val said = listener.said
            val hearing = listener.hearing
            if (said.isEmpty() && hearing.isEmpty()) {
                Note(
                    stringResource(
                        when {
                            listener.listening -> R.string.listening
                            listener.holdToTalk -> R.string.hold_mic_to_talk
                            else -> R.string.tap_mic_to_talk
                        }
                    )
                )
            } else {
                Text(
                    text = buildAnnotatedString {
                        append(said)
                        if (hearing.isNotEmpty()) {
                            if (said.isNotEmpty()) append(" ")
                            // still being heard: in orange until it settles
                            withStyle(SpanStyle(color = Orange)) { append(hearing) }
                        }
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }
        item { MicButton(listener) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ListenButton("✕", stringResource(R.string.cancel)) {
                    listener.cancel()
                    onCancel()
                }
                ListenButton("⌫", stringResource(R.string.remove_word), enabled = haveWords) {
                    listener.stop { listener.removeLastWord() }
                }
                ListenButton("⌨", stringResource(R.string.keyboard)) { listener.stop { openKeyboard() } }
                ListenButton("✓", stringResource(R.string.done), primary = true, enabled = haveWords) {
                    listener.stop { listener.said.trim().takeIf { it.isNotEmpty() }?.let(onDone) }
                }
            }
        }
        if (listener.trouble) item { Note(stringResource(R.string.speech_trouble)) }
    }
}

/** The mic: a tap listens until you pause (a tap while listening stops); holding listens until you let go. */
@Composable
private fun MicButton(listener: Listener) {
    val label = stringResource(R.string.mic)
    val tapOrHold = stringResource(R.string.tap_or_hold)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .graphicsLayer {
                    // grows a little with your voice, so you can see it hears you
                    val grow = 1f + listener.level * MIC_GROWS_BY
                    scaleX = grow
                    scaleY = grow
                }
                .clip(CircleShape)
                .background(if (listener.listening) Orange else Surface)
                .semantics {
                    contentDescription = label
                    onClick(label) {
                        if (listener.listening) listener.stop() else listener.start(hold = false)
                        true
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            if (listener.listening && !listener.holding) {
                                listener.stop()
                                return@detectTapGestures
                            }
                            val pressedAt = SystemClock.uptimeMillis()
                            listener.start(hold = true)
                            tryAwaitRelease()
                            if (SystemClock.uptimeMillis() - pressedAt >= HOLD_MILLIS) {
                                listener.holdToTalk = true
                                listener.stop()
                            } else {
                                listener.holdToTalk = false
                                listener.letGo()
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Text("🎤", fontSize = 26.sp)
        }
        Text(tapOrHold, style = MaterialTheme.typography.caption3, color = Color.White.copy(alpha = 0.7f))
    }
}

@Composable
private fun ListenButton(symbol: String, label: String, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = if (primary) ButtonDefaults.primaryButtonColors() else ButtonDefaults.secondaryButtonColors(),
        modifier = Modifier.size(ButtonDefaults.SmallButtonSize).semantics { contentDescription = label },
    ) {
        Text(symbol)
    }
}

/** Shows the text before it goes. Nothing is sent without tapping Send here, and Undo stops it in time. */
@Composable
private fun ConfirmScreen(model: WatchModel, onChange: () -> Unit, onDone: () -> Unit) {
    // the countdown and the sending themselves happen in the model; this screen only shows them
    val stage = model.sendStage
    val left = model.secondsLeft
    val haptics = LocalHapticFeedback.current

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
        }
    }
}

// ------------------------------------------------------------------ a new text

@Composable
private fun NewTextScreen(model: WatchModel, onListen: () -> Unit, onPick: (Person) -> Unit) {
    var missing by remember { mutableStateOf(false) }
    val (speak, type) = rememberTextInput({ model.loadPeople(it) }, onMissing = { missing = true }, onListen = onListen)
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
