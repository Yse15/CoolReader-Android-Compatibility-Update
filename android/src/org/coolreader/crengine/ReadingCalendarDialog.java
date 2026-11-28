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

import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import org.coolreader.R;
import org.coolreader.db.CRDBService;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;

/**
 * Lightweight dialog displaying monthly reading calendar, streak, and per-day book breakdown.
 */
public class ReadingCalendarDialog extends BaseDialog {

	private final BaseActivity mActivity;
	private final Handler mHandler = new Handler(Looper.getMainLooper());
	private final int mTextColor;
	private final int mSecondaryColor;

	private int mCurrentYear;
	private int mCurrentMonth; // 1..12
	private int mSelectedDayYyyymmdd;
	private ReadingStats.MonthlyStats mMonthlyStats;

	private TextView mMonthTitleView;
	private TextView mSummaryView;
	private TableLayout mCalendarTable;
	private TextView mDayHeaderView;
	private LinearLayout mDayBooksLayout;

	public ReadingCalendarDialog(BaseActivity activity) {
		super(activity);
		this.mActivity = activity;
		setTitle(activity.getString(R.string.dlg_reading_calendar));

		int[] attrs = new int[] { android.R.attr.textColorPrimary, android.R.attr.textColorSecondary };
		TypedArray ta = getContext().obtainStyledAttributes(attrs);
		mTextColor = ta.getColor(0, 0xFF222222);
		mSecondaryColor = ta.getColor(1, 0xFF666666);
		ta.recycle();

		Calendar now = Calendar.getInstance();
		mCurrentYear = now.get(Calendar.YEAR);
		mCurrentMonth = now.get(Calendar.MONTH) + 1;
		mSelectedDayYyyymmdd = ReadingStats.toYyyymmdd(now);

		setView(buildRootView());
		loadMonth();
	}

