package com.zero7goat.taz.features.files.domain

/**
 * Where a signature sits on a page as the reader sees it: its centre and width as fractions of the
 * shown page, from the top left. Pure Kotlin, unit tested.
 */
data class SignaturePlacement(val page: Int, val centerX: Float, val centerY: Float, val width: Float) {

    /** The image box in "as shown" points, and the matrix from there to the page's own coordinates. */
    class Spot(val matrix: FloatArray, val x: Float, val y: Float, val width: Float, val height: Float)

    /**
     * [pageWidth] and [pageHeight] are the page's own (unrotated) size in points and [rotation] how
     * far viewers turn it clockwise. [aspect] is the signature's height divided by its width.
     */
    fun onPage(pageWidth: Float, pageHeight: Float, rotation: Int, aspect: Float): Spot {
        val turned = Math.floorMod(rotation, 360)
        val sideways = turned == 90 || turned == 270
        val shownWidth = if (sideways) pageHeight else pageWidth
        val shownHeight = if (sideways) pageWidth else pageHeight
        val w = width * shownWidth
        val h = w * aspect
        // PDF coordinates start at the bottom left.
        val x = centerX * shownWidth - w / 2
        val y = shownHeight - centerY * shownHeight - h / 2
        val matrix = when (turned) {
            90 -> floatArrayOf(0f, 1f, -1f, 0f, pageWidth, 0f)
            180 -> floatArrayOf(-1f, 0f, 0f, -1f, pageWidth, pageHeight)
            270 -> floatArrayOf(0f, -1f, 1f, 0f, 0f, pageHeight)
            else -> floatArrayOf(1f, 0f, 0f, 1f, 0f, 0f)
        }
        return Spot(matrix, x, y, w, h)
    }
}
