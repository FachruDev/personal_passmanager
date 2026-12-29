package id.fch.brankas.core

import com.nulabinc.zxcvbn.Zxcvbn
import java.security.SecureRandom

data class PasswordOptions(
    val length: Int = 20,
    val upper: Boolean = true,
    val lower: Boolean = true,
    val digits: Boolean = true,
    val symbols: Boolean = true,
    val avoidAmbiguous: Boolean = true,
)

object Generator {
    private val random = SecureRandom()
    private const val AMBIGUOUS = "Il1O0o"

    val words: List<String> by lazy {
        Generator::class.java.getResourceAsStream("/id/fch/brankas/core/words.txt")!!
            .bufferedReader().useLines { it.filter(String::isNotBlank).toList() }
    }

    fun password(options: PasswordOptions): String {
        val groups = buildList {
            if (options.upper) add("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
            if (options.lower) add("abcdefghijklmnopqrstuvwxyz")
            if (options.digits) add("0123456789")
            if (options.symbols) add("!@#$%^&*-_=+?")
        }.ifEmpty { listOf("abcdefghijklmnopqrstuvwxyz") }
            .map { group -> if (options.avoidAmbiguous) group.filter { it !in AMBIGUOUS } else group }
        val alphabet = groups.joinToString("")
        val length = options.length.coerceIn(groups.size, 128)
        // Redrawing until every group appears keeps all acceptable passwords equally likely.
        while (true) {
            val candidate = String(CharArray(length) { alphabet[random.nextInt(alphabet.length)] })
            if (groups.all { group -> candidate.any { it in group } }) return candidate
        }
    }

    fun passphrase(count: Int = 5, separator: String = "-"): String =
        List(count.coerceIn(3, 12)) { words[random.nextInt(words.size)] }.joinToString(separator)
}

object Strength {
    private val zxcvbn = Zxcvbn()

    /** The estimator only knows English words, and would take common Indonesian ones for random letters. */
    private val indonesian: List<String> by lazy {
        Strength::class.java.getResourceAsStream("/id/fch/brankas/core/kata-umum.txt")!!
            .bufferedReader().useLines { lines -> lines.flatMap { it.split(' ') }.filter(String::isNotBlank).toList() }
    }

    /** About 18 years for one RTX 4090, which tries 1,703 passwords a second at the settings of [KdfParams]. */
    private const val MASTER_GUESSES = 12.0
    const val MASTER_LENGTH = 12

    /** 0 (guessed instantly) to 4 (very hard to guess). */
    fun score(password: String): Int = if (password.isEmpty()) 0 else measure(password).score

    /** Someone with a stolen backup can guess as fast as their hardware allows, so this asks more than [score] does. */
    fun goodMaster(password: String) =
        password.length >= MASTER_LENGTH && measure(password).guessesLog10 >= MASTER_GUESSES

    private fun measure(password: String) = zxcvbn.measure(password.take(100), indonesian)
}

data class HealthReport(val weak: List<VaultItem>, val reused: List<List<VaultItem>>)

fun VaultData.health(): HealthReport {
    val logins = active.filter { it.type == ItemType.LOGIN && it.password.isNotEmpty() }
    return HealthReport(
        weak = logins.filter { Strength.score(it.password) < 3 },
        reused = logins.groupBy { it.password }.values.filter { it.size > 1 },
    )
}
