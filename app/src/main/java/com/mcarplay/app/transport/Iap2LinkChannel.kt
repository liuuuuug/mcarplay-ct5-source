package com.mcarplay.app.transport

import com.mcarplay.app.iap2.Iap2LinkEngine
import java.io.Closeable
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 链路通道：一个读线程 + 一个节奏线程驱动 [Iap2LinkEngine]，向会话层暴露
 * 阻塞式的 sendControl/recvControl 与 awaitReady。
 */
class Iap2LinkChannel(
    private val stream: DuplexStream,
    name: String = "iap2-link",
    private val role: Role = Role.INITIATOR,
    private val initialMaxOutgoing: Int = Iap2LinkEngine.DEFAULT_MAX_OUTGOING,
    private val waitForPeerMarker: Boolean = false,
    private val renegotiateOnPeerMarker: Boolean = false,
    private val log: (String) -> Unit = {},
) : Closeable {
    enum class Role {
        INITIATOR,
        RESPONDER,
    }

    private val engine =
        Iap2LinkEngine(
            maxOutgoing = initialMaxOutgoing,
            waitForPeerMarker = waitForPeerMarker,
        ).apply {
            this.renegotiateOnPeerMarker = renegotiateOnPeerMarker
        }
    private val lock = Object()
    private val controls = LinkedBlockingQueue<Iap2LinkEngine.Event.Control>()
    private val readyLatch = CountDownLatch(1)
    private val terminatedLatch = CountDownLatch(1)

    @Volatile
    private var terminated = false
    private var readySignalled = false

    /** 链路被引擎终止时的原因；null = 正常 close 或仍在运行。 */
    @Volatile
    var terminationReason: String? = null
        private set

    /** 对端最后一帧（含纯 ACK）的单调时钟毫秒；从未收到为 -1。 */
    @Volatile
    private var lastPeerFrameAtMillis = -1L

    /** 入站帧头分类计数（每条都输出，不设上限、不节流）。 */
    private val inboundHeaderCounts = LinkedHashMap<String, Int>()

    val isAlive: Boolean get() = !terminated

    /** 测试用读线程栅栏：输入序号快照已取、引擎锁尚未获取。 */
    @Volatile
    internal var beforeInboundFeed: ((ByteArray) -> Unit)? = null

    /** 测试用读线程栅栏：模拟 read 已返回、输入序号快照尚未取的调度暂停。 */
    @Volatile
    internal var beforeInboundSnapshot: ((ByteArray, Int) -> Unit)? = null

    /** 测试用写线程栅栏：输出已取出、尚未交给同步传输层。 */
    @Volatile
    internal var beforeOutputHandoff: ((ByteArray) -> Unit)? = null

    init {
        log("LINK: local initial maxOutgoing=$initialMaxOutgoing waitForPeerMarker=$waitForPeerMarker")
        if (renegotiateOnPeerMarker) log("LINK: 对端链路代际重协商已启用")
        if (waitForPeerMarker) engine.onPeerMarkerReceived = { log("LINK probe rx: peer marker") }
        engine.onRawMarker = { bytes ->
            log("LINK marker rx: " + bytes.joinToString(" ") { "%02x".format(it) })
        }
        engine.onPeerSynchronizationAdopted = { sync ->
            log(
                "LINK: 采纳对端会话表 maxOutgoing=${sync.maxOutgoing} maxLen=${sync.maxLength} " +
                    "sessions=" + sync.sessions.joinToString { "${it.id}/k${it.kind}/v${it.version}" },
            )
        }
        engine.onUnknownSessionData = { sessionId, size ->
            log("LINK: 丢弃未知会话 $sessionId 的数据帧（$size 字节）")
        }
        engine.onPeerRenegotiation = { detail ->
            log("LINK: 对端要求重建 iAP2 链路，已回 marker+SYN 并重协商（$detail）")
        }
        engine.onPeerLinkRestart = { generation ->
            log("LINK: 对端重建 iAP2 链路代际 #$generation，回显 SYN|ACK 已获 ACK，会话层须重识别")
        }
        engine.onFrameReceived = { control, sequence, ack, sessionId, size ->
            lastPeerFrameAtMillis = nowMillis()
            log(
                "LINK rx: ctl=0x${"%02x".format(control)} seq=$sequence ack=$ack " +
                    "session=$sessionId len=$size",
            )
        }
        engine.onFrameSent = { control, sequence, ack, sessionId, size ->
            log(
                "LINK tx: ctl=0x${"%02x".format(control)} seq=$sequence ack=$ack " +
                    "session=$sessionId len=$size",
            )
        }
        // RFCOMM/蓝牙通道由 BtSession 负责关闭 socket 并在车机重连后重建。
        engine.rebuildOnNewSyn = true
        Thread({ runReader() }, "$name-reader").apply {
            isDaemon = true
            start()
        }
        Thread({ runPacer() }, "$name-pacer").apply {
            isDaemon = true
            start()
        }
    }

    /** 等待链路协商完成（会话 10 可写）。 */
    fun awaitReady(timeoutMillis: Long): Boolean {
        if (!readyLatch.await(timeoutMillis, TimeUnit.MILLISECONDS)) return false
        return !terminated
    }

    /** 对端最后一帧距今的毫秒数；从未收到过对端帧返回 null。只用于诊断日志。 */
    fun millisSinceLastPeerFrame(): Long? = lastPeerFrameAtMillis.takeIf { it >= 0 }?.let { nowMillis() - it }

    /**
     * 等待链路终结（[close] 或读写失败），最多 [timeoutMillis]；返回是否已终结。
     * 可被中断：调用方若需要在已中断状态下等待，先清除中断标志、等完再恢复。
     */
    fun awaitTerminated(timeoutMillis: Long): Boolean = terminatedLatch.await(timeoutMillis, TimeUnit.MILLISECONDS) || terminated

    /** 对端协商的最大控制载荷（已扣除帧头与校验和），协商前为 null。 */
    fun peerMaxControlPayload(): Int? = synchronized(lock) { engine.peerSynchronization?.maxLength?.minus(Iap2LinkEngine.HEADER_BYTES + 1) }

    /** 对端在已建立链路上发起重协商的次数（CT5 等会重建 iAP2 链路的车机）。 */
    val peerRestarts: Int get() = engine.peerRestarts

    /** 排入一个完整控制载荷；链路已死返回 false。窗口满时内部积压，由 ACK 驱动发出。 */
    fun sendControl(
        bytes: ByteArray,
        awaitAck: Boolean = true,
        holdStopAndWaitSlot: Boolean = false,
        onSent: ((Int) -> Unit)? = null,
    ): Boolean {
        synchronized(lock) {
            if (terminated) return false
            val accepted = engine.sendControl(bytes, nowMillis(), awaitAck, holdStopAndWaitSlot, onSent)
            drainOutputLocked()
            return accepted
        }
    }

    /** 取下一个控制载荷；超时或链路结束返回 null。 */
    fun recvControl(timeoutMillis: Long): ByteArray? = recvControlPacket(timeoutMillis)?.bytes

    internal fun recvControlPacket(timeoutMillis: Long): Iap2LinkEngine.Event.Control? {
        if (timeoutMillis == 0L && terminated && controls.isEmpty()) return null
        val polled =
            try {
                controls.poll(timeoutMillis, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        return if (polled === null || polled === POISON) null else polled
    }

    override fun close() {
        finish(null)
    }

    // ---- 内部 ----

    private fun runReader() {
        try {
            synchronized(lock) {
                when (role) {
                    Role.INITIATOR -> engine.start(nowMillis())
                    Role.RESPONDER -> engine.startBluetoothResponder()
                }
                drainOutputLocked()
            }
            val buffer = ByteArray(4096)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) {
                    finish(null)
                    return
                }
                if (count == 0) continue
                beforeInboundSnapshot?.invoke(buffer, count)
                val sentSequenceAtArrival = engine.sentSequenceAtWireSnapshot()
                val bytes = buffer.copyOf(count)
                beforeInboundFeed?.invoke(bytes)
                synchronized(lock) {
                    if (terminated) return
                    if (waitForPeerMarker && !readySignalled) {
                        log("LINK probe rx: bytes=$count")
                    }
                    dumpInbound(bytes)
                    engine.feed(bytes, nowMillis(), sentSequenceAtArrival)
                    processEventsLocked()
                    drainOutputLocked()
                    signalReadyLocked()
                }
            }
        } catch (error: Throwable) {
            finish(error.message ?: error.javaClass.simpleName)
        }
    }

    /** 原始字节全量抓包：每块都完整输出，不设预算、不截断。 */
    private fun dumpInbound(bytes: ByteArray) {
        classifyInboundHeader(bytes)
        if (bytes.isEmpty()) return
        log("RAW rx: " + bytes.joinToString(" ") { "%02x".format(it) })
    }

    /** 入站帧头分类计数，每条都输出，便于对照 0x4300 后的 marker 序列。 */
    private fun classifyInboundHeader(bytes: ByteArray) {
        val kind =
            when {
                bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0x55.toByte() -> "markerFF55"
                bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0x5A.toByte() -> "frameFF5A"
                bytes.isEmpty() -> "empty"
                else -> "otherHeader"
            }
        inboundHeaderCounts[kind] = (inboundHeaderCounts[kind] ?: 0) + 1
        log(
            "LINK 入站分类统计 " +
                inboundHeaderCounts.entries.joinToString(" ") { "${it.key}=${it.value}" },
        )
    }

    private fun runPacer() {
        while (!terminated) {
            val deadline: Long?
            synchronized(lock) {
                if (terminated) return
                engine.advanceTime(nowMillis())
                processEventsLocked()
                drainOutputLocked()
                signalReadyLocked()
                deadline = engine.nextDeadlineMillis()
                if (deadline == null) {
                    try {
                        lock.wait(PACER_POLL_MILLIS)
                    } catch (_: InterruptedException) {
                        return
                    }
                }
            }
            if (deadline != null) {
                val sleep = (deadline - nowMillis()).coerceIn(1, PACER_POLL_MILLIS)
                try {
                    Thread.sleep(sleep)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    /** 持锁调用：抽取引擎事件并搬运输出。 */
    private fun processEventsLocked() {
        while (true) {
            when (val event = engine.pollEvent() ?: return) {
                is Iap2LinkEngine.Event.Control -> {
                    if (!controls.offer(event)) {
                        engine.feedEof()
                        return
                    }
                }

                is Iap2LinkEngine.Event.Dead -> {
                    finishLocked(event.reason?.let { IOException(it) })
                    signalReadyLocked()
                    return
                }
            }
        }
    }

    private fun drainOutputLocked() {
        val bytes = engine.takeOutput(markAsHandedToWire = false)
        if (bytes.isEmpty()) return
        dumpOutbound(bytes)
        beforeOutputHandoff?.invoke(bytes)
        try {
            engine.beginOutputHandoff()
            stream.write(bytes)
            engine.markOutputHandedToWire()
        } catch (error: IOException) {
            engine.abortOutputHandoff()
            finishLocked(error)
        }
        signalReadyLocked()
    }

    /** 原始出向字节全量输出，不设预算、不截断。 */
    private fun dumpOutbound(bytes: ByteArray) {
        log("RAW tx: " + bytes.joinToString(" ") { "%02x".format(it) })
    }

    private fun signalReadyLocked() {
        if (!readySignalled && engine.state == Iap2LinkEngine.State.NORMAL) {
            readySignalled = true
            readyLatch.countDown()
        }
    }

    private fun finish(reason: String?) {
        synchronized(lock) { finishLocked(reason?.let { IOException(it) }) }
    }

    private fun finishLocked(failure: IOException?) {
        if (terminated) return
        terminated = true
        terminationReason = failure?.message
        controls.offer(POISON) // 哨兵：唤醒阻塞的接收方（LBQ 不接受 null）
        readyLatch.countDown()
        lock.notifyAll()
        runCatching { stream.close() }
        terminatedLatch.countDown()
        if (failure != null) {
            log("LINK closed: ${failure.message}")
        } else {
            log("LINK closed")
        }
    }

    private fun nowMillis(): Long = System.nanoTime() / 1_000_000L

    private companion object {
        const val PACER_POLL_MILLIS = 20L

        /** 链路终结哨兵；真实控制载荷至少包含一段 CSM 帧，不会为空。 */
        val POISON = Iap2LinkEngine.Event.Control(ByteArray(0), null)
    }
}
