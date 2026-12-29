package com.mtgscanner.app.scan

import com.mtgscanner.app.data.Printing

/**
 * [sure] is false when other versions fit what was read just as well. [clear] asks for more: nothing else comes close, so
 * reading the card any longer won't change it.
 */
data class PickedPrinting(val printing: Printing, val sure: Boolean, val clear: Boolean)

/**
 * Finds the version of a card that best fits the small print along its bottom edge.
 *
 * The set code and collector number settle it on newer cards. Older cards have neither, but
 * do have the artist and a copyright year. Every clue counts, so one misread doesn't decide it.
 *
 * @param info the bottom lines as read, in capitals
 * @param expectedSet set of the box being opened, if any
 * @param fallbackId version to use when several fit equally well
 */
fun pickPrinting(printings: List<Printing>, info: List<String>, expectedSet: String?, fallbackId: String?): PickedPrinting? {
    if (printings.isEmpty()) return null
    val codes = info.flatMap { it.split(NOT_WORD) }.filter { it.length in 3..8 }.map(::lookalikes).toSet()
    val numbers = collectorNumbers(info)
    val years = info.flatMap { line -> YEAR.findAll(line).map { it.value.toInt() } }
    val year = years.maxOrNull()
    val lines = info.map(::normaliseName)

    fun score(p: Printing): Int {
        var score = 0
        val set = lookalikes(p.card.setCode)
        if (codes.any { it == set || (it.startsWith(set) && it.removePrefix(set) in LANGUAGES) }) score += 4
        if (p.card.setCode.equals(expectedSet, ignoreCase = true)) score += 2
        val number = p.card.collectorNumber
        if (number in numbers) score += 3
        // Promos add a letter that isn't printed on the card.
        else if (number.dropLastWhile { !it.isDigit() } in numbers) score += 2
        if (year != null && p.year != null) score += when (p.year!! - year) { 0 -> 2; 1 -> 1; else -> 0 }
        val artist = p.card.artist?.let(::normaliseName)
        if (!artist.isNullOrEmpty() && lines.any { it.mentions(artist) }) score += 1
        return score
    }

    val scored = printings.map { it to score(it) }
    val best = scored.maxOf { it.second }
    val ties = scored.filter { it.second == best }.map { it.first }
    val pick = ties.find { it.card.id == fallbackId } ?: ties.first()
    val next = scored.filter { it.first !== pick }.maxOfOrNull { it.second }
    return PickedPrinting(
        pick, sure = printings.size == 1 || (ties.size == 1 && best >= 2),
        // Four takes the set code. A number alone could be a misread power or toughness.
        clear = next == null || (best >= 4 && best - next >= 2),
    )
}

private val NOT_WORD = Regex("[^A-Z0-9]+")
private val YEAR = Regex("""\b(199[3-9]|20[0-4]\d)\b""")
private val LANGUAGES = setOf("EN", "ES", "FR", "DE", "1T", "IT", "PT", "JP", "KO", "RU").map(::lookalikes).toSet()

/** Collector numbers that may be in [info], without leading zeros. The set's size and years are left out. */
private fun collectorNumbers(info: List<String>): Set<String> = info.flatMap { line ->
    line.replace(Regex("""/\s*\d+"""), " ").replace(YEAR, " ").split(NOT_WORD)
}.mapNotNull { word ->
    val digits = word.replace('O', '0').replace('I', '1').replace('L', '1')
    digits.trimStart('0').takeIf { word.any(Char::isDigit) && digits.all(Char::isDigit) && it.length in 1..4 }
}.toSet()

/** Swaps digits for the letters they're easily mistaken for. */
private fun lookalikes(code: String) =
    code.uppercase().replace('0', 'O').replace('1', 'I').replace('5', 'S').replace('8', 'B')

/** True if any run of words is close to [phrase]. */
private fun String.mentions(phrase: String): Boolean {
    val words = split(" ")
    val size = phrase.count { it == ' ' } + 1
    return words.windowed(size, partialWindows = false).any { similarity(it.joinToString(" "), phrase) >= 0.8 }
}
