package com.mtgscanner.app

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.Delay
import kotlinx.coroutines.InternalCoroutinesApi
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.Continuation
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext

/**
 * The rule for a test that shows a screen.
 *
 * On its own, Compose's rule lets a page's effects go on in whichever thread their data came from, such as the database's. A screen that changes there
 * can miss the change or crash, now and then, which can't happen in the app. Here they go on in the main thread, as they do in the app.
 */
@OptIn(ExperimentalTestApi::class)
fun screenRule() = createAndroidComposeRule<ComponentActivity>(MainThreadEffects)

/** Empty, but what the rule adds to it, which starts with how it runs effects, is made to run them in the main thread. */
internal object MainThreadEffects : CoroutineContext {
    override fun <R> fold(initial: R, operation: (R, CoroutineContext.Element) -> R): R = initial
    override fun <E : CoroutineContext.Element> get(key: CoroutineContext.Key<E>): E? = null
    override fun minusKey(key: CoroutineContext.Key<*>): CoroutineContext = this
    override fun plus(context: CoroutineContext): CoroutineContext = context[ContinuationInterceptor]?.let { context + OnMainThread(it) } ?: context
}

@OptIn(InternalCoroutinesApi::class)
private class OnMainThread(private val rule: ContinuationInterceptor) :
    AbstractCoroutineContextElement(ContinuationInterceptor), ContinuationInterceptor, Delay by rule as Delay {
    private val main = Handler(Looper.getMainLooper())

    override fun <T> interceptContinuation(continuation: Continuation<T>): Continuation<T> {
        val next = rule.interceptContinuation(continuation)
        return object : Continuation<T> {
            override val context get() = continuation.context
            override fun resumeWith(result: Result<T>) {
                if (Looper.myLooper() == Looper.getMainLooper()) next.resumeWith(result) else main.post { next.resumeWith(result) }
            }
        }
    }
}
