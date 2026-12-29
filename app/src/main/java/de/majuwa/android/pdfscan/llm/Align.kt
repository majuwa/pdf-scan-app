package de.majuwa.android.pdfscan.llm

private const val SAME_SCORE = 6
private const val SIMILAR_SCORE = 4

/** Enough to pair two different words that stand at the same place, too little to move a match. */
private const val OTHER_SCORE = 1

/** The same word apart from the kind of quotes and dashes, which readings choose freely. */
internal fun normalised(word: String): String =
    word
        .replace(Regex("[\u201C\u201D\u201E\u00AB\u00BB]"), "\"")
        .replace(Regex("[\u2018\u2019\u201A]"), "'")
        .replace(Regex("[\u2013\u2014\u2212]"), "-")

/** Whether two words are close enough to be taken for readings of the same printed word. */
internal fun similar(
    first: String,
    second: String,
): Boolean {
    val a = first.lowercase().filter(Char::isLetterOrDigit)
    val b = second.lowercase().filter(Char::isLetterOrDigit)
    if (a.isEmpty() || b.isEmpty()) return first == second
    return distance(a, b) * 2 <= maxOf(a.length, b.length)
}

private fun distance(
    a: String,
    b: String,
): Int {
    var previous = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val current = IntArray(b.length + 1)
        current[0] = i
        for (j in 1..b.length) {
            val change = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = minOf(change, previous[j] + 1, current[j - 1] + 1)
        }
        previous = current
    }
    return previous[b.length]
}

/** A place in two aligned word lists: the index in each, or null where one has nothing. */
internal data class Pairing(
    val first: Int?,
    val second: Int?,
)

private fun score(
    a: String?,
    b: String?,
): Int =
    when {
        a == null || b == null -> OTHER_SCORE
        normalised(a) == normalised(b) -> SAME_SCORE
        similar(a, b) -> SIMILAR_SCORE
        else -> OTHER_SCORE
    }

/** Whether the pairing connects two readings of the same word. */
internal fun anchors(
    a: String?,
    b: String?,
): Boolean = score(a, b) > OTHER_SCORE

/**
 * Aligns two word lists in their order, as a longest common subsequence does, and pairs the words
 * that remain between the common ones. Null stands for an illegible word.
 */
internal fun align(
    first: List<String?>,
    second: List<String?>,
): List<Pairing> {
    val table = Array(first.size + 1) { IntArray(second.size + 1) }
    for (i in 1..first.size) {
        for (j in 1..second.size) {
            val both = table[i - 1][j - 1] + score(first[i - 1], second[j - 1])
            table[i][j] = maxOf(both, table[i - 1][j], table[i][j - 1])
        }
    }
    val pairs = mutableListOf<Pairing>()
    var i = first.size
    var j = second.size
    while (i > 0 || j > 0) {
        val both = i > 0 && j > 0 && table[i][j] == table[i - 1][j - 1] + score(first[i - 1], second[j - 1])
        val pair =
            when {
                both -> Pairing(--i, --j)
                i > 0 && table[i][j] == table[i - 1][j] -> Pairing(--i, null)
                else -> Pairing(null, --j)
            }
        pairs.add(pair)
    }
    return pairs.asReversed()
}
