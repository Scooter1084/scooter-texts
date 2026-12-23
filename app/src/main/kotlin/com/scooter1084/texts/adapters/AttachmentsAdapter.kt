package com.scooter1084.texts.adapters

import android.content.Intent
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.viewbinding.ViewBinding
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.load.resource.bitmap.CenterCrop
import com.bumptech.glide.load.resource.bitmap.RoundedCorners
import com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.darkenColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.onGlobalLayout
import org.fossify.commons.extensions.toast
import com.scooter1084.texts.R
import com.scooter1084.texts.activities.VCardViewerActivity
import com.scooter1084.texts.databinding.ItemAttachmentAudioPreviewBinding
import com.scooter1084.texts.databinding.ItemAttachmentDocumentPreviewBinding
import com.scooter1084.texts.databinding.ItemAttachmentMediaPreviewBinding
import com.scooter1084.texts.databinding.ItemAttachmentVcardPreviewBinding
import com.scooter1084.texts.extensions.config
import com.scooter1084.texts.extensions.isGifMimeType
import com.scooter1084.texts.extensions.isImageMimeType
import com.scooter1084.texts.extensions.isVideoMimeType
import com.scooter1084.texts.extensions.launchViewIntent
import com.scooter1084.texts.helpers.ATTACHMENT_AUDIO
import com.scooter1084.texts.helpers.ATTACHMENT_DOCUMENT
import com.scooter1084.texts.helpers.ATTACHMENT_MEDIA
import com.scooter1084.texts.helpers.ATTACHMENT_VCARD
import com.scooter1084.texts.helpers.AudioPlayerManager
import com.scooter1084.texts.helpers.EXTRA_VCARD_URI
import com.scooter1084.texts.helpers.FILE_SIZE_NONE
import com.scooter1084.texts.helpers.ImageCompressor
import com.scooter1084.texts.helpers.setupAudioPreview
import com.scooter1084.texts.helpers.setupDocumentPreview
import com.scooter1084.texts.helpers.setupVCardPreview
import com.scooter1084.texts.models.AttachmentSelection

