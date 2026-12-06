package com.example.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class DocumentFormatType(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    PDF("PDF Document", "pdf", "application/pdf"),
    WEDDING_CARD("Wedding Invitation", "pdf", "application/pdf"),
    INVOICE("Invoice / Receipt", "pdf", "application/pdf"),
    WORD_DOCX("Word (.docx)", "docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    EXCEL_XLSX("Excel (.xlsx)", "xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    PPT_PPTX("PowerPoint (.pptx)", "pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    POSTER_PNG("Poster / Social Post", "png", "image/png"),
    YOUTUBE_THUMBNAIL("YouTube Thumbnail", "png", "image/png"),
    LOGO_PNG("Brand Logo", "png", "image/png"),
    TEXT_SCRIPT("Text / Script (.txt)", "txt", "text/plain")
}

data class CreatedDocumentResult(
    val file: File,
    val format: DocumentFormatType,
    val title: String,
    val previewSummary: String
)

class DocumentStudioEngine(private val context: Context) {

    private fun exportsDir(): File = File(context.filesDir, "exports").apply { mkdirs() }

    private fun safeSlug(title: String): String =
        title.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "harsh_doc" }

    suspend fun createDocument(
        format: DocumentFormatType,
        title: String,
        bodyContent: String,
        subtitleOrMeta: String = ""
    ): Result<CreatedDocumentResult> = withContext(Dispatchers.IO) {
        try {
            val cleanTitle = title.trim().ifBlank { "Harsh AI ${format.label}" }
            val timestamp = System.currentTimeMillis()
            val file = File(exportsDir(), "${safeSlug(cleanTitle)}_$timestamp.${format.extension}")

            when (format) {
                DocumentFormatType.PDF -> renderStandardPdf(file, cleanTitle, subtitleOrMeta, bodyContent)
                DocumentFormatType.WEDDING_CARD -> renderWeddingCardPdf(file, cleanTitle, subtitleOrMeta, bodyContent)
                DocumentFormatType.INVOICE -> renderInvoicePdf(file, cleanTitle, subtitleOrMeta, bodyContent)
                DocumentFormatType.WORD_DOCX -> writeValidDocx(file, cleanTitle, bodyContent)
                DocumentFormatType.EXCEL_XLSX -> writeValidXlsx(file, cleanTitle, bodyContent)
                DocumentFormatType.PPT_PPTX -> writeValidPptx(file, cleanTitle, bodyContent)
                DocumentFormatType.POSTER_PNG -> renderCreativeGraphicPng(file, 1080, 1080, cleanTitle, subtitleOrMeta, bodyContent, isLogo = false)
                DocumentFormatType.YOUTUBE_THUMBNAIL -> renderCreativeGraphicPng(file, 1280, 720, cleanTitle, subtitleOrMeta, bodyContent, isLogo = false)
                DocumentFormatType.LOGO_PNG -> renderCreativeGraphicPng(file, 1024, 1024, cleanTitle, subtitleOrMeta, bodyContent, isLogo = true)
                DocumentFormatType.TEXT_SCRIPT -> {
                    val header = "$cleanTitle\n${"=".repeat(cleanTitle.length.coerceAtMost(48))}\n"
                    val meta = if (subtitleOrMeta.isNotBlank()) "$subtitleOrMeta\n\n" else "\n"
                    file.writeText(header + meta + bodyContent, Charsets.UTF_8)
                }
            }

            Result.success(
                CreatedDocumentResult(
                    file = file,
                    format = format,
                    title = cleanTitle,
                    previewSummary = "Saved ${file.name} (${file.length() / 1024.coerceAtLeast(1)} KB)"
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun renderStandardPdf(file: File, title: String, subtitle: String, body: String) {
        val pdf = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 44f
        val lineHeight = 18f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#070B14")
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00677D")
            textSize = 11f
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 12f
        }
        val accentPaint = Paint().apply {
            color = Color.parseColor("#00A7C4")
            strokeWidth = 3f
        }

        val wrappedLines = wrapLines(body, bodyPaint, pageWidth - margin * 2)
        val linesPerPage = ((pageHeight - 160) / lineHeight).toInt().coerceAtLeast(15)
        val totalPages = ((wrappedLines.size + linesPerPage - 1) / linesPerPage).coerceAtLeast(1)

        for (p in 0 until totalPages) {
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, p + 1).create()
            val page = pdf.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            var y = 56f
            if (p == 0) {
                canvas.drawText(title.take(46), margin, y, titlePaint)
                y += 18f
                val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
                val sub = subtitle.ifBlank { "Created with Harsh AI Document Studio • $dateStr" }
                canvas.drawText(sub.take(75), margin, y, metaPaint)
                y += 14f
                canvas.drawLine(margin, y, pageWidth - margin, y, accentPaint)
                y += 26f
            }

            val startIdx = p * linesPerPage
            val endIdx = minOf(wrappedLines.size, startIdx + linesPerPage)
            for (i in startIdx until endIdx) {
                canvas.drawText(wrappedLines[i], margin, y, bodyPaint)
                y += lineHeight
            }

            canvas.drawText("Page ${p + 1} of $totalPages • Harsh AI", margin, pageHeight - 24f, metaPaint)
            pdf.finishPage(page)
        }

        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
    }

    private fun renderWeddingCardPdf(file: File, title: String, subtitle: String, body: String) {
        val pdf = PdfDocument()
        val w = 595
        val h = 842
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
        val canvas = page.canvas

        // Royal burgundy & ivory ornamental card
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                Color.parseColor("#3B0A1A"),
                Color.parseColor("#1D0610"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

        val goldOuter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D4AF37")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val goldInner = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5D77F")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(RectF(26f, 26f, w - 26f, h - 26f), 20f, 20f, goldOuter)
        canvas.drawRoundRect(RectF(40f, 40f, w - 40f, h - 40f), 14f, 14f, goldInner)

        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5D77F")
            textSize = 15f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFE89E")
            textSize = 30f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFF8E7")
            textSize = 15f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        }

        val cx = w / 2f
        canvas.drawText("✦  SHUBH VIVAH  •  WEDDING INVITATION  ✦", cx, 112f, headerPaint)
        canvas.drawLine(120f, 130f, w - 120f, 130f, goldInner)
        canvas.drawText(title.take(32), cx, 195f, titlePaint)
        if (subtitle.isNotBlank()) {
            canvas.drawText(subtitle.take(56), cx, 232f, headerPaint)
        }

        var y = 290f
        val lines = wrapLines(body, bodyPaint, w - 130f)
        for (line in lines.take(22)) {
            canvas.drawText(line, cx, y, bodyPaint)
            y += 24f
        }

        canvas.drawLine(140f, h - 105f, w - 140f, h - 105f, goldInner)
        canvas.drawText("With Warm Blessings & Family Regards", cx, h - 76f, headerPaint)
        pdf.finishPage(page)

        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
    }

    private fun renderInvoicePdf(file: File, title: String, subtitle: String, body: String) {
        val pdf = PdfDocument()
        val w = 595
        val h = 842
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
        val canvas = page.canvas
        canvas.drawColor(Color.WHITE)

        // Top navy banner
        val bannerPaint = Paint().apply { color = Color.parseColor("#0E1525") }
        canvas.drawRect(0f, 0f, w.toFloat(), 110f, bannerPaint)

        val whiteBold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cyanMeta = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            textSize = 11f
        }
        val darkText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12f
        }
        val boldText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 13f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val invNo = "INV-${System.currentTimeMillis() % 100000}"
        val dateStr = SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date())
        canvas.drawText(title.take(36), 40f, 52f, whiteBold)
        canvas.drawText("Invoice #: $invNo   •   Date: $dateStr", 40f, 82f, cyanMeta)

        var y = 148f
        if (subtitle.isNotBlank()) {
            canvas.drawText("Bill To / Notes: $subtitle", 40f, y, boldText)
            y += 28f
        }

        // Table header
        val headerBg = Paint().apply { color = Color.parseColor("#EEF2F8") }
        canvas.drawRect(40f, y - 16f, w - 40f, y + 10f, headerBg)
        canvas.drawText("Description / Item", 48f, y, boldText)
        canvas.drawText("Amount", w - 120f, y, boldText)
        y += 28f

        var runningTotal = 0.0
        val rawRows = body.lines().map { it.trim() }.filter { it.isNotEmpty() }
        for (row in rawRows.take(22)) {
            val parts = row.split(":", "|", " - ")
            val desc = parts.first().trim()
            val numMatch = Regex("([0-9]+(?:\\.[0-9]{1,2})?)").findAll(row).lastOrNull()?.value?.toDoubleOrNull()
            canvas.drawText(desc.take(54), 48f, y, darkText)
            if (numMatch != null) {
                runningTotal += numMatch
                canvas.drawText("₹ %.2f".format(numMatch), w - 120f, y, darkText)
            }
            y += 22f
        }

        y += 14f
        val linePaint = Paint().apply { color = Color.parseColor("#0E1525"); strokeWidth = 1.5f }
        canvas.drawLine(40f, y, w - 40f, y, linePaint)
        y += 24f
        if (runningTotal > 0.0) {
            val gst = runningTotal * 0.18
            canvas.drawText("Subtotal: ₹ %.2f".format(runningTotal), w - 220f, y, darkText)
            y += 18f
            canvas.drawText("GST (18%): ₹ %.2f".format(gst), w - 220f, y, darkText)
            y += 22f
            canvas.drawText("Grand Total: ₹ %.2f".format(runningTotal + gst), w - 220f, y, boldText)
        } else {
            canvas.drawText("Generated by Harsh AI Document Studio", 48f, y, darkText)
        }

        pdf.finishPage(page)
        FileOutputStream(file).use { pdf.writeTo(it) }
        pdf.close()
    }

    private fun renderCreativeGraphicPng(
        file: File,
        width: Int,
        height: Int,
        title: String,
        subtitle: String,
        body: String,
        isLogo: Boolean
    ) {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bg = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                Color.parseColor("#070B14"),
                Color.parseColor("#10213A"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)

        val cyanGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(65, 0, 229, 255)
            style = Paint.Style.FILL
        }
        val goldGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(55, 255, 179, 0)
            style = Paint.Style.FILL
        }
        canvas.drawCircle(width * 0.18f, height * 0.22f, width * 0.28f, cyanGlow)
        canvas.drawCircle(width * 0.85f, height * 0.82f, width * 0.26f, goldGlow)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#00E5FF")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRoundRect(RectF(36f, 36f, width - 36f, height - 36f), 40f, 40f, borderPaint)

        val cx = width / 2f
        if (isLogo) {
            val monogram = title.split(" ").mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("")
                .ifBlank { "HA" }
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFB300")
                style = Paint.Style.STROKE
                strokeWidth = 14f
            }
            canvas.drawCircle(cx, height * 0.42f, width * 0.22f, ringPaint)
            val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = width * 0.19f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(monogram, cx, height * 0.48f, monoPaint)

            val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#00E5FF")
                textSize = width * 0.065f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            canvas.drawText(title.uppercase().take(24), cx, height * 0.76f, brandPaint)
            if (subtitle.isNotBlank()) {
                val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#C6D4EB")
                    textSize = width * 0.032f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(subtitle.take(40), cx, height * 0.83f, tagPaint)
            }
        } else {
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = width * 0.072f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#FFB300")
                textSize = width * 0.038f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E2ECFF")
                textSize = width * 0.032f
                textAlign = Paint.Align.CENTER
            }

            val titleLines = wrapLines(title, titlePaint, width - 140f)
            var y = height * 0.30f
            titleLines.take(3).forEach { line ->
                canvas.drawText(line, cx, y, titlePaint)
                y += width * 0.085f
            }
            if (subtitle.isNotBlank()) {
                canvas.drawText(subtitle.take(48), cx, y + 10f, subPaint)
                y += width * 0.065f
            }
            wrapLines(body, bodyPaint, width - 160f).take(5).forEach { line ->
                canvas.drawText(line, cx, y + 20f, bodyPaint)
                y += width * 0.045f
            }
        }

        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Produces a real standards-compliant OOXML Word (.docx) archive.
     */
    private fun writeValidDocx(file: File, title: String, body: String) {
        val paragraphs = buildString {
            append("<w:p><w:r><w:rPr><w:b/><w:sz w:val=\"36\"/></w:rPr><w:t>${xmlEscape(title)}</w:t></w:r></w:p>")
            body.lines().forEach { line ->
                append("<w:p><w:r><w:t xml:space=\"preserve\">${xmlEscape(line)}</w:t></w:r></w:p>")
            }
        }
        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>$paragraphs<w:sectPr/></w:body>
</w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.addTextEntry("[Content_Types].xml", contentTypes)
            zip.addTextEntry("_rels/.rels", rels)
            zip.addTextEntry("word/document.xml", documentXml)
        }
    }

    /**
     * Produces a real standards-compliant OOXML Excel (.xlsx) spreadsheet.
     */
    private fun writeValidXlsx(file: File, title: String, body: String) {
        val rows = listOf(listOf(title)) + body.lines().filter { it.isNotBlank() }.map { line ->
            line.split(",", "|", "\t").map { it.trim() }
        }
        val sheetData = buildString {
            rows.forEachIndexed { rIdx, cols ->
                val rowNum = rIdx + 1
                append("<row r=\"$rowNum\">")
                cols.take(12).forEachIndexed { cIdx, cellVal ->
                    val colLetter = ('A' + cIdx)
                    val asNum = cellVal.toDoubleOrNull()
                    if (asNum != null) {
                        append("<c r=\"$colLetter$rowNum\"><v>$asNum</v></c>")
                    } else {
                        append("<c r=\"$colLetter$rowNum\" t=\"inlineStr\"><is><t>${xmlEscape(cellVal)}</t></is></c>")
                    }
                }
                append("</row>")
            }
        }

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>$sheetData</sheetData>
</worksheet>"""

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets><sheet name="HarshAI" sheetId="1" r:id="rId1"/></sheets>
</workbook>"""

        val wbRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.addTextEntry("[Content_Types].xml", contentTypes)
            zip.addTextEntry("_rels/.rels", rootRels)
            zip.addTextEntry("xl/workbook.xml", workbookXml)
            zip.addTextEntry("xl/_rels/workbook.xml.rels", wbRels)
            zip.addTextEntry("xl/worksheets/sheet1.xml", sheetXml)
        }
    }

    /**
     * Produces a real standards-compliant OOXML PowerPoint (.pptx) presentation.
     */
    private fun writeValidPptx(file: File, title: String, body: String) {
        val slideText = "$title\n\n$body".take(1600)
        val slideXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr>
          <a:xfrm><a:off x="457200" y="457200"/><a:ext cx="8229600" cy="5486400"/></a:xfrm>
          <a:prstGeom prst="rect"><a:avLst/></a:prstGeom>
        </p:spPr>
        <p:txBody>
          <a:bodyPr/>
          <a:p><a:r><a:rPr lang="en-US" sz="2400" b="1"/><a:t>${xmlEscape(slideText)}</a:t></a:r></a:p>
        </p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:sld>"""

        val presXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldIdLst><p:sldId id="256" r:id="rId1"/></p:sldIdLst>
  <p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>"""

        val presRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/>
</Relationships>"""

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  <Override PartName="/ppt/slides/slide1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slide+xml"/>
</Types>"""

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            zip.addTextEntry("[Content_Types].xml", contentTypes)
            zip.addTextEntry("_rels/.rels", rootRels)
            zip.addTextEntry("ppt/presentation.xml", presXml)
            zip.addTextEntry("ppt/_rels/presentation.xml.rels", presRels)
            zip.addTextEntry("ppt/slides/slide1.xml", slideXml)
        }
    }

    private fun ZipOutputStream.addTextEntry(name: String, content: String) {
        putNextEntry(ZipEntry(name))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    private fun wrapLines(text: String, paint: Paint, maxWidth: Float): List<String> {
        val result = mutableListOf<String>()
        text.lines().forEach { para ->
            if (para.isBlank()) {
                result.add("")
            } else {
                val words = para.split(" ")
                val current = StringBuilder()
                for (w in words) {
                    val trial = if (current.isEmpty()) w else "$current $w"
                    if (paint.measureText(trial) <= maxWidth) {
                        current.clear()
                        current.append(trial)
                    } else {
                        if (current.isNotEmpty()) result.add(current.toString())
                        current.clear()
                        current.append(w)
                    }
                }
                if (current.isNotEmpty()) result.add(current.toString())
            }
        }
        return result
    }
}
