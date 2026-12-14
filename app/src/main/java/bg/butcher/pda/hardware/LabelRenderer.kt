package bg.butcher.pda.hardware

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import bg.butcher.pda.data.PaperType
import bg.butcher.pda.util.shortDate
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.ceil

// The printer's resolution
const val DOTS_PER_MM = 8

// No padding around the label: there's blank paper outside the picture on every side (the head's or the edge's
// margin, the 2 mm at the top and the blank before the gap or tear), and the QR code has its quiet zone
private const val GAP = 10

// In label mode the picture starts about 2 mm down the label (measured with the test ruler; probably
// setStarNum(30)), so it ends that much lower than drawn
private const val LABEL_TOP_OFFSET = 2 * DOTS_PER_MM

// The vendor asks for 5-7 mm of blank above the gap; less makes the printer feed an extra blank label, as 4 mm did
private const val BOTTOM_MARGIN = 6 * DOTS_PER_MM + LABEL_TOP_OFFSET

// On a plain roll: blank paper at the end of each label, inside its height. The tear bar is past the print head, so
// the end of each print stays in the printer and starts the next piece; this keeps the tear in the blank part.
// Whole bands
const val TEAR_OFF_ROWS = 12 * DOTS_PER_MM

// The SDK sends the picture in bands of 24 rows, and its buffer is too short for a partial last band on
// 570 px paper, which silently cuts the end of the job off (e.g. at 80 x 40 mm)
private const val BAND_ROWS = 24

private const val MAX_TEXT_SIZE = 28f
// About 2.5 mm tall; the dates are never printed smaller
private const val MIN_TEXT_SIZE = 20f
// About 18 mm, which a phone or the PDA reads at arm's length
const val MIN_QR_SIZE = 18 * DOTS_PER_MM
// Kept for the text beside the QR code, so the name and batch number aren't cut short just to grow the code. On
// 58 mm plain paper this leaves the code about 180 px, as when that was a fixed cap
private const val MIN_TEXT_WIDTH = 29 * DOTS_PER_MM

/** One-letter captions in the app's language, to tell the two dates apart. */
data class LabelCaptions(val produced: String, val expires: String)

// No anti-aliasing: the printer only prints black or white, so grey edges would come out ragged
private fun paint(size: Float, bold: Boolean = false) = TextPaint().apply {
    color = Color.BLACK
    textSize = size
    typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
}

private fun layout(text: String, paint: TextPaint, width: Int, maxLines: Int): StaticLayout =
    StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setMaxLines(maxLines)
        .setEllipsize(TextUtils.TruncateAt.END)
        .build()

/**
 * At most [maxSize] square, at a whole number of dots per module. Asked for a size, zxing does the same but centres
 * the code in it, which left up to 2 mm of white beside the quiet zone, so it's encoded at one dot per module and
 * scaled here. No character set hint: the URL is ASCII, and a UTF-8 hint would make the scan engine add an ECI
 * prefix.
 */
private fun qrBitmap(content: String, maxSize: Int): Bitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1)
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
    val scale = (maxSize / matrix.width).coerceAtLeast(1)
    val side = matrix.width * scale
    val pixels = IntArray(side * side) { i ->
        if (matrix.get(i % side / scale, i / side / scale)) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
}

private class TextBlock(val lines: List<StaticLayout>) {
    val height: Int get() = lines.sumOf { it.height }
}

/**
 * The product name (up to two lines), then one line per field. Only the name, batch number and Stock Entry ID
 * may be cut short; the caller checks the rest fit whole.
 */
private fun textBlock(label: LabelData, wholeLines: List<String>, width: Int, size: Float): TextBlock {
    fun line(text: String, bold: Boolean = false, maxLines: Int = 1) = layout(text, paint(size, bold), width, maxLines)
    return TextBlock(
        listOfNotNull(
            line(label.itemName, bold = true, maxLines = 2),
            line(label.batchNumber),
            *wholeLines.map { line(it) }.toTypedArray(),
            label.stockEntryId?.let { line(it) },
        )
    )
}