class AttachmentsAdapter(
    val activity: BaseSimpleActivity,
    val recyclerView: RecyclerView,
    val onAttachmentsRemoved: () -> Unit,
    val onReady: (() -> Unit),
    /** Tapping a photo waiting in the message box opens it for cropping or turning. */
    val onEditPhoto: ((AttachmentSelection) -> Unit)? = null,
) : ListAdapter<AttachmentSelection, AttachmentsAdapter.AttachmentsViewHolder>(AttachmentDiffCallback()) {

    private val config = activity.config
    private val resources = activity.resources
    private val primaryColor = activity.getProperPrimaryColor()
    private val imageCompressor by lazy { ImageCompressor(activity) }

    val attachments = mutableListOf<AttachmentSelection>()

    override fun getItemViewType(position: Int): Int {
        return getItem(position).viewType
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AttachmentsViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        val binding = when (viewType) {
            ATTACHMENT_DOCUMENT -> ItemAttachmentDocumentPreviewBinding.inflate(inflater, parent, false)
            ATTACHMENT_VCARD -> ItemAttachmentVcardPreviewBinding.inflate(inflater, parent, false)
            ATTACHMENT_MEDIA -> ItemAttachmentMediaPreviewBinding.inflate(inflater, parent, false)
            ATTACHMENT_AUDIO -> ItemAttachmentAudioPreviewBinding.inflate(inflater, parent, false)
            else -> throw IllegalArgumentException("Unknown view type: $viewType")
        }

        return AttachmentsViewHolder(binding)
    }

    override fun onBindViewHolder(holder: AttachmentsViewHolder, position: Int) {
        val attachment = getItem(position)
        holder.bindView { binding, _ ->
            when (attachment.viewType) {
                ATTACHMENT_DOCUMENT -> {
                    (binding as ItemAttachmentDocumentPreviewBinding).setupDocumentPreview(
                        uri = attachment.uri,
                        title = attachment.filename,
                        mimeType = attachment.mimetype,
                        onClick = {
                            activity.launchViewIntent(
                                attachment.uri,
                                attachment.mimetype,
                                attachment.filename
                            )
                        },
                        onRemoveButtonClicked = { removeAttachment(attachment) }
                    )
                }

                ATTACHMENT_VCARD -> {
                    (binding as ItemAttachmentVcardPreviewBinding).setupVCardPreview(
                        activity = activity,
                        uri = attachment.uri,
                        onClick = {
                            val intent = Intent(activity, VCardViewerActivity::class.java).also {
                                it.putExtra(EXTRA_VCARD_URI, attachment.uri)
                            }
                            activity.startActivity(intent)
                        },
                        onRemoveButtonClicked = { removeAttachment(attachment) }
                    )
                }

                ATTACHMENT_MEDIA -> setupMediaPreview(
                    binding = binding as ItemAttachmentMediaPreviewBinding,
                    attachment = attachment
                )

                ATTACHMENT_AUDIO -> {
                    (binding as ItemAttachmentAudioPreviewBinding).setupAudioPreview(
                        uri = attachment.uri,
                        onOpenWith = {
                            activity.launchViewIntent(attachment.uri, attachment.mimetype, attachment.filename)
                        },
                        onRemoveButtonClicked = { removeAttachment(attachment) }
                    )
                }
            }
        }
    }

    fun clear() {
        attachments.forEach { AudioPlayerManager.release(it.uri) }
        attachments.clear()
        submitList(emptyList())
        recyclerView.onGlobalLayout {
            if (attachments.isEmpty()) onAttachmentsRemoved()
        }
    }

    /** Puts the edited photo in place of [oldId], keeping its spot in the row. */
    fun replaceAttachment(oldId: String, replacement: AttachmentSelection) {
        val index = attachments.indexOfFirst { it.id == oldId }
        if (index < 0) {
            addAttachment(replacement)
            return
        }
        attachments[index] = replacement
        submitList(attachments.toList())
    }

    fun addAttachment(attachment: AttachmentSelection) {
        attachments.removeAll { AttachmentSelection.areItemsTheSame(it, attachment) }
        attachments.add(attachment)
        submitList(attachments.toList())
    }

    private fun removeAttachment(attachment: AttachmentSelection) {
        AudioPlayerManager.release(attachment.uri)
        attachments.removeAll { AttachmentSelection.areItemsTheSame(it, attachment) }
        if (attachments.isEmpty()) {
            clear()
        } else {
            submitList(attachments.toList())
        }
    }

    private fun setupMediaPreview(binding: ItemAttachmentMediaPreviewBinding, attachment: AttachmentSelection) {
        binding.apply {
            mediaAttachmentHolder.background.applyColorFilter(primaryColor.darkenColor())
            mediaAttachmentHolder.setOnClickListener {
                // the current copy, which may already be the compressed one
                val current = attachments.find { it.id == attachment.id } ?: attachment
                val canEdit = current.mimetype.isImageMimeType() && !current.mimetype.isGifMimeType() && !current.isPending
                val edit = onEditPhoto
                if (canEdit && edit != null) {
                    edit(current)
                } else {
                    activity.launchViewIntent(current.uri, current.mimetype, current.filename)
                }
            }

            removeAttachmentButtonHolder.removeAttachmentButton.apply {
                beVisible()
                background.applyColorFilter(primaryColor)
                setOnClickListener {
                    removeAttachment(attachment)
                }
            }

            val compressImage = attachment.mimetype.isImageMimeType() && !attachment.mimetype.isGifMimeType()
            if (compressImage && attachment.isPending && config.mmsFileSizeLimit != FILE_SIZE_NONE) {
                thumbnail.beGone()
                compressionProgress.beVisible()

                imageCompressor.compressImage(attachment.uri, config.mmsFileSizeLimit) { compressedUri ->
                    activity.runOnUiThread {
                        // taken out (or the box was cleared, or sent) while it was being made smaller: it stays out,
                        // and never goes with a later text
                        if (attachments.none { it.uri == attachment.uri }) {
                            onReady()
                            return@runOnUiThread
                        }
                        when (compressedUri) {
                            attachment.uri -> {
                                attachments.find { it.uri == attachment.uri }?.isPending = false
                                loadMediaPreview(this, attachment)
                            }

                            null -> {
                                activity.toast(R.string.compress_error)
                                removeAttachment(attachment)
                            }

                            else -> {
                                attachments.remove(attachment)
                                addAttachment(attachment.copy(uri = compressedUri, isPending = false))
                            }
                        }
                        onReady()
                    }
                }
            } else {
                if (attachment.isPending) {
                    attachments.find { it.uri == attachment.uri }?.isPending = false
                    onReady()
                }
                loadMediaPreview(this, attachment)
            }
        }
    }

    private fun loadMediaPreview(binding: ItemAttachmentMediaPreviewBinding, attachment: AttachmentSelection) {
        val roundedCornersRadius = resources.getDimension(org.fossify.commons.R.dimen.activity_margin).toInt()
        val size = resources.getDimension(R.dimen.attachment_preview_size).toInt()

        val options = RequestOptions()
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .transform(CenterCrop(), RoundedCorners(roundedCornersRadius))

        Glide.with(binding.thumbnail)
            .load(attachment.uri)
            .transition(DrawableTransitionOptions.withCrossFade())
            .override(size, size)
            .apply(options)
            .listener(object : RequestListener<Drawable> {
                override fun onLoadFailed(
                    e: GlideException?,
                    model: Any?,
                    target: Target<Drawable>,
                    isFirstResource: Boolean
                ): Boolean {
                    removeAttachment(attachment)
                    activity.toast(org.fossify.commons.R.string.unknown_error_occurred)
                    return false
                }

                override fun onResourceReady(
                    dr: Drawable,
                    a: Any,
                    t: Target<Drawable>,
                    d: DataSource,
                    i: Boolean
                ): Boolean {
                    binding.thumbnail.beVisible()
                    binding.playIcon.beVisibleIf(attachment.mimetype.isVideoMimeType())
                    binding.compressionProgress.beGone()
                    return false
                }
            })
            .into(binding.thumbnail)
    }

    inner class AttachmentsViewHolder(val binding: ViewBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bindView(callback: (binding: ViewBinding, adapterPosition: Int) -> Unit) {
            callback(binding, adapterPosition)
        }
    }
}

private class AttachmentDiffCallback : DiffUtil.ItemCallback<AttachmentSelection>() {
    override fun areItemsTheSame(oldItem: AttachmentSelection, newItem: AttachmentSelection): Boolean {
        return AttachmentSelection.areItemsTheSame(oldItem, newItem)
    }

    override fun areContentsTheSame(oldItem: AttachmentSelection, newItem: AttachmentSelection): Boolean {
        return AttachmentSelection.areContentsTheSame(oldItem, newItem)
    }
}
