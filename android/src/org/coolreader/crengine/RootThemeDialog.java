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
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import org.coolreader.CoolReader;
import org.coolreader.R;

/**
 * Visual theme and home-screen background picker dialog.
 */
public class RootThemeDialog extends BaseDialog {

	private static final class Preset {
		final int labelRes;
		final String themeName;
		final String backgroundId;
		final int previewRes;
		final int solidColor;
		final int labelTextColor;

		Preset(int labelRes, String themeName, String backgroundId, int previewRes, int solidColor, int labelTextColor) {
			this.labelRes = labelRes;
			this.themeName = themeName;
			this.backgroundId = backgroundId;
			this.previewRes = previewRes;
			this.solidColor = solidColor;
			this.labelTextColor = labelTextColor;
		}
	}

	private static final Preset[] PRESETS = new Preset[] {
			new Preset(R.string.root_theme_wood, "LIGHT", "", R.drawable.background_tiled_light, 0, 0xFF000000),
			new Preset(R.string.root_theme_dark, "DARK", "", R.drawable.background_tiled_dark, 0, 0xFFFFFFFF),
			new Preset(R.string.root_theme_white, "GRAY2", "white", 0, 0xFFFFFFFF, 0xFF46372C),
			new Preset(R.string.root_theme_amoled, "HICONTRAST2", "", 0, 0xFF000000, 0xFFFFFFFF),
			new Preset(R.string.root_theme_horizon, "LIGHT", "horizon", R.drawable.bg_root_horizon, 0, 0xFF46372C),
			new Preset(R.string.root_theme_sunset, "LIGHT", "sunset", R.drawable.bg_root_sunset, 0, 0xFF240000),
			new Preset(R.string.root_theme_mountains, "LIGHT", "mountains", R.drawable.bg_root_mountains, 0, 0xFF000000),
			new Preset(R.string.root_theme_forest, "GRAY1", "forest", R.drawable.bg_root_forest, 0, 0xFFFFFFFF),
			new Preset(R.string.root_theme_village, "GRAY1", "village", R.drawable.bg_root_village, 0, 0xFF8CC6C6),
			new Preset(R.string.root_theme_harvest, "LIGHT", "harvest", R.drawable.bg_root_harvest, 0, 0xFFFFFFFF),
	};

	private final CoolReader mCoolReader;
	private final CRRootView mRootView;

	public RootThemeDialog(CoolReader activity, CRRootView rootView) {
		super(activity);
		this.mCoolReader = activity;
		this.mRootView = rootView;
		setTitle(activity.getString(R.string.dlg_root_theme));
		setView(buildGrid());
	}

	private int dp(int value) {
		return Math.round(TypedValue.applyDimension(
				TypedValue.COMPLEX_UNIT_DIP, value, getContext().getResources().getDisplayMetrics()));
	}

	private View buildGrid() {
		ScrollView scroll = new ScrollView(getContext());
		TableLayout table = new TableLayout(getContext());
		table.setStretchAllColumns(true);
		int pad = dp(8);
		table.setPadding(pad, pad, pad, pad);

		Properties settings = mCoolReader.settings();
		String currentTheme = settings.getProperty(Settings.PROP_APP_THEME, "LIGHT");
		String currentBg = settings.getProperty(Settings.PROP_APP_ROOT_BACKGROUND, "");

		int[] attrs = new int[] { android.R.attr.textColorSecondary };
		TypedArray ta = getContext().obtainStyledAttributes(attrs);
		int borderColorDefault = ta.getColor(0, 0x55888888);
		ta.recycle();

		TableRow row = null;
		for (int i = 0; i < PRESETS.length; i++) {
			if (i % 3 == 0) {
				row = new TableRow(getContext());
				table.addView(row);
			}
			final Preset preset = PRESETS[i];
			boolean isSelected = preset.themeName.equals(currentTheme) && preset.backgroundId.equals(currentBg);
			row.addView(buildCard(preset, isSelected, borderColorDefault));
		}

		// Fill remaining cells in last row for even 3-column alignment
		int rem = PRESETS.length % 3;
		if (rem != 0 && row != null) {
			for (int k = rem; k < 3; k++) {
				View spacer = new View(getContext());
				TableRow.LayoutParams lp = new TableRow.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
				lp.setMargins(dp(4), dp(4), dp(4), dp(4));
				spacer.setLayoutParams(lp);
				row.addView(spacer);
			}
		}

		scroll.addView(table);
		return scroll;
	}

	private View buildCard(final Preset preset, boolean isSelected, int defaultBorderColor) {
		FrameLayout card = new FrameLayout(getContext());
		TableRow.LayoutParams lp = new TableRow.LayoutParams(0, dp(88), 1f);
		lp.setMargins(dp(4), dp(4), dp(4), dp(4));
		card.setLayoutParams(lp);

		ImageView preview = new ImageView(getContext());
		preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
		if (preset.previewRes != 0) {
			preview.setImageResource(preset.previewRes);
		} else {
			preview.setBackgroundColor(preset.solidColor);
		}
		card.addView(preview, new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

		// Subtle label pill/scrim for readability
		TextView label = new TextView(getContext());
		label.setText(preset.labelRes);
		label.setTextColor(preset.labelTextColor);
		label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
		label.setTypeface(null, Typeface.BOLD);
		label.setGravity(Gravity.CENTER);
		label.setPadding(dp(4), dp(4), dp(4), dp(4));
		if (preset.previewRes != 0) {
			label.setBackgroundColor(preset.labelTextColor == 0xFFFFFFFF ? 0x55000000 : 0x66FFFFFF);
		}
		FrameLayout.LayoutParams labelLp = new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
		card.addView(label, labelLp);

		// Selection border overlay
		View border = new View(getContext());
		GradientDrawable gd = new GradientDrawable();
		gd.setColor(0x00000000);
		gd.setStroke(dp(isSelected ? 3 : 1), isSelected ? 0xFF2196F3 : defaultBorderColor);
		gd.setCornerRadius(dp(4));
		border.setBackgroundDrawable(gd);
		card.addView(border, new FrameLayout.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

		card.setOnClickListener(v -> {
			Properties props = new Properties(mCoolReader.settings());
			props.setProperty(Settings.PROP_APP_THEME, preset.themeName);
			props.setProperty(Settings.PROP_APP_ROOT_BACKGROUND, preset.backgroundId);
			mCoolReader.setSettings(props, -1, true);
			if (mRootView != null) {
				mRootView.applyRootBackground();
			}
			dismiss();
		});

		return card;
	}
}

