package bg.butcher.pda.hardware

import bg.butcher.pda.data.PaperType

/*
 * The PDA-408's printer, as measured with the test ruler:
 * - the head prints 570 dots (71 mm), centred in an 80 mm bay; the SDK sends the picture at that width and the
 *   printer centres it there;
 * - the gap sensor is on the right of the bay, so a roll has to be pushed against the right edge, or the printer
 *   reports no paper.
 * So a roll narrower than the bay covers the head only from its own left edge to the head's right end, and a
 * picture drawn there lands on the paper. Labels sit on a liner that's wider than them, so a label's left edge is
 * further left than the same width of plain paper.
 */

/** The head's width in dots, which every picture is sent at. */
const val HEAD_DOTS = 570

private const val BAY_MM = 80

/** The head's left end, measured from the bay's left edge. */
private val HEAD_LEFT_MM = (BAY_MM - HEAD_DOTS.toDouble() / DOTS_PER_MM) / 2

// How far a label sits inside its liner on each side. Liners leave 1-2 mm; assuming the least keeps the picture on
// the label whatever the liner
private const val LINER_MM = 1

// Kept blank inside the paper's edge on the left, where the label meets its backing
private const val EDGE_MARGIN_DOTS = 1 * DOTS_PER_MM

/** The columns of a [HEAD_DOTS]-wide picture that land on the paper, from [left] to [left] + [width]. */
data class PrintArea(val left: Int, val width: Int) {
    val right: Int get() = left + width
}

/**
 * Where paper [paperWidthMm] wide, on a roll pushed against the bay's right edge, lies under the head: for labels,
 * that's the label's width, [LINER_MM] in from the liner's edge. On paper as wide as the head or wider, that's the
 * whole picture; on narrower paper, the part right of its left edge, less a margin.
 */
fun printArea(paperWidthMm: Int, paperType: PaperType): PrintArea {
    val rightInsetMm = if (paperType == PaperType.LABELS) LINER_MM else 0
    val paperLeftDots = ((BAY_MM - rightInsetMm - paperWidthMm - HEAD_LEFT_MM) * DOTS_PER_MM).toInt()
    if (paperLeftDots <= 0) return PrintArea(0, HEAD_DOTS)
    val left = (paperLeftDots + EDGE_MARGIN_DOTS).coerceAtMost(HEAD_DOTS)
    return PrintArea(left, HEAD_DOTS - left)
}
