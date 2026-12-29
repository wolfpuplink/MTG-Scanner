package com.mtgscanner.app

import android.content.Context
import java.util.Locale

/** Shows how long scanning a card took, for finding out what's slow on a phone. */
object ScanTimes {
    private fun prefs(context: Context) = context.getSharedPreferences("scan", Context.MODE_PRIVATE)
    fun shown(context: Context) = prefs(context).getBoolean("times", false)
    fun show(context: Context, on: Boolean) = prefs(context).edit().putBoolean("times", on).apply()

    /** All in milliseconds: from the first picture with a name on it, each picture on average, waiting for Scryfall, and saving. */
    fun describe(total: Long, pictures: Int, each: Long, size: String, lookup: Long, saving: Long) =
        "${seconds(total)} in all · $pictures pictures, ${seconds(each)} each ($size) · lookup ${seconds(lookup)} · saving ${seconds(saving)}"

    private fun seconds(ms: Long) = String.format(Locale.UK, "%.1fs", ms / 1000.0)
}
