package tw.nekomimi.nekogram.utils

import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.tgnet.RequestTimeDelegate
import org.telegram.utils.proxy.ProxySettings
import java.util.Collections

object ProxyBatchTester {

    private const val CONCURRENCY = 4
    private const val CHECK_WATCHDOG_MS = 30_000L
    private const val LOADING_BAR_MS = 60_000L

    private var current: Session? = null

    @JvmStatic
    fun showLoading() {
        BottomProgress.showLoading(LocaleController.getString(R.string.Loading), LOADING_BAR_MS)
    }

    @JvmStatic
    @JvmOverloads
    fun testAndAdd(account: Int, candidatesIn: List<SharedConfig.ProxyInfo>, limitIn: Int = 0) {
        val seen = HashSet<SharedConfig.ProxyInfo>()
        val candidates = ArrayList<SharedConfig.ProxyInfo>()
        for (info in candidatesIn) {
            if (seen.add(info)) candidates.add(info)
        }
        val limit = if (limitIn <= 0) 10 else limitIn
        if (candidates.isEmpty()) {
            BottomProgress.dismiss()
            AlertUtil.showToast(LocaleController.getString(R.string.NoProxiesFound))
            return
        }
        current?.cancel()
        val session = Session(account, candidates, limit)
        current = session
        session.start()
    }

    private fun containsKnown(settings: ProxySettings): Boolean {
        for (info in SharedConfig.proxyList) {
            if (info.settings == settings) return true
        }
        return false
    }

    private class Session(
        val account: Int,
        val candidates: List<SharedConfig.ProxyInfo>,
        val limit: Int,
    ) {
        private var next = 0
        private var running = 0
        private var tested = 0
        @Volatile private var cancelled = false
        @Volatile private var completed = false
        private val working = Collections.synchronizedList(ArrayList<Pair<SharedConfig.ProxyInfo, Long>>())

        fun cancel() {
            cancelled = true
            if (current === this) current = null
            BottomProgress.dismiss()
        }

        fun start() {
            UIUtil.runOnUIThread {
                BottomProgress.show(progressText(), LocaleController.getString(R.string.Cancel)) {
                    cancel()
                }
                schedule()
            }
        }

        private fun progressText(): String =
            LocaleController.formatString(R.string.ProxyTestProgress, tested, candidates.size, working.size)

        private fun finish() {
            if (completed) return
            completed = true
            var resultText: String? = null
            if (!cancelled && working.isNotEmpty()) {
                val sorted = ArrayList(working)
                sorted.sortBy { it.second }
                SharedConfig.loadProxyList()
                var added = 0
                for (i in sorted.indices.reversed()) {
                    val info = sorted[i].first
                    if (info.settings.isValid && !containsKnown(info.settings)) {
                        SharedConfig.addProxy(info)
                        added++
                    }
                }
                if (added > 0) {
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
                }
                resultText = LocaleController.getString(R.string.ImportedProxies) + ": " + added
            } else if (!cancelled) {
                resultText = LocaleController.getString(R.string.NoWorkingProxies)
            }
            val owner = current === this
            if (owner) current = null
            if (!owner) {
                return
            }
            if (resultText != null) {
                BottomProgress.finish(resultText)
            } else {
                BottomProgress.dismiss()
            }
        }

        private fun schedule() {
            if (cancelled || completed) {
                return
            }
            while (running < CONCURRENCY && next < candidates.size && working.size < limit) {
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
                        }
                        BottomProgress.update(progressText(), tested.toFloat() / candidates.size)
                        if (running == 0 && (next >= candidates.size || working.size >= limit || cancelled)) {
                            finish()
                        } else {
                            schedule()
                        }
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
            if (running == 0 && (next >= candidates.size || working.size >= limit)) {
                finish()
            }
        }
    }
}
