package com.mtgscanner.app

import kotlinx.coroutines.withContext
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.mtgscanner.app.data.ScryfallClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Update(val versionCode: Int, val versionName: String, val apkUrl: String)

data class UpdateState(
    val update: Update,
    val downloading: Boolean = false,
    val error: String? = null,
)

/** Reads GitHub's "latest release" answer. Tags look like v2.1.105, where 105 is the version code. */
fun parseRelease(json: String): Update? {
    val release = JSONObject(json)
    val version = release.getString("tag_name").removePrefix("v")
    val code = version.substringAfterLast('.').toIntOrNull() ?: return null
    val assets = release.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .find { it.getString("name").endsWith(".apk") } ?: return null
    return Update(code, version, apk.getString("browser_download_url"))
}

/**
 * Offers new versions published on the project's GitHub releases page. Android itself refuses
 * an update that isn't signed with the same key as the installed app.
 */
class Updater(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()

    private val _state = MutableStateFlow<UpdateState?>(null)
    /** The update on offer, or null when there is nothing to show. */
    val state = _state.asStateFlow()

    private var checked = false

    /** Runs once per app start. Stays quiet if it fails, as there's nothing for the user to fix. */
    @Synchronized
    fun check() {
        // Builds from Android Studio have a different key, so an update could never install.
        if (checked || BuildConfig.DEBUG) return
        checked = true
        scope.launch {
            try {
                val update = get(LATEST_URL).use { parseRelease(it.body!!.string()) }
                if (update != null && update.versionCode > BuildConfig.VERSION_CODE) _state.value = UpdateState(update)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Offline, or no release yet.
            }
        }
    }

    /** A check the user asked for, so it always answers. [onNothing] gets a message when there's no update to offer. */
    fun checkNow(onNothing: (String) -> Unit) {
        scope.launch {
            val message = try {
                val update = get(LATEST_URL).use { parseRelease(it.body!!.string()) }
                if (update != null && update.versionCode > BuildConfig.VERSION_CODE) {
                    _state.value = UpdateState(update)
                    null
                } else "You have the latest version"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't check for updates"
            }
            if (message != null) withContext(Dispatchers.Main) { onNothing(message) }
        }
    }

    fun dismiss() {
        _state.value = null
    }

    @Synchronized
    fun downloadAndInstall() {
        val current = _state.value?.takeIf { !it.downloading } ?: return
        _state.value = current.copy(downloading = true, error = null)
        scope.launch {
            _state.value = try {
                val folder = File(context.cacheDir, "updates").apply { mkdirs() }
                val apk = File(folder, "update.apk")
                get(current.update.apkUrl).use { response ->
                    apk.outputStream().use { response.body!!.byteStream().copyTo(it) }
                }
                openInstaller(apk)
                // Keep offering it, in case the user backs out of Android's installer.
                current.copy(downloading = false, error = null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.copy(downloading = false, error = e.message ?: "Download failed")
            }
        }
    }

    private fun openInstaller(apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    private fun get(url: String): Response {
        val request = Request.Builder().url(url).header("User-Agent", ScryfallClient.USER_AGENT).build()
        val response = http.newCall(request).execute()
        if (!response.isSuccessful) {
            response.close()
            throw IOException("GitHub returned HTTP ${response.code}")
        }
        return response
    }

    private companion object {
        const val LATEST_URL = "https://api.github.com/repos/wolfpuplink/MTG-Scanner/releases/latest"
    }
}
