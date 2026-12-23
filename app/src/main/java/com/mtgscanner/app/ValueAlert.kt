package com.mtgscanner.app

import android.content.Context
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.edit
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class AlertSettings(
    val enabled: Boolean = false,
    /** A card worth this much or more plays the sound. */
    val minimumEur: Double = 5.0,
    val sound: Uri = Settings.System.DEFAULT_NOTIFICATION_URI,
)

/** Plays a sound when a scanned card is valuable. */
class ValueAlert(private val context: Context) {
    private val prefs = context.getSharedPreferences("alert", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var playing: Ringtone? = null

    /** Replaced in tests. */
    internal var player: (Uri) -> Unit = ::playRingtone

    private val _settings = MutableStateFlow(
        AlertSettings().let { default ->
            AlertSettings(
                enabled = prefs.getBoolean("enabled", default.enabled),
                minimumEur = prefs.getString("minimumEur", null)?.toDoubleOrNull() ?: default.minimumEur,
                sound = prefs.getString("sound", null)?.let(Uri::parse) ?: default.sound,
            )
        }
    )
    val settings = _settings.asStateFlow()

    fun update(new: AlertSettings) {
        _settings.value = new
        prefs.edit {
            putBoolean("enabled", new.enabled)
            putString("minimumEur", new.minimumEur.toString())
            putString("sound", new.sound.toString())
        }
    }

    fun onScanned(card: Card) {
        if (_settings.value.wants(card.eurValue)) play()
    }

    /** A scanned card changed to foil or to another version may only now be worth enough. */
    fun onCorrected(oldValue: Double?, newValue: Double?) {
        val current = _settings.value
        if (current.wants(newValue) && !current.wants(oldValue)) play()
    }

    fun play() = player(_settings.value.sound)

    private fun AlertSettings.wants(value: Double?) = enabled && value != null && value >= minimumEur

    /** Opening a sound can be slow, so it's done off the main thread. */
    private fun playRingtone(sound: Uri) {
        scope.launch {
            try {
                playing?.stop()
                playing = RingtoneManager.getRingtone(context, sound)?.apply {
                    audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    play()
                }
            } catch (e: Exception) {
                // The sound may have been deleted. A scan must never fail because of it.
            }
        }
    }
}

/** Reads "5", "12.50" or "12,50". Null unless it's an amount above zero. */
fun parseEur(text: String): Double? =
    text.trim().removePrefix("€").trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
