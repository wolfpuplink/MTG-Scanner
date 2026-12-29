package com.mtgscanner.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.SoundPool
import android.net.Uri
import androidx.annotation.RawRes
import androidx.core.content.edit
import com.mtgscanner.app.data.Card
import com.mtgscanner.app.data.eurValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The app's own sounds. Any notification sound on the phone can be used as well. */
enum class ScanSound(val label: String, @RawRes val res: Int) {
    BEEP("Beep", R.raw.scan_beep),
    DOUBLE("Double beep", R.raw.scan_double),
    CHIME("Chime", R.raw.scan_chime),
    COINS("Coins", R.raw.scan_coins),
    FANFARE("Fanfare", R.raw.scan_fanfare);

    /** What's saved, so it can't change. */
    val uri: Uri get() = Uri.parse("scrywolf:$name")

    companion object {
        fun of(uri: Uri) = entries.find { it.uri == uri }
    }
}

/** Cards worth [minimumEur] or more play [sound]. */
data class SoundLevel(val minimumEur: Double, val sound: Uri)

data class AlertSettings(
    /** Whether every scan makes a sound. */
    val beep: Boolean = true,
    val beepSound: Uri = ScanSound.BEEP.uri,
    /** From the lowest amount up, each amount once. */
    val levels: List<SoundLevel> = emptyList(),
    /** Whether to play while the phone is on silent or vibrate. */
    val whenSilent: Boolean = false,
) {
    /** The highest level a card's value reaches. */
    fun levelOf(value: Double?): SoundLevel? = value?.let { v -> levels.lastOrNull { v >= it.minimumEur } }

    /** Puts [new] in place of [old]. Either can be null. */
    fun with(old: SoundLevel?, new: SoundLevel?) =
        copy(levels = (levels.filter { it != old && it.minimumEur != new?.minimumEur } + listOfNotNull(new)).sortedBy { it.minimumEur })
}

/** Plays a sound when a card is scanned, and others when it's valuable. */
class ValueAlert(private val context: Context) {
    private val prefs = context.getSharedPreferences("alert", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var playing: Ringtone? = null

    /** Replaced in tests. */
    internal var player: (Uri) -> Unit = ::playSound

    private val _settings = MutableStateFlow(read())
    val settings = _settings.asStateFlow()

    private fun read(): AlertSettings {
        val default = AlertSettings()
        return AlertSettings(
            beep = prefs.getBoolean("beep", default.beep),
            beepSound = prefs.getString("beepSound", null)?.let(Uri::parse) ?: default.beepSound,
            levels = prefs.getString("levels", null)?.let(::readLevels) ?: oldLevel(),
            whenSilent = prefs.getBoolean("whenSilent", default.whenSilent),
        )
    }

    private fun readLevels(json: String): List<SoundLevel> = try {
        val all = JSONArray(json)
        List(all.length()) { all.getJSONObject(it) }.map { SoundLevel(it.getDouble("from"), Uri.parse(it.getString("sound"))) }
    } catch (e: JSONException) {
        emptyList()
    }

    /** What was set when there could be only one amount. */
    private fun oldLevel(): List<SoundLevel> = if (!prefs.getBoolean("enabled", false)) emptyList() else listOf(
        SoundLevel(prefs.getString("minimumEur", null)?.toDoubleOrNull() ?: 5.0, prefs.getString("sound", null)?.let(Uri::parse) ?: ScanSound.CHIME.uri),
    )

    fun update(new: AlertSettings) {
        _settings.value = new
        prefs.edit {
            putBoolean("beep", new.beep)
            putString("beepSound", new.beepSound.toString())
            putString("levels", JSONArray(new.levels.map { JSONObject().put("from", it.minimumEur).put("sound", it.sound.toString()) }).toString())
            putBoolean("whenSilent", new.whenSilent)
        }
    }

    /** A valuable card plays its own sound in place of the usual one. [camera] is false for a card that was looked up by name. */
    fun onScanned(card: Card, camera: Boolean = true) {
        val current = _settings.value
        val sound = current.levelOf(card.eurValue)?.sound ?: current.beepSound.takeIf { current.beep && camera } ?: return
        playIfAllowed(sound)
    }

    /** A scanned card changed to foil or to another version may only now be worth enough. */
    fun onCorrected(oldValue: Double?, newValue: Double?) {
        val old = _settings.value.levelOf(oldValue)
        val new = _settings.value.levelOf(newValue) ?: return
        if (old == null || new.minimumEur > old.minimumEur) playIfAllowed(new.sound)
    }

    private fun playIfAllowed(sound: Uri) {
        val quiet = context.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL
        if (!quiet || _settings.value.whenSilent) play(sound)
    }

    /** Plays it whatever the phone is set to, for trying it out. */
    fun play(sound: Uri) = player(sound)

    /** As media, because Do Not Disturb would keep a notification quiet. */
    private val attributes by lazy {
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    }

    /** The app's own sounds, kept ready so they come at once. Each is loaded when it's first played. */
    private val pool by lazy {
        SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes).build().apply {
            setOnLoadCompleteListener { pool, id, status -> if (status == 0) { ready += id; pool.play(id, 1f, 1f, 1, 0, 1f) } }
        }
    }
    private val loaded = HashMap<ScanSound, Int>()
    private val ready: MutableSet<Int> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Opening a sound can be slow, so it's done off the main thread. */
    private fun playSound(sound: Uri) {
        scope.launch {
            try {
                playing?.stop()
                playing = null
                val own = ScanSound.of(sound)
                if (own != null) {
                    val id = loaded[own]
                    if (id == null) loaded[own] = pool.load(context, own.res, 1)
                    else if (id in ready) pool.play(id, 1f, 1f, 1, 0, 1f)
                } else playing = RingtoneManager.getRingtone(context, sound)?.apply { audioAttributes = attributes; play() }
            } catch (e: Exception) {
                // The sound may have been deleted. A scan must never fail because of it.
            }
        }
    }
}

/** Reads "5", "12.50" or "12,50". Null unless it's an amount above zero. */
fun parseEur(text: String): Double? =
    text.trim().removePrefix("€").trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }
