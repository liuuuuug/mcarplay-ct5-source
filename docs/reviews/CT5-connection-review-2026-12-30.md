# CT5 / A2LL 连接稳定性——代码审查报告（增量基线）

日期：2026-12-30
仓库：`liuuuuug/mcarplay-ct5-source`
本地源码：`D:\Desktop\mcarplay-ct5-source-20261229_1798513291172675246 (2)`
性质：**只读审查报告，不含任何代码修改**。按「先报告、后分阶段实施」执行。

---

## 0. 结论摘要

1. 当前 `main` = `5b0b059`；GitHub 与两份本地目录完全一致、工作区干净。远端**只有 main 一个分支**，没有 `dev`、没有 tag、没有 release，因此「最新正式版本」在仓库层面不存在独立基线，只能以 `main` HEAD 为基线。
2. 现有 APK 是用 `566c95e` 打的 `remote/debug`。`566c95e..5b0b059` 的差异只有声明文案、`.gitignore` 与已删除的日志，**没有任何连接逻辑改动**，所以 APK 的协议行为等同当前 `main`。
3. 用户点名的能力**已经存在且经过单测覆盖**：RFCOMM 入站/出站仲裁（`BtSessionGate`）、连接取消与 generation 防旧回调（`RealAttemptScope` / `AttemptRegistry` / `SessionHandoffOwnership`）、pending response 清理（`AirPlayClient`）、RTSP 分帧、自动重连熔断/冷却/退避（`AutoReconnectGuard`、`SessionController`）。**本次不重写、不重复实现**。
4. `AirPlayLivenessMonitor` 已是 observe-only 四通道监视器，但**没有**独立的 Event / 视频 / 音频通道、FIN/RST 来源结构化、断开前 10s 时间线和「首个 teardown 原因」。这是 P0 诊断扩展的唯一合理落点，且不得改变其阈值、优先级或 teardown 行为。
5. **证据约束**：此前 12-29 原始日志已按用户要求从仓库与本地删除（回收站可恢复）。现有证据能证明「车机侧 20～36s 收摊、RFCOMM 先关 ACL 后断、Wi-Fi 隧道 0xAA03 静默」，但**不能证明首连失败时的 SDP/RFCOMM 竞争，也不能证明当前 `main` 的 peer_fin 首发来源**。禁止据此猜测协议参数；阶段 1 只做观察扩展，先补抓新日志。

---

## 1. 分支 / 版本 / 构建核对

| 项目 | 结果 |
|---|---|
| GitHub 分支 | 仅 `main` → `5b0b0591756cecee7e836846ba6ceefa481d31d0` |
| `dev` 分支 | 不存在 |
| tags / releases | 均为空 |
| 本地 `(2)` / 原目录 | 均 `5b0b059`，工作区干净 |
| 构建变体 | `bridge` 维度：`standard`（包名不变）、`remote`（`applicationIdSuffix = ".rd"`）→ **两个包可并存安装**，存在同时注册 iAP2 监听的可能 |
| 现有 APK | `(2)/app/build/outputs/apk/remote/debug/app-remote-debug.apk`，2026-12-29 18:53，构建自 `566c95e` |
| `566c95e..5b0b059` 差异 | `.gitignore`、`DISCLAIMER.md`、`Disclaimer.kt`、`DisclaimerContent.kt`、`DisclaimerTest.kt`、删除 10346 行 jsonl；**无协议/连接代码改动** |

结论：不存在需要合并的 `dev` 或正式版分支，也没有版本回退空间；所有修改都在 `main` 上增量进行。

---

## 2. 现有连接架构与状态转换（已核对，避免重复实现）

### 2.1 一次连接的编排链

```
用户点击 / 车机回连
  → SessionController.startConnect / onReceiverObservation
  → AttemptRegistry.activate(scope)          [Attempt.kt / ConnectionSession.activateAttempt]
  → AttemptRunner.joinWifi                    [Wi-Fi 加入 + handoff 校验]
  → discover(SDP / ctrl 邀请 / 0x4301 端点)
  → pair(PairVerify 或明文兜底)
  → setup(SETUP / 通道关闭重邀)
  → AttemptMediaStartup(视频/音频/事件接线)
  → AirPlayClient(控制/RTSP/feedback/keepAlive)
```

`ConnectionSession` 只是 `registry` / `handoff` / `clientSlot` / 具名 BT 请求的薄协调器，不持有第二份身份；`Attempt` 只组合 `AttemptInput` 与 `RealAttemptScope`，`realScope` 是唯一的生命周期与取消真相源。**不应在这两个类里新增状态机。**

