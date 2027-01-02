package org.hackbert.lovetagebuch.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil3.load
import coil3.request.error
import org.hackbert.lovetagebuch.R
import org.hackbert.lovetagebuch.data.Photo
import java.io.File
import java.text.DateFormat
import java.util.Date

class PhotoAdapter(
    private val fileOf: (Photo) -> File,
    private val onClick: (Photo) -> Unit
) : ListAdapter<Photo, PhotoAdapter.ViewHolder>(Diff) {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val image: ImageView = view.findViewById(R.id.photoImage)
        val description: TextView = view.findViewById(R.id.photoDescription)
        val date: TextView = view.findViewById(R.id.photoDate)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_photo, parent, false))

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val photo = getItem(position)
        // Coil lädt verkleinert im Hintergrund und dreht nach den Angaben der Kamera.
        holder.image.load(fileOf(photo)) { error(android.R.drawable.ic_menu_gallery) }
        holder.description.text =
            photo.description.ifBlank { holder.itemView.context.getString(R.string.photo_default) }
        holder.date.text = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(photo.createdAt))
        holder.itemView.setOnClickListener { onClick(photo) }
    }

    private object Diff : DiffUtil.ItemCallback<Photo>() {
        override fun areItemsTheSame(old: Photo, new: Photo) = old.id == new.id
        override fun areContentsTheSame(old: Photo, new: Photo) = old == new
    }
}
