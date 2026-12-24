package tw.nekomimi.nekogram.utils

import android.app.Activity
import android.app.AlertDialog
import org.telegram.messenger.LocaleController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.R
import org.telegram.messenger.SharedConfig
import org.telegram.tgnet.ConnectionsManager
import org.telegram.utils.proxy.ProxySettings
import java.util.Collections

object ProxyBatchTester {

    private const val CONCURRENCY = 4

    private fun containsKnown(settings: ProxySettings): Boolean {
        for (info in SharedConfig.proxyList) {
            if (info.settings == settings) return true
        }
        return false
    }

    @JvmStatic
    @JvmOverloads
    fun testAndAdd(activity: Activity, account: Int, candidatesIn: List<SharedConfig.ProxyInfo>, limitIn: Int, dialog: AlertDialog? = null) {
        val seen = HashSet<SharedConfig.ProxyInfo>()
        val candidates = ArrayList<SharedConfig.ProxyInfo>()
        for (info in candidatesIn) {
            if (seen.add(info)) candidates.add(info)
        }
        val limit = if (limitIn <= 0) 10 else limitIn
        if (candidates.isEmpty()) {
            dialog?.dismiss()
            AlertUtil.showToast(LocaleController.getString(R.string.NoProxiesFound))
            return
        }

        var next = 0
        var running = 0
        var tested = 0
        var cancelled = false
        var completed = false
        val working = Collections.synchronizedList(ArrayList<Pair<SharedConfig.ProxyInfo, Long>>())

        val alertDialog = dialog ?: AlertDialog.Builder(activity).create()
        alertDialog.setTitle(LocaleController.getString(R.string.TestingProxies))
        if (dialog == null) {
            alertDialog.setButton(AlertDialog.BUTTON_NEGATIVE, LocaleController.getString(R.string.Cancel)) { d, _ ->
                cancelled = true
                d.dismiss()
            }
        }
        alertDialog.setCancelable(false)

        fun updateMessage() {
            alertDialog.setMessage(LocaleController.formatString(R.string.ProxyTestProgress, tested, candidates.size, working.size))
        }

        fun finish() {
            if (completed) return
            completed = true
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
                AlertUtil.showToast(LocaleController.getString(R.string.ImportedProxies) + ": " + added)
            } else if (!cancelled) {
                AlertUtil.showToast(LocaleController.getString(R.string.NoWorkingProxies))
            }
            alertDialog.dismiss()
        }

        updateMessage()
        alertDialog.show()

        lateinit var schedule: () -> Unit
        schedule = {
            if (cancelled || completed) {
                Unit
            } else {
                while (running < CONCURRENCY && next < candidates.size && working.size < limit) {
                    val info = candidates[next++]
                    running++
                    ConnectionsManager.getInstance(account).checkProxy(info.settings) { time ->
                        UIUtil.runOnUIThread {
                            running--
                            tested++
                            if (!cancelled && !completed && time != -1L) {
                                working.add(Pair(info, time))
                            }
                            updateMessage()
                            if (running == 0 && (next >= candidates.size || working.size >= limit || cancelled)) {
                                finish()
                            } else {
                                schedule()
                            }
                        }
                    }
                }
                if (running == 0 && (next >= candidates.size || working.size >= limit)) {
                    finish()
                }
                Unit
            }
        }
        UIUtil.runOnUIThread { schedule() }
    }
}
