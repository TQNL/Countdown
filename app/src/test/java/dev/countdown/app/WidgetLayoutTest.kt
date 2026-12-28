// SPDX-License-Identifier: GPL-3.0-or-later
package dev.countdown.app
import org.junit.Assert.*
import org.junit.Test
class WidgetLayoutTest {
    @Test fun toetsweekDirectionFitsInsideShortMiddleWidget() {
        val l = countdownTextLayout(174f,94f,1f,1,false,true)
        assertFalse(l.inline)
        assertTrue(l.countSize < 30)
        assertTrue(2*l.padding + 1.5f*(l.titleSize*l.titleLines+l.countSize+l.directionSize) <= 94)
    }
    @Test fun eachShapeReservesRoomForEveryVisibleLine() {
        for ((w,h) in listOf(74f to 94f,174f to 94f,374f to 94f,74f to 240f,174f to 240f,300f to 50f))
            for (scale in listOf(1f,1.3f,2f)) for (date in listOf(false,true)) for (direction in listOf(false,true)) {
                val l=countdownTextLayout(w,h,scale,8,date,direction)
                val lines=if(l.inline) l.countSize else l.titleSize*l.titleLines+l.countSize+
                    (if(direction)l.directionSize else 0)+(if(l.showDate)l.dateSize else 0)
                assertTrue("$w x $h scale $scale",2*l.padding+1.5f*scale*lines<=h)
                assertTrue(l.countSize>0)
            }
    }
    @Test fun longCountsAndTinyHeightsUseCompactFallbacks() {
        assertTrue(countdownTextLayout(74f,94f,1f,12,false,true).countSize <
            countdownTextLayout(174f,94f,1f,1,false,true).countSize)
        assertTrue(countdownTextLayout(74f,40f,2f,8,true,true).inline)
        assertFalse(countdownTextLayout(74f,94f,1f,1,true,true).showDate)
        assertTrue(countdownTextLayout(174f,240f,1f,3,true,true).showDate)
    }
    @Test fun inlineTextBudgetsDirectionAndKeepsPastDistinct() {
        assertEquals("7d 13h ago", inlineCountdown("7d 13h", "ago", true, 12, 150f, 1f).first)
        val (text, size) = inlineCountdown("7d 13h", "ago", true, 12, 62f, 2f)
        assertEquals("−7d13h", text)
        assertTrue(text.length * size * 0.7f * 2 <= 62)
        assertEquals("<1d", inlineCountdown("<1", "day left", false, 12, 62f, 2f).first)
        assertEquals("Now", inlineCountdown("Now", "", false, 12, 62f, 2f).first)
    }
}
