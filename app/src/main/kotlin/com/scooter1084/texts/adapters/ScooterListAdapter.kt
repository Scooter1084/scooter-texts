package com.scooter1084.texts.adapters

import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import org.fossify.commons.extensions.beVisibleIf
import com.scooter1084.texts.R
import com.scooter1084.texts.databinding.ItemChatLookHeadingBinding
import com.scooter1084.texts.databinding.ItemScooterPictureBinding
import com.scooter1084.texts.databinding.ItemScooterRowBinding

/** One line in the simple lists used by Starred texts and Photos and links. */
sealed class ScooterListItem {
    class Heading(val text: String) : ScooterListItem()
    class Row(
        val title: String,
        val subtitle: String,
        val onClick: () -> Unit,
        val onLongClick: (() -> Unit)? = null,
    ) : ScooterListItem()

    class Picture(val uri: Uri, val isVideo: Boolean, val onClick: () -> Unit) : ScooterListItem()
}

/** A list of headings, text rows and picture tiles. Pictures sit three to a line, everything else is full width. */
class ScooterListAdapter(
    private val items: List<ScooterListItem>,
    private val textColor: Int,
    private val headingColor: Int,
) : RecyclerView.Adapter<ScooterListAdapter.Holder>() {
    class Holder(view: View) : RecyclerView.ViewHolder(view)

    fun layoutManager(list: RecyclerView) = GridLayoutManager(list.context, COLUMNS).apply {
        spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = if (items[position] is ScooterListItem.Picture) 1 else COLUMNS
        }
    }

    override fun getItemCount() = items.size

    override fun getItemViewType(position: Int) = when (items[position]) {
        is ScooterListItem.Heading -> TYPE_HEADING
        is ScooterListItem.Row -> TYPE_ROW
        is ScooterListItem.Picture -> TYPE_PICTURE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val inflater = LayoutInflater.from(parent.context)
        return Holder(
            when (viewType) {
                TYPE_HEADING -> ItemChatLookHeadingBinding.inflate(inflater, parent, false).root
                TYPE_ROW -> ItemScooterRowBinding.inflate(inflater, parent, false).root
                else -> ItemScooterPictureBinding.inflate(inflater, parent, false).root
            }
        )
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        when (val item = items[position]) {
            is ScooterListItem.Heading -> (holder.itemView as TextView).apply {
                text = item.text
                setTextColor(headingColor)
            }

            is ScooterListItem.Row -> ItemScooterRowBinding.bind(holder.itemView).apply {
                scooterRowTitle.text = item.title
                scooterRowTitle.setTextColor(textColor)
                scooterRowSubtitle.text = item.subtitle
                scooterRowSubtitle.setTextColor(textColor)
                scooterRowSubtitle.beVisibleIf(item.subtitle.isNotEmpty())
                root.setOnClickListener { item.onClick() }
                root.setOnLongClickListener {
                    item.onLongClick?.invoke()
                    item.onLongClick != null
                }
            }

            is ScooterListItem.Picture -> ItemScooterPictureBinding.bind(holder.itemView).apply {
                scooterPicturePlay.beVisibleIf(item.isVideo)
                Glide.with(scooterPicture).load(item.uri).centerCrop().into(scooterPicture)
                root.setOnClickListener { item.onClick() }
            }
        }
    }

    companion object {
        private const val COLUMNS = 3
        private const val TYPE_HEADING = 0
        private const val TYPE_ROW = 1
        private const val TYPE_PICTURE = 2
    }
}
