package com.mcarplay.app.carlife

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLifeMultiTouchTest {
    @Test
    fun singleFingerKeepsTheVerifiedSinglePointChannel() {
        val state = CarLifeTouchState()
        assertEquals(
            listOf(CarLifeTouchCommand(CarLifeProtocol.TOUCH_DOWN, 10, 20)),
            state.onSlotContact(0, 10, 20, true, 100, 100),
        )
        assertEquals(
            listOf(CarLifeTouchCommand(CarLifeProtocol.TOUCH_MOVE, 12, 22)),
            state.onSlotContact(0, 12, 22, true, 100, 100),
        )
        assertEquals(
            listOf(CarLifeTouchCommand(CarLifeProtocol.TOUCH_UP, 12, 22)),
            state.onSlotContact(0, 12, 22, false, 100, 100),
        )
        assertTrue(state.onSlotContact(0, 12, 22, false, 100, 100).isEmpty())
    }

    @Test
    fun secondFingerSwitchesTheWholeGestureToCompoundChannel() {
        val state = CarLifeTouchState()
        val pointerDown = CarLifeProtocol.TouchAction.withPointer(CarLifeProtocol.TouchAction.POINTER_DOWN, 1)
        val pointerUp = CarLifeProtocol.TouchAction.withPointer(CarLifeProtocol.TouchAction.POINTER_UP, 1)
        assertEquals(261, pointerDown)
        assertEquals(262, pointerUp)

        assertEquals(CarLifeProtocol.TOUCH_DOWN, state.onSlotContact(0, 10, 20, true, 100, 100).single().serviceType)
        assertEquals(
            listOf(CarLifeTouchCommand(CarLifeProtocol.TOUCH_ACTION, 90, 90, pointerDown)),
            state.onSlotContact(1, 90, 90, true, 100, 100),
        )
        // 槽 0 的移动也必须走同一条通道，否则引擎在两条通道上各维护一套指针状态。
        assertEquals(
            CarLifeProtocol.TouchAction.MOVE,
            state.onSlotContact(0, 12, 22, true, 100, 100).single().action,
        )
        assertEquals(
            CarLifeProtocol.TouchAction.MOVE,
            state.onSlotContact(1, 80, 80, true, 100, 100).single().action,
        )
        assertEquals(
            CarLifeProtocol.TOUCH_ACTION,
            state.onSlotContact(1, 80, 80, false, 100, 100).single().serviceType,
        )
        assertEquals(
            listOf(CarLifeTouchCommand(CarLifeProtocol.TOUCH_ACTION, 12, 22, CarLifeProtocol.TouchAction.UP)),
            state.onSlotContact(0, 12, 22, false, 100, 100),
        )
        // 手势结束后回到单点通道。
        assertEquals(CarLifeProtocol.TOUCH_DOWN, state.onSlotContact(0, 1, 1, true, 100, 100).single().serviceType)
    }

    @Test
    fun releaseSendsPointerUpBeforeActionUp() {
        val state = CarLifeTouchState()
        state.onSlotContact(0, 10, 20, true, 100, 100)
        state.onSlotContact(1, 90, 90, true, 100, 100)
        val commands = state.releaseCommands()
        assertEquals(2, commands.size)
        assertEquals(CarLifeProtocol.TOUCH_ACTION, commands[0].serviceType)
        assertEquals(262, commands[0].action)
        assertEquals(CarLifeProtocol.TOUCH_ACTION, commands[1].serviceType)
        assertEquals(CarLifeProtocol.TouchAction.UP, commands[1].action)
        assertTrue(state.releaseCommands().isEmpty())
    }

    @Test
    fun idleSecondSlotAndOutOfRangeAreIgnored() {
        val state = CarLifeTouchState()
        // 槽 1 常驻 (0,0)↑ 只是空闲占位。
        assertTrue(state.onSlotContact(1, 0, 0, false, 100, 100).isEmpty())
        // 第一根手指还没按下就来了槽 1。
        assertTrue(state.onSlotContact(1, 30, 30, true, 100, 100).isEmpty())
        assertTrue(state.onSlotContact(2, 10, 10, true, 100, 100).isEmpty())
        assertTrue(state.onSlotContact(0, 100, 10, true, 100, 100).isEmpty())
        assertEquals(CarLifeProtocol.TOUCH_DOWN, state.onSlotContact(0, 10, 10, true, 100, 100).single().serviceType)
        assertTrue(state.onSlotContact(1, 30, 30, true, 100, 100).isNotEmpty())
    }

    @Test
    fun compoundPayloadUsesActionAsFirstProtobufField() {
        val payload = CarLifeProtocol.touchActionPayload(261, 90, 90)
        assertEquals(
            listOf(0x08, 0x85, 0x02, 0x10, 0x5A, 0x18, 0x5A),
            payload.map { it.toInt() and 0xFF },
        )
        assertEquals(
            payload.toList(),
            CarLifeTouchCommand(CarLifeProtocol.TOUCH_ACTION, 90, 90, 261).payload.toList(),
        )
        // 单点通道的负载仍只有 x/y 两个字段。
        assertEquals(
            listOf(0x08, 0x5A, 0x10, 0x5A),
            CarLifeTouchCommand(CarLifeProtocol.TOUCH_DOWN, 90, 90).payload.map { it.toInt() and 0xFF },
        )
    }
}
