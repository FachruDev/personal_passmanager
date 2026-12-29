package id.fch.brankas.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.math.roundToInt

object Pictures {
    /** Long side of a shrunk photo: small print on a document stays readable. */
    private const val STORED = 2400
    private const val SHOWN = 2048

    /** Null when [bytes] is not a picture. Follows the rotation that a camera notes in the file. */
    fun decode(bytes: ByteArray, longSide: Int = SHOWN): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = longSide.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1) decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }
    } catch (e: Exception) {
        null
    }

    /** The picture as a smaller JPEG. This also drops the place and time that a camera adds. */
    fun shrink(bytes: ByteArray): ByteArray? {
        val picture = decode(bytes, STORED) ?: return null
        return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }
}
