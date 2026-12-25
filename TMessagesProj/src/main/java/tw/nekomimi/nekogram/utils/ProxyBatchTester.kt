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
    private const val LOADING_BAR_MS = 180_000L

    private var current: Session? = null

    @JvmStatic
    fun showLoading() {
        BottomProgress.showLoading(LocaleController.getString(R.string.Loading), LOADING_BAR_MS)
    }

    @JvmStatic
    fun startStream(account: Int, limitIn: Int): Session {
        val limit = if (limitIn <= 0) 10 else limitIn
        current?.cancel()
        val session = Session(account, limit)
        current = session
        return session
    }

    @JvmStatic
    @JvmOverloads
    fun testAndAdd(account: Int, candidatesIn: List<SharedConfig.ProxyInfo>, limitIn: Int = 0) {
        val session = startStream(account, limitIn)
        session.append(candidatesIn)
        session.finishAppending()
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
        @Volatile private var cancelled = false
        @Volatile private var completed = false
        private var inputDone = false
        private var barShown = false
        private val working = Collections.synchronizedList(ArrayList<Pair<SharedConfig.ProxyInfo, Long>>())
        private val settleCallbacks = ArrayList<Runnable>()

        fun isActive(): Boolean = !cancelled && !completed

        fun limitReached(): Boolean = working.size >= limit

        fun cancel() {
            if (cancelled || completed) return
            cancelled = true
            completed = true
            if (current === this) current = null
            BottomProgress.dismiss()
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
                if (!barShown) {
                    barShown = true
                    BottomProgress.show(progressText(), LocaleController.getString(R.string.Cancel)) {
                        cancel()
                    }
                } else {
                    BottomProgress.update(progressText(), progressFraction())
                }
                schedule()
                fireSettled()
            }
        }

        fun finishAppending() {
            UIUtil.runOnUIThread {
                if (!isActive()) return@runOnUIThread
                inputDone = true
                tryFinish()
            }
        }

        private fun progressText(): String =
            LocaleController.formatString(R.string.ProxyTestProgress, tested, candidates.size, working.size)

        private fun progressFraction(): Float =
            if (candidates.isEmpty()) 0f else tested.toFloat() / candidates.size

        private fun tryFinish() {
            if (running == 0 && next >= candidates.size && inputDone) {
                finish()
            }
        }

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
                resultText = LocaleController.getString(
                    if (tested == 0) R.string.NoProxiesFound else R.string.NoWorkingProxies
                )
            }
            val owner = current === this
            if (owner) current = null
            if (!owner) {
                fireSettled()
                return
            }
            if (resultText != null) {
                if (barShown) {
                    BottomProgress.finish(resultText)
                } else {
                    BottomProgress.dismiss()
                    AlertUtil.showToast(resultText)
                }
            } else {
                BottomProgress.dismiss()
            }
            fireSettled()
        }

        private fun schedule() {
            if (!isActive()) {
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
                        BottomProgress.update(progressText(), progressFraction())
                        if (working.size >= limit || cancelled) {
                            finish()
                        } else {
                            schedule()
                            tryFinish()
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
