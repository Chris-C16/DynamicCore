package com.dynamiccore.water

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class WaterReminderSchedulerAndModelTest {

    private fun invokeDelayUntilNext(
        snapshot: WaterSnapshot,
        now: LocalDateTime,
        intervalMultiplier: Int = 1
    ): Long {
        val method = WaterReminderScheduler::class.java.getDeclaredMethod(
            "delayUntilNext",
            WaterSnapshot::class.java,
            LocalDateTime::class.java,
            Int::class.javaPrimitiveType
        )
        method.isAccessible = true
        return method.invoke(WaterReminderScheduler, snapshot, now, intervalMultiplier) as Long
    }

    private fun baseSnapshot(
        intakeMl: Int = 500,
        goalMl: Int = 2_000,
        activeStartMinute: Int = 8 * 60,
        activeEndMinute: Int = 23 * 60,
        reminderIntervalMinutes: Int = 60,
        remindersEnabled: Boolean = true,
        streakDays: Int = 0,
        missedDayNoticePending: Boolean = false,
        lastReminderAtMs: Long = 0L,
        ignoredRemindersCount: Int = 0,
        lostStreakDays: Int = 0
    ) = WaterSnapshot(
        date = LocalDate.of(2026, 6, 15),
        intakeMl = intakeMl,
        goalMl = goalMl,
        weightKg = 70f,
        activeStartMinute = activeStartMinute,
        activeEndMinute = activeEndMinute,
        reminderIntervalMinutes = reminderIntervalMinutes,
        remindersEnabled = remindersEnabled,
        streakDays = streakDays,
        missedDayNoticePending = missedDayNoticePending,
        lastReminderAtMs = lastReminderAtMs,
        ignoredRemindersCount = ignoredRemindersCount,
        lostStreakDays = lostStreakDays
    )

    // -------------------------------------------------------------------------
    // WaterReminderScheduler.delayUntilNext Tests
    // -------------------------------------------------------------------------

    @Test
    fun delayUntilNext_beforeActiveWindowSchedulesAtWindowStart() {
        val snap = baseSnapshot(activeStartMinute = 8 * 60, activeEndMinute = 23 * 60)
        val now = LocalDateTime.of(2026, 6, 15, 6, 30)

        val delay = invokeDelayUntilNext(snap, now)
        assertEquals(TimeUnit.MINUTES.toMillis(90), delay)
    }

    @Test
    fun delayUntilNext_atOrAfterWindowEndSchedulesNextMorningStart() {
        val snap = baseSnapshot(activeStartMinute = 8 * 60, activeEndMinute = 23 * 60)

        val exactEnd = LocalDateTime.of(2026, 6, 15, 23, 0)
        assertEquals(TimeUnit.HOURS.toMillis(9), invokeDelayUntilNext(snap, exactEnd))

        val afterEnd = LocalDateTime.of(2026, 6, 15, 23, 30)
        assertEquals(TimeUnit.MINUTES.toMillis(8 * 60 + 30), invokeDelayUntilNext(snap, afterEnd))
    }

    @Test
    fun delayUntilNext_missedDayNoticePendingTriggersImmediately() {
        val snap = baseSnapshot(missedDayNoticePending = true, intakeMl = 2_000, goalMl = 2_000)
        val now = LocalDateTime.of(2026, 6, 15, 10, 0)

        // missedDayNoticePending takes precedence over goalReached inside active window
        assertEquals(1_000L, invokeDelayUntilNext(snap, now))
    }

    @Test
    fun delayUntilNext_goalReachedDefersUntilNextDayStart() {
        val snap = baseSnapshot(intakeMl = 2_000, goalMl = 2_000, activeStartMinute = 8 * 60, activeEndMinute = 23 * 60)
        val now = LocalDateTime.of(2026, 6, 15, 14, 0)

        // 14:00 -> next day 08:00 = 18 hours
        assertEquals(TimeUnit.HOURS.toMillis(18), invokeDelayUntilNext(snap, now))
    }

    @Test
    fun delayUntilNext_appliesIntervalMultiplierRollsPastWindowEndAndHandlesLastReminder() {
        val now = LocalDateTime.of(2026, 6, 15, 12, 0)
        val snapNoPrev = baseSnapshot(reminderIntervalMinutes = 60, lastReminderAtMs = 0L)

        // Multiplier 1, 2, and non-positive coerced to 1
        assertEquals(TimeUnit.MINUTES.toMillis(60), invokeDelayUntilNext(snapNoPrev, now, intervalMultiplier = 1))
        assertEquals(TimeUnit.MINUTES.toMillis(120), invokeDelayUntilNext(snapNoPrev, now, intervalMultiplier = 2))
        assertEquals(TimeUnit.MINUTES.toMillis(60), invokeDelayUntilNext(snapNoPrev, now, intervalMultiplier = 0))

        // Near window end (22:40, end 23:00, interval 60m -> 23:40 >= 23:00): rolls to next day 08:00 (9h 20m)
        val nearEnd = LocalDateTime.of(2026, 6, 15, 22, 40)
        assertEquals(TimeUnit.MINUTES.toMillis(9 * 60 + 20), invokeDelayUntilNext(snapNoPrev, nearEnd, intervalMultiplier = 1))

        // Recent lastReminderAtMs (25m ago, interval 60m) -> remaining 35m
        val lastAtMs = now.minusMinutes(25).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val snapRecent = baseSnapshot(reminderIntervalMinutes = 60, lastReminderAtMs = lastAtMs)
        assertEquals(TimeUnit.MINUTES.toMillis(35), invokeDelayUntilNext(snapRecent, now, intervalMultiplier = 1))

        // Overdue lastReminderAtMs (90m ago, interval 60m -> rawNext <= now): avoids 1s loop and schedules +effectiveInterval (60m)
        val overdueAtMs = now.minusMinutes(90).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val snapOverdue = baseSnapshot(reminderIntervalMinutes = 60, lastReminderAtMs = overdueAtMs)
        assertEquals(TimeUnit.MINUTES.toMillis(60), invokeDelayUntilNext(snapOverdue, now, intervalMultiplier = 1))
    }

    // -------------------------------------------------------------------------
    // WaterSnapshot, WaterPreferences Companion & WaterIronicCopy Tests
    // -------------------------------------------------------------------------

    @Test
    fun waterSnapshot_goalReachedAndProgressClamping() {
        val partial = baseSnapshot(intakeMl = 500, goalMl = 2_000)
        assertFalse(partial.goalReached)
        assertEquals(0.25f, partial.progress, 0.0001f)

        val over = baseSnapshot(intakeMl = 3_500, goalMl = 2_000)
        assertTrue(over.goalReached)
        assertEquals(1.0f, over.progress, 0.0001f)

        val zeroGoal = baseSnapshot(intakeMl = 100, goalMl = 0)
        assertTrue(zeroGoal.goalReached)
        assertEquals(1.0f, zeroGoal.progress, 0.0001f)
    }

    @Test
    fun waterPreferencesHelpers_goalFromWeightParseAndFormatTime() {
        assertEquals(2_310, WaterPreferences.goalFromWeight(70f))
        assertEquals(660, WaterPreferences.goalFromWeight(20f))
        assertEquals(WaterPreferences.MAX_GOAL_ML, WaterPreferences.goalFromWeight(400f))

        assertEquals(0, WaterPreferences.parseTime("00:00"))
        assertEquals(8 * 60 + 30, WaterPreferences.parseTime(" 08:30 "))
        assertEquals(24 * 60, WaterPreferences.parseTime("24:00"))
        assertNull(WaterPreferences.parseTime("25:00"))
        assertNull(WaterPreferences.parseTime("invalid"))

        assertEquals("00:00", WaterPreferences.formatTime(-10))
        assertEquals("08:05", WaterPreferences.formatTime(8 * 60 + 5))
        assertEquals("24:00", WaterPreferences.formatTime(99_999))
    }

    @Test(expected = IllegalArgumentException::class)
    fun waterPreferencesHelpers_goalFromWeightRejectsTooLowWeight() {
        WaterPreferences.goalFromWeight(19.9f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun waterPreferencesHelpers_goalFromWeightRejectsTooHighWeight() {
        WaterPreferences.goalFromWeight(400.1f)
    }

    @Test
    fun waterPreferencesHelpers_parseTimeRejectsInvalidMinutesAndFormatsBoundaries() {
        assertNull(WaterPreferences.parseTime(""))
        assertNull(WaterPreferences.parseTime("12:60"))
        assertNull(WaterPreferences.parseTime("24:01"))
        assertNull(WaterPreferences.parseTime("-01:00"))
        assertEquals(9 * 60 + 59, WaterPreferences.parseTime("09:59"))
        assertEquals("23:59", WaterPreferences.formatTime(23 * 60 + 59))
    }

    @Test
    fun waterIronicCopy_coversSingleLostDayZeroStreakAndIntermediateIgnoredCounts() {
        val missedSingle = baseSnapshot(missedDayNoticePending = true, lostStreakDays = 1)
        val singleCopy = WaterIronicCopy.reminderCopy(missedSingle, missedYesterday = true)
        assertTrue(singleCopy.title.isNotBlank())
        assertTrue(singleCopy.message.isNotBlank())

        val missedZero = baseSnapshot(missedDayNoticePending = true, lostStreakDays = 0)
        val zeroCopy = WaterIronicCopy.reminderCopy(missedZero, missedYesterday = true)
        assertTrue(zeroCopy.title.isNotBlank())

        val ignoredOne = baseSnapshot(ignoredRemindersCount = 1)
        val ignoredTwo = baseSnapshot(ignoredRemindersCount = 2)
        assertTrue(WaterIronicCopy.reminderCopy(ignoredOne, missedYesterday = false).message.isNotBlank())
        assertTrue(WaterIronicCopy.reminderCopy(ignoredTwo, missedYesterday = false).message.isNotBlank())

        for (days in listOf(0, 1, 2, 3, 6, 7, 15)) {
            assertTrue(WaterIronicCopy.streakHeadline(baseSnapshot(streakDays = days)).isNotBlank())
            assertTrue(WaterIronicCopy.celebrationTitle(days).isNotBlank())
            assertTrue(WaterIronicCopy.celebrationSubtitle(days).isNotBlank())
        }
    }

    @Test
    fun waterIronicCopy_coversMissedIgnoredStreakAndCelebrationBranches() {
        val missedMulti = baseSnapshot(missedDayNoticePending = true, lostStreakDays = 5)
        val missedCopy = WaterIronicCopy.reminderCopy(missedMulti, missedYesterday = true)
        assertTrue(missedCopy.title.contains("Serie incenerita"))
        assertTrue(missedCopy.message.contains("5 giorni"))

        val cactus = baseSnapshot(ignoredRemindersCount = 3)
        assertTrue(WaterIronicCopy.reminderCopy(cactus, missedYesterday = false).title.contains("cactus"))

        val streak = baseSnapshot(streakDays = 4, intakeMl = 1_200, goalMl = 2_000)
        val streakCopy = WaterIronicCopy.reminderCopy(streak, missedYesterday = false)
        assertTrue(streakCopy.title.contains("4 giorni"))
        assertTrue(streakCopy.message.contains("800 ml"))

        assertTrue(WaterIronicCopy.streakHeadline(baseSnapshot(streakDays = 7)).contains("7 giorni di fuoco"))
        assertTrue(WaterIronicCopy.celebrationTitle(7).contains("INARRESTABILE"))
        assertTrue(WaterIronicCopy.celebrationTitle(3).contains("SERIE SALVA"))
        assertEquals("OBIETTIVO RAGGIUNTO!", WaterIronicCopy.celebrationTitle(1))
        assertTrue(WaterIronicCopy.celebrationSubtitle(7).isNotBlank())
        assertTrue(WaterIronicCopy.streakSubcopy(baseSnapshot(intakeMl = 0)).isNotBlank())
    }
}
