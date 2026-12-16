package cu.donghuahub.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import cu.donghuahub.app.download.DownloadManager
import cu.donghuahub.app.work.Scheduler
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DonghuaApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var downloads: DownloadManager
    @Inject lateinit var scheduler: Scheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        downloads.start()
        scheduler.ensurePeriodic()
        scheduler.rescheduleAll()
    }
}
