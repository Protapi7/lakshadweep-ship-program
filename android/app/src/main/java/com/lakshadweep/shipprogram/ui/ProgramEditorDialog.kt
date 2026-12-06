package com.lakshadweep.shipprogram.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Toast
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lakshadweep.shipprogram.databinding.DialogEditProgramBinding
import com.lakshadweep.shipprogram.databinding.DialogQuickReleaseDateBinding
import com.lakshadweep.shipprogram.model.DateTimeHelper
import com.lakshadweep.shipprogram.model.LakshadweepConstants
import com.lakshadweep.shipprogram.model.ProgramStatus
import com.lakshadweep.shipprogram.model.ShipProgram
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Calendar

object ProgramEditorDialog {

    fun showEditor(
        context: Context,
        existing: ShipProgram?,
        onSave: (ShipProgram) -> Unit
    ) {
        val b = DialogEditProgramBinding.inflate(LayoutInflater.from(context))
        b.tvDialogTitle.text = if (existing == null) "Add New Ship Program" else "Edit Ship Program"

        for (ship in LakshadweepConstants.SHIPS) {
            val chip = Chip(context).apply {
                text = ship
                isCheckable = false
                setOnClickListener { b.etShipName.setText(ship) }
            }
            b.chipGroupShips.addView(chip)
        }

        for (island in LakshadweepConstants.ISLANDS_AND_PORTS) {
            val chip = Chip(context).apply {
                text = island
                isCheckable = false
                setOnClickListener {
                    val cur = b.etRoute.text?.toString()?.trim().orEmpty()
                    val updated = if (cur.isBlank()) island else "$cur → $island"
                    b.etRoute.setText(updated)
                }
            }
            b.chipGroupIslands.addView(chip)
        }

        val statuses = ProgramStatus.entries.map { it.label }
        b.spinnerStatus.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, statuses)

        if (existing != null) {
            b.etShipName.setText(existing.shipName)
            b.etVoyageNo.setText(existing.voyageNumber)
            b.etOriginPort.setText(existing.originPort)
            b.etRoute.setText(existing.route)
            b.etDeparture.setText(existing.departureDate)
            b.etArrival.setText(existing.arrivalDate)
            b.etReleaseDate.setText(existing.releaseDate)
            b.etClasses.setText(existing.classes)
            b.etNotes.setText(existing.notes)
            val idx = statuses.indexOfFirst { it.equals(existing.status, ignoreCase = true) }
            if (idx >= 0) b.spinnerStatus.setSelection(idx)
        } else {
            b.etOriginPort.setText("Kochi")
            b.etClasses.setText("1st Class, 2nd Class, Bunk")
        }

        b.btnPickDeparture.setOnClickListener {
            pickDateTime(context, b.etDeparture.text?.toString().orEmpty()) { b.etDeparture.setText(it) }
        }
        b.btnPickArrival.setOnClickListener {
            pickDateTime(context, b.etArrival.text?.toString().orEmpty()) { b.etArrival.setText(it) }
        }
        b.btnPickRelease.setOnClickListener {
            pickDateTime(context, b.etReleaseDate.text?.toString().orEmpty()) { b.etReleaseDate.setText(it) }
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setView(b.root)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val shipName = b.etShipName.text?.toString()?.trim().orEmpty()
                val route = b.etRoute.text?.toString()?.trim().orEmpty()
                if (shipName.isBlank()) {
                    Toast.makeText(context, "Please enter ship name", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val result = (existing?.copy() ?: ShipProgram(shipName = shipName, route = route)).apply {
                    this.shipName = shipName
                    this.voyageNumber = b.etVoyageNo.text?.toString()?.trim().orEmpty()
                    this.originPort = b.etOriginPort.text?.toString()?.trim().orEmpty().ifBlank { "Kochi" }
                    this.route = route.ifBlank { "${this.originPort} → Lakshadweep" }
                    this.departureDate = b.etDeparture.text?.toString()?.trim().orEmpty()
                    this.arrivalDate = b.etArrival.text?.toString()?.trim().orEmpty()
                    this.releaseDate = b.etReleaseDate.text?.toString()?.trim().orEmpty()
                    this.status = statuses[b.spinnerStatus.selectedItemPosition]
                    this.classes = b.etClasses.text?.toString()?.trim().orEmpty()
                    this.notes = b.etNotes.text?.toString()?.trim().orEmpty()
                    this.updatedAt = System.currentTimeMillis()
                }
                onSave(result)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    fun showQuickReleaseDateEditor(
        context: Context,
        program: ShipProgram,
        onSave: (String) -> Unit
    ) {
        val b = DialogQuickReleaseDateBinding.inflate(LayoutInflater.from(context))
        b.tvQuickReleaseShip.text = "${program.shipName} (${program.route})"
        b.etQuickReleaseDate.setText(program.releaseDate)

        b.btnQuickPickCalendar.setOnClickListener {
            pickDateTime(context, b.etQuickReleaseDate.text?.toString().orEmpty()) {
                b.etQuickReleaseDate.setText(it)
            }
        }
        b.btnQuickToday10.setOnClickListener {
            b.etQuickReleaseDate.setText("${LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)} 10:00")
        }
        b.btnQuickTomorrow10.setOnClickListener {
            b.etQuickReleaseDate.setText("${LocalDate.now().plusDays(1).format(DateTimeFormatter.ISO_LOCAL_DATE)} 10:00")
        }

        MaterialAlertDialogBuilder(context)
            .setTitle("Edit Release Date")
            .setView(b.root)
            .setNegativeButton("Cancel", null)
            .setNeutralButton("Clear") { _, _ -> onSave("") }
            .setPositiveButton("Update") { _, _ ->
                onSave(b.etQuickReleaseDate.text?.toString()?.trim().orEmpty())
            }
            .show()
    }

    private fun pickDateTime(context: Context, initial: String, onPicked: (String) -> Unit) {
        val cal = Calendar.getInstance()
        DateTimeHelper.parseDateTime(initial)?.let { dt ->
            cal.set(dt.year, dt.monthValue - 1, dt.dayOfMonth, dt.hour, dt.minute)
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val formatted = String.format(
                            "%04d-%02d-%02d %02d:%02d",
                            year, month + 1, dayOfMonth, hourOfDay, minute
                        )
                        onPicked(formatted)
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    true
                ).show()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }
}
