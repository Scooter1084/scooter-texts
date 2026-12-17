package com.scooter1084.texts.wear

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.Text

/**
 * Read it on a new-text card: a small screen that reads the card's texts out loud in the voice picked on the phone
 * (the watch's own voice when the phone can't be reached), with Stop. It only opens when Read it is tapped.
 */
class ReadItActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTestBuild = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val demo = isTestBuild && intent?.getBooleanExtra("demo", false) == true
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        val words = intent?.getStringExtra(EXTRA_WORDS).orEmpty()
        setContent { ReadItScreen(title, words, demo) { finish() } }
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_WORDS = "words"

        fun intent(context: Context, title: String, words: String): Intent = Intent(context, ReadItActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(EXTRA_TITLE, title)
            .putExtra(EXTRA_WORDS, words)
    }
}

@Composable
private fun ReadItScreen(title: String, words: String, demo: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sound = remember { SoundPlayer(context) }
    val reader = remember { Reader(context, scope, sound, demo) }
    DisposableEffect(Unit) {
        onDispose {
            reader.shutdown()
            sound.stop()
        }
    }
    // Read it was just tapped on the card: start reading
    LaunchedEffect(Unit) { if (words.isNotBlank()) reader.toggle(words) }

    ScooterTheme {
        WatchList {
            item {
                ListHeader {
                    Text("🔊 $title", color = Orange, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            item {
                Text(
                    text = words,
                    color = Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Surface)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
            val status = when {
                reader.preparing == words -> R.string.getting_voice
                reader.speaking == words -> R.string.reading
                reader.noVoice -> R.string.no_voice
                else -> 0
            }
            if (status != 0) item { Note(stringResource(status)) }
            item {
                BigChip(
                    label = stringResource(if (reader.speaking == words) R.string.stop_reading else R.string.read_again),
                    primary = true,
                ) { reader.toggle(words) }
            }
            item { BigChip(stringResource(R.string.close), onClick = onClose) }
        }
    }
}
