package com.lakshadweep.shipprogram.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.lakshadweep.shipprogram.databinding.DialogPdfViewerBinding
import com.lakshadweep.shipprogram.model.SavedPdfDoc
import java.io.File

object PdfViewerDialog {

    fun show(context: Context, doc: SavedPdfDoc) {
        val file = File(doc.localFilePath)
        if (!file.exists()) {
            Toast.makeText(context, "PDF file no longer exists on device", Toast.LENGTH_SHORT).show()
            return
        }

        val b = DialogPdfViewerBinding.inflate(LayoutInflater.from(context))
        b.tvPdfRawText.text = doc.extractedText.ifBlank { "No selectable text found in this PDF." }

        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var currentPageIndex = 0
        var showTextMode = false

        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
        } catch (e: Exception) {
            Toast.makeText(context, "Cannot render PDF pages: ${e.message}", Toast.LENGTH_SHORT).show()
        }

        fun renderCurrentPage() {
            val r = renderer ?: return
            if (r.pageCount <= 0) return
            currentPageIndex = currentPageIndex.coerceIn(0, r.pageCount - 1)
            b.tvPdfPageIndicator.text = "Page ${currentPageIndex + 1} / ${r.pageCount}"
            val page = r.openPage(currentPageIndex)
            val width = (page.width * 2).coerceAtMost(1800)
            val height = (page.height * 2).coerceAtMost(2600)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            b.ivPdfPage.setImageBitmap(bitmap)
            b.btnPrevPage.isEnabled = currentPageIndex > 0
            b.btnNextPage.isEnabled = currentPageIndex < r.pageCount - 1
        }

        renderCurrentPage()

        b.btnPrevPage.setOnClickListener {
            if (currentPageIndex > 0) {
                currentPageIndex--
                renderCurrentPage()
            }
        }
        b.btnNextPage.setOnClickListener {
            val count = renderer?.pageCount ?: 0
            if (currentPageIndex < count - 1) {
                currentPageIndex++
                renderCurrentPage()
            }
        }
        b.btnTogglePdfMode.setOnClickListener {
            showTextMode = !showTextMode
            b.ivPdfPage.visibility = if (showTextMode) View.GONE else View.VISIBLE
            b.svPdfRawText.visibility = if (showTextMode) View.VISIBLE else View.GONE
            b.btnTogglePdfMode.text = if (showTextMode) "View Pages" else "View Text"
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(doc.fileName)
            .setView(b.root)
            .setPositiveButton("Close", null)
            .create()

        dialog.setOnDismissListener {
            try {
                renderer?.close()
                pfd?.close()
            } catch (_: Exception) {
            }
        }
        dialog.show()
    }
}
