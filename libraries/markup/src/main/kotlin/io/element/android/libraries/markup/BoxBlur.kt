/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.markup

import android.graphics.Bitmap

internal fun Bitmap.boxBlurred(radius: Int): Bitmap {
    if (radius < 1) return this
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    return Bitmap.createBitmap(
        pixels.boxBlurred(width, height, radius),
        width,
        height,
        Bitmap.Config.ARGB_8888,
    )
}

/** A running sum makes each pass cost the same whatever the radius. */
internal fun IntArray.boxBlurred(width: Int, height: Int, radius: Int): IntArray {
    if (radius < 1) return this
    val pixels = copyOf()
    val transposed = IntArray(size)
    repeat(PASSES) {
        blurRowsTransposed(pixels, transposed, width, height, radius)
        blurRowsTransposed(transposed, pixels, height, width, radius)
    }
    return pixels
}

/** Three passes converge on a Gaussian. */
private const val PASSES = 3

/**
 * Blurs each row of [src] and writes the result transposed, so calling it twice covers
 * both axes with one implementation.
 */
private fun blurRowsTransposed(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int) {
    val window = radius * 2 + 1
    for (y in 0 until height) {
        val row = y * width
        var a = 0
        var r = 0
        var g = 0
        var b = 0
        for (i in -radius..radius) {
            val pixel = src[row + i.coerceIn(0, width - 1)]
            a += pixel ushr 24 and 0xFF
            r += pixel ushr 16 and 0xFF
            g += pixel ushr 8 and 0xFF
            b += pixel and 0xFF
        }
        for (x in 0 until width) {
            dst[x * height + y] =
                (a / window shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
            val leaving = src[row + (x - radius).coerceIn(0, width - 1)]
            val entering = src[row + (x + radius + 1).coerceIn(0, width - 1)]
            a += (entering ushr 24 and 0xFF) - (leaving ushr 24 and 0xFF)
            r += (entering ushr 16 and 0xFF) - (leaving ushr 16 and 0xFF)
            g += (entering ushr 8 and 0xFF) - (leaving ushr 8 and 0xFF)
            b += (entering and 0xFF) - (leaving and 0xFF)
        }
    }
}
