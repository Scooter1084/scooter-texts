package com.scooter1084.texts.activities

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.MediaController
import android.widget.TextView
import android.widget.VideoView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import org.fossify.commons.helpers.ensureBackgroundThread
import com.scooter1084.texts.R
import com.scooter1084.texts.extensions.getMessages
import com.scooter1084.texts.extensions.isImageMimeType
import com.scooter1084.texts.extensions.isVideoMimeType
import com.scooter1084.texts.extensions.launchViewIntent
import com.scooter1084.texts.helpers.ChatFlags

/**
 * A chat's pictures and videos, full screen. Swipe sideways for the others in the same chat
 * (oldest on the left, newest on the right); pinch or double-tap a picture to zoom. One tap on a
 * picture hides Close, the counter, Open with and the phone's own bars; another tap brings them back.
 */
class MediaViewerActivity : SimpleActivity() {
    private class Item(val uri: Uri, val mimetype: String, val filename: String) {
        val isVideo get() = mimetype.isVideoMimeType()
    }

    /** A picture or video shown in the chat, handed over when one is tapped. */
    class Shown(val uri: Uri, val mimetype: String, val filename: String)

    private lateinit var list: RecyclerView
    private lateinit var counter: TextView
    private lateinit var bar: View
    private var barsShown = true
    private var items: List<Item> = emptyList()
    private var playing: VideoView? = null
    private var shownIndex = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val threadId = intent.getLongExtra(EXTRA_THREAD, 0L)
        val start = intent.getStringExtra(EXTRA_URI)
        // a locked chat's photos stay out of screenshots and the recent-apps picture
        if (ChatFlags(applicationContext).isLocked(threadId)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        list = PagesView(this).apply {
            layoutManager = LinearLayoutManager(this@MediaViewerActivity, RecyclerView.HORIZONTAL, false)
            PagerSnapHelper().attachToRecyclerView(this)
        }
        root.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bar = FrameLayout(this)
        this.bar = bar
        val close = pill(getString(R.string.media_close)) { finish() }
        val open = pill(getString(R.string.media_open_with)) { current()?.let { launchViewIntent(it.uri, it.mimetype, it.filename) } }
        counter = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = COUNTER_SP
            setShadowLayer(SHADOW, 0f, 0f, Color.BLACK)
        }
        bar.addView(close, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.CENTER_VERTICAL))
        bar.addView(counter, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        bar.addView(open, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        val margin = dp(MARGIN_DP)
        ViewCompat.setOnApplyWindowInsetsListener(bar) { view, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top
            view.setPadding(margin, top + margin, margin, margin)
            insets
        }
        setContentView(root)

        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                // only a real move to another page stops the video; a small nudge leaves it playing
                val index = currentIndex()
                if (index != shownIndex) {
                    val old = shownIndex
                    shownIndex = index
                    stopVideo(old)
                }
                showCounter()
            }
        })

        // the picture tapped shows straight away, with the ones the chat was showing a swipe away;
        // the chat's older pictures join once they are found
        val given = intent.getStringArrayListExtra(EXTRA_URIS).orEmpty()
        val givenTypes = intent.getStringArrayListExtra(EXTRA_MIMES).orEmpty()
        val givenNames = intent.getStringArrayListExtra(EXTRA_NAMES).orEmpty()
        val inChat = given.indices.filter { it < givenTypes.size && it < givenNames.size }
            .map { Item(Uri.parse(given[it]), givenTypes[it], givenNames[it]) }
        show(inChat, start)
        ensureBackgroundThread {
            val found = try {
                getMessages(threadId, includeScheduledMessages = false, limit = MESSAGE_LIMIT)
                    .sortedBy { it.date }
                    .flatMap { message -> message.attachment?.attachments.orEmpty() }
                    .filter { it.mimetype.isImageMimeType() || it.mimetype.isVideoMimeType() }
                    .map { Item(it.getUri(), it.mimetype, it.filename) }
            } catch (_: Exception) {
                emptyList()
            }
            runOnUiThread { addTheOthers(found, start) }
        }
    }

    /** The chat's other pictures arrived: they become a swipe away, keeping the tapped one on screen. */
    private fun addTheOthers(found: List<Item>, start: String?) {
        if (isDestroyed || isFinishing || found.isEmpty()) return
        // a video already playing is left alone
        if (playing != null) return
        // the chat's list may name the tapped picture differently (a sent picture kept as a file, say):
        // match it by name too, and if it still isn't there it goes on the end so it's never lost
        val tapped = items.getOrNull(shownIndex)
        var all = found
        var index = found.indexOfFirst { it.uri.toString() == start }
        if (index < 0 && tapped != null && tapped.filename.isNotEmpty()) {
            index = found.indexOfFirst { it.filename == tapped.filename && it.mimetype == tapped.mimetype }
        }
        if (index < 0 && tapped != null) {
            all = found + tapped
            index = all.lastIndex
        }
        if (index < 0) return
        // the chat's own list is kept unless the full one has everything in it and more
        val have = all.map { it.uri.toString() }.toHashSet()
        if (all.size <= items.size || items.any { it.uri.toString() !in have }) return
        items = all
        shownIndex = index
        list.adapter?.notifyDataSetChanged()
        list.scrollToPosition(index)
        list.post { showCounter() }
    }

    private fun show(found: List<Item>, start: String?) {
        if (isDestroyed || isFinishing) return
        // the one tapped is always there, even if the chat's list could not be read
        items = found.ifEmpty {
            val uri = start?.let(Uri::parse) ?: return finish()
            listOf(Item(uri, intent.getStringExtra(EXTRA_MIME).orEmpty(), intent.getStringExtra(EXTRA_NAME).orEmpty()))
        }
        // the one tapped may be missing from the chat's list (a scheduled text, a very old picture)
        var index = items.indexOfFirst { it.uri.toString() == start }
        if (index < 0 && start != null) {
            items = items + Item(Uri.parse(start), intent.getStringExtra(EXTRA_MIME).orEmpty(), intent.getStringExtra(EXTRA_NAME).orEmpty())
            index = items.lastIndex
        }
        shownIndex = index.coerceAtLeast(0)
        list.adapter = Pages()
        list.scrollToPosition(shownIndex)
        list.post { showCounter() }
    }

    private fun currentIndex(): Int =
        (list.layoutManager as LinearLayoutManager).findFirstCompletelyVisibleItemPosition()
            .takeIf { it != RecyclerView.NO_POSITION }
            ?: (list.layoutManager as LinearLayoutManager).findFirstVisibleItemPosition()

    private fun current(): Item? = items.getOrNull(currentIndex())

    private fun showCounter() {
        val index = currentIndex()
        counter.text = if (index < 0 || items.size < 2) "" else getString(R.string.media_counter, index + 1, items.size)
    }

    /** Stops a playing video and puts its page back to the picture with ▶ on it. */
    private fun stopVideo(page: Int) {
        if (playing == null) return
        playing?.stopPlayback()
        playing = null
        if (page >= 0) list.adapter?.notifyItemChanged(page)
    }

    override fun onPause() {
        super.onPause()
        playing?.pause()
    }

    private fun pill(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = PILL_SP
        val padH = dp(PILL_PAD_H_DP)
        val padV = dp(PILL_PAD_V_DP)
        setPadding(padH, padV, padH, padV)
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(PILL_PAD_H_DP * 2).toFloat()
            setColor(PILL_COLOR)
        }
        contentDescription = text
        setOnClickListener { onClick() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private inner class Pages : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val page = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
            return object : RecyclerView.ViewHolder(page) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val page = holder.itemView as FrameLayout
            page.removeAllViews()
            val item = items[position]
            val picture = ZoomImageView(page.context)
            page.addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // sharp enough to zoom in on, without loading a huge photo at full size
            Glide.with(this@MediaViewerActivity).load(item.uri).override(VIEW_MAX_PX).fitCenter().into(picture)
            picture.contentDescription = getString(if (item.isVideo) R.string.media_video else R.string.media_picture)
            // one tap: the buttons and the phone's bars go away for a clean view, and come back with another
            if (!item.isVideo) picture.setOnClickListener { toggleBars() }
            if (item.isVideo) {
                picture.zoomable = false
                val play = TextView(page.context).apply {
                    text = "▶"
                    textSize = PLAY_SP
                    setTextColor(Color.WHITE)
                    setShadowLayer(SHADOW, 0f, 0f, Color.BLACK)
                    contentDescription = getString(R.string.media_play)
                }
                page.addView(play, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                val start = View.OnClickListener { playVideo(page, item) }
                play.setOnClickListener(start)
                picture.setOnClickListener(start)
            }
        }
    }

    private fun toggleBars() {
        barsShown = !barsShown
        bar.animate().alpha(if (barsShown) 1f else 0f).setDuration(BAR_FADE_MS).withEndAction {
            bar.visibility = if (barsShown) View.VISIBLE else View.INVISIBLE
        }.start()
        if (barsShown) bar.visibility = View.VISIBLE
        val window = WindowCompat.getInsetsController(window, window.decorView)
        if (barsShown) {
            window.show(WindowInsetsCompat.Type.systemBars())
        } else {
            // a swipe from the edge shows the phone's bars for a moment
            window.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            window.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun playVideo(page: FrameLayout, item: Item) {
        playing?.stopPlayback()
        page.removeAllViews()
        val video = VideoView(this)
        page.addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        val controls = MediaController(this)
        controls.setAnchorView(video)
        video.setMediaController(controls)
        video.setVideoURI(item.uri)
        video.setOnPreparedListener { it.start(); controls.show() }
        video.setOnErrorListener { _, _, _ ->
            launchViewIntent(item.uri, item.mimetype, item.filename)
            true
        }
        playing = video
    }

    companion object {
        private const val EXTRA_THREAD = "thread"
        private const val EXTRA_URI = "uri"
        private const val EXTRA_MIME = "mime"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_URIS = "uris"
        private const val EXTRA_MIMES = "mimes"
        private const val EXTRA_NAMES = "names"
        /** At most this many of the chat's pictures go along (the nearest to the tapped one). */
        private const val MOST_GIVEN = 400
        private const val BAR_FADE_MS = 150L
        private const val MESSAGE_LIMIT = 5000
        private const val VIEW_MAX_PX = 2560
        private const val COUNTER_SP = 16f
        private const val PILL_SP = 15f
        private const val PLAY_SP = 64f
        private const val SHADOW = 6f
        private const val MARGIN_DP = 12
        private const val PILL_PAD_H_DP = 16
        private const val PILL_PAD_V_DP = 8
        private const val PILL_COLOR = 0x99000000.toInt()

        fun open(context: Context, threadId: Long, uri: Uri, mimetype: String, filename: String, inChat: List<Shown> = emptyList()) {
            val at = inChat.indexOfFirst { it.uri == uri }.coerceAtLeast(0)
            val from = (at - MOST_GIVEN / 2).coerceAtLeast(0)
            val given = inChat.subList(from, (from + MOST_GIVEN).coerceAtMost(inChat.size))
            context.startActivity(
                Intent(context, MediaViewerActivity::class.java)
                    .putExtra(EXTRA_THREAD, threadId)
                    .putExtra(EXTRA_URI, uri.toString())
                    .putExtra(EXTRA_MIME, mimetype)
                    .putExtra(EXTRA_NAME, filename)
                    .putStringArrayListExtra(EXTRA_URIS, ArrayList(given.map { it.uri.toString() }))
                    .putStringArrayListExtra(EXTRA_MIMES, ArrayList(given.map { it.mimetype }))
                    .putStringArrayListExtra(EXTRA_NAMES, ArrayList(given.map { it.filename }))
            )
        }
    }
}

/**
 * The sideways pages. Two fingers on the screen, or a zoomed-in picture under the finger, always
 * belong to the picture (pinch, drag) and never turn the page.
 */
private class PagesView(context: Context) : RecyclerView(context) {
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.pointerCount > 1) return false
        val under = findChildViewUnder(e.x, e.y) as? ViewGroup
        val zoomed = (0 until (under?.childCount ?: 0)).any { (under?.getChildAt(it) as? ZoomImageView)?.isZoomed == true }
        if (zoomed) return false
        return super.onInterceptTouchEvent(e)
    }
}

