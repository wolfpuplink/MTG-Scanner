package com.mtgscanner.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.mtgscanner.app.data.Repository
import com.mtgscanner.app.data.ScryfallClient
import com.mtgscanner.app.data.db.MtgDatabase
import okhttp3.OkHttpClient
import java.io.File

class MtgApp : Application(), ImageLoaderFactory {
    val scryfall by lazy { ScryfallClient() }
    val repository by lazy { Repository(MtgDatabase.create(this), scryfall) }
    val account by lazy { AccountManager(this, repository, File(filesDir, "account"), phoneToken = { NewsPush.token(this) }) }
    val valueAlert by lazy { ValueAlert(this) }
    val look by lazy { AppLook(this) }
    val rules by lazy { RulesStore(File(filesDir, "rules.txt")) }
    val updater by lazy { Updater(this) }
    val tagUpdater by lazy { TagUpdater(this, repository) }
    val priceUpdater by lazy { PriceUpdater(this, repository) }

    /**
     * Card images come from Scryfall's image servers, which, like the API, reject
     * requests that don't identify the app. Coil uses this loader everywhere.
     */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        chain.proceed(
                            chain.request().newBuilder()
                                .header("User-Agent", ScryfallClient.USER_AGENT)
                                .header("Accept", "image/*")
                                .build()
                        )
                    }
                    .build()
            }
            .crossfade(true)
            .build()
}
