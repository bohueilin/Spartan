package com.spartan.ui

import androidx.compose.ui.unit.dp
import com.spartan.ui.components.Hills
import com.spartan.ui.components.hillTop
import com.spartan.ui.components.plotHeight
import com.spartan.ui.components.scoreHeight
import com.spartan.ui.components.sunCentre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Today picture is a measurement, so its geometry is pinned: a true 0 to 100 scale, drawn by numbers. */
class HorizonTest {

    @Test
    fun theSunSitsOnATrueScale_fromTheHorizonToTheTop() {
        assertEquals(0f, scoreHeight(0f, 136f), 0f)
        assertEquals(68f, scoreHeight(50f, 136f), 0.001f)
        assertEquals(136f, scoreHeight(100f, 136f), 0f)
        // A bad reading never leaves the picture.
        assertEquals(136f, scoreHeight(180f, 136f), 0f)
        assertEquals(0f, scoreHeight(-5f, 136f), 0f)
    }

    @Test
    fun theSunMakesRoomForItsNumber_andStaysPutWhenThereIsRoom() {
        // Room to spare: the usual spot, 73% across.
        assertEquals(438f, sunCentre(width = 600f, numberWidth = 68f, radius = 22f, gap = 10f, gutter = 20f), 0.5f)
        // Large text needs more room, so the sun moves left and the number still ends at the gutter.
        val narrow = sunCentre(width = 320f, numberWidth = 130f, radius = 22f, gap = 10f, gutter = 20f)
        assertEquals(320f - 20f, narrow + 22f + 10f + 130f, 0.001f)
    }

    @Test
    fun shortWindowsGetAShorterPicture_soTheFirstStepStaysOnScreen() {
        assertEquals(116.dp, plotHeight(914.dp))
        assertTrue(plotHeight(690.dp) < plotHeight(914.dp))
        assertEquals(84.dp, plotHeight(411.dp))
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