### 2.2 已存在、本次禁止重复实现的能力

| 能力 | 位置 | 现状 |
|---|---|---|
| RFCOMM 入站/出站仲裁 | `Iap2BluetoothClient.kt:959` `BtSessionGate` | `admitInbound()` 在出站 `connect()` 仍阻塞时凭 `dialingPending` 抢占并关在途 socket；已建立出站则拒绝入站；`expireOutbound()` 超时先让迟到结果失效；`sessionActive` 暂停一切出站探测 |
| 旧代次防污染 | `Iap2BluetoothClient.countsAsPostConnectDrop()`、`SessionController` claim `generation`、`AirPlayClient.isConnectionCurrent()` | 只有「仍拥有当前通道 + 仍在运行 + 同代」才计入对端秒断；旧回调不计熔断 |
| 取消后退出 | `AttemptRunner` 每阶段 `scope.isActive` / `session.handoffCancelled(attempt)` / `releaseHandoff()`；`RealAttemptScope.sleep()` 可中断 | 取消路径已铺满，不需要新增闩锁 |
| pending response 清理 | `AirPlayClient.kt:3656-3709`（登记、代次复核、超时移除）、`3916-3917`（关闭时快照 + clear） | 已有完整清理；`drainPending()` 由 AttemptRunner 调用 |
| RTSP 分帧 | `AirPlayClient.kt:3787`「RTSP 分帧拒绝」 | 已有按帧边界解析与拒绝日志 |
| 心跳协议口径 | `AirPlayClient.startKeepAlive()` `KEEPALIVE_INTERVAL_MS = 5_000`；`/feedback` 1s；`keepAliveSendStatsAsBody` 依 `/info` 声明 | 5s 是针对 10s 看门狗的实测值；**禁止盲目缩短或伪造响应** |
| 自动重连治理 | `AutoReconnectGuard.kt`（3 轮零帧熔断、3 分钟冷却、按地址隔离）、`SessionController:1732` 手动断开 30s 冷却、`1779` 手动连接清零、`ReconnectAttribution` | 熔断/冷却/退避完整；阶段 4 只加临时总开关，不动这些数值和逻辑 |
| 回放/契约测试 | `app/src/test/java/com/mcarplay/app/replay/`（`BtLinkReplayTest`、`BidirectionalIap2ReplayTest` 等）、`BtSessionGateTest`、`AirPlayLivenessMonitorTest`、`Ct5TunnelMfiTest` | 已具备协议回放框架，新增测试应复用 |

---

## 3. P0-a：首次点击不能进入 Wi-Fi 阶段

### 3.1 可核对的时序事实（代码层）

- `Iap2BluetoothClient` 的 SDP 探测：`fetchUuidsWithSdp` + `ACTION_UUID` 广播等待窗 `SDP_PROBE_TIMEOUT_MILLIS = 2_500L`，结果缓存到本次客户端停止；`sdpGateDecision()` 允许「SDP 无 `…caff` 但像车机」时仍连接。
- RFCOMM 出站：`createRfcommSocketToServiceRecord(ACCESSORY_IAP2_UUID)`，`BtSessionGate.beginOutbound/connectOutbound` 登记 in-flight；真实入站可通过 `admitInbound()` 抢占仍在拨号的出站。
- 会话闸门：`BtSessionGate.sessionActive` 在端点交付后由 `SessionController:1982` 置 true，在 `2200/2297/5045` 置 false。若上一轮异常退场未清到 false，会静默挡掉下一次出站。
- 并存包风险：`remote` 与 `standard` 包名不同，可同时安装；两者都会声明 iAP2 相关 intent/launch 路径，但**当前没有跨包互斥锁**。是否真实争抢 SCN 5，需日志证明。

### 3.2 证据缺口（必须先补，不猜）

现有 12-29 日志都是「已连上后断开」，**没有首次点击失败的 SDP → RFCOMM → Wi-Fi 时间线**。需要新抓一份从「用户首次点击」开始、包含以下字段的日志：

- `BT-C:` SDP 结论、`ACTION_UUID` 到达时刻、`sdpGateDecision` 放行理由
- `BtSessionGate` 的 inbound/outbound 受理与拒绝结果（**当前日志未打印仲裁结论**）
- RFCOMM 建链/断开的本地与对端发起方向
- `AIRPLAY:` / `WIFI_JOINED` / `RECEIVER_RESOLVED` 里程碑
- 是否同时装有 `standard` 与 `remote(.rd)` 两个包，以及当时各自进程是否在跑

