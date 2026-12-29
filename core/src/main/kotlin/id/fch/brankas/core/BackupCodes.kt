package id.fch.brankas.core

/** Finds the codes in the files that services offer for download, and in text copied from their pages. */
object BackupCodes {
    private val bullet = Regex("^\\s*(?:\\d{1,2}[.)]\\s+|[-*•]\\s+|\\[[ xX]?]\\s*)")
    private val gap = Regex("\\s{2,}|\\t|[,;|]")
    private val numbered = Regex("(?<=\\s)\\d{1,2}[.)]\\s+")
    private val code = Regex("[A-Za-z0-9]{3,}(?:-[A-Za-z0-9]{2,})*|\\d{3,5}(?: \\d{3,5})+")

    /**
     * The codes in [text], or nothing when it holds none. Codes of one service look alike, so the
     * most common shape wins and dates, names and explanations around them are left out.
     */
    fun find(text: String): List<String> {
        // A clean list is taken as it is, whatever the shapes in it.
        val plain = lines(text.removePrefix("\uFEFF"))
        if (plain.isNotEmpty() && plain.all(code::matches) && plain.count { it.looksRandom() } * 2 >= plain.size) return plain
        val pieces = text.removePrefix("\uFEFF").lines()
            .flatMap { it.replace(bullet, "").replace(numbered, "  ").split(gap) }
            // Several codes can share a line with single spaces. Only digits come in groups like "1234 5678".
            .flatMap { piece ->
                val words = piece.trim().split(' ')
                if (code.matches(piece.trim()) || words.size < 2 || !words.all { it.looksRandom() }) listOf(piece.trim()) else words
            }
            .filter(code::matches)
        val best = pieces.groupBy { it.shape() }.values
            .filter { group -> group.count { it.looksRandom() } * 2 >= group.size && group[0].count(Char::isLetterOrDigit) in 6..64 }
            .maxByOrNull { it.size } ?: return emptyList()
        return best.distinct()
    }

    /** What the person left in the text field: one code per line. */
    fun lines(text: String): List<String> = text.lines().map(String::trim).filter(String::isNotEmpty).distinct()

    private fun String.shape() = split('-', ' ').map { it.length }

    private fun String.looksRandom() = any(Char::isDigit) || ('-' in this && this == uppercase())
}

/** Replaces the codes of an item. Codes that were already there keep their mark as used. */
fun VaultItem.withCodes(codes: List<String>): VaultItem {
    val known = backupCodes.associateBy { it.code }
    return copy(backupCodes = codes.map { known[it] ?: BackupCode(it) })
}