	private int dp(int value) {
		return Math.round(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_DIP, value, getContext().getResources().getDisplayMetrics()));
	}

	private View buildRootView() {
		ScrollView scroll = new ScrollView(getContext());
		LinearLayout root = new LinearLayout(getContext());
		root.setOrientation(LinearLayout.VERTICAL);
		int pad = dp(10);
		root.setPadding(pad, pad, pad, pad);

		// Summary bar
		mSummaryView = new TextView(getContext());
		mSummaryView.setTextColor(mTextColor);
		mSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
		mSummaryView.setPadding(dp(8), dp(6), dp(8), dp(8));
		root.addView(mSummaryView);

		// Month navigation bar
		LinearLayout navRow = new LinearLayout(getContext());
		navRow.setOrientation(LinearLayout.HORIZONTAL);
		navRow.setGravity(Gravity.CENTER_VERTICAL);
		navRow.setPadding(0, dp(2), 0, dp(6));

		Button prevBtn = new Button(getContext());
		prevBtn.setText("<");
		prevBtn.setOnClickListener(v -> shiftMonth(-1));

		mMonthTitleView = new TextView(getContext());
		mMonthTitleView.setTextColor(mTextColor);
		mMonthTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
		mMonthTitleView.setTypeface(null, Typeface.BOLD);
		mMonthTitleView.setGravity(Gravity.CENTER);
		LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
				0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

		Button nextBtn = new Button(getContext());
		nextBtn.setText(">");
		nextBtn.setOnClickListener(v -> shiftMonth(1));

		navRow.addView(prevBtn, new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
		navRow.addView(mMonthTitleView, titleLp);
		navRow.addView(nextBtn, new LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT));
		root.addView(navRow);

		// Calendar grid
		mCalendarTable = new TableLayout(getContext());
		mCalendarTable.setStretchAllColumns(true);
		root.addView(mCalendarTable);

		// Day details section
		mDayHeaderView = new TextView(getContext());
		mDayHeaderView.setTextColor(mTextColor);
		mDayHeaderView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
		mDayHeaderView.setTypeface(null, Typeface.BOLD);
		mDayHeaderView.setPadding(dp(4), dp(12), dp(4), dp(4));
		root.addView(mDayHeaderView);

		mDayBooksLayout = new LinearLayout(getContext());
		mDayBooksLayout.setOrientation(LinearLayout.VERTICAL);
		mDayBooksLayout.setPadding(dp(4), 0, dp(4), dp(8));
		root.addView(mDayBooksLayout);

		scroll.addView(root);
		return scroll;
	}

	private void shiftMonth(int delta) {
		Calendar cal = Calendar.getInstance();
		cal.clear();
		cal.set(mCurrentYear, mCurrentMonth - 1, 1);
		cal.add(Calendar.MONTH, delta);
		mCurrentYear = cal.get(Calendar.YEAR);
		mCurrentMonth = cal.get(Calendar.MONTH) + 1;
		mSelectedDayYyyymmdd = mCurrentYear * 10000 + mCurrentMonth * 100 + 1;
		loadMonth();
	}

	private void loadMonth() {
		Calendar cal = Calendar.getInstance();
		cal.clear();
		cal.set(mCurrentYear, mCurrentMonth - 1, 1);
		SimpleDateFormat monthFmt = new SimpleDateFormat("LLLL yyyy", Locale.getDefault());
		String title = monthFmt.format(cal.getTime());
		if (!title.isEmpty()) {
			title = Character.toUpperCase(title.charAt(0)) + title.substring(1);
		}
		mMonthTitleView.setText(title);

		CRDBService.LocalBinder db = mActivity.getDB();
		if (db == null)
			return;
		db.loadMonthlyReadingStats(mCurrentYear, mCurrentMonth, stats -> {
			mMonthlyStats = stats;
			renderSummary(stats);
			renderCalendarGrid(stats);
			loadDayDetails(mSelectedDayYyyymmdd);
		}, mHandler);
	}

	private void renderSummary(ReadingStats.MonthlyStats stats) {
		String timeStr = formatDuration(stats.totalTimeMs);
		String summary = mActivity.getString(
				R.string.reading_calendar_summary,
				timeStr,
				stats.totalPages,
				stats.activeDays,
				stats.currentStreakDays);
		mSummaryView.setText(summary);
	}

	private void renderCalendarGrid(ReadingStats.MonthlyStats stats) {
		mCalendarTable.removeAllViews();

		// Weekday headers (Monday first)
		TableRow headerRow = new TableRow(getContext());
		String[] shortWeekdays = DateFormatSymbols.getInstance(Locale.getDefault()).getShortWeekdays();
		int[] mondayOrder = new int[] {
				Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY,
				Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY
		};
		for (int dow : mondayOrder) {
			TextView tv = new TextView(getContext());
			tv.setText(shortWeekdays[dow]);
			tv.setTextColor(mSecondaryColor);
			tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
			tv.setGravity(Gravity.CENTER);
			tv.setPadding(dp(2), dp(2), dp(2), dp(4));
			headerRow.addView(tv);
		}
		mCalendarTable.addView(headerRow);

		Calendar cal = Calendar.getInstance();
		cal.clear();
		cal.set(mCurrentYear, mCurrentMonth - 1, 1);
		int firstDow = cal.get(Calendar.DAY_OF_WEEK); // 1=Sun .. 7=Sat
		int offset = (firstDow == Calendar.SUNDAY) ? 6 : (firstDow - Calendar.MONDAY);
		int daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
		int todayYyyymmdd = ReadingStats.todayYyyymmdd();

		int dayNum = 1;
		for (int week = 0; week < 6 && dayNum <= daysInMonth; week++) {
			TableRow row = new TableRow(getContext());
			for (int col = 0; col < 7; col++) {
				if ((week == 0 && col < offset) || dayNum > daysInMonth) {
					View empty = new View(getContext());
					empty.setMinimumHeight(dp(42));
					row.addView(empty);
				} else {
					final int currentDom = dayNum;
					final int yyyymmdd = mCurrentYear * 10000 + mCurrentMonth * 100 + currentDom;
					ReadingStats.DayStats dayStats = stats.daysByNumber.get(currentDom);
					row.addView(buildDayCell(currentDom, yyyymmdd, dayStats,
							yyyymmdd == todayYyyymmdd, yyyymmdd == mSelectedDayYyyymmdd));
					dayNum++;
				}
			}
			mCalendarTable.addView(row);
		}
	}

	private View buildDayCell(int dom, final int yyyymmdd, ReadingStats.DayStats dayStats,
			boolean isToday, boolean isSelected) {
		LinearLayout cell = new LinearLayout(getContext());
		cell.setOrientation(LinearLayout.VERTICAL);
		cell.setGravity(Gravity.CENTER);
		int pad = dp(3);
		cell.setPadding(pad, pad, pad, pad);
		cell.setMinimumHeight(dp(44));

		GradientDrawable bg = new GradientDrawable();
		bg.setCornerRadius(dp(6));
		int fillColor = 0x00000000;
		if (dayStats != null && (dayStats.timeMs > 0 || dayStats.pages > 0)) {
			long mins = dayStats.timeMs / 60000L;
			if (mins >= 60) {
				fillColor = 0x664CAF50;
			} else if (mins >= 20) {
				fillColor = 0x444CAF50;
			} else {
				fillColor = 0x244CAF50;
			}
		}
		bg.setColor(fillColor);
		if (isSelected) {
			bg.setStroke(dp(2), 0xFF2196F3);
		} else if (isToday) {
			bg.setStroke(dp(1), mTextColor);
		}
		cell.setBackgroundDrawable(bg);

		TextView numTv = new TextView(getContext());
		numTv.setText(String.valueOf(dom));
		numTv.setTextColor(mTextColor);
		numTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
		if (isToday || isSelected) {
			numTv.setTypeface(null, Typeface.BOLD);
		}
		numTv.setGravity(Gravity.CENTER);
		cell.addView(numTv);

		TextView statTv = new TextView(getContext());
		statTv.setTextColor(mSecondaryColor);
		statTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
		statTv.setGravity(Gravity.CENTER);
		statTv.setSingleLine(true);
		if (dayStats != null && (dayStats.timeMs > 0 || dayStats.pages > 0)) {
			String compact = ReadingStats.formatCompactDuration(dayStats.timeMs);
			if (compact.isEmpty() && dayStats.pages > 0) {
				compact = dayStats.pages + "p";
			}
			statTv.setText(compact);
		} else {
			statTv.setText(" ");
		}
		cell.addView(statTv);

		cell.setOnClickListener(v -> {
			mSelectedDayYyyymmdd = yyyymmdd;
			if (mMonthlyStats != null) {
				renderCalendarGrid(mMonthlyStats);
			}
			loadDayDetails(yyyymmdd);
		});

		TableRow.LayoutParams lp = new TableRow.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
		lp.setMargins(dp(1), dp(1), dp(1), dp(1));
		cell.setLayoutParams(lp);
		return cell;
	}

	private void loadDayDetails(final int yyyymmdd) {
		Calendar cal = ReadingStats.calendarFromYyyymmdd(yyyymmdd);
		SimpleDateFormat dateFmt = new SimpleDateFormat("d MMMM yyyy", Locale.getDefault());
		mDayHeaderView.setText(dateFmt.format(cal.getTime()));

		CRDBService.LocalBinder db = mActivity.getDB();
		if (db == null)
			return;
		db.loadDayReadingDetails(yyyymmdd, details -> renderDayDetails(details), mHandler);
	}

	private void renderDayDetails(ArrayList<ReadingStats.BookDayStats> details) {
		mDayBooksLayout.removeAllViews();
		if (details == null || details.isEmpty()) {
			TextView emptyTv = new TextView(getContext());
			emptyTv.setText(R.string.reading_calendar_no_data);
			emptyTv.setTextColor(mSecondaryColor);
			emptyTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
			emptyTv.setPadding(0, dp(4), 0, dp(4));
			mDayBooksLayout.addView(emptyTv);
			return;
		}
		for (ReadingStats.BookDayStats item : details) {
			LinearLayout row = new LinearLayout(getContext());
			row.setOrientation(LinearLayout.VERTICAL);
			row.setPadding(0, dp(4), 0, dp(4));

			TextView titleTv = new TextView(getContext());
			titleTv.setText(item.title.isEmpty() ? mActivity.getString(R.string.reading_calendar_unknown_book) : item.title);
			titleTv.setTextColor(mTextColor);
			titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
			titleTv.setMaxLines(2);
			titleTv.setEllipsize(TextUtils.TruncateAt.END);
			row.addView(titleTv);

			TextView metaTv = new TextView(getContext());
			metaTv.setText(mActivity.getString(
					R.string.reading_calendar_book_stats,
					formatDuration(item.timeMs),
					item.pages));
			metaTv.setTextColor(mSecondaryColor);
			metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
			row.addView(metaTv);

			mDayBooksLayout.addView(row);
		}
	}

	private String formatDuration(long timeMs) {
		if (timeMs <= 0)
			return "0" + mActivity.getString(R.string.reading_calendar_min_short);
		long totalMinutes = timeMs / 60000L;
		if (totalMinutes < 1) {
			long secs = Math.max(1L, timeMs / 1000L);
			return secs + mActivity.getString(R.string.reading_calendar_sec_short);
		}
		long hours = totalMinutes / 60L;
		long mins = totalMinutes % 60L;
		if (hours > 0) {
			return hours + mActivity.getString(R.string.reading_calendar_hour_short) + " "
					+ mins + mActivity.getString(R.string.reading_calendar_min_short);
		}
		return mins + mActivity.getString(R.string.reading_calendar_min_short);
	}
}

