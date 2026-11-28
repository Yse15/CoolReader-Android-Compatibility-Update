/*
 * CoolReader for Android
 * Copyright (C) 2026 CoolReader contributors
 *
 * This program is free software: you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation, either version 2
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 */

package org.coolreader.crengine;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure data models and date/aggregation helpers for the Reading Calendar.
 */
public final class ReadingStats {

	private ReadingStats() {
	}

	public static final class DayStats {
		public final int day; // YYYYMMDD
		public final long timeMs;
		public final int pages;
		public final int bookCount;

		public DayStats(int day, long timeMs, int pages, int bookCount) {
			this.day = day;
			this.timeMs = Math.max(0L, timeMs);
			this.pages = Math.max(0, pages);
			this.bookCount = Math.max(0, bookCount);
		}
	}

	public static final class BookDayStats {
		public final long bookId;
		public final String title;
		public final long timeMs;
		public final int pages;

		public BookDayStats(long bookId, String title, long timeMs, int pages) {
			this.bookId = bookId;
			this.title = title != null ? title : "";
			this.timeMs = Math.max(0L, timeMs);
			this.pages = Math.max(0, pages);
		}
	}

	public static final class MonthlyStats {
		public final int year;
		public final int month; // 1..12
		public final Map<Integer, DayStats> daysByNumber; // 1..31 -> DayStats
		public final long totalTimeMs;
		public final int totalPages;
		public final int activeDays;
		public final int currentStreakDays;

		public MonthlyStats(int year, int month, Map<Integer, DayStats> daysByNumber,
				long totalTimeMs, int totalPages, int activeDays, int currentStreakDays) {
			this.year = year;
			this.month = month;
			this.daysByNumber = daysByNumber != null ? daysByNumber : Collections.emptyMap();
			this.totalTimeMs = Math.max(0L, totalTimeMs);
			this.totalPages = Math.max(0, totalPages);
			this.activeDays = Math.max(0, activeDays);
			this.currentStreakDays = Math.max(0, currentStreakDays);
		}
	}

	public static int toYyyymmdd(Calendar cal) {
		int y = cal.get(Calendar.YEAR);
		int m = cal.get(Calendar.MONTH) + 1;
		int d = cal.get(Calendar.DAY_OF_MONTH);
		return y * 10000 + m * 100 + d;
	}

	public static int todayYyyymmdd() {
		return toYyyymmdd(Calendar.getInstance());
	}

	public static int monthStartYyyymmdd(int year, int month) {
		return year * 10000 + month * 100 + 1;
	}

	public static int monthEndYyyymmdd(int year, int month) {
		return year * 10000 + month * 100 + 31;
	}

	/**
	 * Aggregates per-day rows for a given year/month and computes streak up to today.
	 */
	public static MonthlyStats buildMonthlyStats(int year, int month, List<DayStats> monthRows,
			List<Integer> recentActiveDaysDesc, int todayYyyymmdd) {
		Map<Integer, DayStats> byDayOfMonth = new HashMap<>();
		long totalTime = 0L;
		int totalPages = 0;
		int activeDays = 0;

		if (monthRows != null) {
			for (DayStats row : monthRows) {
				if (row == null)
					continue;
				int dom = row.day % 100;
				if (dom >= 1 && dom <= 31) {
					byDayOfMonth.put(dom, row);
				}
				totalTime += row.timeMs;
				totalPages += row.pages;
				if (row.timeMs > 0 || row.pages > 0) {
					activeDays++;
				}
			}
		}

		int streak = computeStreakDays(recentActiveDaysDesc, todayYyyymmdd);
		return new MonthlyStats(year, month, byDayOfMonth, totalTime, totalPages, activeDays, streak);
	}

	/**
	 * Computes consecutive reading days ending today or yesterday.
	 */
	public static int computeStreakDays(List<Integer> activeDaysDesc, int todayYyyymmdd) {
		if (activeDaysDesc == null || activeDaysDesc.isEmpty())
			return 0;

		List<Integer> sorted = new ArrayList<>(activeDaysDesc);
		Collections.sort(sorted, Collections.reverseOrder());

		Calendar cursor = calendarFromYyyymmdd(todayYyyymmdd);
		int today = toYyyymmdd(cursor);
		cursor.add(Calendar.DAY_OF_MONTH, -1);
		int yesterday = toYyyymmdd(cursor);

		int newest = sorted.get(0);
		if (newest != today && newest != yesterday) {
			return 0;
		}

		Calendar expected = calendarFromYyyymmdd(newest);
		int streak = 0;
		int prevDay = -1;
		for (int day : sorted) {
			if (day == prevDay)
				continue;
			prevDay = day;
			int expectedDay = toYyyymmdd(expected);
			if (day == expectedDay) {
				streak++;
				expected.add(Calendar.DAY_OF_MONTH, -1);
			} else if (day < expectedDay) {
				break;
			}
		}
		return streak;
	}

	public static Calendar calendarFromYyyymmdd(int yyyymmdd) {
		int year = yyyymmdd / 10000;
		int month = (yyyymmdd / 100) % 100;
		int day = yyyymmdd % 100;
		Calendar cal = Calendar.getInstance();
		cal.clear();
		cal.set(year, Math.max(0, month - 1), Math.max(1, day));
		return cal;
	}

	public static String formatCompactDuration(long timeMs) {
		if (timeMs <= 0)
			return "";
		long totalMinutes = timeMs / 60000L;
		if (totalMinutes < 1) {
			long secs = Math.max(1L, timeMs / 1000L);
			return secs + "s";
		}
		long hours = totalMinutes / 60L;
		long mins = totalMinutes % 60L;
		if (hours > 0) {
			return mins > 0 ? (hours + "h " + mins + "m") : (hours + "h");
		}
		return mins + "m";
	}
}

