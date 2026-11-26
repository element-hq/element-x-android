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
import android.net.Uri
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import androidx.exifinterface.media.ExifInterface
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.features.messages.impl.attachments.preview.resolvedImageMimeType
import io.element.android.libraries.androidutils.bitmap.rotateToExifMetadataOrientation
import io.element.android.libraries.androidutils.bitmap.writeBitmap
import io.element.android.libraries.androidutils.file.createTmpFile
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.core.mimetype.MimeTypes.isMimeTypeAnimatedImage
import io.element.android.libraries.core.mimetype.MimeTypes.isMimeTypeImage
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.markup.drawMarkup
import io.element.android.libraries.mediaviewer.api.local.LocalMedia
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val EDITED_MEDIA_DIR_NAME = "edited-media"

/** Markup is a drawing surface, not the export: a screen-sized decode is plenty. */
private const val MARKUP_SURFACE_MAX_PX = 2048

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

    suspend fun exportEdits(
        localMedia: LocalMedia,
        edits: AttachmentImageEdits,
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

        val decodedMimeType = context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeStream(input, null, options)
            options.outMimeType
        }

        decodedMimeType.isEditableStillImageMimeType()
    }

    override suspend fun normalizedSize(localMedia: LocalMedia): IntSize? = withContext(dispatchers.io) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null in bounds mode by contract, so the sizes are the only signal.
        context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, options)
        }
        if (options.outWidth <= 0 || options.outHeight <= 0) return@withContext null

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
    }

    override suspend fun renderForMarkup(
        localMedia: LocalMedia,
        edits: AttachmentImageEdits,
    ): ImageBitmap? = withContext(dispatchers.io) {
        runCatchingExceptions {
            val normalizedBitmap = decodeNormalized(localMedia) ?: return@runCatchingExceptions null
            val framedBitmap = normalizedBitmap.transformedAndCropped(edits)
            if (framedBitmap !== normalizedBitmap) {
                normalizedBitmap.recycle()
            }
            framedBitmap.asImageBitmap()
        }.getOrNull()
    }

    override suspend fun renderOriginal(localMedia: LocalMedia): ImageBitmap? = withContext(dispatchers.io) {
        runCatchingExceptions { decodeNormalized(localMedia)?.asImageBitmap() }.getOrNull()
    }

    /** Decoded small enough to be a drawing surface, with exif orientation already applied. */
    private fun decodeNormalized(localMedia: LocalMedia): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        }
        val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (longestSide <= 0) return null

        var sampleSize = 1
        while (longestSide / (sampleSize * 2) >= MARKUP_SURFACE_MAX_PX) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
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
    ): Result<EditedLocalMedia> = withContext(dispatchers.io) {
        runCatchingExceptions {
            val sourceMimeType = localMedia.info.resolvedImageMimeType() ?: localMedia.info.mimeType
            val exportedMimeType = exportedMimeTypeFor(sourceMimeType)
            val exifOrientation = context.contentResolver.openInputStream(localMedia.uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED)
            } ?: ExifInterface.ORIENTATION_UNDEFINED

            val decodedBitmap = context.contentResolver.openInputStream(localMedia.uri)?.use { input ->
                BitmapFactory.decodeStream(input)
            } ?: error("Unable to decode image from ${localMedia.uri}")

            val normalizedBitmap = decodedBitmap.rotateToExifMetadataOrientation(exifOrientation)
            if (normalizedBitmap !== decodedBitmap) {
                decodedBitmap.recycle()
            }

            val markedBitmap = if (edits.strokes.isEmpty()) {
                normalizedBitmap
            } else {
                // The clean bitmap stays the blur source, so a blur stroke never samples pen ink —
                // which is what the on-screen canvas does too.
                val source = normalizedBitmap.asImageBitmap()
                normalizedBitmap.copy(Bitmap.Config.ARGB_8888, true).also { mutable ->
                    Canvas(mutable.asImageBitmap()).drawMarkup(edits.strokes, source)
                }
            }

            val croppedBitmap = markedBitmap.transformedAndCropped(edits)
            if (croppedBitmap !== markedBitmap) {
                markedBitmap.recycle()
            }
            if (markedBitmap !== normalizedBitmap && croppedBitmap !== normalizedBitmap) {
                normalizedBitmap.recycle()
            }

            val editedMediaDir = File(context.cacheDir, EDITED_MEDIA_DIR_NAME).apply { mkdirs() }
            val outputFile = context.createTmpFile(baseDir = editedMediaDir, extension = compressFileExtension(exportedMimeType))
            outputFile.writeBitmap(
                bitmap = croppedBitmap,
                format = compressFormat(exportedMimeType),
                quality = 90,
            )
            croppedBitmap.recycle()

            EditedLocalMedia(
                localMedia = localMedia.copy(
                    uri = Uri.fromFile(outputFile),
                    info = localMedia.info.copy(mimeType = exportedMimeType),
                ),
                file = outputFile,
            )
        }
    }
}

internal fun exportedMimeTypeFor(sourceMimeType: String?): String {
    return if (sourceMimeType == MimeTypes.Png) {
        MimeTypes.Png
    } else {
        MimeTypes.Jpeg
    }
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
    val normalizedTurns = (edits.rotationQuarterTurns % 4 + 4) % 4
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
