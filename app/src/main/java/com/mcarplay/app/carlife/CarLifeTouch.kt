package com.mcarplay.app.carlife

import com.mcarplay.app.input.TouchReports

enum class CarLifeTouchAction {
    DOWN,
    MOVE,
    UP,
}

/**
 * 一条待写入 9340 通道的触摸指令。
 *
 * 单指走单点通道（0x68002/3/4，负载 `CarlifeTouchSinglePoint{x,y}`）；
 * 双指手势走复合动作通道（0x68001，负载 `CarlifeTouchAction{action,x,y}`）。
 * 两条通道各维护一套指针状态，混用会互相覆盖，因此由状态机统一产出指令序列。
 */
data class CarLifeTouchCommand(
    val serviceType: Int,
    val x: Int,
    val y: Int,
    val action: Int = 0,
) {
    val payload: ByteArray
        get() =
            if (serviceType == CarLifeProtocol.TOUCH_ACTION) {
                CarLifeProtocol.touchActionPayload(action, x, y)
            } else {
                CarLifeProtocol.touchPayload(x, y)
            }
}

/**
 * CarLife accepts one strict touch gesture: DOWN, zero or more MOVEs, then UP.
 * Keeping the transition rules here also gives the network layer a single
 * place to synthesize a final UP when a channel or session is torn down.
 *
 * 双指（HID 槽 1）按下后整笔手势切到 0x68001 复合动作通道：槽 0 的移动与最终
 * UP 也走同一条通道；收尾顺序固定为「先 POINTER_UP(手指 1)，再 ACTION_UP」，
 * 顺序反了会在引擎侧留下一个永不放开的幽灵触点。单指路径与旧实现完全一致。
 */
class CarLifeTouchState {
    private var active = false
    private var lastX = 0
    private var lastY = 0
    private var multiActive = false
    private var slot1Down = false
    private var slot1X = 0
    private var slot1Y = 0

    /** 兼容单指调用点：返回旧的三态动作，复合动作不会出现在槽 0 的单指路径上。 */
    @Synchronized
    fun onContact(
        x: Int,
        y: Int,
        down: Boolean,
        width: Int,
        height: Int,
    ): CarLifeTouchAction? {
        val command = onSlotContact(0, x, y, down, width, height).singleOrNull() ?: return null
        return when (command.serviceType) {
            CarLifeProtocol.TOUCH_DOWN -> CarLifeTouchAction.DOWN
            CarLifeProtocol.TOUCH_MOVE -> CarLifeTouchAction.MOVE
            CarLifeProtocol.TOUCH_UP -> CarLifeTouchAction.UP
            else -> null
        }
    }

    /** 带槽位的入口：一帧可产出多条指令（例如双指收尾的 POINTER_UP + ACTION_UP）。 */
    @Synchronized
    fun onSlotContact(
        slot: Int,
        x: Int,
        y: Int,
        down: Boolean,
        width: Int,
        height: Int,
    ): List<CarLifeTouchCommand> {
        if (slot !in 0..1 || width <= 0 || height <= 0) return emptyList()
        if (x !in 0 until width || y !in 0 until height) return emptyList()
        if (slot == 1) return onSecondPointer(x, y, down)

        val action =
            when {
                down && !active -> CarLifeTouchAction.DOWN
                down -> CarLifeTouchAction.MOVE
                active -> CarLifeTouchAction.UP
                else -> return emptyList()
            }
        lastX = x
        lastY = y
        if (action == CarLifeTouchAction.UP) {
            active = false
            if (!multiActive) return listOf(single(CarLifeProtocol.TOUCH_UP, x, y))
            val out = ArrayList<CarLifeTouchCommand>(2)
            if (slot1Down) {
                out += compound(CarLifeProtocol.TouchAction.withPointer(CarLifeProtocol.TouchAction.POINTER_UP, 1), slot1X, slot1Y)
            }
            out += compound(CarLifeProtocol.TouchAction.UP, x, y)
            resetMulti()
            return out
        }
        active = true
        if (action == CarLifeTouchAction.DOWN) return listOf(single(CarLifeProtocol.TOUCH_DOWN, x, y))
        return if (multiActive) {
            listOf(compound(CarLifeProtocol.TouchAction.MOVE, x, y))
        } else {
            listOf(single(CarLifeProtocol.TOUCH_MOVE, x, y))
        }
    }

