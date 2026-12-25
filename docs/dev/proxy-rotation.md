# 代理自动轮换(Proxy Rotation)

## 原行为(错误)

`org.telegram/messenger/ProxyRotationController` 只在连接卡进 `ConnectingToProxy`(当前代理挂掉)时才批量重测并切换。只要当前代理还能连通,无论 ping 多差都永远粘住不换——5s/10s 的"轮换超时"设置实际上只是失败检测的重试延迟,不是周期性重排。

## 2026-12-25 改为周期性延迟优先

需求(用户明确):设了超时(5/10/15/30/60s,`SharedConfig.proxyRotationTimeout` 直接作为 `ROTATION_TIMEOUTS` 下标,默认下标 1=10s)后,**每 T 秒重测全部代理,连上 ping 最低的那个**;当前代理即使工作正常也要参与重排。

实现(`ProxyRotationController.java`):

- 保留原失败快切路径(`checkProxyAndSwitchRunnable` + `switchToAvailable`,仅 `ConnectingToProxy` 时生效)。
- 新增周期性 sweep 状态机:`periodicScheduled`/`sweepActive`/`sweepGeneration`(代数号作废上一轮迟到回调):
  - `scheduleNextSweep()`:T 毫秒后跑 `startPeriodicSweep()`;
  - `startPeriodicSweep()`:对每个 `!checking` 的代理 `checkProxy`(无视 2 分钟缓存,拿新鲜 ping),回调统一更新 `ping/available/availableCheckTime` 并 post `proxyCheckDone`;全部答完→`finishSweep()`;另挂一个 T 毫秒的 deadline,卡住的检查(如 web 桥)不影响节奏,按已答结果决策;
  - `finishSweep()`:`switchToBest()`——在 `available && !checking` 里选 ping 最小(当前代理同参与;ping 相同优先保留当前,防抖),若与 `currentProxy` 不同则 `applySwitch()`(抽自原切换代码:写 SharedPreferences + `setProxySettings` + `proxySettingsChanged`/`proxyChangedByRotation` 通知),再排下一轮。
- `canRotate()`(`isProxyEnabled && proxyRotationEnabled && size>1`)不满足时 `cancelPeriodic()` 彻底停摆。
- UI 挂钩(`ProxyListActivity`):「自动轮换」开关与超时滑杆变更后调 `ProxyRotationController.settingsChanged()`(post `updateConnectionState`),开启即启动、改超时即重置节奏;否则连接状态稳定时不会触发任何通知,sweep 永不启动。
- `updateConnectionState()` 现在同时维护两条路径:失败快切 runnable + 周期 sweep 的启停。

验证:模拟器多代理列表,开轮换、超时 5s,观察当前代理 ping 变差(或另一代理更快)时约 5s 内自动切换;关闭开关或关掉代理后停止。

## 2026-12-25 事件触发:网络切换立即重排、启动立即重排、手动"测速并连接"

- 需求(用户明确):wifi↔wifi / wifi↔蜂窝切换后必须重测;app 重启后立刻测一轮并连最低延迟(而不是等一个超时周期);代理页加手动触发"测试全部并连接最快"的入口。
- 实现:
  - `ProxyRotationController` 周期逻辑参数化为 `startSweep(boolean manual)`(manual 时不要求 `canRotate`,只要列表非空;`switchToBest` 同步放行 `sweepManual`),`startSweepNow(manual)` 取消挂起的下一轮并立即开跑;代数号 `sweepGeneration` 照常作废旧轮迟到回调。
  - **启动即测**:`initInternal()` 的首个 UI 任务里,`canRotate()` 则马上 `startSweep(false)`。
  - **网络切换**:`ApplicationLoader` 既有 `ConnectivityManager.NetworkCallback`(`onAvailable`/`onCapabilitiesChanged`)追加 `ProxyRotationController.onNetworkChanged()`(同包无需 import);控制器侧仅 `canRotate()` 时响应,并按 5s(`NETWORK_SWEEP_DEBOUNCE_MS`)去抖——capability 微调(同网信号变化)不应连环重测。
  - **手动按钮**:`ProxyListActivity` 右上角 ⋮ 菜单新增 `na_menu_test_and_connect=1011`「Test all and connect to the fastest」(新串 `TestAndConnectProxies`,values/strings_nekox.xml;仅英文基准,未补译),调 `ProxyRotationController.testNowAndConnect()`(轮换关闭也能用),并像 RetestPing 项一样刷新一批 cell 状态;各代理结果通过既有 `proxyCheckDone` 通知自动刷新列表。
- 注意:手动轮结束后 `scheduleNextSweep()` 仍受 `canRotate()` 约束——轮换关闭时只此一次,不会启动周期任务。

## 2026-12-25 修:网络抖动误触发(设 60s 仍几秒一测)与"过早放弃当前代理"

- 现象/根因(用户判断正确):`ConnectivityManager.onCapabilitiesChanged` 对**同一条链路**也会反复回调(带宽估计、transport 属性微调),旧实现只按 5s 去抖,于是 60s 设置下仍近乎每 5s 全量重测;另外瞬时断网时当前代理的检查没等到应答就被 deadline 剔除出候选,导致"测不到就换"的过早放弃。
- 修复(`ProxyRotationController.java`):
  - `onNetworkChanged(Network)` 透传回调的 Network 对象,用 `Network.equals`(比 netId)记录 `lastSweptNetwork`:同链路 churn 直接忽略;真正的 wifi↔wifi(换 AP 即新 netId)/wifi↔蜂窝才会触发重排。5s 去抖降为二次保险;`sweepActive` 时跳过(正在测的这轮本来就在新网络上)。
  - `switchToBest()`:自动轮若 `currentProxy.checking` 仍未应答(可能只是瞬断)→ 本轮不换,交给下一周期;"没应答"≠"死了"。手动按钮(`sweepManual`)不受此限制,用户点了就要结果。
  - `settingsChanged()`:改超时滑杆后先 cancel+清 `periodicScheduled` 再 `updateConnectionState()`——此前只"确保有定时器",5s→60s 的加长不会替换已挂起的旧 post。
  - `updateConnectionState` 失败快切延迟统一走 `rotationTimeoutMs()`(带下标钳制),不再直接 `ROTATION_TIMEOUTS.get(...)`。
- 验证:设 60s 后观察日志,同 wifi 挂机等 ping 应只在 60s 节奏与真实切网时出现;拔插 wifi/切蜂窝时各一次立即重排。
