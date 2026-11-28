package org.coolreader.crengine;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class ReadingStatsTest {

	@Test
	public void buildMonthlyStats_aggregatesTotalsAndActiveDays() {
		ReadingStats.MonthlyStats stats = ReadingStats.buildMonthlyStats(
				2026,
				11,
				Arrays.asList(
						new ReadingStats.DayStats(20261101, 600000L, 12, 1),
						new ReadingStats.DayStats(20261105, 1200000L, 25, 2),
						new ReadingStats.DayStats(20261106, 0L, 0, 1)
				),
				Arrays.asList(20261105, 20261104, 20261103),
				20261105
		);

		assertEquals(1800000L, stats.totalTimeMs);
		assertEquals(37, stats.totalPages);
		assertEquals(2, stats.activeDays);
		assertEquals(3, stats.currentStreakDays);
		assertNotNull(stats.daysByNumber.get(1));
		assertNotNull(stats.daysByNumber.get(5));
	}

	@Test
	public void computeStreakDays_allowsYesterdayAndBreaksOnGap() {
		assertEquals(2, ReadingStats.computeStreakDays(
				Arrays.asList(20261127, 20261126, 20261124), 20261128));
		assertEquals(0, ReadingStats.computeStreakDays(
				Arrays.asList(20261125, 20261124), 20261128));
		assertEquals(0, ReadingStats.computeStreakDays(Collections.<Integer>emptyList(), 20261128));
	}

	@Test
	public void formatCompactDuration_formatsSecondsMinutesHours() {
		assertEquals("", ReadingStats.formatCompactDuration(0));
		assertEquals("45s", ReadingStats.formatCompactDuration(45000L));
		assertEquals("12m", ReadingStats.formatCompactDuration(12 * 60000L));
		assertEquals("1h 15m", ReadingStats.formatCompactDuration(75 * 60000L));
		assertEquals("2h", ReadingStats.formatCompactDuration(120 * 60000L));
	}
}

