/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2023-2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.mediaupload.impl

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import io.element.android.libraries.androidutils.file.OutgoingFiles
import io.element.android.libraries.core.mimetype.MimeTypes
import io.element.android.libraries.matrix.api.media.AudioInfo
import io.element.android.libraries.matrix.api.media.FileInfo
import io.element.android.libraries.matrix.api.media.ImageInfo
import io.element.android.libraries.matrix.api.media.ThumbnailInfo
import io.element.android.libraries.matrix.api.media.VideoInfo
import io.element.android.libraries.mediaupload.api.MediaOptimizationConfig
import io.element.android.libraries.mediaupload.api.MediaPreProcessor
import io.element.android.libraries.mediaupload.api.MediaUploadInfo
import io.element.android.libraries.preferences.api.store.VideoCompressionPreset
import io.element.android.services.toolbox.test.sdk.FakeBuildVersionSdkIntProvider
import io.element.android.tests.testutils.robolectric.RobolectricTest
import io.element.android.tests.testutils.testCoroutineDispatchers
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Ignore
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.time.Duration

class AndroidMediaPreProcessorTest : RobolectricTest() {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `orientedImageDimensions swaps width and height for 90 degree exif orientation`() {
        val (width, height) = orientedImageDimensions(
            rawWidth = 4032,
            rawHeight = 2268,
            orientation = ExifInterface.ORIENTATION_ROTATE_90,
        )

        assertThat(width).isEqualTo(2268)
        assertThat(height).isEqualTo(4032)
    }

    @Test
    fun `orientedImageDimensions keeps width and height for upright exif orientation`() {
        val (width, height) = orientedImageDimensions(
            rawWidth = 4032,
            rawHeight = 2268,
            orientation = ExifInterface.ORIENTATION_NORMAL,
        )

        assertThat(width).isEqualTo(4032)
        assertThat(height).isEqualTo(2268)
    }

