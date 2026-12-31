/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.messages.impl.attachments.preview.imageeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.messages.impl.attachments.preview.markup.StrokeGeometry
import io.element.android.features.messages.impl.attachments.preview.resolvedImageMimeType
import io.element.android.libraries.androidutils.bitmap.rotateToExifMetadataOrientation
import io.element.android.libraries.androidutils.bitmap.writeBitmap
import io.element.android.libraries.androidutils.file.TempDirectory
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.core.mimetype.MimeTypes.isMimeTypeAnimatedImage
import io.element.android.libraries.core.mimetype.MimeTypes.isMimeTypeImage
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.markup.drawMarkup
import io.element.android.libraries.mediaviewer.api.local.LocalMedia
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import android.graphics.Canvas as AndroidCanvas

/** Markup is a drawing surface, not the export: a screen-sized decode is plenty. */
private const val MARKUP_SURFACE_MAX_PX = 2048

/**
 * Longest side the export decodes at when the media will be compressed anyway. Both stages sample
 * by powers of two from the same source and this never drops below what the pre-processor targets,
 * so the uploaded image comes out the same size it would have without the cap. Only applies when
 * the attachment is actually compressed: see [exportSampleSize].
 */
private const val COMPRESSED_EXPORT_MAX_PX = 2560

interface AttachmentImageEditor {
    suspend fun canEdit(localMedia: LocalMedia): Boolean

    /** The original's size after exif orientation is applied, or null if it can't be read. */
    suspend fun normalizedSize(localMedia: LocalMedia): IntSize?

    /**
     * The image as currently framed — exif, flips, rotation and crop applied — and deliberately
     * *without* the strokes, which markup draws as editable vectors on top. Downscaled: it is a
     * drawing surface, and the export re-renders from the original.
     */
    suspend fun renderForMarkup(localMedia: LocalMedia, edits: AttachmentImageEdits): ImageBitmap?

    /**
     * The original with exif applied and nothing else — no framing, because the crop screen applies
     * that live, and no strokes, because it draws those as vectors over the top.
     */
    suspend fun renderOriginal(localMedia: LocalMedia): ImageBitmap?

    /**
     * Writes [localMedia] with [edits] applied to a new file.
     *
     * @param localMedia the image to export.
     * @param edits the crop, rotation, flips and strokes to apply.
     * @param compressImages whether the pre-processor will resize this attachment; when it will not, neither does the export.
     * @param into the directory the exported image is written to; the caller owns its lifetime.
     */
    suspend fun exportEdits(
        localMedia: LocalMedia,
        edits: AttachmentImageEdits,
        compressImages: Boolean,
        into: TempDirectory,
    ): Result<EditedLocalMedia>
}

data class EditedLocalMedia(
    val localMedia: LocalMedia,
    val file: File,
)

