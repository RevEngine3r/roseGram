package org.telegram.messenger;

import android.content.SharedPreferences;
import android.net.Network;
import android.os.SystemClock;

import org.telegram.tgnet.ConnectionsManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ProxyRotationController implements NotificationCenter.NotificationCenterDelegate {
    private final static ProxyRotationController INSTANCE = new ProxyRotationController();

    public final static int DEFAULT_TIMEOUT_INDEX = 1;
    public final static List<Integer> ROTATION_TIMEOUTS = Arrays.asList(
            5, 10, 15, 30, 60
    );

    private boolean isCurrentlyChecking;
    private boolean periodicScheduled;
    private boolean sweepActive;
    private boolean sweepManual;
    private int sweepGeneration;
    private long lastNetworkSweepTime;
    private Network lastSweptNetwork;
    private final Runnable startPeriodicSweepRunnable = () -> startSweep(false);

    // Secondary guard behind the netId check: rapid genuine network flapping should still cost one sweep.
    private final static long NETWORK_SWEEP_DEBOUNCE_MS = 5000;
    private Runnable checkProxyAndSwitchRunnable = () -> {
        if (!canRotate() || ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState() != ConnectionsManager.ConnectionStateConnectingToProxy) {
            return;
        }
        isCurrentlyChecking = true;

        int currentAccount = UserConfig.selectedAccount;
        boolean startedCheck = false;
        for (int i = 0; i < SharedConfig.proxyList.size(); i++) {
            SharedConfig.ProxyInfo proxyInfo = SharedConfig.proxyList.get(i);
            if (proxyInfo.checking || proxyInfo.availableCheckTime != 0 && SystemClock.elapsedRealtime() - proxyInfo.availableCheckTime < 2 * 60 * 1000) {
                continue;
            }
            startedCheck = true;
            proxyInfo.checking = true;
            ConnectionsManager.getInstance(currentAccount).checkProxy(proxyInfo.settings, time -> AndroidUtilities.runOnUIThread(() -> {
                proxyInfo.availableCheckTime = SystemClock.elapsedRealtime();
                proxyInfo.checking = false;
                if (time == -1) {
                    proxyInfo.available = false;
                    proxyInfo.ping = 0;
                } else {
                    proxyInfo.ping = time;
                    proxyInfo.available = true;
                }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyCheckDone, proxyInfo);
            }));
        }

        if (!startedCheck) {
            isCurrentlyChecking = false;
            switchToAvailable();
        }
    };

    public static void init() {
        INSTANCE.initInternal();
    }

    // Called by the proxy list UI when rotation enable state or timeout changes.
    public static void settingsChanged() {
        AndroidUtilities.runOnUIThread(() -> {
            // Re-arm, do not merely ensure: a shorter→longer timeout change must replace the pending post.
            INSTANCE.periodicScheduled = false;
            AndroidUtilities.cancelRunOnUIThread(INSTANCE.startPeriodicSweepRunnable);
            INSTANCE.updateConnectionState();
        });
    }

    @SuppressWarnings("ComparatorCombinators")
    private void switchToAvailable() {
        if (!canRotate() || ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState() != ConnectionsManager.ConnectionStateConnectingToProxy) {
            isCurrentlyChecking = false;
            return;
        }

        List<SharedConfig.ProxyInfo> sortedList = new ArrayList<>(SharedConfig.proxyList);
        Collections.sort(sortedList, (o1, o2) -> Long.compare(o1.ping, o2.ping));
        for (SharedConfig.ProxyInfo info : sortedList) {
            if (info == SharedConfig.currentProxy || info.checking || !info.available) {
                continue;
            }

            isCurrentlyChecking = false;
            applySwitch(info);
            return;
        }

        // A failed check must not discard later successful results from this batch.
        isCurrentlyChecking = false;
        for (SharedConfig.ProxyInfo info : SharedConfig.proxyList) {
            if (info.checking) {
                isCurrentlyChecking = true;
                break;
            }
        }
    }

    private void applySwitch(SharedConfig.ProxyInfo info) {
        SharedPreferences.Editor editor = MessagesController.getGlobalMainSettings().edit();
        editor.putBoolean("proxy_enabled", true);
        info.settings.toSharedPreferences(editor);
        editor.apply();

        SharedConfig.currentProxy = info;
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyChangedByRotation);
        ConnectionsManager.setProxySettings(true, info.settings);
    }

    private long rotationTimeoutMs() {
        int index = SharedConfig.proxyRotationTimeout;
        if (index < 0 || index >= ROTATION_TIMEOUTS.size()) {
            index = DEFAULT_TIMEOUT_INDEX;
        }
        return ROTATION_TIMEOUTS.get(index) * 1000L;
    }

    // Periodic re-ranking: unlike the failover path, a working proxy is not kept forever;
    // every timeout interval all proxies are pinged again and the lowest-latency one wins.
    private void scheduleNextSweep() {
        if (periodicScheduled || sweepActive || !canRotate()) {
            return;
        }
        periodicScheduled = true;
        AndroidUtilities.runOnUIThread(startPeriodicSweepRunnable, rotationTimeoutMs());
    }

    private void cancelPeriodic() {
        sweepGeneration++;
        periodicScheduled = false;
        sweepActive = false;
        AndroidUtilities.cancelRunOnUIThread(startPeriodicSweepRunnable);
    }

    private void startSweepNow(boolean manual) {
        AndroidUtilities.cancelRunOnUIThread(startPeriodicSweepRunnable);
        periodicScheduled = false;
        startSweep(manual);
    }

    private void startSweep(boolean manual) {
        periodicScheduled = false;
        if (manual ? SharedConfig.proxyList.isEmpty() : !canRotate()) {
            return;
        }
        sweepActive = true;
        sweepManual = manual;
        final int gen = ++sweepGeneration;
        int currentAccount = UserConfig.selectedAccount;
        for (int i = 0; i < SharedConfig.proxyList.size(); i++) {
            SharedConfig.ProxyInfo info = SharedConfig.proxyList.get(i);
            if (info.checking) {
                continue;
            }
            info.checking = true;
            ConnectionsManager.getInstance(currentAccount).checkProxy(info.settings, time -> AndroidUtilities.runOnUIThread(() -> {
                info.availableCheckTime = SystemClock.elapsedRealtime();
                info.checking = false;
                if (time == -1) {
                    info.available = false;
                    info.ping = 0;
                } else {
                    info.ping = time;
                    info.available = true;
                }
                NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyCheckDone, info);
                checkSweepComplete(gen);
            }));
        }
        // A hung check (web bridge, dropped socket) must not stall the cadence: decide on what answered.
        AndroidUtilities.runOnUIThread(() -> {
            if (gen == sweepGeneration) {
                finishSweep();
            }
        }, rotationTimeoutMs());
        checkSweepComplete(gen);
    }

    private void checkSweepComplete(int gen) {
        if (gen != sweepGeneration) {
            return;
        }
        for (int i = 0; i < SharedConfig.proxyList.size(); i++) {
            if (SharedConfig.proxyList.get(i).checking) {
                return;
            }
        }
        finishSweep();
    }

    private void finishSweep() {
        if (!sweepActive) {
            return;
        }
        sweepGeneration++;
        sweepActive = false;
        switchToBest();
        sweepManual = false;
        scheduleNextSweep();
    }

    private void switchToBest() {
        if (SharedConfig.proxyList.isEmpty() || (!sweepManual && !canRotate())) {
            return;
        }
        // A short network blip can make the current proxy miss the sweep deadline. No answer is not
        // the same as a failed answer: keep the current proxy and let the next cycle decide instead.
        if (!sweepManual && SharedConfig.currentProxy != null && SharedConfig.currentProxy.checking) {
            return;
        }
        SharedConfig.ProxyInfo best = null;
        for (int i = 0; i < SharedConfig.proxyList.size(); i++) {
            SharedConfig.ProxyInfo info = SharedConfig.proxyList.get(i);
            if (info.checking || !info.available) {
                continue;
            }
            if (best == null || info.ping < best.ping || (info.ping == best.ping && info == SharedConfig.currentProxy)) {
                best = info;
            }
        }
        if (best == null || best == SharedConfig.currentProxy) {
            return;
        }
        applySwitch(best);
    }

    private void initInternal() {
        for (int i : SharedConfig.activeAccounts) {
            NotificationCenter.getInstance(i).addObserver(this, NotificationCenter.didUpdateConnectionState);
        }
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxyCheckDone);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxySettingsChanged);
        // The initial connection state may predate observer registration.
        AndroidUtilities.runOnUIThread(() -> {
            updateConnectionState();
            // On relaunch the stored proxy may no longer be the fastest; rank immediately instead of after one timeout.
            if (canRotate()) {
                startSweep(false);
            }
        });
    }

    // Manual "test all and connect to the fastest" from the proxy list; works even with rotation disabled.
    public static void testNowAndConnect() {
        AndroidUtilities.runOnUIThread(() -> INSTANCE.startSweepNow(true));
    }

    // Called by ApplicationLoader when the active network appears or changes (wifi↔wifi, wifi↔cellular):
    // every ping measured on the old network is now stale.
    public static void onNetworkChanged(Network network) {
        AndroidUtilities.runOnUIThread(() -> INSTANCE.networkChangedInternal(network));
    }

    private void networkChangedInternal(Network network) {
        if (!canRotate() || network == null) {
            return;
        }
        // Network.equals compares netId: onCapabilitiesChanged re-fires for the SAME link (bandwidth,
        // transport tweaks) and must not restart the ranking — only a genuinely different network may.
        if (network.equals(lastSweptNetwork)) {
            return;
        }
        lastSweptNetwork = network;
        long now = SystemClock.elapsedRealtime();
        if (now - lastNetworkSweepTime < NETWORK_SWEEP_DEBOUNCE_MS) {
            return;
        }
        lastNetworkSweepTime = now;
        if (sweepActive) {
            return; // a sweep is already measuring on the new network
        }
        startSweepNow(false);
    }

    private boolean canRotate() {
        return SharedConfig.isProxyEnabled() && SharedConfig.proxyRotationEnabled && SharedConfig.proxyList.size() > 1;
    }

    private void updateConnectionState() {
        AndroidUtilities.cancelRunOnUIThread(checkProxyAndSwitchRunnable);
        if (!canRotate()) {
            isCurrentlyChecking = false;
            cancelPeriodic();
            return;
        }
        scheduleNextSweep();

        int state = ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState();
        if (state == ConnectionsManager.ConnectionStateConnectingToProxy) {
            if (!isCurrentlyChecking) {
                AndroidUtilities.runOnUIThread(checkProxyAndSwitchRunnable, rotationTimeoutMs());
            }
        } else {
            isCurrentlyChecking = false;
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.proxyCheckDone) {
            if (!SharedConfig.isProxyEnabled() || !SharedConfig.proxyRotationEnabled || SharedConfig.proxyList.size() <= 1 || !isCurrentlyChecking) {
                return;
            }

            switchToAvailable();
        } else if (id == NotificationCenter.proxySettingsChanged) {
            updateConnectionState();
        } else if (id == NotificationCenter.didUpdateConnectionState && account == UserConfig.selectedAccount) {
            updateConnectionState();
        }
    }
}
