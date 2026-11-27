package com.keyro.tvsamba.ui

import android.graphics.BitmapFactory
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.keyro.tvsamba.R
import com.keyro.tvsamba.data.Favorite
import com.keyro.tvsamba.data.WatchProgress
import com.keyro.tvsamba.databinding.ItemContinueGridBinding
import com.keyro.tvsamba.databinding.ItemDividerBinding
import com.keyro.tvsamba.databinding.ItemEntryGridBinding
import com.keyro.tvsamba.databinding.ItemFavoriteGridBinding
import com.keyro.tvsamba.databinding.ItemSectionHeaderBinding
import com.keyro.tvsamba.smb.SmbEntry

class DirectoryAdapter(
    private val onFavoriteClick: (Favorite) -> Unit,
    private val onContinueClick: (WatchProgress) -> Unit,
    private val onContinueLongClick: (WatchProgress) -> Unit,
    private val onEntryClick: (SmbEntry) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private sealed interface Row {
        data class HeaderRow(val titleRes: Int) : Row
        data class FavoriteRow(val favorite: Favorite) : Row
        data class ContinueRow(val progress: WatchProgress) : Row
        data object DividerRow : Row
        data class EntryRow(val entry: SmbEntry) : Row
    }

    private val rows = mutableListOf<Row>()

    fun submitData(
        favorites: List<Favorite>,
        entries: List<SmbEntry>,
        continueWatching: List<WatchProgress>
    ) {
        rows.clear()
        if (continueWatching.isNotEmpty()) {
            rows.add(Row.HeaderRow(R.string.continue_watching))
            continueWatching.forEach { rows.add(Row.ContinueRow(it)) }
        }
        if (continueWatching.isNotEmpty() && (favorites.isNotEmpty() || entries.isNotEmpty())) rows.add(Row.DividerRow)
        favorites.forEach { rows.add(Row.FavoriteRow(it)) }
        if (favorites.isNotEmpty() && entries.isNotEmpty()) rows.add(Row.DividerRow)
        entries.forEach { rows.add(Row.EntryRow(it)) }
        notifyDataSetChanged()
    }

    override fun getItemViewType(position: Int): Int {
        return when (rows[position]) {
            is Row.HeaderRow -> TYPE_HEADER
            is Row.FavoriteRow -> TYPE_FAVORITE
            is Row.ContinueRow -> TYPE_CONTINUE
            is Row.DividerRow -> TYPE_DIVIDER
            is Row.EntryRow -> TYPE_ENTRY
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderViewHolder(ItemSectionHeaderBinding.inflate(inflater, parent, false))
            TYPE_FAVORITE -> FavoriteViewHolder(ItemFavoriteGridBinding.inflate(inflater, parent, false))
            TYPE_CONTINUE -> ContinueViewHolder(ItemContinueGridBinding.inflate(inflater, parent, false))
            TYPE_DIVIDER -> DividerViewHolder(ItemDividerBinding.inflate(inflater, parent, false))
            else -> EntryViewHolder(ItemEntryGridBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.HeaderRow -> (holder as HeaderViewHolder).bind(row.titleRes)
            is Row.FavoriteRow -> (holder as FavoriteViewHolder).bind(row.favorite)
            is Row.ContinueRow -> (holder as ContinueViewHolder).bind(row.progress)
            is Row.DividerRow -> Unit
            is Row.EntryRow -> (holder as EntryViewHolder).bind(row.entry)
        }
    }

    override fun getItemCount(): Int = rows.size

    inner class FavoriteViewHolder(
        private val binding: ItemFavoriteGridBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.root.setOnClickListener {
                val row = rows[bindingAdapterPosition]
                if (row is Row.FavoriteRow) onFavoriteClick(row.favorite)
            }
        }

        fun bind(favorite: Favorite) {
            binding.favoriteName.text = favorite.label
        }
    }

    inner class ContinueViewHolder(
        private val binding: ItemContinueGridBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.root.setOnClickListener {
                val position = bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return@setOnClickListener
                val row = rows[position]
                if (row is Row.ContinueRow) onContinueClick(row.progress)
            }
            binding.root.setOnLongClickListener {
                val position = bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return@setOnLongClickListener false
                val row = rows[position]
                if (row is Row.ContinueRow) {
                    onContinueLongClick(row.progress)
                    true
                } else {
                    false
                }
            }
        }

        fun bind(progress: WatchProgress) {
            binding.continueName.text = progress.title
            binding.continueProgress.progress = (progress.fraction * 100).toInt()
            val thumbnail = progress.thumbnailPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
            if (thumbnail != null) {
                binding.continueThumb.setImageBitmap(thumbnail)
            } else {
                binding.continueThumb.setImageResource(R.drawable.ic_video)
            }
        }
    }

    inner class EntryViewHolder(
        private val binding: ItemEntryGridBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.root.setOnClickListener {
                val row = rows[bindingAdapterPosition]
                if (row is Row.EntryRow) onEntryClick(row.entry)
            }
        }

        fun bind(entry: SmbEntry) {
            binding.entryName.text = entry.name
            binding.entryIcon.setImageResource(
                when {
                    entry.isDirectory -> R.drawable.ic_folder
                    entry.isVideo -> R.drawable.ic_video
                    else -> R.drawable.ic_file
                }
            )
        }
    }

    class HeaderViewHolder(
        private val binding: ItemSectionHeaderBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(titleRes: Int) {
            binding.sectionTitle.setText(titleRes)
        }
    }

    class DividerViewHolder(binding: ItemDividerBinding) : RecyclerView.ViewHolder(binding.root)

    companion object {
        const val TYPE_HEADER = 0
        const val TYPE_FAVORITE = 1
        const val TYPE_CONTINUE = 2
        const val TYPE_DIVIDER = 3
        const val TYPE_ENTRY = 4
    }
}
