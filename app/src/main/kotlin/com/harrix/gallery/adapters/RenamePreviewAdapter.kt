package com.harrix.gallery.adapters

import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getProperPrimaryColor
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
    private val accentColor = run {
        val primary = context.getProperPrimaryColor()
        if (ColorUtils.calculateLuminance(primary) < 0.22f) {
            ColorUtils.blendARGB(primary, textColor, 0.35f)
        } else {
            primary
        }
    }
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
            val hasError = entry.error != null
            val color = when {
                hasError -> errorColor
                entry.changed -> textColor
                else -> mistColor
            }
            renamePreviewNew.setTextColor(color)
            renamePreviewNew.text = if (hasError || !entry.changed) {
                entry.newName
            } else {
                highlightChangedTokens(entry.item.name, entry.newName, accentColor)
            }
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

    private data class Token(val text: String)

    private fun tokenize(value: String): List<Token> {
        val tokens = ArrayList<Token>()
        val current = StringBuilder()
        var currentIsWord = false
        fun flush() {
            if (current.isNotEmpty()) {
                tokens.add(Token(current.toString()))
                current.setLength(0)
            }
        }
        for (ch in value) {
            val isWord = ch.isLetterOrDigit()
            if (current.isEmpty()) {
                currentIsWord = isWord
                current.append(ch)
            } else if (isWord == currentIsWord) {
                current.append(ch)
            } else {
                flush()
                currentIsWord = isWord
                current.append(ch)
            }
        }
        flush()
        return tokens
    }

    private fun highlightChangedTokens(original: String, newName: String, highlightColor: Int): CharSequence {
        val oldTokens = tokenize(original)
        val newTokens = tokenize(newName)
        if (newTokens.isEmpty()) return newName

        val oldCount = oldTokens.size
        val newCount = newTokens.size
        val dp = Array(oldCount + 1) { IntArray(newCount + 1) }
        for (i in oldCount - 1 downTo 0) {
            for (j in newCount - 1 downTo 0) {
                dp[i][j] = if (oldTokens[i].text == newTokens[j].text) {
                    dp[i + 1][j + 1] + 1
                } else {
                    maxOf(dp[i + 1][j], dp[i][j + 1])
                }
            }
        }
        val kept = BooleanArray(newCount)
        var i = 0
        var j = 0
        while (i < oldCount && j < newCount) {
            if (oldTokens[i].text == newTokens[j].text) {
                kept[j] = true
                i++
                j++
            } else if (dp[i + 1][j] >= dp[i][j + 1]) {
                i++
            } else {
                j++
            }
        }

        val builder = SpannableStringBuilder()
        newTokens.forEachIndexed { index, token ->
            val start = builder.length
            builder.append(token.text)
            if (!kept[index]) {
                builder.setSpan(
                    ForegroundColorSpan(highlightColor),
                    start,
                    builder.length,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
        return builder
    }
}
