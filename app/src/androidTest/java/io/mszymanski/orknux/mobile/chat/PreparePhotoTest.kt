package io.mszymanski.orknux.mobile.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PreparePhotoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Wider than tall, with its left half red, as a phone held upright records it before turning it in EXIF. */
    private fun photo(width: Int, height: Int, orientation: Int): File {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
        }
        val file = File.createTempFile("photo", ".jpg", context.cacheDir)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "52/1,13/1,0/1")
            saveAttributes()
        }
        return file
    }

    @Test
    fun aTurnedPhotoComesOutUprightWithoutItsExif() {
        val file = photo(400, 200, ExifInterface.ORIENTATION_ROTATE_90)
        preparePhoto(file)
        val result = BitmapFactory.decodeFile(file.path)
        assertEquals(200, result.width)
        assertEquals(400, result.height)
        // Turned a quarter clockwise, what was on the left is now on top.
        assertTrue(Color.red(result.getPixel(100, 50)) > 200)
        assertTrue(Color.blue(result.getPixel(100, 350)) > 200)
        val exif = ExifInterface(file.path)
        assertNull(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE))
        assertEquals(
            ExifInterface.ORIENTATION_UNDEFINED,
            exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED),
        )
    }

    @Test
    fun aLargePhotoIsBroughtDownToTheLongestSide() {
        val file = photo(4000, 3000, ExifInterface.ORIENTATION_NORMAL)
        preparePhoto(file)
        val result = BitmapFactory.decodeFile(file.path)
        assertEquals(2048, result.width)
        assertEquals(1536, result.height)
    }
}
