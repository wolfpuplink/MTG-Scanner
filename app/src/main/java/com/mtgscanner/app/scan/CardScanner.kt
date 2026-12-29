package com.mtgscanner.app.scan

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.CardLookup
import com.mtgscanner.app.data.Printing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface ScanOutcome {
    /** [sure] is false when the exact version is a guess. */
    data class Found(val card: Card, val sure: Boolean) : ScanOutcome
    data class NotFound(val readText: List<String>) : ScanOutcome
}

/** A card found by its name, with all its versions. They're empty if they couldn't be loaded. */
class NamedCard(val card: Card, val printings: List<Printing>)

class CardScanner(private val client: CardLookup) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * Reads the card text. Blocks the calling thread, so don't call it from the main thread.
     * [bitmap] should be upright and cropped to the card.
     */
    fun readBlocking(bitmap: Bitmap): ParsedCard {
        val parsed = CardTextParser.parse(read(bitmap), bitmap.height)
        if (parsed.nameCandidates.isEmpty() || (parsed.setCode != null && parsed.collectorNumber != null)) return parsed
        // The small print is often too small to read at this size, so look again at just that part, enlarged.
        return parsed.withInfo(readInfo(bitmap))
    }

    /**
     * Reads only the name, and the small print if [withInfo]. Much quicker than [readBlocking], as most of a card's text
     * is in between. Falls back on the whole card if there's no name at the top. Blocks the calling thread too.
     */
    fun readFrame(bitmap: Bitmap, withInfo: Boolean): ParsedCard {
        val top = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, (bitmap.height * NAME_PART).toInt().coerceAtLeast(1))
        val name = CardTextParser.parse(read(top), bitmap.height)
        if (name.nameCandidates.isEmpty()) return readBlocking(bitmap)
        return if (withInfo) name.withInfo(readInfo(bitmap)) else name
    }

    private fun readInfo(bitmap: Bitmap) = read(enlargeBottom(bitmap)).textBlocks.flatMap { it.lines }.map { it.text.uppercase() }

    private fun read(bitmap: Bitmap) = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))

    private fun enlargeBottom(bitmap: Bitmap): Bitmap {
        val top = (bitmap.height * 0.86f).toInt()
        val scale = (STRIP_WIDTH / bitmap.width).coerceIn(1f, 3f)
        return Bitmap.createBitmap(
            bitmap, 0, top, bitmap.width, bitmap.height - top, Matrix().apply { postScale(scale, scale) }, true,
        )
    }

    suspend fun scan(bitmap: Bitmap, expectedSet: String? = null): ScanOutcome =
        lookup(withContext(Dispatchers.Default) { readBlocking(bitmap) }, expectedSet)

    /**
     * [expectedSet] is the set of the box being opened. It's one more clue to the version;
     * a set code read from the card counts for more, as boosters can hold other sets' cards.
     * [early] is what [byName] has found already, if anything.
     */
    suspend fun lookup(parsed: ParsedCard, expectedSet: String? = null, early: NamedCard? = null): ScanOutcome {
        // 1. Exact version from set code + collector number, if the name agrees with it.
        if (parsed.setCode != null && parsed.collectorNumber != null) {
            early?.printings?.find { it.card.setCode.equals(parsed.setCode, ignoreCase = true) && it.card.collectorNumber == parsed.collectorNumber }
                ?.let { return ScanOutcome.Found(it.card, sure = true) }
            val card = client.bySetAndNumber(parsed.setCode, parsed.collectorNumber)
            if (card != null && (parsed.nameCandidates.isEmpty() || namesAgree(card, parsed.nameCandidates))) {
                return ScanOutcome.Found(card, sure = true)
            }
        }

        // 2. Fuzzy name search, then the version that best fits the rest of the text.
        val named = early ?: parsed.nameCandidates.firstNotNullOfOrNull { byName(it) } ?: return ScanOutcome.NotFound(parsed.nameCandidates)
        val picked = pick(named, parsed, expectedSet)
        return ScanOutcome.Found(picked?.printing?.card ?: named.card, sure = picked?.sure ?: false)
    }

    private val recent = object : LinkedHashMap<String, NamedCard>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, NamedCard>) = size > 60
    }

    /** Finds a card by its name as read. Packs repeat a lot of cards, so the last ones are kept. */
    suspend fun byName(name: String): NamedCard? {
        val key = normaliseName(name)
        synchronized(recent) { recent[key] }?.let { return it }
        val card = client.named(name) ?: return null
        val printings = try {
            client.printings(card.name)
        } catch (e: IOException) {
            emptyList() // Better the right card in the wrong version than nothing.
        }
        return NamedCard(card, printings).also { if (printings.isNotEmpty()) synchronized(recent) { recent[key] = it } }
    }

    /** True if reading [parsed] any longer wouldn't change which version it is. */
    fun isClear(early: NamedCard, parsed: ParsedCard, expectedSet: String?) = pick(early, parsed, expectedSet)?.clear == true

    private fun pick(named: NamedCard, parsed: ParsedCard, expectedSet: String?) =
        pickPrinting(named.printings, parsed.info, expectedSet, fallbackId = named.card.id)

    fun close() = recognizer.close()

    private fun namesAgree(card: Card, candidates: List<String>): Boolean {
        val cardNames = card.name.split(" // ").map(::normaliseName) + normaliseName(card.name)
        return candidates.any { c ->
            val n = normaliseName(c)
            cardNames.any { similarity(it, n) >= 0.6 || it.startsWith(n) }
        }
    }

    private companion object {
        /** Wide enough for the small print to be a comfortable size to read. */
        const val STRIP_WIDTH = 2_000f
        /** A little more than the parser takes names from, so that letters aren't cut through. */
        const val NAME_PART = 0.22f
    }
}
