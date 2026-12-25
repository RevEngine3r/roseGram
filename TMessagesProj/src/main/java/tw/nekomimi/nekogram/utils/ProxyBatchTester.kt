package tw.nekomimi.nekogram.utils

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import tw.nekomimi.nekogram.NekoXConfig
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.ApplicationLoader
import org.telegram.messenger.BuildConfig
import org.telegram.messenger.KeepAliveJob
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.NotificationsController
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.RequestTimeDelegate
import org.telegram.ui.LaunchActivity
import org.telegram.utils.proxy.ProxySettings
import java.util.Collections

object ProxyBatchTester {

    // Keep below the native PROXY_CONNECTIONS_COUNT (32) so rotation checks keep free slots during a batch.
    const val MAX_CONCURRENCY = 30
    @JvmField
    val CONCURRENCY_OPTIONS = intArrayOf(1, 4, 8, 16, 30)

    private const val CHECK_WATCHDOG_MS = 30_000L
    private const val NOTIFY_TAG = "ProxyBatchTest"
    private const val NOTIFY_ID = 73_001
    private const val CANCEL_ACTION = BuildConfig.APPLICATION_ID + ".CANCEL_PROXY_BATCH_TEST"

    private var current: Session? = null

    @JvmStatic
    fun isRunning(): Boolean = current?.isActive() == true

    @JvmStatic
    fun currentProgressText(): String? = current?.takeIf { it.isActive() }?.progressText()

    // -1 = indeterminate (candidate set still growing)
    @JvmStatic
    fun currentProgressPercent(): Int = current?.takeIf { it.isActive() }?.progressPercent() ?: 0

    @JvmStatic
    fun cancelCurrent() {
        AndroidUtilities.runOnUIThread { current?.cancel() }
    }

    @JvmStatic
    fun startStream(account: Int, limitIn: Int): Session {
        val limit = if (limitIn <= 0) 10 else limitIn
        current?.cancel()
        SharedConfig.loadProxyList()
        val session = Session(account, limit)
        current = session
        beginKeepAlive()
        updateNotification()
        return session
    }

    @JvmStatic
    @JvmOverloads
    fun testAndAdd(account: Int, candidatesIn: List<SharedConfig.ProxyInfo>, limitIn: Int = 0) {
        val session = startStream(account, limitIn)
        session.append(candidatesIn)
        session.finishAppending()
    }

    // JobIntentService keep-alive releases itself after ~60s; renew it while a session is active so a
    // backgrounded process stays at service priority and avoids the Android 12+ cached-process freezer.
    private const val KEEP_ALIVE_RENEW_MS = 45_000L

    private val keepAliveRenew = object : Runnable {
        override fun run() {
            if (current?.isActive() == true) {
                KeepAliveJob.startJob()
                AndroidUtilities.runOnUIThread(this, KEEP_ALIVE_RENEW_MS)
            } else {
                KeepAliveJob.finishJob()
            }
        }
    }

    private fun beginKeepAlive() {
        AndroidUtilities.cancelRunOnUIThread(keepAliveRenew)
        KeepAliveJob.startJob()
        AndroidUtilities.runOnUIThread(keepAliveRenew, KEEP_ALIVE_RENEW_MS)
    }

    private fun endKeepAlive() {
        AndroidUtilities.cancelRunOnUIThread(keepAliveRenew)
        KeepAliveJob.finishJob()
    }