### 3.3 阶段 2 的最小修改候选（待证据触发，本轮不做）

1. 在 `BtSessionGate.admitInbound/beginOutbound/expireOutbound` 的**已有分支**上补一行诊断日志（受理/拒绝 + 原因 + 代次），不改变返回值与锁语义。
2. 若证据显示首次点击被 `sessionActive` 残留挡住：只在 SessionController 既有的终态清理点（2200 / 2297 / 5045）补齐清除，不新增第二处状态源。
3. 若证据显示两个包并存争抢：只加一个跨进程互斥/持有者标记，不动 `BtSessionGate` 的仲裁规则本身。

**不做**：重写 `Iap2BluetoothClient`、改 SDP 超时、改 UUID、改 `sdpGateDecision` 判定。

---

## 4. P0-b：几十秒后自动断开（peer_fin）

### 4.1 现有 Liveness Monitor

`AirPlayLivenessMonitor` 四通道：`TCP_CONTROL`、`RTSP_FEEDBACK`、`MEDIA_STREAM`、`UDP_KEEPALIVE`；状态 `IDLE/HEALTHY/PROBE_DUE/STALLED/CONFIRMED_DISCONNECTED`；优先级 `TCP_CONTROL > RTSP_FEEDBACK > MEDIA_STREAM > UDP_KEEPALIVE`；UDP 仅建议性，不升级整体状态。真实传输失败通过独立回调直接置 `CONFIRMED_DISCONNECTED`，不等待超时。

`Snapshot.describe()` 已输出 `reason=` 与各通道 `silentMs/err/notice`。`AirPlayClient:3740` 已把读线程退出分类为 `peer_fin`（read() = -1，对端有序关闭）、`peer_closed` 等，`firstControlCloseCause` 保留精确分类。

### 4.2 明确：peer_fin ≠ 心跳问题

12-29 日志显示控制通道关闭前 `RTSP_FEEDBACK`、`MEDIA_STREAM`、`UDP_KEEPALIVE` 均健康，且 `VIDEO: 车机关闭了屏幕数据口（EOF）` 先于 `Connection reset` 与 ACL 断开。DroidCar 12-24 蓝牙栈日志进一步显示同一车机上 RFCOMM 关闭先于 ACL 断开 0.9～5.9s，断开原因多为 `REMOTE_USER_TERMINATED_CONNECTION(0x13)`。**因此不得把 peer_fin 直接归因为心跳失效，也不得据此改 KeepAlive 周期。**

### 4.3 阶段 1：只观察诊断（本阶段唯一可观察行为）

在**现有** `AirPlayLivenessMonitor` 内增量扩展，保持阈值、优先级、状态机与所有 teardown 行为不变：

- 新增通道粒度：`EVENT`（独立）、`VIDEO`、`AUDIO`（从合并的 `MEDIA_STREAM` 中细分观察）。保留 `MEDIA_STREAM` 作为兼容聚合项，避免破坏 `AirPlayLivenessMonitorTest` 与日志契约测试。
- 新增结构化「最后收发」：每通道记录 `lastRxAtMs` / `lastTxAtMs` / `lastRxSummary` / `lastTxSummary`（如 RTSP 方法+CSeq、event type、视频帧类型、音频包序号），取代目前单一的 `lastDetail`。
- 新增 FIN/RST 来源：`recordTcpConfirmedDisconnect(reason, source)` 扩展为带 `source` 字段（读线程 EOF / 写异常 / 本地 teardown / 连接代次过期），保持旧重载兼容。
- 新增断开前 10s 环形时间线：固定容量（例如 200 条）的 `ArrayDeque`，只记录观察事件，输出 `SESSION: 断链前10秒时间线`；不参与任何判定。
- 新增「首个 teardown 原因」钩子：在 `SessionController.teardownCoordination` 的既有终态入口记录第一个原因并冻结后续覆盖，避免被收摊日志改写。

配套：`AirPlayLivenessMonitorTest` 扩展纯单测（时钟注入已有）；`LogContractTest` 若约束日志格式则同步扩展。改动落点只有监视器与诊断输出，**不改 AirPlayClient 主流程、不改 SessionController 判定**。

