package org.hackbert.lovetagebuch.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.error
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.Photo
import java.io.File

/** Kleine Bilder nebeneinander: im Tagebuch zum Ansehen, beim Schreiben mit [onRemove] zum Entfernen. */
class PhotoStripAdapter(
    private val fileOf: (Photo) -> File,
    private val onClick: ((Photo) -> Unit)? = null,
    private val onRemove: ((Photo) -> Unit)? = null
) : ListAdapter<Photo, PhotoStripAdapter.ViewHolder>(Diff) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.thumbImage)
        val remove: View = view.findViewById(R.id.thumbRemove)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_photo_thumb, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val photo = getItem(position)
        holder.image.load(fileOf(photo)) { error(android.R.drawable.ic_menu_gallery) }
        holder.image.contentDescription =
            photo.description.ifBlank { holder.itemView.context.getString(R.string.photo_content) }
        if (onClick != null) holder.image.setOnClickListener { onClick(photo) }
        holder.remove.isVisible = onRemove != null
        if (onRemove != null) holder.remove.setOnClickListener { onRemove(photo) }
    }

    private object Diff : DiffUtil.ItemCallback<Photo>() {
        override fun areItemsTheSame(old: Photo, new: Photo) = old.id == new.id
        override fun areContentsTheSame(old: Photo, new: Photo) = old == new
    }
}
