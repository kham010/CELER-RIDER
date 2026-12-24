package com.example.onboarding

import android.graphics.Bitmap
import android.media.ExifInterface
import com.example.util.DocumentImageProcessor
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DocumentImageProcessorTest {

    @Test
    fun `calculateScaledDimensions caps longest edge at 1600 without upscaling`() {
        assertEquals(1600 to 800, DocumentImageProcessor.calculateScaledDimensions(4000, 2000))
        assertEquals(800 to 1600, DocumentImageProcessor.calculateScaledDimensions(2000, 4000))
        assertEquals(800 to 600, DocumentImageProcessor.calculateScaledDimensions(800, 600))
        assertEquals(1600 to 1600, DocumentImageProcessor.calculateScaledDimensions(1600, 1600))
    }

    @Test
    fun `exifOrientationTransform maps rotations and flips accurately`() {
        assertEquals(90f to false, DocumentImageProcessor.exifOrientationTransform(ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(180f to false, DocumentImageProcessor.exifOrientationTransform(ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(270f to false, DocumentImageProcessor.exifOrientationTransform(ExifInterface.ORIENTATION_ROTATE_270))
        assertEquals(0f to true, DocumentImageProcessor.exifOrientationTransform(ExifInterface.ORIENTATION_FLIP_HORIZONTAL))
        assertEquals(0f to false, DocumentImageProcessor.exifOrientationTransform(ExifInterface.ORIENTATION_NORMAL))
    }

    @Test
    fun `isWithinSizeLimit rejects empty and over-5MB payloads`() {
        assertFalse(DocumentImageProcessor.isWithinSizeLimit(0))
        assertTrue(DocumentImageProcessor.isWithinSizeLimit(1024))
        assertTrue(DocumentImageProcessor.isWithinSizeLimit(DocumentImageProcessor.MAX_FILE_SIZE_BYTES))
        assertFalse(DocumentImageProcessor.isWithinSizeLimit(DocumentImageProcessor.MAX_FILE_SIZE_BYTES + 1))
    }

    @Test
    fun `processImageBytes outputs JPEG and downscales oversized bitmap`() {
        val source = Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888)
        val rawPng = ByteArrayOutputStream().use { out ->
            source.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        source.recycle()

        val result = DocumentImageProcessor.processImageBytes(rawPng)
        assertTrue(result is DocumentImageProcessor.ImageProcessResult.Success)
        val ok = result as DocumentImageProcessor.ImageProcessResult.Success
        assertEquals("image/jpeg", ok.mimeType)
        assertTrue(ok.width <= 1600 && ok.height <= 1600)
        // JPEG magic bytes FF D8 FF
        assertTrue(ok.bytes.size > 3)
        assertEquals(0xFF.toByte(), ok.bytes[0])
        assertEquals(0xD8.toByte(), ok.bytes[1])
        assertEquals(0xFF.toByte(), ok.bytes[2])
    }

    @Test
    fun `processImageBytes rejects processed file larger than maxBytes`() {
        val source = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val rawPng = ByteArrayOutputStream().use { out ->
            source.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        source.recycle()

        val result = DocumentImageProcessor.processImageBytes(rawPng, maxBytes = 10)
        assertTrue(result is DocumentImageProcessor.ImageProcessResult.FileTooLarge)
    }

    @Test
    fun `processImageBytes rejects invalid garbage bytes`() {
        val result = DocumentImageProcessor.processImageBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(result is DocumentImageProcessor.ImageProcessResult.InvalidImage)
    }
}
