package com.mtgscanner.app.scan

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.ScryfallClient
import kotlinx.coroutines.tasks.await

sealed interface ScanOutcome {
    data class Found(val card: Card) : ScanOutcome
    data class NotFound(val readText: List<String>) : ScanOutcome
}

class CardScanner(private val client: ScryfallClient) {

    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    /** Reads the card text. Blocks the calling thread, so only call it from the camera thread. */
    fun readBlocking(bitmap: Bitmap): ParsedCard {
        val text = Tasks.await(recognizer.process(InputImage.fromBitmap(bitmap, 0)))
        return CardTextParser.parse(text, bitmap.height)
    }

    /** [bitmap] should be upright and cropped to the card. */
    suspend fun scan(bitmap: Bitmap, expectedSet: String? = null): ScanOutcome {
        val text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
        return lookup(CardTextParser.parse(text, bitmap.height), expectedSet)
    }

    /**
     * [expectedSet] is the set of the box being opened. It fills in when the set code on the
     * card can't be read; a code read from the card wins, as boosters can hold other sets' cards.
     */
    suspend fun lookup(parsed: ParsedCard, expectedSet: String? = null): ScanOutcome {
        // 1. Exact printing from set code + collector number, if the name agrees with it.
        if (parsed.setCode != null && parsed.collectorNumber != null) {
            val card = client.bySetAndNumber(parsed.setCode, parsed.collectorNumber)
            if (card != null && (parsed.nameCandidates.isEmpty() || namesAgree(card, parsed.nameCandidates))) {
                return ScanOutcome.Found(card)
            }
        }

        // No readable set code: try the number in the expected set, but only if the name confirms it.
        if (parsed.setCode == null && expectedSet != null && parsed.collectorNumber != null) {
            val card = client.bySetAndNumber(expectedSet, parsed.collectorNumber)
            if (card != null && namesAgree(card, parsed.nameCandidates)) return ScanOutcome.Found(card)
        }

        // 2. Fuzzy name search, preferring the printing from the detected or expected set.
        for (name in parsed.nameCandidates) {
            for (set in listOfNotNull(parsed.setCode, expectedSet).distinct()) {
                client.named(name, set)?.let { return ScanOutcome.Found(it) }
            }
            client.named(name)?.let { return ScanOutcome.Found(it) }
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
}
