# 代理订阅、剪贴板正则导入、批量测速与消息/频道代理导入

开发说明：本轮为 roseGram 代理页与聊天页增加的批量代理管理能力，复用现有管线（`SharedConfig.addProxy`、`ConnectionsManager.checkProxy`、`ProxySettings.fromUri`），核心逻辑集中在 `tw.nekomimi.nekogram.utils.ProxyUtil` 与新增的 `ProxyBatchTester`。

## 新增功能

### 1. 代理订阅（URL 纯文本，一行一个链接）

- 入口：代理列表页右上「⋮」→ 「添加代理订阅 / 更新代理订阅 / 管理订阅」。
- 存储：订阅 URL 逐行保存在 `mainconfig` 全局设置的 `proxy_sub_urls` 键（`\n` 分隔），与代理列表本体分离。
- 抓取：`ProxyUtil.fetchText()` 在后台线程用 `HttpURLConnection` GET（连接 15s / 读取 20s 超时，3 MB 上限），完成后交回 UI 线程解析。
- 导入：响应正文经功能 2 的正则提取 + `ProxyInfo.fromUrl` 解析，去重后 `SharedConfig.addProxy` 入库，并广播 `proxySettingsChanged` 刷新代理页。
- 「更新代理订阅」顺序抓取全部已存 URL，进度对话框显示当前 URL，可取消。
- 「管理订阅」：列表点击单项 = 只更新该订阅；Neutral「删除」= 多选后批量移除 URL。

### 2. 剪贴板正则导入

- 入口沿用：代理页「从剪贴板导入」（`ProxyUtil.importFromClipboard`）。
- 新增 `ProxyUtil.extractProxyLinks(text)`：正则扫描任意文本，匹配 `tg://(proxy|socks|webproxy)?…`、`tg:proxy…` 及 `https?://(t.me|telegram.me|telegram.dog)/(proxy|socks|webproxy)?…`，终止于空白、`)`、`]`、引号、`<`、`>`，因此 markdown `[Proxy1](tg://proxy?...)`、行内混排、逐行列表都能命中；结果去重。
- 命中链接时走新批量管线（`importProxiesFromText`）；未命中则回退旧的「按空格/换行切分 + Base64」逻辑，保持对旧粘贴格式的兼容。

### 3. 测试、排序并移除不可用

- 入口：代理页「⋮」→ 「测试、排序并清除失效」（`na_menu_test_and_clean`），确认弹层后执行。
- 机制：强制 `checkProxy` 每个代理，`cleanupPending` 记录未完成项；全部完成（`proxyCheckDone`）后删除 `!available` 项，列表按 ping 重排（`updateRows(true)` 原有排序逻辑），toast 报告移除数量。
- 与原有「重新测试所有服务器」「删除不可用服务器」并存：本项是二者组合 + 排序确认。

### 4. 测试并导入消息中的全部代理

- 入口：消息长按/上下文菜单「测试消息中的代理」（`nkbtn_test_msg_proxies = 2038`），仅当 `extractProxyLinks` 在消息正文或 caption（`MessageObject.caption`）中发现代理链接时出现。
- 机制：见「批量测试器」。链接取自 `selectedObject`（或相册组全部消息）。

### 5. 导入整个频道/群组的代理

- 入口：聊天右上「⋮」→ 「导入聊天中的代理」（`nkheaderbtn_test_chat_proxies = 2039`，与导出记录同级，仅普通群组/频道显示）。
- 机制（2026-12-25 起为流式，见文末）：`nkSearchChatProxies()` 用 `messages.search`（`q = "proxy"` → `"socks"` 两轮，每页 100，offset_id 向旧翻页，最多 10 页/查询），**每页**文本在后台线程正则提取 + `ProxyInfo.fromUrl` 解析后立刻 `session.append()` 进入批量测试；测试与翻页并行，达到上限即停止翻页。

### 批量测试器（`ProxyBatchTester.testAndAdd`）