    /** 槽 1：只负责切换/驱动复合动作通道，不参与单指状态机。 */
    private fun onSecondPointer(
        x: Int,
        y: Int,
        down: Boolean,
    ): List<CarLifeTouchCommand> {
        if (!down) {
            if (!slot1Down) return emptyList()
            slot1Down = false
            return if (multiActive && active) {
                listOf(compound(CarLifeProtocol.TouchAction.withPointer(CarLifeProtocol.TouchAction.POINTER_UP, 1), slot1X, slot1Y))
            } else {
                emptyList()
            }
        }
        // 第一根手指还没按下就来了槽 1：多半是车机把占位槽报成按下，忽略。
        if (!active) return emptyList()
        if (!slot1Down) {
            slot1Down = true
            slot1X = x
            slot1Y = y
            if (multiActive) return emptyList()
            multiActive = true
            return listOf(compound(CarLifeProtocol.TouchAction.withPointer(CarLifeProtocol.TouchAction.POINTER_DOWN, 1), x, y))
        }
        if (x == slot1X && y == slot1Y) return emptyList()
        slot1X = x
        slot1Y = y
        return if (multiActive) listOf(compound(CarLifeProtocol.TouchAction.MOVE, x, y)) else emptyList()
    }

    /** 通道/会话拆除时补发的收尾指令；双指手势按固定顺序收尾。 */
    @Synchronized
    fun releaseCommands(): List<CarLifeTouchCommand> {
        if (!active) {
            resetMulti()
            return emptyList()
        }
        val out = ArrayList<CarLifeTouchCommand>(2)
        if (multiActive) {
            if (slot1Down) {
                out += compound(CarLifeProtocol.TouchAction.withPointer(CarLifeProtocol.TouchAction.POINTER_UP, 1), slot1X, slot1Y)
            }
            out += compound(CarLifeProtocol.TouchAction.UP, lastX, lastY)
        } else {
            out += single(CarLifeProtocol.TOUCH_UP, lastX, lastY)
        }
        active = false
        resetMulti()
        return out
    }

    @Synchronized
    fun releasePoint(): Pair<Int, Int>? {
        if (!active) return null
        active = false
        resetMulti()
        return lastX to lastY
    }

    @Synchronized
    fun reset() {
        active = false
        resetMulti()
    }

    private fun resetMulti() {
        multiActive = false
        slot1Down = false
        slot1X = 0
        slot1Y = 0
    }

    private fun single(
        serviceType: Int,
        x: Int,
        y: Int,
    ) = CarLifeTouchCommand(serviceType, x, y)

    private fun compound(
        action: Int,
        x: Int,
        y: Int,
    ) = CarLifeTouchCommand(CarLifeProtocol.TOUCH_ACTION, x, y, action)
}

internal fun mapCarLifeTouch(
    x: Int,
    y: Int,
    source: TouchReports.CoordinateRange,
    targetWidth: Int,
    targetHeight: Int,
): Pair<Int, Int>? {
    if (!source.isValid || targetWidth <= 0 || targetHeight <= 0) return null
    return mapTouchAxis(x, source.minX, source.maxX, targetWidth) to
        mapTouchAxis(y, source.minY, source.maxY, targetHeight)
}

private fun mapTouchAxis(
    value: Int,
    sourceMin: Int,
    sourceMax: Int,
    targetSize: Int,
): Int {
    val span = (sourceMax.toLong() - sourceMin.toLong()).coerceAtLeast(1L)
    val clamped = value.coerceIn(sourceMin, sourceMax)
    val scaled = (clamped.toLong() - sourceMin.toLong()) * (targetSize - 1L)
    return ((scaled + span / 2) / span).toInt().coerceIn(0, targetSize - 1)
}
