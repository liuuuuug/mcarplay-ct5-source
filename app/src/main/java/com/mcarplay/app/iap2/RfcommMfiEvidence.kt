package com.mcarplay.app.iap2

/**
 * 蓝牙 RFCOMM iAP2 链路的 MFi 认证证据（2026-12-29 CT5 诊断定谳）。
 *
 * 事实：CT5 的 MFi 挑战应答 **0xAA03 只走蓝牙 RFCOMM iAP2 链路**（32B 挑战，~0.5s 回 68B 签名），
 * 而 AirPlay 控制通道上的虚拟 iAP2 链路发 20B/32B/16B 挑战三轮全静默。旧实现把「发送成功」
 * 当成认证成功，在隧道侧无依据发 0xAA05 并触发 MIB3 突发；车机从未回显订阅，RECORD 后
 * 21.0~22.2s 固定关闭视频数据口，随后事件通道 RST、蓝牙 ACL 断开。
 *
 * 这里只保留「本进程收到过有效 0xAA03」这一可核验事实，供同一会话的 WiFi 阶段读取；
 * 它不能证明隧道侧自身通过了挑战，因此只用于**避免重复发无应答挑战/伪造 0xAA05**，
 * 而不是把隧道认证标记为 CONFIRMED。
 */
internal object RfcommMfiEvidence {
    @Volatile
    var confirmed: Boolean = false
        private set

    @Volatile
    var receiverIdentity: String? = null
        private set

    @Volatile
    var challengeLength: Int = 0
        private set

    /** 与 RFCOMM 0x4E0C 一致的确定性设备 UUID（由本机蓝牙 MAC 派生）。 */
    @Volatile
    var deviceUuid: String? = null
        private set

    @Volatile
    var confirmedAtElapsedMs: Long = 0L
        private set

    fun record(
        identity: String?,
        length: Int,
        uuid: String?,
        nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime(),
    ) {
        receiverIdentity = identity
        challengeLength = length
        deviceUuid = uuid
        confirmedAtElapsedMs = nowElapsedMs
        confirmed = true
    }

    fun clear() {
        confirmed = false
        receiverIdentity = null
        challengeLength = 0
        deviceUuid = null
        confirmedAtElapsedMs = 0L
    }

    /** 仅接受同一会话内新鲜（默认 120s）的 RFCOMM 认证证据。 */
    fun isFresh(
        nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime(),
        maxAgeMs: Long = 120_000L,
    ): Boolean = confirmed && confirmedAtElapsedMs > 0L && nowElapsedMs - confirmedAtElapsedMs in 0L..maxAgeMs
}