    private var notificationShown = false
    private var receiverRegistered = false
    private val notificationManager: NotificationManagerCompat by lazy {
        NotificationManagerCompat.from(ApplicationLoader.applicationContext)
    }
    private val cancelReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            cancelCurrent()
        }
    }

    private fun openProxyPendingIntent(): PendingIntent {
        val ctx = ApplicationLoader.applicationContext
        val intent = Intent(ctx, LaunchActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        intent.data = Uri.parse("tg://settings/data/proxy/use-proxy")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(ctx, NOTIFY_ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    // Runs on the UI thread only (all call sites are main-handler work).
    private fun updateNotification() {
        val session = current ?: return
        if (!session.isActive()) return
        val ctx = ApplicationLoader.applicationContext
        NotificationsController.checkOtherNotificationsChannel()
        if (!receiverRegistered) {
            receiverRegistered = true
            ContextCompat.registerReceiver(ctx, cancelReceiver, IntentFilter(CANCEL_ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        val cancelIntent = PendingIntent.getBroadcast(
            ctx, NOTIFY_ID,
            Intent(CANCEL_ACTION).setPackage(ctx.packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val percent = session.progressPercent()
        val builder = NotificationCompat.Builder(ctx, NotificationsController.OTHER_NOTIFICATIONS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(LocaleController.getString(R.string.ProxySettings))
            .setContentText(session.progressText())
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setColor(NekoXConfig.getNotificationColor())
            .setContentIntent(openProxyPendingIntent())
            .addAction(R.drawable.ic_close_white, LocaleController.getString(R.string.Cancel), cancelIntent)
        if (percent < 0) {
            builder.setProgress(0, 0, true)
        } else {
            builder.setProgress(100, percent, false)
        }
        notificationManager.notify(NOTIFY_TAG, NOTIFY_ID, builder.build())
        notificationShown = true
    }

    private fun removeNotification() {
        if (receiverRegistered) {
            receiverRegistered = false
            runCatching { ApplicationLoader.applicationContext.unregisterReceiver(cancelReceiver) }
        }
        if (notificationShown) {
            notificationShown = false
            notificationManager.cancel(NOTIFY_TAG, NOTIFY_ID)
        }
    }

    private fun showResultNotification(text: String) {
        val ctx = ApplicationLoader.applicationContext
        NotificationsController.checkOtherNotificationsChannel()
        val builder = NotificationCompat.Builder(ctx, NotificationsController.OTHER_NOTIFICATIONS_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(LocaleController.getString(R.string.ProxySettings))
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setColor(NekoXConfig.getNotificationColor())
            .setContentIntent(openProxyPendingIntent())
        notificationManager.notify(NOTIFY_TAG, NOTIFY_ID + 1, builder.build())
    }

    private fun containsKnown(settings: ProxySettings): Boolean {
        for (info in SharedConfig.proxyList) {
            if (info.settings == settings) return true
        }
        return false
    }

    class Session internal constructor(
        private val account: Int,
        private val limit: Int,
    ) {
        private val candidates = ArrayList<SharedConfig.ProxyInfo>()
        private val seen = HashSet<ProxySettings>()
        private var next = 0
        private var running = 0
        private var tested = 0
        private var imported = 0
        @Volatile private var cancelled = false
        @Volatile private var completed = false
        private var inputDone = false
        private val working = Collections.synchronizedList(ArrayList<Pair<SharedConfig.ProxyInfo, Long>>())
        private val settleCallbacks = ArrayList<Runnable>()

        fun isActive(): Boolean = !cancelled && !completed

        fun limitReached(): Boolean = working.size >= limit

        fun progressText(): String =
            LocaleController.formatString(R.string.ProxyTestProgress, tested, candidates.size, working.size)

        fun progressPercent(): Int = when {
            candidates.isEmpty() -> -1
            !inputDone && running == 0 && next >= candidates.size -> -1 // idle between search pages
            else -> tested * 100 / candidates.size
        }

        fun cancel() {
            if (cancelled || completed) return
            cancelled = true
            completed = true
            endAndBroadcast(null)
            fireSettled()
        }

        // Runs action once every candidate appended so far has been tested (or the session ended),
        // so the chat pager only requests the next message page after this batch's tests finish.
        fun onSettled(action: Runnable) {
            UIUtil.runOnUIThread {
                if (isSettled()) {
                    action.run()
                } else {
                    settleCallbacks.add(action)
                }
            }
        }

        private fun isSettled(): Boolean = !isActive() || (running == 0 && next >= candidates.size)

        private fun fireSettled() {
            if (settleCallbacks.isEmpty() || !isSettled()) return
            val pending = ArrayList(settleCallbacks)
            settleCallbacks.clear()
            for (action in pending) {
                action.run()
            }
        }

        fun append(infos: List<SharedConfig.ProxyInfo>) {
            if (infos.isEmpty()) return
            UIUtil.runOnUIThread {
                if (!isActive()) return@runOnUIThread
                var added = false
                for (info in infos) {
                    val settings = info.settings ?: continue
                    if (!settings.isValid) continue
                    if (seen.add(settings)) {
                        candidates.add(info)
                        added = true
                    }
                }
                if (!added) return@runOnUIThread
                schedule()
                notifyProgress()
                fireSettled()
            }
        }

        fun finishAppending() {
            UIUtil.runOnUIThread {
                if (!isActive()) return@runOnUIThread
                inputDone = true
                tryFinish()
                notifyProgress()
            }
        }

        private fun notifyProgress() {
            updateNotification()
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyBatchProgress)
        }

        private fun endAndBroadcast(resultText: String?) {
            if (current !== this) return // superseded: the newer session owns notification and keep-alive
            current = null
            endKeepAlive()
            removeNotification()
            if (resultText != null) {
                showResultNotification(resultText)
            }
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyBatchProgress)
        }

        private fun tryFinish() {
            if (running == 0 && next >= candidates.size && inputDone) {
                finish()
            }
        }

        private fun finish() {
            if (completed) return
            completed = true
            val resultText = if (imported > 0) {
                LocaleController.getString(R.string.ImportedProxies) + ": " + imported
            } else if (tested == 0) {
                LocaleController.getString(R.string.NoProxiesFound)
            } else {
                LocaleController.getString(R.string.NoWorkingProxies)
            }
            endAndBroadcast(resultText)
            fireSettled()
        }

        private fun schedule() {
            if (!isActive()) {
                return
            }
            val concurrency = SharedConfig.proxyTestConcurrency.coerceIn(1, MAX_CONCURRENCY)
            while (running < concurrency && next < candidates.size && working.size < limit) {
                val info = candidates[next++]
                running++
                var answered = false
                var watchdog: Runnable? = null
                val deliver = { time: Long ->
                    UIUtil.runOnUIThread {
                        if (answered || cancelled || completed) {
                            return@runOnUIThread
                        }
                        answered = true
                        watchdog?.let { AndroidUtilities.cancelRunOnUIThread(it) }
                        running--
                        tested++
                        if (time != -1L) {
                            working.add(Pair(info, time))
                            // Import each working proxy the moment it is found, so cancelling or losing
                            // the process can never discard results discovered so far.
                            if (info.settings.isValid && !containsKnown(info.settings)) {
                                info.available = true
                                info.ping = time
                                info.availableCheckTime = SystemClock.elapsedRealtime()
                                SharedConfig.addProxy(info)
                                imported++
                                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
                            }
                        }
                        if (working.size >= limit || cancelled) {
                            finish()
                        } else {
                            schedule()
                            tryFinish()
                            notifyProgress()
                        }
                        fireSettled()
                    }
                }
                // WEB proxies are checked through a serialized local bridge whose queue wait is not a proxy failure.
                if (info.settings.type != ProxySettings.Type.WEB) {
                    val task = Runnable { deliver(-1L) }
                    watchdog = task
                    AndroidUtilities.runOnUIThread(task, CHECK_WATCHDOG_MS)
                }
                ConnectionsManager.getInstance(account).checkProxy(info.settings, RequestTimeDelegate { time -> deliver(time) })
            }
        }
    }
}
