package com.example.agent

import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

private const val PAGE_WIDTH = 595 // A4 in points
private const val PAGE_HEIGHT = 842
private const val MARGIN = 48

/** Real PDF from plain text. Android's text layout handles Bangla and other scripts. */
fun writePdf(file: File, text: String) {
    val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
    val layout = StaticLayout.Builder
        .obtain(text, 0, text.length, paint, PAGE_WIDTH - 2 * MARGIN)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .build()
    val pageBody = PAGE_HEIGHT - 2 * MARGIN
    val document = PdfDocument()
    try {
        var line = 0
        var number = 1
        do {
            val top = layout.getLineTop(line)
            var end = line
            while (end < layout.lineCount && layout.getLineBottom(end) - top <= pageBody) end++
            if (end == line) end = line + 1
            val page = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, number++).create()
            )
            page.canvas.translate(MARGIN.toFloat(), (MARGIN - top).toFloat())
            page.canvas.clipRect(0, top, PAGE_WIDTH - 2 * MARGIN, layout.getLineBottom(end - 1))
            layout.draw(page.canvas)
            document.finishPage(page)
            line = end
        } while (line < layout.lineCount)
        file.outputStream().use { document.writeTo(it) }
    } finally {
        document.close()
    }
}