阶段 1 的验收产物：一次真实断链日志能直接回答「哪条通道先异常、FIN/RST 谁发的、最后一条收发是什么、首个 teardown 原因是什么」。

---

## 5. P1：协议修复（证据驱动，不在本轮实施）

只有在阶段 1 日志给出明确证据后才选择对应模块，一次只改一个可观察行为：

| 若证据显示 | 修改落点 | 硬约束 |
|---|---|---|
| 车机 `/info` 声明的 keepAlive 行为与当前 5s/opcode 不符 | `AirPlayClient.startKeepAlive()` / `SetupInfo.keepAliveSendStatsAsBody` | 依接收端已验证行为，**不缩短周期、不伪造响应** |
| `/feedback` 在长请求期间停摆导致看门狗 | 已有异步 request + CSeq 分离路径；只在证据指向处调整等待逻辑 | 不恢复同步读，不动 pending 清理 |
| 隧道 MFi 挑战再次静默但仍发 `0xAA05` | `VirtualIap2Link`（当前 `566c95e` 已有 CT5 严格门控） | 不回退到 RFCOMM 继承；不改非 CT5 默认策略 |
| 主屏切换后无 IDR | `ScreenOwnership` / `CarLifeSession.requestKeyFrame()` | 不伪造帧，不改视频/音频/触控逻辑 |

每步都配 `replay/` 下的协议回放测试，用真实报文序列钉死行为。

---

## 6. P2：调试期临时关闭自动重连

现状：`AutoReconnectGuard` 已有熔断（3 轮零帧 / 3 分钟）、按地址隔离、手动清零；`SessionController` 另有手动断开后 30s 冷却与邀请重试退避。

阶段 4 的最小改动：在已有偏好设置入口增加一个「调试期暂停自动重连」开关，仅在 `remote` 变体默认可见/可切；自动重连**放行点**读取该开关，为 true 时只跳过自动发起，不影响手动连接，也不清除/重置熔断计数与冷却状态。根因修复并实车验证后，把开关默认恢复为关闭。**不动** `AutoReconnectGuard` 的阈值、冷却时长、退避曲线与记账逻辑。

---

## 7. 分阶段实施计划与验收

| 阶段 | 单一可观察行为 | 代码范围 | 验证 |
|---|---|---|---|
| 0 证据采集 | 首连 + 断链双日志 | 无代码改动 | 新日志（原日志已删，不可复用） |
| 1 观察诊断 | 断链前 10s 时间线 + 通道细分 + 首因 | `AirPlayLivenessMonitor`、`SessionController` 诊断输出 | 单测 + 日志契约测试 + 真机复现 |
| 2 首连时序 | 仲裁结果可见；必要时补齐闸门清理 | `BtSessionGate` 日志、SessionController 既有终态点 | `BtSessionGateTest`、`BtLinkReplayTest` |
| 3 协议单点 | 依证据选定一个协议模块 | 见第 5 节表格 | 协议回放测试 |
| 4 重连开关 | 调试期可暂停自动重连 | 偏好设置 + 放行点 | `AutoReconnectGuardPreferencesTest` |
| 5 验收 | 首次连接成功、连续 10 分钟、手动断开/重连正常、无自动断开循环 | 无新代码 | 真车单变量测试 |

**约束**：每阶段单独提交、单独验证；没有日志证据的协议改动一律不做；不改视频/音频/触控/显示逻辑；不恢复已删除的原始日志入库。

---

## 8. 实施状态（2026-12-30 更新）

用户已批准三项：进入阶段 1、抓新日志、本报告入库。

- **阶段 1 已实施**：`AirPlayLivenessMonitor` 新增 observe-only 诊断层（RTSP_CONTROL / EVENT / VIDEO / AUDIO 细分、最后收发内容与时间、FIN/RST 来源、有界 10s / 256 条协议时间线、首个 teardown 原因冻结）。高频 AUDIO/VIDEO 只更新最后活动、不灌入时间线。`AirPlayClient` 在控制通道 TX/RX、FIN/RST 分类、EVENT EOF、teardown 归因处接入；`StreamPipeline`/`SessionController` 分别在视频帧与音频包回调接入。所有改动均不参与任何状态判定、阈值或 teardown 行为。
- **新日志抓取**：由手机端 `remote/debug` 调试桥直传云电脑；请同时记录是否并存安装 `standard` 与 `remote(.rd)` 两个包。
- **本报告**：已写入 `docs/reviews/CT5-connection-review-2026-12-30.md`，随阶段 1 一并提交推送。
