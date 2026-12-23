package com.mtgscanner.app.scan

import android.graphics.Bitmap
import android.graphics.Matrix
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.ScryfallClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface ScanOutcome {
    /** [sure] is false when the exact version is a guess. */
    data class Found(val card: Card, val sure: Boolean) : ScanOutcome
    data class NotFound(val readText: List<String>) : ScanOutcome
}

class CardScanner(private val client: ScryfallClient) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /**
     * Reads the card text. Blocks the calling thread, so don't call it from the main thread.
     * [bitmap] should be upright and cropped to the card.
     */
    fun readBlocking(bitmap: Bitmap): ParsedCard {
        val parsed = CardTextParser.parse(read(bitmap), bitmap.height)
        if (parsed.nameCandidates.isEmpty() || (parsed.setCode != null && parsed.collectorNumber != null)) return parsed
        // The small print is often too small to read at this size, so look again at just that part, enlarged.
        val strip = read(enlargeBottom(bitmap))
        return parsed.withInfo(strip.textBlocks.flatMap { it.lines }.map { it.text.uppercase() })
    }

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
     */
    suspend fun lookup(parsed: ParsedCard, expectedSet: String? = null): ScanOutcome {
        // 1. Exact version from set code + collector number, if the name agrees with it.
        if (parsed.setCode != null && parsed.collectorNumber != null) {
            val card = client.bySetAndNumber(parsed.setCode, parsed.collectorNumber)
            if (card != null && (parsed.nameCandidates.isEmpty() || namesAgree(card, parsed.nameCandidates))) {
                return ScanOutcome.Found(card, sure = true)
            }
        }

        // 2. Fuzzy name search, then the version that best fits the rest of the text.
        for (name in parsed.nameCandidates) {
            val card = client.named(name) ?: continue
            val printings = try {
                client.printings(card.name)
            } catch (e: IOException) {
                emptyList() // Better the right card in the wrong version than nothing.
            }
            val picked = pickPrinting(printings, parsed.info, expectedSet, fallbackId = card.id)
            return ScanOutcome.Found(picked?.printing?.card ?: card, sure = picked?.sure ?: false)
        }

        return ScanOutcome.NotFound(parsed.nameCandidates)
    }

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
    }
}
