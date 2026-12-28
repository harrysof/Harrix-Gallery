package com.harrix.gallery.adapters

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getProperTextColor
import com.harrix.gallery.R
import com.harrix.gallery.databinding.ItemRenamePreviewBinding
import com.harrix.gallery.helpers.RenamePreviewItem

class RenamePreviewAdapter(
    private val context: android.content.Context,
    private val errorLabel: (String?) -> String,
) : RecyclerView.Adapter<RenamePreviewAdapter.ViewHolder>() {

    private val textColor = context.getProperTextColor()
    private val mistColor = ColorUtils.setAlphaComponent(textColor, 150)
    private val errorColor = 0xFFFF6B6B.toInt()
    private var items: List<RenamePreviewItem> = emptyList()

    fun submit(newItems: List<RenamePreviewItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemRenamePreviewBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val entry = items.getOrNull(position) ?: return
        holder.binding.apply {
            renamePreviewOriginal.text = entry.item.name
            renamePreviewOriginal.setTextColor(mistColor)
            renamePreviewNew.text = entry.newName
            val hasError = entry.error != null
            val color = when {
                hasError -> errorColor
                entry.changed -> textColor
                else -> mistColor
            }
            renamePreviewNew.setTextColor(color)
            val status = entry.error?.let(errorLabel).orEmpty()
            renamePreviewStatus.isVisible = hasError && status.isNotEmpty()
            renamePreviewStatus.text = status
            renamePreviewStatus.setTextColor(errorColor)
            if (hasError) {
                root.contentDescription = "${entry.item.name} -> ${entry.newName}: $status"
            } else if (entry.changed) {
                root.contentDescription = "${entry.item.name} -> ${entry.newName}"
            } else {
                root.contentDescription = entry.item.name
            }
        }
    }

    override fun getItemCount() = items.size

    class ViewHolder(val binding: ItemRenamePreviewBinding) : RecyclerView.ViewHolder(binding.root)
}