private fun widest(lines: List<String>, size: Float): Int =
    lines.maxOfOrNull { ceil(paint(size).measureText(it)).toInt() } ?: 0

/** The rows the QR code and text are drawn in, from the top, and the whole bitmap's height. */
data class LabelRows(val label: Int, val bitmap: Int)

/**
 * In whole bands. A die-cut label stops [BOTTOM_MARGIN] short of the gap, rounding down so the margin only grows,
 * and the printer feeds the rest. On a roll the bitmap is the whole label height, to the nearest band, since
 * nothing else feeds the paper; the last [TEAR_OFF_ROWS] stay blank.
 */
fun labelRows(labelHeightMm: Int, paperType: PaperType): LabelRows = when (paperType) {
    PaperType.LABELS -> {
        val rows = (labelHeightMm * DOTS_PER_MM - BOTTOM_MARGIN) / BAND_ROWS * BAND_ROWS
        LabelRows(rows, rows)
    }
    PaperType.CONTINUOUS -> {
        val rows = (labelHeightMm * DOTS_PER_MM + BAND_ROWS / 2) / BAND_ROWS * BAND_ROWS
        LabelRows(rows - TEAR_OFF_ROWS, rows)
    }
}

/**
 * The most the QR code's side can be: what's left beside the text, up to the label's [rows]. The text keeps
 * [MIN_TEXT_WIDTH], or more if [datesWidth], the widest of the lines that must print whole, needs it.
 */
fun qrSize(width: Int, rows: LabelRows, datesWidth: Int): Int =
    minOf(rows.label, width - GAP - maxOf(datesWidth, MIN_TEXT_WIDTH)).coerceAtLeast(0)

/**
 * The whole label as one bitmap, so it prints as one job with one feed, and Cyrillic needs no printer font.
 * The QR code is as large as the label allows on the left ([qrSize]), at the top. The quantity and both
 * dates always print whole beside it, at the largest size that fits; the product name, batch number and Stock
 * Entry ID may be cut short. Below the label's [rows], the bitmap is blank.
 *
 * The bitmap is always [HEAD_DOTS] wide, as the printer centres it under the head, and the label is drawn in
 * [area], the part that lands on the paper ([printArea]). The rest stays blank.
 */
fun renderLabel(
    label: LabelData,
    captions: LabelCaptions,
    qrContent: String?,
    area: PrintArea,
    rows: LabelRows,
): Bitmap {
    val width = area.width
    val contentHeight = rows.label
    val wholeLines = listOfNotNull(
        label.quantity,
        label.productionDate?.let { "${captions.produced}: ${shortDate(it)}" },
        label.expiryDate?.let { "${captions.expires}: ${shortDate(it)}" },
    )

    // Room for the dates at their smallest comes first; LabelRendererTest checks the QR code still clears
    // MIN_QR_SIZE at every paper width
    val qr = qrContent
        ?.let { qrSize(width, rows, widest(wholeLines, MIN_TEXT_SIZE)) }
        ?.takeIf { it > 0 }
        ?.let { qrBitmap(qrContent, it) }
    val textLeft = qr?.let { it.width + GAP } ?: 0
    val textWidth = width - textLeft

    var size = MAX_TEXT_SIZE
    var text = textBlock(label, wholeLines, textWidth, size)
    while ((text.height > contentHeight || widest(wholeLines, size) > textWidth) && size > MIN_TEXT_SIZE) {
        size -= 1f
        text = textBlock(label, wholeLines, textWidth, size)
    }

    val bitmap = Bitmap.createBitmap(HEAD_DOTS, rows.bitmap, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(Color.WHITE)
    // Everything below is drawn as if the paper started at the bitmap's left edge
    canvas.translate(area.left.toFloat(), 0f)
    // Both from the top, so the QR code lines up with the first line of text
    qr?.let { canvas.drawBitmap(it, 0f, 0f, null) }
    var top = 0
    text.lines.forEach { line ->
        canvas.save()
        canvas.translate(textLeft.toFloat(), top.toFloat())
        line.draw(canvas)
        canvas.restore()
        top += line.height
    }
    return bitmap
}
