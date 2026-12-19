package com.freefall.agent

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionReducerTest {
    private val reducer = SessionReducer()

    @Test fun stopAlwaysYieldsControl() {
        val active = SessionSnapshot(phase = SessionPhase.ACTING)
        assertEquals(SessionPhase.STOPPED, reducer.reduce(active, SessionEvent.Stop).phase)
    }

    @Test fun userTakeoverPausesAgent() {
        val active = SessionSnapshot(phase = SessionPhase.ACTING)
        assertEquals(SessionPhase.PAUSED, reducer.reduce(active, SessionEvent.Takeover).phase)
    }

    @Test fun guideIsASeparateMode() {
        val initial = SessionSnapshot()
        assertEquals(ControlMode.GUIDE, reducer.reduce(initial, SessionEvent.ChangeMode(ControlMode.GUIDE)).mode)
    }

    @Test fun modeCannotChangeMidExecution() {
        val active = SessionSnapshot(phase = SessionPhase.ACTING, mode = ControlMode.DRIVE)
        assertEquals(ControlMode.DRIVE, reducer.reduce(active, SessionEvent.ChangeMode(ControlMode.GUIDE)).mode)
    }
}
