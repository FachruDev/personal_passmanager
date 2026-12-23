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

    /** 0 (guessed instantly) to 4 (very hard to guess). */
    fun score(password: String): Int =
        if (password.isEmpty()) 0 else zxcvbn.measure(password.take(100)).score

    fun goodMaster(password: String) = password.length >= 12 && score(password) >= 3
}

data class HealthReport(val weak: List<VaultItem>, val reused: List<List<VaultItem>>)

fun VaultData.health(): HealthReport {
    val logins = active.filter { it.type == ItemType.LOGIN && it.password.isNotEmpty() }
    return HealthReport(
        weak = logins.filter { Strength.score(it.password) < 3 },
        reused = logins.groupBy { it.password }.values.filter { it.size > 1 },
    )
}
