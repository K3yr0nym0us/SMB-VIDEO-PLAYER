package com.keyro.tvsamba.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.keyro.tvsamba.R
import com.keyro.tvsamba.databinding.ItemEntryBinding
import com.keyro.tvsamba.smb.SmbEntry

class EntryAdapter(
    private val onClick: (SmbEntry) -> Unit,
) : RecyclerView.Adapter<EntryAdapter.ViewHolder>() {
    private val items = mutableListOf<SmbEntry>()

    fun submitList(newItems: List<SmbEntry>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ViewHolder {
        val binding = ItemEntryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(
        holder: ViewHolder,
        position: Int,
    ) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(
        private val binding: ItemEntryBinding,
    ) : RecyclerView.ViewHolder(binding.root) {
        private var item: SmbEntry? = null

        init {
            binding.root.setOnClickListener { item?.let(onClick) }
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
}
