package com.lakshadweep.shipprogram.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.lakshadweep.shipprogram.R
import com.lakshadweep.shipprogram.databinding.ItemProgramCardBinding
import com.lakshadweep.shipprogram.model.ProgramStatus
import com.lakshadweep.shipprogram.model.ShipProgram

class ProgramAdapter(
    private val onEdit: (ShipProgram) -> Unit,
    private val onQuickEditRelease: (ShipProgram) -> Unit,
    private val onDelete: (ShipProgram) -> Unit,
    private val onShare: (ShipProgram) -> Unit
) : RecyclerView.Adapter<ProgramAdapter.ProgramVH>() {

    private val items = mutableListOf<ShipProgram>()

    fun submitList(newItems: List<ShipProgram>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProgramVH {
        val binding = ItemProgramCardBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ProgramVH(binding)
    }

    override fun onBindViewHolder(holder: ProgramVH, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ProgramVH(private val b: ItemProgramCardBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: ShipProgram) {
            val ctx = b.root.context
            b.tvShipName.text = item.shipName
            val voyageText = if (item.voyageNumber.isNotBlank()) "Voyage ${item.voyageNumber} • " else ""
            b.tvVoyageAndSource.text = "${voyageText}Source: ${item.sourcePdfName}"
            b.tvRoute.text = item.route.ifBlank { "${item.originPort} → Lakshadweep" }
            b.tvDepartureDate.text = item.departureDate.ifBlank { "TBD" }
            b.tvArrivalDate.text = item.arrivalDate.ifBlank { "TBD" }
            b.tvReleaseDate.text = item.releaseCountdownText()

            b.tvStatusBadge.text = item.status
            when (ProgramStatus.fromLabel(item.status)) {
                ProgramStatus.BOOKING_OPEN -> {
                    b.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.sea_green_bg))
                    b.tvStatusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.sea_green))
                }
                ProgramStatus.RELEASING_SOON -> {
                    b.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.coral_amber_bg))
                    b.tvStatusBadge.setTextColor(0xFF9A5B00.toInt())
                }
                ProgramStatus.CANCELLED, ProgramStatus.DELAYED -> {
                    b.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.coral_red_bg))
                    b.tvStatusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.coral_red))
                }
                else -> {
                    b.tvStatusBadge.setBackgroundColor(ContextCompat.getColor(ctx, R.color.lagoon_surface))
                    b.tvStatusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.lagoon_primary))
                }
            }

            val extraInfo = listOfNotNull(
                item.classes.takeIf { it.isNotBlank() }?.let { "Classes: $it" },
                item.notes.takeIf { it.isNotBlank() }
            ).joinToString(" • ")

            if (extraInfo.isNotBlank()) {
                b.tvNotes.visibility = View.VISIBLE
                b.tvNotes.text = extraInfo
            } else {
                b.tvNotes.visibility = View.GONE
            }

            b.btnQuickEditRelease.setOnClickListener { onQuickEditRelease(item) }
            b.btnEditProgram.setOnClickListener { onEdit(item) }
            b.btnDeleteProgram.setOnClickListener { onDelete(item) }
            b.btnShareProgram.setOnClickListener { onShare(item) }
            b.root.setOnClickListener { onEdit(item) }
        }
    }
}
