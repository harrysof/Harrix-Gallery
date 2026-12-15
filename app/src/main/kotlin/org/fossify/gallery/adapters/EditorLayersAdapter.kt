package org.fossify.gallery.adapters

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.gallery.R
import org.fossify.gallery.databinding.EditorLayerItemBinding
import org.fossify.gallery.models.EditorLayer
import kotlin.math.max

class EditorLayersAdapter(
    private val context: Context,
    private val onSelect: (Long) -> Unit,
    private val onToggleVisibility: (Long) -> Unit,
) : RecyclerView.Adapter<EditorLayersAdapter.ViewHolder>() {

    private var layers: List<EditorLayer> = emptyList()
    private var selectedLayerId: Long? = null
    private val density = context.resources.displayMetrics.density

    fun submit(newLayers: List<EditorLayer>, newSelectedLayerId: Long?) {
        layers = newLayers
        selectedLayerId = newSelectedLayerId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = EditorLayerItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bindView(layers[position])
    }

    override fun getItemCount() = layers.size

    inner class ViewHolder(private val binding: EditorLayerItemBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bindView(layer: EditorLayer) {
            val isSelected = layer.id == selectedLayerId
            val textColor = context.getProperTextColor()
            val primaryColor = context.getProperPrimaryColor()

            binding.editorLayerThumbnail.setImageBitmap(layer.editedBitmap())
            binding.editorLayerThumbnail.alpha = if (layer.visible) 1f else 0.45f
            binding.editorLayerName.text = layer.name
            binding.editorLayerName.setTextColor(if (isSelected) primaryColor else textColor)

            val visibilityColor = if (layer.visible) Color.WHITE else 0x99FFFFFF.toInt()
            binding.editorLayerVisibility.setImageResource(
                if (layer.visible) R.drawable.ic_visibility_vector else R.drawable.ic_visibility_off_vector
            )
            binding.editorLayerVisibility.applyColorFilter(visibilityColor)
            binding.editorLayerVisibility.contentDescription = context.getString(
                if (layer.visible) R.string.layer_hide else R.string.layer_show
            )

            val background = ContextCompat.getDrawable(context, R.drawable.layer_thumbnail_background)?.mutate() as? GradientDrawable
            background?.setStroke(
                max(1, ((if (isSelected) 2.5f else 1f) * density).toInt()),
                if (isSelected) primaryColor else 0x66FFFFFF
            )
            binding.editorLayerThumbHolder.background = background

            binding.root.setOnClickListener {
                onSelect(layer.id)
            }

            binding.editorLayerVisibility.setOnClickListener {
                onToggleVisibility(layer.id)
            }
        }
    }
}
