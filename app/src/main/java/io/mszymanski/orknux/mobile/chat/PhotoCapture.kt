package io.mszymanski.orknux.mobile.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private const val LONGEST_SIDE = 2048
private const val JPEG_QUALITY = 85

/** Where the camera app writes a photo: this app holds no camera permission, so it is only lent this address. */
fun newPhotoFile(context: Context): File {
    val folder = File(context.cacheDir, "attachments/camera").apply { mkdirs() }
    val taken = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
    return File(folder, "photo-$taken.jpg")
}

fun photoUri(context: Context, file: File): Uri =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)

/**
 * Rewrites a photo the way it should travel: upright, no larger than a model can
 * use, and without its EXIF block.
 *
 * Upright in the pixels, because a camera usually records the turn only in EXIF and
 * not everything between here and the model reads it. Dropping EXIF also keeps where
 * the photo was taken on the phone.
 */
fun preparePhoto(file: File) {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = decodeSampleSize(maxOf(bounds.outWidth, bounds.outHeight), LONGEST_SIDE)
    }
    val decoded = BitmapFactory.decodeFile(file.path, options) ?: error("That photo could not be read.")
    val matrix = uprightMatrix(ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL))
    val scale = minOf(1f, LONGEST_SIDE.toFloat() / maxOf(decoded.width, decoded.height))
    matrix.postScale(scale, scale)
    val finished = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    file.outputStream().use { finished.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    if (finished !== decoded) finished.recycle()
    decoded.recycle()
}

/** The largest power of two that still decodes to at least [wanted] pixels, sparing the memory of a full-size photo. */
fun decodeSampleSize(longestSide: Int, wanted: Int): Int {
    var size = 1
    while (longestSide / (size * 2) >= wanted) size *= 2
    return size
}

private fun uprightMatrix(orientation: Int) = Matrix().apply {
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
    }
}
