package com.mtgscanner.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.squareup.moshi.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.BufferedSource
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One product's row in Cardmarket's price guide, in euros. Null means Cardmarket lists no price. */
@Entity(tableName = "cardmarket_prices")
data class CardmarketPrice(
    @PrimaryKey val productId: Int,
    val low: Double?,
    val trend: Double?,
    val avg30: Double?,
    val foilLow: Double?,
    val foilTrend: Double?,
    val foilAvg30: Double?,
)

/**
 * Cardmarket's public daily price guide for Magic (https://www.cardmarket.com/en/Magic/Data/Price-Guide).
 * It is one file covering every product and needs no account or API key.
 */
class CardmarketClient {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun downloadPriceGuide(target: File) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(PRICE_GUIDE_URL).header("User-Agent", ScryfallClient.USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Cardmarket returned HTTP ${response.code}")
            val body = response.body ?: throw IOException("Cardmarket sent an empty file")
            target.outputStream().use { body.byteStream().copyTo(it) }
        }
    }

    companion object {
        const val PRICE_GUIDE_URL =
            "https://downloads.s3.cardmarket.com/productCatalog/priceGuide/price_guide_1.json"

        fun productUrl(productId: Int) = "https://www.cardmarket.com/en/Magic/Products?idProduct=$productId"
    }
}

/** Streams the price guide, because the whole file is too big to hold in memory comfortably. */
fun readPriceGuide(source: BufferedSource): Sequence<CardmarketPrice> = sequence {
    val reader = JsonReader.of(source)
    reader.beginObject()
    while (reader.hasNext()) {
        if (reader.nextName() == "priceGuides") {
            reader.beginArray()
            while (reader.hasNext()) readPrice(reader)?.let { yield(it) }
            reader.endArray()
        } else {
            reader.skipValue()
        }
    }
    reader.endObject()
}

private fun readPrice(reader: JsonReader): CardmarketPrice? {
    var id: Int? = null
    val values = HashMap<String, Double>()
    reader.beginObject()
    while (reader.hasNext()) {
        val name = reader.nextName()
        when {
            reader.peek() != JsonReader.Token.NUMBER -> reader.skipValue()
            name == "idProduct" -> id = reader.nextInt()
            // Cardmarket writes 0 for "no sales", which is not a price.
            else -> reader.nextDouble().let { if (it > 0) values[name] = it }
        }
    }
    reader.endObject()
    return id?.let {
        CardmarketPrice(
            productId = it,
            low = values["low"],
            trend = values["trend"],
            avg30 = values["avg30"],
            foilLow = values["low-foil"],
            foilTrend = values["trend-foil"],
            foilAvg30 = values["avg30-foil"],
        )
    }
}
