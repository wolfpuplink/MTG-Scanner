package com.mtgscanner.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.google.mlkit.common.MlKit
import com.mtgscanner.app.data.Repository
import kotlinx.coroutines.flow.first

/** Android starts ML Kit itself on a phone. Here one start lasts for all tests in the process. */
fun startMlKit(context: Context) {
    // Its threads go on between tests, when there's no app. If they were the first to use this class, it would stay broken for all tests.
    Class.forName("android.app.AppOpsManager")
    try {
        MlKit.initialize(context)
    } catch (e: IllegalStateException) {
        // Already started by an earlier test.
    }
}

/** The default factory keeps the first test's application for the whole process, so use a fresh one. */
fun viewModels(activity: ComponentActivity) =
    ViewModelProvider(activity, ViewModelProvider.AndroidViewModelFactory(activity.application))

/** Copies of a card in the collection, foil and normal together. */
suspend fun Repository.ownedCount(cardId: String) = observeOwned(cardId).first().sumOf { it.quantity }
