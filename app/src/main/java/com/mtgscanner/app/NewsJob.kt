package com.mtgscanner.app

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Looks for news while the app isn't open: as often as Android allows, and more often for a while
 * after the app was used. Once the server is known to wake the phone, see [NewsPush], this is only in case it fails to.
 */
class NewsJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val running = HashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as MtgApp
        running[params.jobId] = scope.launch {
            if (app.account.news.wanted()) app.account.news.check() else cancelAll(app)
            jobFinished(params, false)
            val until = params.extras.getLong(UNTIL)
            // Under another number, as a job that's scheduled anew is stopped first.
            if (System.currentTimeMillis() < until && !app.account.news.pushed && app.account.news.wanted()) soon(app, if (params.jobId == SOON) SOON + 1 else SOON, until)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val REGULAR = 1
        const val SOON = 2
        private const val UNTIL = "until"
        private const val REGULAR_MS = 15 * 60_000L
        private const val PUSHED_MS = 3 * 60 * 60_000L
        private const val SOON_MS = 5 * 60_000L
        private const val SOON_FOR_MS = 2 * 60 * 60_000L

        private fun scheduler(context: Context) = context.getSystemService(JobScheduler::class.java)
        private fun job(context: Context, id: Int) =
            JobInfo.Builder(id, ComponentName(context, NewsJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

        /** Called when the app is left. */
        fun start(context: Context, wanted: Boolean, pushed: Boolean = false) {
            if (!wanted) return cancelAll(context)
            val scheduler = scheduler(context)
            // Scheduling it again would start its wait anew.
            val every = if (pushed) PUSHED_MS else REGULAR_MS
            if (scheduler.getPendingJob(REGULAR)?.intervalMillis != every) scheduler.schedule(job(context, REGULAR).setPeriodic(every).setPersisted(true).build())
            scheduler.cancel(SOON + 1)
            if (pushed) scheduler.cancel(SOON) else soon(context, SOON, System.currentTimeMillis() + SOON_FOR_MS)
        }

        private fun soon(context: Context, id: Int, until: Long) {
            scheduler(context).schedule(job(context, id).setMinimumLatency(SOON_MS).setExtras(PersistableBundle().apply { putLong(UNTIL, until) }).build())
        }

        private fun cancelAll(context: Context) = listOf(REGULAR, SOON, SOON + 1).forEach(scheduler(context)::cancel)
    }
}