    @Test
    fun `test processing an image shared with a wildcard mime type`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageJpeg,
            mimeType = MimeTypes.Images,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.imageInfo.mimetype).isEqualTo(MimeTypes.Jpeg)
    }

    private suspend fun TestScope.process(
        asset: Asset,
        mediaOptimizationConfig: MediaOptimizationConfig,
        sdkIntVersion: Int = Build.VERSION_CODES.P,
        mimeType: String = asset.mimeType,
    ): MediaUploadInfo {
        val context = InstrumentationRegistry.getInstrumentation().context
        val sut = createAndroidMediaPreProcessor(
            context = context,
            sdkIntVersion = sdkIntVersion,
        )
        val file = getFileFromAssets(context, asset.filename)
        val result = sut.process(
            uri = file.toUri(),
            mimeType = mimeType,
            into = OutgoingFiles(temporaryFolder.root).newDirectory(),
            mediaOptimizationConfig = mediaOptimizationConfig,
        )
        val data = result.getOrThrow()
        assertThat(data.file.path).endsWith(asset.filename)
        return data
    }

    @Test
    fun `a png shared with a wildcard mime type is still encoded as a png`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImagePng,
            mimeType = MimeTypes.Images,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
            sdkIntVersion = Build.VERSION_CODES.Q,
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.imageInfo.mimetype).isEqualTo(MimeTypes.Png)
    }

    @Test
    fun `a gif shared with a wildcard mime type is recognised and left uncompressed`() = runTest {
        val mediaUploadInfo = process(
            asset = assetAnimatedGif,
            mimeType = MimeTypes.Images,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
            sdkIntVersion = Build.VERSION_CODES.Q,
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.imageInfo.mimetype).isEqualTo(MimeTypes.Gif)
        assertThat(info.imageInfo.size).isEqualTo(assetAnimatedGif.size)
    }

    @Test
    fun `a file that is not an image falls back to the default subtype of the wildcard it was shared with`() = runTest {
        val mediaUploadInfo = process(
            asset = assetText,
            mimeType = MimeTypes.Images,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = false,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
            sdkIntVersion = Build.VERSION_CODES.Q,
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.imageInfo.mimetype).isEqualTo(MimeTypes.Jpeg)
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing png`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImagePng,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetImagePng.height,
                width = assetImagePng.width,
                mimetype = assetImagePng.mimeType,
                size = 2_026_433,
                ThumbnailInfo(height = 25, width = 25, mimetype = MimeTypes.Png, size = 91),
                thumbnailSource = null,
                blurhash = "K00000fQfQfQfQfQfQfQfQ"
            )
        )
    }

    @Test
    fun `test processing png api Q`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImagePng,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
            sdkIntVersion = Build.VERSION_CODES.Q,
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetImagePng.height,
                width = assetImagePng.width,
                mimetype = assetImagePng.mimeType,
                size = 2_026_433,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
            )
        )
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing png no compression`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImagePng,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = false,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetImagePng.height,
                width = assetImagePng.width,
                mimetype = assetImagePng.mimeType,
                size = assetImagePng.size,
                thumbnailInfo = ThumbnailInfo(height = 25, width = 25, mimetype = MimeTypes.Png, size = 91),
                thumbnailSource = null,
                blurhash = "K00000fQfQfQfQfQfQfQfQ",
            )
        )
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing png and delete`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImagePng,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = false,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetImagePng.height,
                width = assetImagePng.width,
                mimetype = assetImagePng.mimeType,
                size = assetImagePng.size,
                thumbnailInfo = ThumbnailInfo(height = 25, width = 25, mimetype = MimeTypes.Png, size = 91),
                thumbnailSource = null,
                blurhash = "K00000fQfQfQfQfQfQfQfQ",
            )
        )
        // Does not work
        // assertThat(file.exists()).isFalse()
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing jpeg`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageJpeg,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = 1958,
                width = 6012,
                mimetype = MimeTypes.Jpeg,
                size = 682_492,
                ThumbnailInfo(height = 244, width = 751, mimetype = MimeTypes.Jpeg, size = 7_178),
                thumbnailSource = null,
                blurhash = "K07gBzX=j_D4xZjoaSe,s:"
            )
        )
    }

    @Test
    fun `test processing jpeg api Q`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageJpeg,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
            sdkIntVersion = Build.VERSION_CODES.Q,
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = 1_958,
                width = 6_012,
                mimetype = MimeTypes.Jpeg,
                size = 682_492,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
            )
        )
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing jpeg no compression`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageJpeg,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = false,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetImageJpeg.height,
                width = assetImageJpeg.width,
                mimetype = assetImageJpeg.mimeType,
                size = assetImageJpeg.size,
                thumbnailInfo = ThumbnailInfo(height = 6, width = 6, mimetype = MimeTypes.Jpeg, size = 631),
                thumbnailSource = null,
                blurhash = "K00000fQfQfQfQfQfQfQfQ",
            )
        )
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing jpeg and delete`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageJpeg,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = false,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetImageJpeg.height,
                width = assetImageJpeg.width,
                mimetype = assetImageJpeg.mimeType,
                size = assetImageJpeg.size,
                thumbnailInfo = ThumbnailInfo(height = 6, width = 6, mimetype = MimeTypes.Jpeg, size = 631),
                thumbnailSource = null,
                blurhash = "K00000fQfQfQfQfQfQfQfQ",
            )
        )
        // Does not work
        // assertThat(file.exists()).isFalse()
    }

    @Test
    @Ignore("Ignore now that min API for enterprise is 33")
    fun `test processing gif`() = runTest {
        val mediaUploadInfo = process(
            asset = assetAnimatedGif,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                height = assetAnimatedGif.height,
                width = assetAnimatedGif.width,
                mimetype = assetAnimatedGif.mimeType,
                size = assetAnimatedGif.size,
                thumbnailInfo = ThumbnailInfo(height = 50, width = 50, mimetype = MimeTypes.Jpeg, size = 691),
                thumbnailSource = null,
                blurhash = "K00000fQfQfQfQfQfQfQfQ",
            )
        )
    }

    @Test
    fun `test processing file`() = runTest {
        val mediaUploadInfo = process(
            asset = assetText,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.AnyFile
        assertThat(info.fileInfo).isEqualTo(
            FileInfo(
                mimetype = assetText.mimeType,
                size = assetText.size,
                thumbnailInfo = null,
                thumbnailSource = null,
            )
        )
    }

    @Ignore("Compressing video is not working with Robolectric")
    @Test
    fun `test processing video`() = runTest {
        val mediaUploadInfo = process(
            asset = assetVideo,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Video
        assertThat(info.thumbnailFile).isNotNull()
        assertThat(info.videoInfo).isEqualTo(
            VideoInfo(
                // Not available with Robolectric?
                duration = Duration.ZERO,
                height = 1_178,
                width = 1_818,
                mimetype = MimeTypes.Mp4,
                size = 114_867,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
            )
        )
    }

    @Ignore("Compressing video is not working with Robolectric")
    @Test
    fun `test processing video no compression`() = runTest {
        val mediaUploadInfo = process(
            asset = assetVideo,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.HIGH,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Video
        // Computing thumbnailFile is failing with Robolectric
        assertThat(info.thumbnailFile).isNull()
        assertThat(info.videoInfo).isEqualTo(
            VideoInfo(
                // Not available with Robolectric?
                duration = Duration.ZERO,
                // Not available with Robolectric?
                height = 0,
                // Not available with Robolectric?
                width = 0,
                mimetype = MimeTypes.Mp4,
                size = 1_673_712,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
            )
        )
    }

    @Test
    fun `test processing svg`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageSvg,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                width = 800,
                height = 600,
                mimetype = MimeTypes.Svg,
                size = 210,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
            )
        )
        assertThat(info.thumbnailFile).isNull()
    }

    @Test
    fun `test processing svg without compression`() = runTest {
        val mediaUploadInfo = process(
            asset = assetImageSvg,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = false,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Image
        assertThat(info.imageInfo).isEqualTo(
            ImageInfo(
                width = 800,
                height = 600,
                mimetype = MimeTypes.Svg,
                size = 210,
                thumbnailInfo = null,
                thumbnailSource = null,
                blurhash = null,
            )
        )
        assertThat(info.thumbnailFile).isNull()
    }

    @Test
    fun `test processing audio`() = runTest {
        val mediaUploadInfo = process(
            asset = assetAudio,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        val info = mediaUploadInfo as MediaUploadInfo.Audio
        assertThat(info.audioInfo).isEqualTo(
            AudioInfo(
                // Not available with Robolectric?
                duration = Duration.ZERO,
                size = 52_079,
                mimetype = MimeTypes.Mp3,
            )
        )
    }

    @Test
    fun `test file which does not exist`() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().context
        val sut = createAndroidMediaPreProcessor(context)
        val file = File(context.cacheDir, "not found.txt")
        val result = sut.process(
            uri = file.toUri(),
            mimeType = MimeTypes.PlainText,
            into = OutgoingFiles(temporaryFolder.root).newDirectory(),
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        assertThat(result.isFailure).isTrue()
        val failure = result.exceptionOrNull()
        assertThat(failure).isInstanceOf(MediaPreProcessor.Failure::class.java)
        assertThat(failure?.cause).isInstanceOf(FileNotFoundException::class.java)
    }

    @Test
    fun `an image whose source has no name is sent with a readable name`() = runTest {
        val result = processWithoutSourceName(
            asset = assetImagePng,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        assertThat(result).isInstanceOf(MediaUploadInfo.Image::class.java)
        assertThat(result.file.name).isEqualTo("image.png")
    }

    @Test
    fun `a file whose source has no name is sent with a readable name`() = runTest {
        val result = processWithoutSourceName(
            asset = assetText,
            mediaOptimizationConfig = MediaOptimizationConfig(
                compressImages = true,
                videoCompressionPreset = VideoCompressionPreset.STANDARD,
            ),
        )
        assertThat(result).isInstanceOf(MediaUploadInfo.AnyFile::class.java)
        assertThat(result.file.name).isAnyOf("file", "file.txt")
    }

    @Test
    fun `two files with the same name processed into the same directory do not overwrite each other`() = runTest {
        val context = InstrumentationRegistry.getInstrumentation().context
        val sut = createAndroidMediaPreProcessor(context)
        val file = getFileFromAssets(context, assetText.filename)
        val into = OutgoingFiles(temporaryFolder.root).newDirectory()
        val config = MediaOptimizationConfig(compressImages = true, videoCompressionPreset = VideoCompressionPreset.STANDARD)
        val first = sut.process(uri = file.toUri(), mimeType = assetText.mimeType, into = into, mediaOptimizationConfig = config).getOrThrow()
        val second = sut.process(uri = file.toUri(), mimeType = assetText.mimeType, into = into, mediaOptimizationConfig = config).getOrThrow()
        assertThat(first.file.name).isEqualTo(assetText.filename)
        assertThat(second.file.name).isEqualTo(assetText.filename)
        assertThat(first.file).isNotEqualTo(second.file)
        assertThat(first.file.isFile).isTrue()
        assertThat(second.file.isFile).isTrue()
    }

    /**
     * Processes [asset] from a content uri whose provider reports no display name, as some providers do.
     */
    private suspend fun TestScope.processWithoutSourceName(
        asset: Asset,
        mediaOptimizationConfig: MediaOptimizationConfig,
    ): MediaUploadInfo {
        val context = InstrumentationRegistry.getInstrumentation().context
        val file = getFileFromAssets(context, asset.filename)
        val provider = NamelessContentProvider(file).apply {
            attachInfo(context, ProviderInfo().apply { authority = NAMELESS_AUTHORITY })
        }
        ShadowContentResolver.registerProviderInternal(NAMELESS_AUTHORITY, provider)
        val sut = createAndroidMediaPreProcessor(context)
        return sut.process(
            uri = Uri.parse("content://$NAMELESS_AUTHORITY/media"),
            mimeType = asset.mimeType,
            into = OutgoingFiles(temporaryFolder.root).newDirectory(),
            mediaOptimizationConfig = mediaOptimizationConfig,
        ).getOrThrow()
    }

    private fun TestScope.createAndroidMediaPreProcessor(
        context: Context,
        sdkIntVersion: Int = Build.VERSION_CODES.P,
    ) = AndroidMediaPreProcessor(
        context = context,
        thumbnailFactory = ThumbnailFactory(context, FakeBuildVersionSdkIntProvider(sdkIntVersion)),
        imageCompressor = ImageCompressor(testCoroutineDispatchers()),
        videoCompressor = VideoCompressor(context),
        coroutineDispatchers = testCoroutineDispatchers(),
    )

    @Throws(IOException::class)
    private fun getFileFromAssets(context: Context, fileName: String): File = File(context.cacheDir, fileName)
        .also {
            if (!it.exists()) {
                it.outputStream().use { cache ->
                    context.assets.open(fileName).use { inputStream ->
                        inputStream.copyTo(cache)
                    }
                }
            }
        }
}

private const val NAMELESS_AUTHORITY = "io.element.android.test.nameless"

/** Serves [file] for any uri, but answers no query, so the name of the content is unknown. */
private class NamelessContentProvider(private val file: File) : ContentProvider() {
    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
