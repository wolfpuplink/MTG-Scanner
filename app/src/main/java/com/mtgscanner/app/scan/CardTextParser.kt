package com.mtgscanner.app.scan

import com.google.mlkit.vision.text.Text

data class ParsedCard(
    /** Possible card names, best guess first. */
    val nameCandidates: List<String>,
    /** Every line read near the bottom edge, in capitals. */
    val info: List<String>,
) {
    /** Set code from the bottom-left info line, e.g. "MKM". */
    val setCode: String? = CardTextParser.setCode(info)
    /** Collector number from the bottom-left info line, leading zeros removed. */
    val collectorNumber: String? = CardTextParser.collectorNumber(info)

    /** Adds what other looks at the same card read. */
    fun withInfo(more: List<String>) = copy(info = (info + more).distinct())
}

/**
 * Pulls the useful bits out of OCR text from a cropped, upright photo of a card.
 *
 * - The name is the top line of the card.
 * - Cards printed since M15 also carry the set code and collector number in the
 *   bottom-left corner (e.g. "0123 R" over "MKM • EN"), which identifies the exact printing.
 */
object CardTextParser {

    private val setLine = Regex("""\b([A-Z0-9]{3,5})\s*[•·*.\-+★☆]\s*(EN|ES|FR|DE|IT|PT|JA|JP|KO|RU|ZHS|ZHT|PH)\b""")
    // The total needs two digits, or a creature's "3/3" would count as a collector number.
    private val numberWithTotal = Regex("""\b0*(\d{1,4})\s*/\s*\d{2,4}\b""")
    private val numberThenRarity = Regex("""\b0*(\d{1,4})\s+[CURMSTLP]\b""")
    private val rarityThenNumber = Regex("""\b[CURMSTLP]\s+0*(\d{1,4})\b""")

    fun parse(text: Text, imageHeight: Int): ParsedCard {
        val lines = text.textBlocks
            .flatMap { it.lines }
            .filter { it.boundingBox != null }
            .sortedBy { it.boundingBox!!.top }

        val bottomLines = lines
            .filter { it.boundingBox!!.top > imageHeight * 0.80 }
            .map { it.text.uppercase() }

        val topNames = lines
            .filter { it.boundingBox!!.top < imageHeight * 0.18 }
            .mapNotNull { clean(it.text) }
        val names = topNames.ifEmpty { lines.take(3).mapNotNull { clean(it.text) } }

        return ParsedCard(expand(names.distinct().take(2)), bottomLines)
    }

    internal fun setCode(info: List<String>): String? =
        info.firstNotNullOfOrNull { setLine.find(it)?.groupValues?.get(1) }

    internal fun collectorNumber(info: List<String>): String? = info.firstNotNullOfOrNull { line ->
        (numberWithTotal.find(line) ?: numberThenRarity.find(line) ?: rarityThenNumber.find(line))
            ?.groupValues?.get(1)
    }

    /** Strips mana symbols and OCR junk, keeping letters, spaces, apostrophes, commas and hyphens. */
    private fun clean(raw: String): String? {
        val s = raw.replace(Regex("""[^\p{L}\s',\-]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        // Mana symbols often OCR as stray single letters at the end of the name line.
        val words = s.split(" ").dropLastWhile { it.length <= 1 }
        val result = words.joinToString(" ")
        return result.takeIf { it.count(Char::isLetter) >= 3 }
    }

    /** Adds a shortened variant of each candidate in case the last word is mis-read mana junk. */
    private fun expand(names: List<String>): List<String> =
        names.flatMap { name ->
            val words = name.split(" ")
            if (words.size > 1) listOf(name, words.dropLast(1).joinToString(" ")) else listOf(name)
        }.distinct().take(4)
}
