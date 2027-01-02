package org.hackbert.lovetagebuch.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.DiaryItem
import org.hackbert.lovetagebuch.data.Photo
import org.hackbert.lovetagebuch.data.SyncState
import java.io.File
import java.text.DateFormat
import java.util.Date

class DiaryAdapter(
    private val fileOf: (Photo) -> File,
    private val onPhotoClick: (Photo) -> Unit,
    private val onClick: (DiaryItem) -> Unit
) :
    ListAdapter<DiaryItem, DiaryAdapter.ViewHolder>(Diff) {

    /** Ohne Partner ist alles privat, dann wäre der Hinweis an jedem Eintrag nur Lärm. */
    var showPrivateLabel = false
        set(value) {
            if (field != value) {
                field = value
                notifyItemRangeChanged(0, itemCount)
            }
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_diary_entry, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))

    inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val text: TextView = view.findViewById(R.id.entryText)
        private val date: TextView = view.findViewById(R.id.entryDate)
        private val author: TextView = view.findViewById(R.id.entryAuthor)

        private val photos: RecyclerView = view.findViewById(R.id.entryPhotos)
        private val photoAdapter = PhotoStripAdapter(fileOf, onPhotoClick).also { photos.adapter = it }

        fun bind(item: DiaryItem) {
            val context = itemView.context
            text.text = item.entry.text
            date.text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(Date(item.entry.createdAt))
            author.text = listOfNotNull(
                authorLabel(context, item),
                context.getString(R.string.diary_private).takeIf { showPrivateLabel && item.isPrivate },
                context.getString(R.string.diary_waiting).takeIf { item.entry.syncState == SyncState.PENDING }
            ).joinToString(" · ")

            photos.isVisible = item.photos.isNotEmpty()
            photoAdapter.submitList(item.photos.sortedBy { it.createdAt })

            itemView.setOnClickListener { onClick(item) }
            itemView.isClickable = item.entry.isMine
        }
    }

    companion object {
        fun authorLabel(context: Context, item: DiaryItem): String =
            if (item.entry.isMine) {
                "📝 " + context.getString(R.string.diary_author_me)
            } else {
                "💑 " + item.partnerName.orEmpty().ifBlank { context.getString(R.string.invite_default_name) }
            }
    }

    private object Diff : DiffUtil.ItemCallback<DiaryItem>() {
        override fun areItemsTheSame(old: DiaryItem, new: DiaryItem) = old.entry.id == new.entry.id
        override fun areContentsTheSame(old: DiaryItem, new: DiaryItem) = old == new
    }
}
