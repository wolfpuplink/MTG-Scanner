package com.mtgscanner.app

import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** The server in functions/ wakes the app when there's news. What it is, the app looks up itself. */
class NewsPush : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val account = (application as MtgApp).account
        if (!account.available) return
        account.news.pushed = true
        if (account.news.appShown) account.friends.refresh()
        // Android lets the app go once this is over.
        runBlocking { withTimeoutOrNull(MAX_MS) { account.news.check() } }
    }

    override fun onNewToken(token: String) = (application as MtgApp).account.registerPhone()

    companion object {
        private const val MAX_MS = 18_000L

        /** Where this phone can be reached, or null if it can't, as without Google Play. */
        suspend fun token(app: MtgApp): String? = try {
            if (FirebaseApp.getApps(app).isEmpty()) null else FirebaseMessaging.getInstance().token.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
}