- 并发上限 4，逐个 `ConnectionsManager.checkProxy`，进度条显示「已测试 x / 总数，可用 y」，可取消（取消则不写入）。
- 达到「可用数量」上限即提前停止调度；结果按 ping 升序 `SharedConfig.addProxy`（内部按 settings 去重），广播 `proxySettingsChanged`。
- 支持流式追加候选（`startStream` + `Session.append/finishAppending`，功能 5 逐页喂入，见文末流式化一节）。
- 上限设置：`NaConfig.proxyImportLimit`（键 `ProxyImportLimit`，int，默认 10），UI 在 设置 ▸ Neko 实验页（`ConfigCellTextInput` 数字输入，`ProxyImportLimitTitle/About`）。

## 涉及文件

- `TMessagesProj/src/main/java/tw/nekomimi/nekogram/utils/ProxyUtil.kt` — 正则提取、文本导入、订阅存取与抓取。
- `TMessagesProj/src/main/java/tw/nekomimi/nekogram/utils/ProxyBatchTester.kt` — 新增，批量测试与导入。
- `TMessagesProj/src/main/java/org/telegram/ui/ProxyListActivity.java` — 订阅三项菜单、测试清理流程与对话框。
- `TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java` — 消息菜单项、聊天菜单项、聊天搜索、`nkbtn_onclick` / `nkbtn_onclick_actionbar` 分支。
- `TMessagesProj/src/main/kotlin/xyz/nextalone/nagram/NaConfig.kt` — `proxyImportLimit`。
- `TMessagesProj/src/main/java/tw/nekomimi/nekogram/settings/NekoExperimentalSettingsActivity.java` — 上限设置行。
- `TMessagesProj/src/main/res/values/strings_neko.xml` 与 `values-zh-rCN/strings_neko.xml` — 新字符串。

## 注意 / 未验证项

- 订阅抓取是裸 HTTP（不经当前代理），若订阅源本身被墙需先有可用代理——属鸡生蛋问题，用户可先手动导入一个。
- `messages.search` 只覆盖服务端可搜的文本消息；极老消息（未同步索引）可能搜不到。10 页 × 100 条上限是有意为之，防止大频道超时。
- `checkProxy` 对不可达代理的超时由 native 层决定（通常 ~8s/个）；50 条代理一轮在并发 4 下约需 1-2 分钟。
- 达到上限后停止测试，剩余候选不再验证。

## 2026-12-25 测试提速与卡死修复

- 卡死根因:native `proxyActiveChecks` 只有 4 个槽位(`PROXY_CONNECTIONS_COUNT`),一个"连接成功但不回 ping"的代理会把槽位占满(连接层 25s 超时不覆盖收不到 pong 的情形),Java 侧回调永不返回,批量测试对话框停在最后几条(如 34 tested / 3 working)。
- `TMessagesProj/jni/tgnet/ConnectionsManager.cpp` `select()` 新增每轮扫描:超过 `PROXY_CHECK_TIMEOUT_MILLIS`(10s,定义在 `Defines.h`)未完成的检查强制失败,清理请求、`closeSocket` 掉卡住的连接、释放槽位并拉取下一个排队检查。判定标准不变(完整握手 + ping/pong RTT),只加速"死代理"的失败路径。
- `ProxyBatchTester.kt` 增加 30s Java 看门狗(仅非 WEB 类型;WEB 走单实例 WebView 桥,排队等待不是代理故障,不误判),保证流程永不假死。
- 2026-12-25 补:测试全面改为**非阻塞底部进度条**(`BottomProgress.kt`,基于 `Bulletin.ProgressLayout` + `BulletinWindow`,Telegram 风格):不再弹模态对话框,进度实时刷新(已测/总数/可用),带 **取消** 按钮,完成/失败后短暂显示结果自动消失;频道搜索阶段先显示 "Loading" 条(60s 兜底自动收起)。测试在应用切后台后仍继续(状态在独立 Session,不依赖 Activity)。
- `ProxyUtil.updateSubscriptions` 订阅更新同样改用 `BottomProgress`,不再弹对话框。
- ~~频道导入候选顺序反转为**从后往前**测试(`Collections.reverse`)~~ → 流式改造后搜索天然由新到旧翻页,最新代理最先入队,无需反转。
- `WebProxyConnectionTester.NATIVE_CHECK_TIMEOUT` 20s → 12s(对齐新的 10s native 检查期限)。

