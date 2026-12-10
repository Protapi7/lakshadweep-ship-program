package com.lakshadweep.shipprogram.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.lakshadweep.shipprogram.databinding.ItemParsedProgramBinding
import com.lakshadweep.shipprogram.model.ParsedProgramDraft

class ParsedPreviewAdapter(
    private val onEditDraft: (Int, ParsedProgramDraft) -> Unit
) : RecyclerView.Adapter<ParsedPreviewAdapter.ParsedVH>() {

    val drafts = mutableListOf<ParsedProgramDraft>()

    fun setDrafts(list: List<ParsedProgramDraft>) {
        drafts.clear()
        drafts.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ParsedVH {
        val binding = ItemParsedProgramBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ParsedVH(binding)
    }

    override fun onBindViewHolder(holder: ParsedVH, position: Int) {
        holder.bind(position, drafts[position])
    }

    override fun getItemCount(): Int = drafts.size

    inner class ParsedVH(private val b: ItemParsedProgramBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(pos: Int, draft: ParsedProgramDraft) {
            val p = draft.program
            b.cbInclude.setOnCheckedChangeListener(null)
            b.cbInclude.isChecked = draft.selected
            b.cbInclude.setOnCheckedChangeListener { _, isChecked ->
                draft.selected = isChecked
            }
            b.tvParsedTitle.text = p.shipName
            b.tvParsedSubtitle.text = "${p.route} • Dep: ${p.departureDate.ifBlank { "TBD" }}"
            b.tvParsedRelease.text = "Release: ${p.releaseDate.ifBlank { "Not detected (tap Edit)" }}"
            b.btnEditParsedRow.setOnClickListener { onEditDraft(pos, draft) }
        }
    }
}
