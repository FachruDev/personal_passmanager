package id.fch.brankas.core

import java.net.URI
import java.net.URLDecoder
import java.nio.ByteBuffer
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Time-based one-time codes (RFC 6238), from a plain base32 secret or an otpauth:// address. */
class Totp private constructor(
    private val secret: ByteArray,
    private val algorithm: String,
    private val digits: Int,
    val period: Int,
) {
    fun code(epochSeconds: Long): String {
        val hash = Mac.getInstance(algorithm).run {
            init(SecretKeySpec(secret, algorithm))
            doFinal(ByteBuffer.allocate(8).putLong(epochSeconds / period).array())
        }
        val offset = hash.last().toInt() and 0xf
        val number = ByteBuffer.wrap(hash, offset, 4).int and 0x7fffffff
        var modulus = 1
        repeat(digits) { modulus *= 10 }
        return (number % modulus).toString().padStart(digits, '0')
    }

    fun secondsLeft(epochSeconds: Long): Int = period - (epochSeconds % period).toInt()

    companion object {
        /** Returns null when [text] is not a usable secret. */
        fun parse(text: String): Totp? = runCatching {
            val input = text.trim()
            if (!input.startsWith("otpauth://", ignoreCase = true)) {
                return Totp(base32(input), "HmacSHA1", 6, 30)
            }
            val uri = URI(input.replace(" ", "%20"))
            require(uri.host.equals("totp", ignoreCase = true))
            val query = uri.rawQuery.split('&').associate {
                it.substringBefore('=').lowercase() to URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
            }
            val algorithm = when (query["algorithm"]?.uppercase()?.replace("-", "") ?: "SHA1") {
                "SHA1" -> "HmacSHA1"
                "SHA256" -> "HmacSHA256"
                "SHA512" -> "HmacSHA512"
                else -> return null
            }
            val digits = query["digits"]?.toInt() ?: 6
            val period = query["period"]?.toInt() ?: 30
            require(digits in 6..8 && period in 1..300)
            Totp(base32(query.getValue("secret")), algorithm, digits, period)
        }.getOrNull()

        private fun base32(text: String): ByteArray {
            val clean = text.uppercase().filter { it != ' ' && it != '-' && it != '=' }
            require(clean.length >= 8)
            val out = ByteBuffer.allocate(clean.length * 5 / 8)
            var bits = 0
            var count = 0
            for (char in clean) {
                val value = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567".indexOf(char)
                require(value >= 0)
                bits = ((bits shl 5) or value) and 0xfff
                count += 5
                if (count >= 8) {
                    count -= 8
                    out.put((bits shr count).toByte())
                }
            }
            return out.array()
        }
    }
}