@ContributesBinding(AppScope::class)
class DefaultAttachmentImageEditor(
    @ApplicationContext private val context: Context,
    private val dispatchers: CoroutineDispatchers,
) : AttachmentImageEditor {
    override suspend fun canEdit(localMedia: LocalMedia): Boolean = withContext(dispatchers.io) {
        if (localMedia.info.resolvedImageMimeType().isEditableStillImageMimeType()) {
            return@withContext true
        }

        val decodedMimeType = runCatchingExceptions {
            context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeStream(input, null, options)
                options.outMimeType
            }
        }.getOrNull()

        decodedMimeType.isEditableStillImageMimeType()
    }

    override suspend fun normalizedSize(localMedia: LocalMedia): IntSize? = withContext(dispatchers.io) {
        runCatchingExceptions {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            // decodeStream returns null in bounds mode by contract, so the sizes are the only signal.
            context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            }
            if (options.outWidth <= 0 || options.outHeight <= 0) return@runCatchingExceptions null

            val exifOrientation = context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
                ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
            } ?: ExifInterface.ORIENTATION_UNDEFINED

            val swapsAxes = exifOrientation in setOf(
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface.ORIENTATION_ROTATE_270,
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface.ORIENTATION_TRANSVERSE,
            )
            if (swapsAxes) {
                IntSize(width = options.outHeight, height = options.outWidth)
            } else {
                IntSize(width = options.outWidth, height = options.outHeight)
            }
        }.getOrNull()
    }

    override suspend fun renderForMarkup(
        localMedia: LocalMedia,
        edits: AttachmentImageEdits,
    ): ImageBitmap? = withContext(dispatchers.io) {
        decodingOrNull {
            val normalizedBitmap = decodeNormalized(localMedia) ?: return@decodingOrNull null
            val framedBitmap = normalizedBitmap.transformedAndCropped(edits)
            if (framedBitmap !== normalizedBitmap) {
                normalizedBitmap.recycle()
            }
            framedBitmap.asImageBitmap()
        }
    }

    override suspend fun renderOriginal(localMedia: LocalMedia): ImageBitmap? = withContext(dispatchers.io) {
        decodingOrNull { decodeNormalized(localMedia)?.asImageBitmap() }
    }

    private inline fun decodingOrNull(decode: () -> ImageBitmap?): ImageBitmap? {
        return try {
            decode()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            Timber.w(error, "Could not decode the image.")
            null
        }
    }

    /** Decoded small enough to be a drawing surface, with exif orientation already applied. */
    private fun decodeNormalized(localMedia: LocalMedia): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longestSide <= 0) return null

        val options = BitmapFactory.Options().apply { inSampleSize = markupSampleSize(longestSide) }
        val decodedBitmap = context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        } ?: return null

        val normalizedBitmap = decodedBitmap.rotateToExifMetadataOrientation(exifOrientationOf(localMedia))
        if (normalizedBitmap !== decodedBitmap) {
            decodedBitmap.recycle()
        }
        return normalizedBitmap
    }

    private fun exifOrientationOf(localMedia: LocalMedia): Int =
        context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
            ExifInterface(input).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
        } ?: ExifInterface.ORIENTATION_UNDEFINED

    override suspend fun exportEdits(
        localMedia: LocalMedia,
        edits: AttachmentImageEdits,
        compressImages: Boolean,
        into: TempDirectory,
    ): Result<EditedLocalMedia> = withContext(dispatchers.io) {
        // runCatchingExceptions leaves Errors alone by design; one failed bitmap allocation is worth the exception.
        try {
            runCatchingExceptions {
                val sourceMimeType = localMedia.info.resolvedImageMimeType() ?: localMedia.info.mimeType
                val exportedMimeType = exportedMimeTypeFor(sourceMimeType)
                val exifOrientation = context.contentResolver.openInputStream(localMedia.uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
                } ?: ExifInterface.ORIENTATION_UNDEFINED

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, bounds)
                }
                val options = BitmapFactory.Options().apply {
                    inSampleSize = exportSampleSize(bounds.outWidth, bounds.outHeight, compressImages)
                }
                val decodedBitmap = context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
                    BitmapFactory.decodeStream(input, null, options)
                } ?: error("Unable to decode image from ${localMedia.uri}")

                val sourceBitmap = decodedBitmap.rotateToExifMetadataOrientation(exifOrientation)
                if (sourceBitmap !== decodedBitmap) {
                    decodedBitmap.recycle()
                }

                val exportedBitmap = sourceBitmap.exportedWith(edits)
                sourceBitmap.recycle()

                val outputFile = into.newFile(extension = compressFileExtension(exportedMimeType))
                outputFile.writeBitmap(
                    bitmap = exportedBitmap,
                    format = compressFormat(exportedMimeType),
                    quality = 90,
                )
                exportedBitmap.recycle()

                EditedLocalMedia(
                    localMedia = localMedia.copy(
                        uri = Uri.fromFile(outputFile),
                        info = localMedia.info.copy(mimeType = exportedMimeType),
                    ),
                    file = outputFile,
                )
            }
        } catch (error: OutOfMemoryError) {
            Timber.w(error, "Not enough memory to export the edited image")
            Result.failure(error)
        }
    }
}

/** Halves until the decode fits [MARKUP_SURFACE_MAX_PX]; the old rule stopped one step short of it. */
internal fun markupSampleSize(longestSide: Int): Int {
    if (longestSide <= 0) return 1
    var sampleSize = 1
    while (longestSide / sampleSize > MARKUP_SURFACE_MAX_PX) {
        sampleSize *= 2
    }
    return sampleSize
}

internal fun exportSampleSize(width: Int, height: Int, compressImages: Boolean): Int {
    if (width <= 0 || height <= 0) return 1
    // Nothing downstream will resize this one, so neither does the export.
    if (!compressImages) return 1
    var sampleSize = 1
    while (maxOf(width, height) / (sampleSize * 2) >= COMPRESSED_EXPORT_MAX_PX) {
        sampleSize *= 2
    }
    return sampleSize
}

internal fun exportedMimeTypeFor(sourceMimeType: String?): String {
    return if (sourceMimeType == MimeTypes.Png) {
        MimeTypes.Png
    } else {
        MimeTypes.Jpeg
    }
}

/** The crop in pixels of the transformed image, which is also the exported bitmap's size. */
internal fun exportCropRect(sourceWidth: Int, sourceHeight: Int, edits: AttachmentImageEdits): PixelCropRect {
    val swapsAxes = edits.normalizedRotationQuarterTurns % 2 == 1
    return edits.cropRect.toPixelRect(
        imageWidth = if (swapsAxes) sourceHeight else sourceWidth,
        imageHeight = if (swapsAxes) sourceWidth else sourceHeight,
    )
}

