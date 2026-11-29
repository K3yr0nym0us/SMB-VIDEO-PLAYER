package com.keyro.tvsamba.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.keyro.tvsamba.R
import com.keyro.tvsamba.data.Favorite
import com.keyro.tvsamba.data.WatchProgress
import com.keyro.tvsamba.databinding.ItemContinueGridBinding
import com.keyro.tvsamba.databinding.ItemDividerBinding
import com.keyro.tvsamba.databinding.ItemEntryGridBinding
import com.keyro.tvsamba.databinding.ItemFavoriteGridBinding
import com.keyro.tvsamba.databinding.ItemLoadingBinding
import com.keyro.tvsamba.databinding.ItemSectionHeaderBinding
import com.keyro.tvsamba.smb.SmbEntry

class DirectoryAdapter(
    private val onFavoriteClick: (Favorite) -> Unit,
    private val onContinueClick: (WatchProgress) -> Unit,
    private val onContinueLongClick: (WatchProgress) -> Unit,
    private val onEntryClick: (SmbEntry) -> Unit,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private sealed interface Row {
        data class HeaderRow(val titleRes: Int) : Row

        data class FavoriteRow(val favorite: Favorite) : Row

        data class ContinueRow(val progress: WatchProgress) : Row

        data object DividerRow : Row

        data object LoadingRow : Row

        data class EntryRow(val entry: SmbEntry) : Row
    }

    private var rows: List<Row> = emptyList()

    fun submitData(
        favorites: List<Favorite>,
        entries: List<SmbEntry>,
        continueWatching: List<WatchProgress>,
        loading: Boolean = false,
    ) {
        val newRows =
            buildList {
                if (continueWatching.isNotEmpty()) {
                    add(Row.HeaderRow(R.string.continue_watching))
                    continueWatching.forEach { add(Row.ContinueRow(it)) }
                }
                if (continueWatching.isNotEmpty() &&
                    (favorites.isNotEmpty() || entries.isNotEmpty() || loading)
                ) {
                    add(Row.DividerRow)
                }
                favorites.forEach { add(Row.FavoriteRow(it)) }
                if (favorites.isNotEmpty() && (entries.isNotEmpty() || loading)) {
                    add(Row.DividerRow)
                }
                if (loading) {
                    add(Row.LoadingRow)
                } else {
                    entries.forEach { add(Row.EntryRow(it)) }
                }
            }

        val oldRows = rows
        rows = newRows
        DiffUtil.calculateDiff(
            object : DiffUtil.Callback() {
                override fun getOldListSize(): Int = oldRows.size

                override fun getNewListSize(): Int = newRows.size

                override fun areItemsTheSame(
                    oldPosition: Int,
                    newPosition: Int,
                ): Boolean = sameItem(oldRows[oldPosition], newRows[newPosition])

                override fun areContentsTheSame(
                    oldPosition: Int,
                    newPosition: Int,
                ): Boolean = sameContent(oldRows[oldPosition], newRows[newPosition])
            },
        ).dispatchUpdatesTo(this)
    }

    private fun sameItem(
        old: Row,
        new: Row,
    ): Boolean =
        when {
            old is Row.HeaderRow && new is Row.HeaderRow -> old.titleRes == new.titleRes
            old is Row.FavoriteRow && new is Row.FavoriteRow -> old.favorite.path == new.favorite.path
            old is Row.ContinueRow && new is Row.ContinueRow -> old.progress.path == new.progress.path
            old is Row.DividerRow && new is Row.DividerRow -> true
            old is Row.LoadingRow && new is Row.LoadingRow -> true
            old is Row.EntryRow && new is Row.EntryRow -> old.entry.name == new.entry.name
            else -> false
        }

    private fun sameContent(
        old: Row,
        new: Row,
    ): Boolean =
        when {
            old is Row.FavoriteRow && new is Row.FavoriteRow ->
                old.favorite.label == new.favorite.label
            old is Row.ContinueRow && new is Row.ContinueRow ->
                old.progress.title == new.progress.title &&
                    old.progress.fraction == new.progress.fraction &&
                    old.progress.thumbnailPath == new.progress.thumbnailPath
            old is Row.EntryRow && new is Row.EntryRow ->
                old.entry.isDirectory == new.entry.isDirectory && old.entry.isVideo == new.entry.isVideo
            else -> true
        }

    override fun getItemViewType(position: Int): Int {
        return when (rows[position]) {
            is Row.HeaderRow -> TYPE_HEADER
            is Row.FavoriteRow -> TYPE_FAVORITE
            is Row.ContinueRow -> TYPE_CONTINUE
            is Row.DividerRow -> TYPE_DIVIDER
            is Row.LoadingRow -> TYPE_LOADING
            is Row.EntryRow -> TYPE_ENTRY
        }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADER -> HeaderViewHolder(ItemSectionHeaderBinding.inflate(inflater, parent, false))
            TYPE_FAVORITE -> FavoriteViewHolder(ItemFavoriteGridBinding.inflate(inflater, parent, false))
            TYPE_CONTINUE -> ContinueViewHolder(ItemContinueGridBinding.inflate(inflater, parent, false))
            TYPE_DIVIDER -> DividerViewHolder(ItemDividerBinding.inflate(inflater, parent, false))
            TYPE_LOADING -> LoadingViewHolder(ItemLoadingBinding.inflate(inflater, parent, false))
            else -> EntryViewHolder(ItemEntryGridBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
    ) {
        when (val row = rows[position]) {
            is Row.HeaderRow -> (holder as HeaderViewHolder).bind(row.titleRes)
            is Row.FavoriteRow -> (holder as FavoriteViewHolder).bind(row.favorite)
            is Row.ContinueRow -> (holder as ContinueViewHolder).bind(row.progress)
            is Row.DividerRow -> Unit
            is Row.LoadingRow -> Unit
            is Row.EntryRow -> (holder as EntryViewHolder).bind(row.entry)
        }
    }

    override fun getItemCount(): Int = rows.size

    inner class FavoriteViewHolder(
        private val binding: ItemFavoriteGridBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        private var item: Favorite? = null

        init {
            binding.root.setOnClickListener { item?.let(onFavoriteClick) }
        }

        fun bind(favorite: Favorite) {
            item = favorite
            binding.favoriteName.text = favorite.label
        }
    }

    inner class ContinueViewHolder(
        private val binding: ItemContinueGridBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        private var item: WatchProgress? = null

        init {
            binding.root.setOnClickListener { item?.let(onContinueClick) }
            binding.root.setOnLongClickListener {
                val progress = item
                if (progress != null) {
                    onContinueLongClick(progress)
                    true
                } else {
                    false
                }
            }
        }

        fun bind(progress: WatchProgress) {
            item = progress
            binding.continueName.text = progress.title
            binding.continueProgress.progress = (progress.fraction * 100).toInt()
            ThumbnailLoader.load(progress.thumbnailPath, R.drawable.ic_video, binding.continueThumb)
        }
    }

    inner class EntryViewHolder(
        private val binding: ItemEntryGridBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        private var item: SmbEntry? = null

        init {
            binding.root.setOnClickListener { item?.let(onEntryClick) }
        }

        fun bind(entry: SmbEntry) {
            item = entry
            binding.entryName.text = entry.name
            binding.entryIcon.setImageResource(
                when {
                    entry.isDirectory -> R.drawable.ic_folder
                    entry.isVideo -> R.drawable.ic_video
                    else -> R.drawable.ic_file
                },
            )
        }
    }

    class HeaderViewHolder(
        private val binding: ItemSectionHeaderBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(titleRes: Int) {
            binding.sectionTitle.setText(titleRes)
        }
    }

    class DividerViewHolder(binding: ItemDividerBinding) : RecyclerView.ViewHolder(binding.root)

    class LoadingViewHolder(binding: ItemLoadingBinding) : RecyclerView.ViewHolder(binding.root)

    companion object {
        const val TYPE_HEADER = 0
        const val TYPE_FAVORITE = 1
        const val TYPE_CONTINUE = 2
        const val TYPE_DIVIDER = 3
        const val TYPE_ENTRY = 4
        const val TYPE_LOADING = 5
    }
}