/** A picture you can pinch or double-tap to zoom and drag around; swiping sideways still moves on when not zoomed. */
@SuppressLint("ClickableViewAccessibility")
class ZoomImageView(context: Context) : androidx.appcompat.widget.AppCompatImageView(context) {
    var zoomable = true
    val isZoomed get() = scale > 1f
    private val drawMatrix = Matrix()
    private var scale = 1f
    private var dx = 0f
    private var dy = 0f

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomBy(detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    })

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDoubleTap(e: MotionEvent): Boolean {
            if (scale > 1f) reset() else zoomBy(DOUBLE_TAP_ZOOM, e.x, e.y)
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (scale <= 1f) return false
            dx -= distanceX
            dy -= distanceY
            apply()
            return true
        }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean = performClick()
    })

    init {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setOnTouchListener { _, event ->
            if (!zoomable) return@setOnTouchListener false
            scaler.onTouchEvent(event)
            gestures.onTouchEvent(event)
            // while zoomed in, sideways drags move the picture instead of going to the next one
            parent?.requestDisallowInterceptTouchEvent(scale > 1f || event.pointerCount > 1)
            true
        }
    }

    private fun zoomBy(factor: Float, focusX: Float, focusY: Float) {
        val newScale = (scale * factor).coerceIn(1f, MAX_ZOOM)
        val applied = newScale / scale
        dx = focusX - (focusX - dx) * applied
        dy = focusY - (focusY - dy) * applied
        scale = newScale
        if (scale <= 1f) reset() else apply()
    }

    private fun reset() {
        scale = 1f
        dx = 0f
        dy = 0f
        scaleType = ImageView.ScaleType.FIT_CENTER
        imageMatrix = Matrix()
    }

    private fun apply() {
        val picture = drawable ?: return
        // start from how the picture fits the screen, then zoom and move it
        val fit = Matrix().apply {
            setRectToRect(
                RectF(0f, 0f, picture.intrinsicWidth.toFloat(), picture.intrinsicHeight.toFloat()),
                RectF(0f, 0f, width.toFloat(), height.toFloat()),
                Matrix.ScaleToFit.CENTER,
            )
        }
        // keep the picture from being dragged off the screen
        val shown = RectF(0f, 0f, picture.intrinsicWidth.toFloat(), picture.intrinsicHeight.toFloat())
        fit.mapRect(shown)
        dx = keepOnScreen(dx, shown.left * scale, shown.right * scale, width.toFloat())
        dy = keepOnScreen(dy, shown.top * scale, shown.bottom * scale, height.toFloat())
        drawMatrix.set(fit)
        drawMatrix.postScale(scale, scale)
        drawMatrix.postTranslate(dx, dy)
        scaleType = ImageView.ScaleType.MATRIX
        imageMatrix = drawMatrix
    }

    /** Bigger than the screen: no gap at either edge. Smaller: kept in the middle. */
    private fun keepOnScreen(shift: Float, start: Float, end: Float, size: Float): Float =
        if (end - start <= size) (size - start - end) / 2 else shift.coerceIn(size - end, -start)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // turning the phone starts the picture fresh
        if (oldw != 0 && (w != oldw || h != oldh)) reset()
    }

    private companion object {
        const val MAX_ZOOM = 5f
        const val DOUBLE_TAP_ZOOM = 2.5f
    }
}
