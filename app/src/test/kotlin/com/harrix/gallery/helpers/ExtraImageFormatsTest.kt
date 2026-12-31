package com.harrix.gallery.helpers

import android.content.Context
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ExtraImageFormatsTest {

    @Test
    fun detectsIcoJpegVariantsAndTiffAsImages() {
        assertTrue("app.ico".isHarrixImage())
        assertTrue("cursor.cur".isHarrixImage())
        assertTrue("photo.jfif".isHarrixImage())
        assertTrue("photo.JPE".isHarrixImage())
        assertTrue("scan.tif".isHarrixImage())
        assertTrue("scan.TIFF".isHarrixImage())
        assertTrue("app.ico".isHarrixMediaFile())
        assertTrue("photo.jpg".isHarrixImage())
        assertFalse("clip.mp4".isHarrixImage())
        assertFalse("notes.txt".isHarrixMediaFile())
    }

    @Test
    fun decodes32BitIcoWithCorrectTopRow() {
        val context: Context = RuntimeEnvironment.getApplication()
        val icoFile = File(context.cacheDir, "test-icon.ico")
        icoFile.writeBytes(buildIco(rows = arrayOf(
            intArrayOf(Color.RED, Color.GREEN),
            intArrayOf(Color.BLUE, Color.WHITE),
        )))
        try {
            val size = IcoDecoder.readSize(context, icoFile.absolutePath)
            assertNotNull(size)
            assertEquals(2, size!!.x)
            assertEquals(2, size.y)

            val bitmap = IcoDecoder.decode(context, icoFile.absolutePath)
            assertNotNull(bitmap)
            assertEquals(2, bitmap!!.width)
            assertEquals(2, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(0, 0))
            assertEquals(Color.GREEN, bitmap.getPixel(1, 0))
            assertEquals(Color.BLUE, bitmap.getPixel(0, 1))
            assertEquals(Color.WHITE, bitmap.getPixel(1, 1))
        } finally {
            icoFile.delete()
        }
    }

    @Test
    fun decodesUncompressedRgbTiff() {
        val context: Context = RuntimeEnvironment.getApplication()
        val tiffFile = File(context.cacheDir, "test-image.tiff")
        tiffFile.writeBytes(buildRgbTiff())
        try {
            val size = TiffDecoder.readSize(context, tiffFile.absolutePath)
            assertNotNull(size)
            assertEquals(2, size!!.x)
            assertEquals(2, size.y)

            val bitmap = TiffDecoder.decode(context, tiffFile.absolutePath)
            assertNotNull(bitmap)
            assertEquals(2, bitmap!!.width)
            assertEquals(2, bitmap.height)
            assertEquals(Color.RED, bitmap.getPixel(0, 0))
            assertEquals(Color.GREEN, bitmap.getPixel(1, 0))
            assertEquals(Color.BLUE, bitmap.getPixel(0, 1))
            assertEquals(Color.WHITE, bitmap.getPixel(1, 1))
        } finally {
            tiffFile.delete()
        }
    }

    private fun buildRgbTiff(): ByteArray {
        val entries = 11
        val ifdOffset = 8
        val bitsOffset = ifdOffset + 2 + entries * 12 + 4
        val pixelsOffset = bitsOffset + 6
        val out = ByteArrayOutputStream()
        out.write('I'.code)
        out.write('I'.code)
        out.writeLeShort(42)
        out.writeLeInt(ifdOffset)
        out.writeLeShort(entries)
        fun entry(tag: Int, type: Int, count: Int, value: Int) {
            out.writeLeShort(tag)
            out.writeLeShort(type)
            out.writeLeInt(count)
            if (type == 3 && count == 1) {
                out.writeLeShort(value)
                out.writeLeShort(0)
            } else {
                out.writeLeInt(value)
            }
        }
        entry(256, 4, 1, 2)
        entry(257, 4, 1, 2)
        entry(258, 3, 3, bitsOffset)
        entry(259, 3, 1, 1)
        entry(262, 3, 1, 2)
        entry(273, 4, 1, pixelsOffset)
        entry(274, 3, 1, 1)
        entry(277, 3, 1, 3)
        entry(278, 4, 1, 2)
        entry(279, 4, 1, 12)
        entry(284, 3, 1, 1)
        out.writeLeInt(0)
        out.writeLeShort(8)
        out.writeLeShort(8)
        out.writeLeShort(8)
        listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE).forEach { color ->
            out.write(Color.red(color))
            out.write(Color.green(color))
            out.write(Color.blue(color))
        }
        return out.toByteArray()
    }

    private fun buildIco(rows: Array<IntArray>): ByteArray {
        val width = rows[0].size
        val height = rows.size
        val xorSize = width * height * 4
        val andStride = ((width + 31) / 32) * 4
        val andSize = andStride * height
        val dib = ByteArrayOutputStream()
        dib.writeLeInt(40)
        dib.writeLeInt(width)
        dib.writeLeInt(height * 2)
        dib.writeLeShort(1)
        dib.writeLeShort(32)
        dib.writeLeInt(0)
        dib.writeLeInt(xorSize + andSize)
        dib.writeLeInt(0)
        dib.writeLeInt(0)
        dib.writeLeInt(0)
        dib.writeLeInt(0)
        for (y in height - 1 downTo 0) {
            for (x in 0 until width) {
                val color = rows[y][x]
                dib.write(Color.blue(color))
                dib.write(Color.green(color))
                dib.write(Color.red(color))
                dib.write(Color.alpha(color))
            }
        }
        repeat(andSize) { dib.write(0) }
        val dibBytes = dib.toByteArray()
        val header = ByteArrayOutputStream()
        header.writeLeShort(0)
        header.writeLeShort(1)
        header.writeLeShort(1)
        header.write(width)
        header.write(height)
        header.write(0)
        header.write(0)
        header.writeLeShort(1)
        header.writeLeShort(32)
        header.writeLeInt(dibBytes.size)
        header.writeLeInt(22)
        header.write(dibBytes)
        return header.toByteArray()
    }

    private fun ByteArrayOutputStream.writeLeShort(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeLeInt(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
        write((value shr 16) and 0xFF)
        write((value shr 24) and 0xFF)
    }
}
