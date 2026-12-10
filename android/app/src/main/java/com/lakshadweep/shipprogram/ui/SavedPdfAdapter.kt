package com.lakshadweep.shipprogram.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.lakshadweep.shipprogram.databinding.ItemSavedPdfBinding
import com.lakshadweep.shipprogram.model.SavedPdfDoc

class SavedPdfAdapter(
    private val onView: (SavedPdfDoc) -> Unit,
    private val onReparse: (SavedPdfDoc) -> Unit,
    private val onDelete: (SavedPdfDoc) -> Unit
) : RecyclerView.Adapter<SavedPdfAdapter.PdfVH>() {

    private val items = mutableListOf<SavedPdfDoc>()

    fun submitList(newItems: List<SavedPdfDoc>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PdfVH {
        val binding = ItemSavedPdfBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return PdfVH(binding)
    }

    override fun onBindViewHolder(holder: PdfVH, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class PdfVH(private val b: ItemSavedPdfBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(doc: SavedPdfDoc) {
            b.tvPdfFileName.text = doc.fileName
            b.tvPdfMeta.text = "${doc.pageCount} pages • ${doc.importedCount} programs imported • ${doc.uploadedAt}"
            b.btnViewPdf.setOnClickListener { onView(doc) }
            b.btnReparsePdf.setOnClickListener { onReparse(doc) }
            b.btnDeletePdf.setOnClickListener { onDelete(doc) }
        }
    }
}