## 2026-12-25 频道导入流式化(修复整页收集导致的卡死)

- 现象:大频道点「导入聊天中的代理」后整个应用冻结,只能杀进程。
- 根因:旧实现先攒完全部 20 页搜索结果,**在 UI 线程上**一次性做 拼接 + 正则提取 + 每条链接 `Uri.parse`/`getQueryParameter`×6/IDN 解析;代理刷屏频道一页就能命中上千条链接,解析量随消息数线性膨胀,主线程被长时间占死。
- 新流程(`ChatActivity.nkSearchChatProxies`):
  - 每页回调仅做轻量字符串收集;拼接、正则、解析放进 `new Thread` 后台执行(与 `ProxyUtil.fetchText` 同款,本 fork 无 `runOnBackgroundThread` 助手)。
  - 解析结果立即 `ProxyBatchTester.Session.append()` —— 测速从第一页就开始,与后续翻页**并行**;跨批次按 `ProxySettings` equals/hashCode 去重。
  - `NkProxyImportState`(AtomicInteger pending + fetchDone)保证最后一页的后台解析落地后才 `finishAppending()`,避免"输入完成"早于候选到达导致误报无代理。
  - 每个翻页节点检查 `session.isActive()` / `limitReached()`:达到上限或用户点取消后,后续搜索请求直接停掉;Session 完成判定改为「无运行中检查 && 候选耗尽 && 输入已结束」。
- `ProxyBatchTester` API:`startStream(account, limit)` 返回公开 `Session`(`append/finishAppending/isActive/limitReached/cancel`);一次性入口 `testAndAdd` 内部同一实现(append + finishAppending)。进度条只在出现真实候选后显示(带取消),纯 Loading 场景完成时回落为 toast。
- `showLoading` 兜底 60s → 180s(两轮 search 在慢网下可超过 60s)。
- 编译验证:`:TMessagesProj:compileDebugJavaWithJavac` BUILD SUCCESSFUL(2026-12-25);真机大频道场景待复测。

## 2026-12-25 频道导入再次"冻结"根因:BottomProgress 用 Application context 弹 BulletinWindow(已修复)

- 现象:模拟器复现,点「导入聊天中的代理」后界面永久定格(非掉帧),触屏 15s 后系统 ANR;进程仍存活、logcat 无崩溃弹窗。
- 取证链:debuggerd 无 root 不可用 → 应用自身 ANRDetector 的 `Thread.getAllStackTraces` dump 里**没有 main 线程**;`/proc/<pid>/task/<pid>` 显示 main 处于 `futex_wait`;最终从 dropbox `data_app_anr`(16:25:12)拿到 main 原生栈:`AndroidRuntime::start → DestroyJavaVM → WaitForOtherNonDaemonThreadsToExit`——main 的 Java `ActivityThread.main()` 已经返回,进程卡在"等所有非守护线程退出",而 Telegram 的 DispatchQueue2 队列线程全是非守护线程 → 永不退出 → 半死僵尸。
- 直接死因(logcat 16:19:15.72):`WindowManager$BadTokenException: token null`,栈:`BottomProgress.attachCurrent → Bulletin$BulletinWindow.show`。`BottomProgress` 用 `ApplicationLoader.applicationContext` 创建 BulletinWindow——Dialog 没有 activity 就没有 window token;`isSafeToShow(appContext)` 对非 Activity 恒为 true,挡不住。触发时机:频道导入点击后 `showLoading()` 立刻挂窗。
- 为什么表现为"冻结"而不是闪退:实验设置里的 catch-crashes 吞掉了主线程未捕获异常,main 沿 Looper 退出但进程未死(见上),窗口停留在最后一帧。
- 修复(`tw/nekomimi/nekogram/utils/BottomProgress.kt` `attachCurrent()`):本 fork 的 MessagesController/ApplicationLoader 没有 `getCurrentActivity`/`getMainActivity`(13.x API 已移除),改用 fork 自身的惯例入口 `LaunchActivity.getSafeLastFragment()` + `BulletinFactory.of(fragment).create(bar, -1)`——这条路径生成的是挂在 fragment 视图容器上的 Bulletin(`Bulletin.make(BaseFragment,…)`),不是 Dialog,不存在 window token 问题;无可见 fragment 时直接跳过挂窗,`update()`/`finish()` 在 `bar.parent == null` 时会重试,进度条稍后补上;`show()` 外再包一层 try/catch 兜底。全仓其余 `BulletinWindow.make` 用法均传 activity context,本处是唯一例外。
- 验证:`assembleDebug` 后模拟器重装,大频道「导入聊天中的代理」全流程复测。用户已确认冻结消失(2026-12-25)。

