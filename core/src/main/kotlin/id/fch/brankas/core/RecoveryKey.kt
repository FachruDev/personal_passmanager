package id.fch.brankas.core

import java.security.MessageDigest

/**
 * Opens the vault when the master password is forgotten.
 *
 * The key is 120 random bits, never shown whole. It is split into three parts with Shamir's secret
 * sharing over GF(256): any two parts rebuild it, and one part alone reveals nothing.
 *
 * Each part is text such as "2-ABCD-EFGH-...": the part number, then base32 of set id, share and
 * checksum. The set id tells parts of an old, replaced key from the current ones.
 */
object RecoveryKey {
    internal const val SECRET = 15
    private const val SET = 2
    private const val CHECK = 3
    private const val TEXT = (SET + SECRET + CHECK) * 8 / 5
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** [position] is 1 for the first part typed and 2 for the second. */
    class InvalidPart(val position: Int) : Exception("Part $position is mistyped")
    class PartsDoNotMatch : Exception("The parts do not belong together")

    fun generate(): ByteArray = VaultCrypto.randomBytes(SECRET)

    fun split(secret: ByteArray): List<String> {
        require(secret.size == SECRET)
        val slope = VaultCrypto.randomBytes(SECRET)
        val set = VaultCrypto.randomBytes(SET)
        return (1..3).map { x ->
            val share = ByteArray(SECRET) { (secret[it].toInt() xor multiply(slope[it].toInt() and 0xff, x)).toByte() }
            val body = set + share
            "$x-" + encode(body + checksum(x, body)).chunked(4).joinToString("-")
        }
    }

    fun combine(first: String, second: String): ByteArray {
        val (x1, a) = parse(first) ?: throw InvalidPart(1)
        val (x2, b) = parse(second) ?: throw InvalidPart(2)
        if (x1 == x2 || !a.copyOf(SET).contentEquals(b.copyOf(SET))) throw PartsDoNotMatch()
        // Lagrange interpolation at x = 0. Subtraction in GF(256) is xor.
        val inverse = (1..255).first { multiply(x1 xor x2, it) == 1 }
        val weightA = multiply(x2, inverse)
        val weightB = multiply(x1, inverse)
        return ByteArray(SECRET) {
            val left = multiply(a[SET + it].toInt() and 0xff, weightA)
            val right = multiply(b[SET + it].toInt() and 0xff, weightB)
            (left xor right).toByte()
        }
    }

    fun isValidPart(text: String): Boolean = parse(text) != null

    private fun parse(text: String): Pair<Int, ByteArray>? {
        val clean = text.uppercase().filter { it in ALPHABET || it in "01" }
        val x = clean.firstOrNull()?.digitToIntOrNull()?.takeIf { it in 1..3 } ?: return null
        val code = clean.drop(1)
        if (code.length != TEXT || code.any { it !in ALPHABET }) return null
        val bytes = code.toList().joinToString("") { ALPHABET.indexOf(it).toString(2).padStart(5, '0') }
            .chunked(8).map { it.toInt(2).toByte() }.toByteArray()
        val body = bytes.copyOf(SET + SECRET)
        return if (checksum(x, body).contentEquals(bytes.copyOfRange(SET + SECRET, bytes.size))) x to body else null
    }

    private fun checksum(x: Int, body: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(byteArrayOf(x.toByte()) + body).copyOf(CHECK)

    private fun encode(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and 0xff).toString(2).padStart(8, '0') }
            .chunked(5).joinToString("") { ALPHABET[it.toInt(2)].toString() }

    private fun multiply(left: Int, right: Int): Int {
        var a = left
        var b = right
        var product = 0
        repeat(8) {
            if (b and 1 != 0) product = product xor a
            a = (a shl 1) xor (if (a and 0x80 != 0) 0x11b else 0)
            b = b shr 1
        }
        return product
    }
}
