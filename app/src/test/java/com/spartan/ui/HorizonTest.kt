package com.spartan.ui

import com.spartan.ui.components.Hills
import com.spartan.ui.components.hillTop
import com.spartan.ui.components.scoreX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonTest {

    @Test
    fun theScoreAndUsualShareALinearScaleWithRoomForTheWholeMarker() {
        assertEquals(12f, scoreX(0f, 324f, 12f), 0f)
        assertEquals(138f, scoreX(42f, 324f, 12f), 0.001f)
        assertEquals(162f, scoreX(50f, 324f, 12f), 0.001f)
        assertEquals(312f, scoreX(100f, 324f, 12f), 0f)
        assertEquals(312f, scoreX(180f, 324f, 12f), 0f)
        assertEquals(12f, scoreX(-5f, 324f, 12f), 0f)
    }

    @Test
    fun theSameHillsGrowEveryTime_andLeaveAValleyForALowSun() {
        val far = Hills.first()
        assertEquals(hillTop(far, 123f), hillTop(far, 123f), 0f)
        // Below the summit on the left there is a gap where the sun sits, so a low score is not hidden.
        val summit = (0..220 step 2).minOf { hillTop(far, it.toFloat()) }
        val valley = hillTop(far, 300f)
        assertTrue("summit $summit, valley $valley", valley - summit > 30f)
        assertTrue("the valley stays under the score-0 line: $valley", valley > 0f)
    }
}