## 2026-12-25 逐页测试门控:测完当前页候选才拉下一页,满 limit 立即停

- 反馈:修复冻结后频道导入先一次性收集 532 个候选再慢慢测(15 测 3 可用)——原流式实现只做了"每页解析后即 append",但翻页不受测试进度约束,页到即翻,候选在队列里越积越多。
- 需求(用户明确):从当前已加载消息提取代理→测试这批→够 limit(默认 10 个可用)就停,不够再拉下一页,如此往复。
- 实现:
  - `ProxyBatchTester.Session` 新增 `onSettled(action)`:当"已 append 的候选全部测完"(`running==0 && next>=candidates.size`)或会话结束(取消/完成/达 limit)时在 UI 线程执行 action;`deliver` 尾、`append` 尾、`finish`、`cancel` 均调 `fireSettled()`。
  - `ChatActivity.nkSearchChatProxies` 响应处理:有文本的页,在解析线程 finally 的 UI 任务里先 `session.onSettled(→ nkProxyContinuePage)` 再 `state.maybeFinish`;`nkProxyContinuePage` 统一做 活跃/limit 检查后决定翻页或换查询词(`"proxy"`→`"socks"`)。无文本页直接继续。`UIUtil.runOnUIThread` 与 `AndroidUtilities.runOnUIThread` 同为 main handler FIFO,append 先于注册执行,无竞态。
  - 效果:每页最多几十个候选,测完(含 30s 超时判失败)才请求下一页;任一时刻测到第 10 个可用即 `finish()` 入库并停止翻页,不再出现"先收几百个再排队测"。
- 验证:重编译安装后频道导入复测,观察进度条候选总数应接近"已测数"而非整频道匹配数。

## 2026-12-25 离开聊天/切后台不再中断测试

- 反馈:进度卡显示测试中,退出该聊天去做别的事后测试"中断"。
- 根因(三层):
  1. **UI 假死**:`BottomProgress` 仅在 `bar.parent == null` 时重挂卡片;而 Bulletin 的 `hide()` 只把 `parentLayout` 从 fragment 容器移除,bar 的 parent 仍是那个死掉的 `ParentLayout`,条件永不成立 → 离开聊天后卡片永久消失,完成结果也落在不可见视图上,看起来像测试被中止(实际测试仍在跑)。
  2. **后台真停**:`jni/tgnet/ConnectionsManager.cpp` `select()` 在 app 暂停 `CONNECTION_BACKGROUND_KEEP_TIME`(10s)后进入 networkPaused 并挂起连接,只有 salt/上传/下载请求能豁免;代理测速的 TL_ping 不在豁免之列 → 后台里在途检查收不到 socket 事件,全靠 Java 30s 看门狗判失败,结果失真。
  3. **翻页驱动挂在 ChatActivity 实例**:`nkSearchChatProxies` 系列是实例方法,靠"销毁后 Java 对象字段仍可用"续命,泄漏一个死 Activity 且脆弱。
