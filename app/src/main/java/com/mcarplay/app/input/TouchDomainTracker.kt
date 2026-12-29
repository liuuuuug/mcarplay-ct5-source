package com.mcarplay.app.input

/**
 * [TouchDomainMapping] 的状态侧：记录观测上限、按手势锁定上报域、产出修正后的 HID 范围。
 *
 * 为什么需要单独一层：映射必须「DOWN 时算一次、整笔复用」。观测上限会随手指移动增长，
 * 逐帧重算会让一笔拖拽中途比例跳变、落点抖动；而纯函数 [TouchDomainMapping.domainFor]
 * 本身不持有状态，便于单测与对照实车日志。
 *
 * 只用于「没有可用 HID 描述符范围」的回退路径：描述符可用时调用方直接跳过本类，
 * 已验证车机的原样透传行为不受影响。
 */
internal class TouchDomainTracker {
    private var observedMaxX = 0
    private var observedMaxY = 0
    private var gestureActive = false
    private var domainX = 0
    private var domainY = 0
    private var loggedX = -1
    private var loggedY = -1
    private var pendingLog: String? = null

    /**
     * 逐帧入口：先记原始观测值，必要时锁本次手势的域，最后返回供
     * [com.mcarplay.app.carlife.mapCarLifeTouch] 使用的范围。
     */
    fun resolve(
        base: TouchReports.CoordinateRange,
        contacts: List<TouchReports.Contact>,
    ): TouchReports.CoordinateRange {
        if (contacts.isEmpty()) return base
        for (contact in contacts) {
            if (contact.xPixels > observedMaxX) observedMaxX = contact.xPixels
            if (contact.yPixels > observedMaxY) observedMaxY = contact.yPixels
        }
        val primary = contacts.firstOrNull { it.slot == 0 } ?: contacts.first()
        if (primary.down && !gestureActive) {
            gestureActive = true
            lock(base)
        } else if (!primary.down && gestureActive) {
            gestureActive = false
        }
        if (domainX == 0 && domainY == 0) return base
        return base.copy(
            maxX = if (domainX > 0) base.minX + domainX - 1 else base.maxX,
            maxY = if (domainY > 0) base.minY + domainY - 1 else base.maxY,
        )
    }

    /** 域发生变化时返回一行诊断文本（消费即清空），避免每笔手势刷屏。 */
    fun consumeDomainChangeLog(): String? {
        val line = pendingLog
        pendingLog = null
        return line
    }

    fun reset() {
        observedMaxX = 0
        observedMaxY = 0
        gestureActive = false
        domainX = 0
        domainY = 0
        loggedX = -1
        loggedY = -1
        pendingLog = null
    }

    private fun lock(base: TouchReports.CoordinateRange) {
        val spanX = base.maxX - base.minX + 1
        val spanY = base.maxY - base.minY + 1
        val observedX = observedMaxX - base.minX + 1
        val observedY = observedMaxY - base.minY + 1
        val x = TouchDomainMapping.domainFor(spanX, observedX, TouchDomainMapping.enabled)
        val y = TouchDomainMapping.domainFor(spanY, observedY, TouchDomainMapping.enabled)
        domainX = if (x == spanX) 0 else x
        domainY = if (y == spanY) 0 else y
        if (domainX == loggedX && domainY == loggedY) return
        loggedX = domainX
        loggedY = domainY
        pendingLog =
            if (domainX == 0 && domainY == 0) {
                "TOUCH-DOMAIN: 自适应已开——上报域未超出回退域 ${spanX}x$spanY" +
                    "（观测上限 ${observedMaxX}x$observedMaxY），仍原样透传"
            } else {
                "TOUCH-DOMAIN: 上报域 ${if (domainX > 0) domainX else spanX}x" +
                    "${if (domainY > 0) domainY else spanY} → 回退域 ${spanX}x$spanY" +
                    "（观测上限 ${observedMaxX}x$observedMaxY）"
            }
    }
}
