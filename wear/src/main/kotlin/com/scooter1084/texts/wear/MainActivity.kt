package com.scooter1084.texts.wear

import android.Manifest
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

private object Screens {
    const val CHATS = "chats"
    const val THREAD = "thread"
    const val REPLY = "reply"
    const val CONFIRM = "confirm"
    const val NEW = "new"
    const val PICTURE = "picture"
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
    }

    private companion object {
        const val DEMO_NOTIFY = "notify"
        const val DEMO_LISTEN = "listen"
        const val DEMO_FACE = 96
        const val DEMO_READ_IT = "readit"
    }

    override fun onStop() {
        super.onStop()
        // Leaving the watch app while a text counts down cancels it. It is never sent later by surprise.
        ViewModelProvider(this)[WatchModel::class.java].undoSend()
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

    // Opened from a new text's notification: its chat, with the chat list behind it. Reply goes on to the reply
    // screen (Speak, Type or a quick reply), and from there to Send and Undo like any reply. Only once.
    var openedHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (opened == null || openedHandled) return@LaunchedEffect
        openedHandled = true
        model.openThread(opened)
        nav.navigate(Screens.THREAD)
        if (reply && opened.canReply && !opened.locked) {
            model.startReply()
            nav.navigate(Screens.REPLY)
        }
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
                ) {
                    model.startReply()
                    nav.navigate(Screens.REPLY)
                }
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
internal fun WatchList(scrollTo: Int = -1, content: ScalingLazyListScope.() -> Unit) {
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
private fun ChatsScreen(model: WatchModel, onOpen: (Chat) -> Unit, onNew: () -> Unit) {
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
            val ownColor = chat.color
            val ownPicture = remember(chat.picture) { chat.picture?.asImageBitmap() }
            Chip(
                onClick = { onOpen(chat) },
                modifier = Modifier.fillMaxWidth(),
                // a chat with its own picture on the phone shows it here too (shaded so the words read well);
                // one with its own color glows in that color, fading out to the right
                colors = when {
                    ownPicture != null -> ChipDefaults.imageBackgroundChipColors(backgroundImagePainter = BitmapPainter(ownPicture))
                    ownColor != null -> ChipDefaults.gradientBackgroundChipColors(
                        startBackgroundColor = Color(ownColor).copy(alpha = OWN_COLOR_ALPHA).compositeOver(MaterialTheme.colors.surface),
                        endBackgroundColor = MaterialTheme.colors.surface,
                    )
                    else -> ChipDefaults.secondaryChipColors()
                },
                label = {
                    Text(
                        // a dot in front makes unread chats easy to spot at a glance; then the chat's emoji, if any
                        text = (if (chat.unread) "● " else "") + (if (chat.emoji.isNotBlank()) "${chat.emoji} " else "") + chat.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (chat.unread) FontWeight.Bold else FontWeight.Normal,
                        color = if (chat.unread && ownColor == null && ownPicture == null) Orange else Color.White,
                    )
                },
                secondaryLabel = {
                    Text("${timeAgo(chat.date)} · ${chat.snippet}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
            )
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

@Composable
private fun ThreadScreen(model: WatchModel, onPicture: (Long) -> Unit, onReply: () -> Unit) {
    val chat = model.openChat
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // one sound at a time: a voice note or Read it
    val sound = remember { SoundPlayer(context) }
    val reader = remember { Reader(context, scope, sound, model.isDemo) }
    DisposableEffect(Unit) {
        onDispose {
            reader.shutdown()
            sound.stop()
        }
    }
    var picked by remember { mutableStateOf<Long?>(null) }
    val messages = model.messages

    // header, tip, texts, reply button: the chat opens with the newest text in the middle (a picture or voice note
    // above it doesn't push it off the screen)
    WatchList(scrollTo = if (messages.isEmpty()) -1 else messages.size + 1) {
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
                        val isPicture = message.media == MEDIA_PHOTO || message.media == MEDIA_VIDEO
                        if (isPicture && chat != null) ChatPicture(model, chat.id, message, ink) { onPicture(message.id) }
                        if (message.body.isNotEmpty()) Text(message.body, color = ink)
                        if (message.extra.isNotEmpty() && !isPicture && message.media != MEDIA_VOICE) {
                            Text(
                                text = stringResource(R.string.on_phone, message.extra),
                                color = ink,
                                style = MaterialTheme.typography.caption1,
                            )
                        }
                        Text(timeAgo(message.date), color = ink.copy(alpha = 0.7f), style = MaterialTheme.typography.caption3)
                    }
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

/** What a text's picture is doing: on its way from the phone, not to be had, or here. */
private sealed interface Pic {
    data object Loading : Pic
    data object Missing : Pic
    class Ready(val bitmap: Bitmap) : Pic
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
        Pic.Loading -> CircularProgressIndicator(modifier = Modifier.padding(vertical = 4.dp).size(22.dp))
        Pic.Missing -> Text(
            text = stringResource(R.string.on_phone, message.extra.ifBlank { pictureWord }),
            color = ink,
            style = MaterialTheme.typography.caption1,
        )
    }
}

/** A picture on the whole screen. Swipe right to go back to the chat. */
@Composable
private fun PictureScreen(model: WatchModel) {
    val chat = model.openChat
    val id = model.shownPicture
    val picture by produceState<Bitmap?>(null, chat?.id, id) {
        value = if (chat != null && id != null) model.picture(chat.id, id) else null
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown == null) {
            CircularProgressIndicator(modifier = Modifier.size(28.dp))
        } else {
            Image(
                bitmap = shown.asImageBitmap(),
                contentDescription = stringResource(R.string.picture_big),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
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