- 修复:
  - `BottomProgress.reattachIfGone(bar)`:以 `bar.isAttachedToWindow` 判定卡片是否还挂在活动窗口;掉线则非动画 `hide(false,0)` 清掉旧 bulletin 并重挂到 `getSafeLastFragment()`。`update()`/`finish()` 均调用 → 进度卡跟着用户切屏走,结果文本也补挂显示。
  - `ConnectionsManager.cpp` `select()`:sleep 判定新增豁免——`proxyActiveChecks` 或 `proxyCheckQueue` 非空时 `dontSleep = true`(与上传/下载同款 `lastPauseTime = now` 续期),测速期间网络线程在后台照常收发;4 槽测完自动放行休眠。
  - `ChatActivity`:输入 peer 在点击时一次性捕获,`NkProxyImportState(account, inputPeer)` + 三个 `nk*` 方法改 `static`,全部走 `ConnectionsManager.getInstance(state.account)`;销毁中的 ChatActivity 不再被回调链引用。
  - `ProxyBatchTester`:会话存活期间启动 `KeepAliveJob`(JobIntentService,自限 60s)并以 45s 周期续期,进程保持 service 优先级,规避 Android 12+ cached-process 冻结;`current` 置空(完成/取消)即 `finishJob()` 停止续期。注意:用户手动划掉App(进程被杀)仍无法续跑,超出本改动范围。
- 验证:编译 + 真机/模拟器复测「导入聊天中的代理」→ 立即切到其他聊天/后台 → 进度卡应在新界面重新出现并持续刷新,回来后代理列表已按 ping 排序入库。

## 2026-12-25 进度卡全面改为「通知 + 代理页内进度」,发现即可用立即入库

- 反馈:重挂修复后进度卡仍让模拟器整应用无响应。取证(logcat 22:10:01.573):`BottomProgress.attachCurrent(BottomProgress.kt:112)` 抛 FATAL `IllegalStateException: The specified child already has a parent`——`Bulletin.hide(false,0)` 只把 `ParentLayout` 从容器移除,bar 仍挂在其下,重挂时 `ParentLayout` 构造里 `addView(bar)` 直接崩;catch-crashes 吞掉后 main 线程退出 → 僵尸冻结(ANR dump 101 个线程、无 "main")。
- 用户新设计(明确指令):测速期间用**系统通知**显示进行中+进度,并应用内**代理设置页**显示进度;**彻底移除底部进度卡(toast 卡)**,两者足够。
- 实现:
  - `NotificationCenter` 新增全局动作 `proxyBatchProgress`。
  - `ProxyBatchTester.kt` 重写 UI 侧:删除全部 `BottomProgress` 调用;`startStream` 起即挂 `NOTIFY_TAG/NOTIFY_ID` 的 ongoing 低优先级通知(标题=ProxySettings,正文=`ProxyTestProgress` 三元组,进度:候选集未定或翻页间歇→indeterminate,否则 tested/candidates;点击→`LaunchActivity` + `tg://settings/data/proxy/use-proxy` 深链;右侧 Cancel 动作 → 显式包名隐式广播 `CANCEL_PROXY_BATCH_TEST` → 动态注册(exported 不需要、RECEIVER_NOT_EXPORTED)的 BroadcastReceiver → `cancelCurrent()`,无需改 manifest)。会话结束 `removeNotification()` 并另发一条可自动清除的结果通知(导入 N 个/未发现/无可用)。`endAndBroadcast` 里非 owner(被新会话顶替)直接返回,不碰新会话的通知与 keep-alive。
  - **发现即入库**:`deliver` 每测到一个可用代理立刻 `SharedConfig.addProxy`(带上 available/ping/availableCheckTime 免得代理页再重复 ping)并广播 `proxySettingsChanged`;取消、划掉、崩溃都不丢已测结果;`finish` 不再批量入库,结果文案用 `imported` 计数。`startStream` 前 `SharedConfig.loadProxyList()` 保证查重基线新鲜。
  - `ProxyListActivity`:新增行 `batchProgressRow`(会话存活时为第 0 行,`VIEW_TYPE_BATCH_PROGRESS`/`BatchProgressCell`:进度文本+红色 Cancel+水平进度条),观察 `proxyBatchProgress` → `updateRows(true)`;`onFragmentDestroy` 注销。
  - `ChatActivity`:频道导入入口删掉 `ProxyBatchTester.showLoading()`;`BottomProgress` 保留给订阅更新(`ProxyUtil.updateSubscriptions`)并在 `attachCurrent()` 重挂前先 `(bar.parent as? ViewGroup)?.removeView(bar)`,修掉上述崩溃根因。
- 验证:重编译安装后复测:频道导入→退出聊天→下拉通知栏应见进行中通知且计数增长;进「设置→数据→代理」顶部横幅同步进度;通知 Cancel/横幅 Cancel 后已入库代理仍在列表;测满 limit 自动停并发结果通知。

