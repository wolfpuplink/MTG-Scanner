package com.mtgscanner.app

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class Brightness(val label: String) { PHONE("Same as phone"), LIGHT("Light"), DARK("Dark") }

/** How the app looks on this phone. */
data class Look(
    /** Where the theme colour sits on the colour wheel, in degrees, or null for the app's own green. */
    val hue: Int? = null,
    /** Next to no colour at all. */
    val grey: Boolean = false,
    val brightness: Brightness = Brightness.PHONE,
)

class AppLook(context: Context) {
    private val prefs = context.getSharedPreferences("look", Context.MODE_PRIVATE)
    private val _look = MutableStateFlow(
        Look(
            hue = prefs.getInt("hue", -1).takeIf { it in 0 until 360 },
            grey = prefs.getBoolean("grey", false),
            brightness = Brightness.entries.find { it.name == prefs.getString("brightness", null) } ?: Brightness.PHONE,
        )
    )
    val look = _look.asStateFlow()

    fun update(new: Look) {
        _look.value = new
        prefs.edit { putInt("hue", new.hue ?: -1).putBoolean("grey", new.grey).putString("brightness", new.brightness.name) }
    }
}
