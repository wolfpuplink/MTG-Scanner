package com.mtgscanner.app

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.lifecycle.ViewModelProvider
import com.google.mlkit.common.MlKit

/** Android starts ML Kit itself on a phone. Here one start lasts for all tests in the process. */
fun startMlKit(context: Context) {
    try {
        MlKit.initialize(context)
    } catch (e: IllegalStateException) {
        // Already started by an earlier test.
    }
}

/** The default factory keeps the first test's application for the whole process, so use a fresh one. */
fun viewModels(activity: ComponentActivity) =
    ViewModelProvider(activity, ViewModelProvider.AndroidViewModelFactory(activity.application))