## 2026-12-25 并行测速数量可配(默认 30)

- 需求:频道导入测速太慢(固定 4 并发),希望默认 30 并行并允许用户调整。
- 瓶颈链:Java 侧 `ProxyBatchTester` 固定 `CONCURRENCY=4`;真正硬限制是 native `tgnet` 的 `PROXY_CONNECTIONS_COUNT=4`(`Defines.h`)——`checkProxyInternal` 只有 4 个 `ConnectionTypeProxy` 槽位,多余检查进 `proxyCheckQueue` 串行排队。
- 改动:
  - `jni/tgnet/Defines.h`:`PROXY_CONNECTIONS_COUNT` 4→32。这些槽位仅测速使用(真实代理流量走主连接的 socks 覆盖,不占此数组),放大只增加懒创建的 `Connection` 指针槽;保留 2 个余量,批量测试满负荷时轮换/故障切换仍有空闲槽。
  - `ProxyBatchTester.kt`:删除常量,`schedule()` 每次读 `SharedConfig.proxyTestConcurrency`(`coerceIn(1, 30)`);新增 `MAX_CONCURRENCY=30` 与 UI 用选项表 `CONCURRENCY_OPTIONS={1,4,8,16,30}`。
  - `SharedConfig`:`proxyTestConcurrency`(存原始个数,默认 30),持久化键 `proxyTestConcurrency`,load 时钳位。
  - `ProxyListActivity`:「使用代理」开关下新增 info 行 + `SlideChooseView` 行(1/4/8/16/30 at a time),改动即 `saveConfig()`,下一个 `schedule()` 生效(运行中的会话也即时跟随)。
  - 字符串:`ProxyTestConcurrencyInfo`、`ProxyTestConcurrencyOption`(values + values-zh-rCN)。
- 注意:30 并发时看门狗 30s、native 超时 10s 不变;WEB 代理仍走串行桥,不受此值影响。后台保活豁免条件(`proxyActiveChecks`/`proxyCheckQueue` 非空)无需改动,槽位变多自动覆盖。
- 验证:`compileDebugJavaWithJavac` 通过;native 改动需 `assembleDebug`(CMake 重编 libtgnet)后模拟器复测频道导入,速度应显著提升;代理页新行调回 4 应与旧行为一致。

## 2026-12-25 修复:测速横幅点 Cancel 后应用冻结(主线程 CCE)

- 现象:模拟器上点横幅「Cancel」停止批量测速后整个应用假死;ANR dump 214 线程、无 tid=1 main(僵尸冻结签名,同前)。
- 取证(logcat 23:19:53.281):`FATAL EXCEPTION: main — ClassCastException: ProxyListActivity$BatchProgressCell cannot be cast to TextCheckCell`,栈 `ProxyListActivity.lambda$createView$13(ProxyListActivity.java:575)` ← `RecyclerListView$RecyclerListViewItemClickListener$1$1.run`。
- 根因(既有竞态,非本次并行改动引入):Cancel 子 View 的 OnClickListener 与 RecyclerListView 自制的 item-click 分发在同一次 UP 中先后入队;cancel 任务先跑→`updateRows(true)` 删掉第 0 行横幅→`useProxyRow` 移到 0;滞后的 item-click 任务拿着**旧 BatchProgressCell 视图 + 新 position 0**,命中 `position == useProxyRow` 分支后强转 TextCheckCell 崩溃。catch-crashes 吞掉后 main 沿 Looper 退出→冻结假象。
- 修复:`onItemClick` 的 useProxy/rotation 两个 TextCheckCell 分支加 `view instanceof TextCheckCell` 守卫——视图与行号不匹配(陈旧分发)时直接落空,不误触开关也不崩。
- 附带:并行选项滑块标签由「N at a time」改为纯数字(5 段标签互相重叠),说明文字由上方 info 行承担。
- 验证:重编重装后复测——批量测速进行中点横幅 Cancel:应用保持响应、横幅消失、已入库代理保留;滑块行显示 1/4/8/16/30 且默认选中 30 无重叠。