/** Flips, rotation and crop collapse into one draw, so only the receiver and the result are ever alive at once. */
internal fun Bitmap.exportedWith(edits: AttachmentImageEdits): Bitmap {
    val turns = edits.normalizedRotationQuarterTurns
    val swapsAxes = turns % 2 == 1
    val crop = exportCropRect(width, height, edits)

    val matrix = Matrix().apply {
        if (edits.isFlippedHorizontally || edits.isFlippedVertically) {
            postScale(
                if (edits.isFlippedHorizontally) -1f else 1f,
                if (edits.isFlippedVertically) -1f else 1f,
                width / 2f,
                height / 2f,
            )
        }
        if (turns != 0) {
            postRotate(turns * 90f, width / 2f, height / 2f)
        }
    }
    // createBitmap(matrix) would re-origin for us; a quarter turn about the centre lands at ((w - h) / 2, (h - w) / 2).
    val originX = if (swapsAxes) (width - height) / 2f else 0f
    val originY = if (swapsAxes) (height - width) / 2f else 0f
    matrix.postTranslate(-originX - crop.left, -originY - crop.top)

    val output = createBitmap(crop.width(), crop.height())
    AndroidCanvas(output).drawBitmap(this, matrix, Paint(Paint.FILTER_BITMAP_FLAG))

    if (edits.strokes.isNotEmpty()) {
        val geometry = StrokeGeometry.of(edits, IntSize(width, height))
        val target = output.asImageBitmap()
        // Safe to draw into the blur's own source: drawMarkup samples it before any ink lands.
        Canvas(target).drawMarkup(geometry.toDisplay(edits.strokes), target)
    }
    return output
}

/** Flips, rotation and crop in the order the design fixes: never strokes, which ride on top. */
private fun Bitmap.transformedAndCropped(edits: AttachmentImageEdits): Bitmap {
    val transformed = applyEdits(edits)
    val cropRect = edits.cropRect.toPixelRect(
        imageWidth = transformed.width,
        imageHeight = transformed.height,
    )
    val isCropUnchanged = cropRect.left == 0 && cropRect.top == 0 &&
        cropRect.width() == transformed.width && cropRect.height() == transformed.height
    if (isCropUnchanged) return transformed
    val cropped = Bitmap.createBitmap(
        transformed,
        cropRect.left,
        cropRect.top,
        cropRect.width(),
        cropRect.height(),
    )
    // Never recycle the receiver: the caller still owns it.
    if (transformed !== this) {
        transformed.recycle()
    }
    return cropped
}

private fun Bitmap.applyEdits(edits: AttachmentImageEdits): Bitmap {
    val normalizedTurns = edits.normalizedRotationQuarterTurns
    if (normalizedTurns == 0 && !edits.isFlippedHorizontally && !edits.isFlippedVertically) {
        return this
    }
    val centerX = width / 2f
    val centerY = height / 2f
    val matrix = Matrix().apply {
        val scaleX = if (edits.isFlippedHorizontally) -1f else 1f
        val scaleY = if (edits.isFlippedVertically) -1f else 1f
        if (scaleX < 0f || scaleY < 0f) {
            postScale(scaleX, scaleY, centerX, centerY)
        }
        if (normalizedTurns != 0) {
            postRotate(normalizedTurns * 90f, centerX, centerY)
        }
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

internal data class PixelCropRect(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    fun width() = right - left
    fun height() = bottom - top
}

internal fun NormalizedCropRect.toPixelRect(imageWidth: Int, imageHeight: Int): PixelCropRect {
    val leftPx = (left * imageWidth).roundToInt().coerceIn(0, imageWidth - 1)
    val topPx = (top * imageHeight).roundToInt().coerceIn(0, imageHeight - 1)
    val rightPx = (right * imageWidth).roundToInt().coerceIn(leftPx + 1, imageWidth)
    val bottomPx = (bottom * imageHeight).roundToInt().coerceIn(topPx + 1, imageHeight)
    return PixelCropRect(
        left = leftPx,
        top = topPx,
        right = rightPx,
        bottom = bottomPx,
    )
}

private fun compressFormat(mimeType: String) = when (mimeType) {
    MimeTypes.Png -> Bitmap.CompressFormat.PNG
    else -> Bitmap.CompressFormat.JPEG
}

private fun compressFileExtension(mimeType: String) = when (mimeType) {
    MimeTypes.Png -> "png"
    else -> "jpeg"
}

private fun String?.isEditableStillImageMimeType(): Boolean {
    return this != null &&
        this.isMimeTypeImage() &&
        !this.isMimeTypeAnimatedImage() &&
        this != MimeTypes.Svg
}
