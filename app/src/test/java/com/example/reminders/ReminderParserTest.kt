package com.example.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ReminderParserTest {

    @Test
    fun `parses relative minutes reminder`() {
        val now = 1_700_000_000_000L
        val parsed = ReminderParser.tryParse("Remind me in 10 minutes to stretch", now)
        assertNotNull(parsed)
        assertEquals("stretch", parsed!!.task)
        assertEquals(now + 10 * 60_000L, parsed.dueAtMillis)
    }

    @Test
    fun `parses relative seconds and hours`() {
        val now = 1_700_000_000_000L
        val secParsed = ReminderParser.tryParse("Remind me in 30 secs about water", now)
        assertNotNull(secParsed)
        assertEquals("water", secParsed!!.task)
        assertEquals(now + 30_000L, secParsed.dueAtMillis)

        val hrParsed = ReminderParser.tryParse("Remind me in 2 hrs to call Sam", now)
        assertNotNull(hrParsed)
        assertEquals("call Sam", hrParsed!!.task)
        assertEquals(now + 2 * 3_600_000L, hrParsed.dueAtMillis)
    }

    @Test
    fun `parses clock time and rolls over to next day if passed`() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 23, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis

        val laterToday = ReminderParser.tryParse("Remind me at 18:30 to check email", now)
        assertNotNull(laterToday)
        assertEquals("check email", laterToday!!.task)
        assertTrue(laterToday.dueAtMillis > now)

        val tomorrow = ReminderParser.tryParse("Remind me at 09:15 to review notes", now)
        assertNotNull(tomorrow)
        val tomorrowCal = Calendar.getInstance().apply { timeInMillis = tomorrow!!.dueAtMillis }
        assertEquals(24, tomorrowCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, tomorrowCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, tomorrowCal.get(Calendar.MINUTE))
    }

    @Test
    fun `returns null when no time is provided`() {
        assertNull(ReminderParser.tryParse("Remind me to check my email"))
        assertNull(ReminderParser.tryParse("Let's talk about cars"))
    }
}
