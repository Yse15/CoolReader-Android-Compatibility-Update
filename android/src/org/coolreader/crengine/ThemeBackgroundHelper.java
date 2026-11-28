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

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.TextView;

import org.coolreader.R;

/**
 * Shared helper for applying the user-selected home/menu background (with veil & optional blur)
 * and adaptive primary/secondary text colors across CRRootView, BaseActivity, BaseDialog, and CRToolBar.
 */
public final class ThemeBackgroundHelper {

	private static String sCachedBgKey;
	private static Bitmap sCachedBlurredBitmap;

	private ThemeBackgroundHelper() {
	}

	public static String getBackgroundId(BaseActivity activity) {
		if (activity == null || activity.settings() == null)
			return "";
		return activity.settings().getProperty(Settings.PROP_APP_ROOT_BACKGROUND, "");
	}

	public static int getCustomBackgroundResId(BaseActivity activity) {
		String bgId = getBackgroundId(activity);
		if ("horizon".equals(bgId))
			return R.drawable.bg_root_horizon;
		if ("sunset".equals(bgId))
			return R.drawable.bg_root_sunset;
		if ("mountains".equals(bgId))
			return R.drawable.bg_root_mountains;
		if ("forest".equals(bgId))
			return R.drawable.bg_root_forest;
		if ("village".equals(bgId))
			return R.drawable.bg_root_village;
		if ("harvest".equals(bgId))
			return R.drawable.bg_root_harvest;
		return 0;
	}

	public static Drawable getCustomBackgroundDrawable(BaseActivity activity) {
		if (activity == null)
			return null;
		String bgId = getBackgroundId(activity);
		int resId = getCustomBackgroundResId(activity);
		if (resId == 0)
			return null;

		int blurRadius = 0;
		if ("mountains".equals(bgId))
			blurRadius = 1;
		else if ("village".equals(bgId) || "harvest".equals(bgId))
			blurRadius = 3;

		Drawable baseDrawable;
		if (blurRadius > 0) {
			Bitmap bmp = getOrBuildBlurredBitmap(activity, bgId, resId, blurRadius);
			baseDrawable = bmp != null
					? new BitmapDrawable(activity.getResources(), bmp)
					: activity.getResources().getDrawable(resId);
		} else {
			baseDrawable = activity.getResources().getDrawable(resId);
		}

		int overlayColor = 0;
		if ("forest".equals(bgId)) {
			overlayColor = Color.argb(Math.round(0.67f * 255), 0, 0, 0);
		} else if ("sunset".equals(bgId)) {
			overlayColor = Color.argb(Math.round(0.10f * 255), 255, 255, 255);
		} else if ("village".equals(bgId) || "harvest".equals(bgId)) {
			overlayColor = Color.argb(Math.round(0.43f * 255), 0, 0, 0);
		}

		if (overlayColor != 0 && baseDrawable != null) {
			return new LayerDrawable(new Drawable[] { baseDrawable, new ColorDrawable(overlayColor) });
		}
		return baseDrawable;
	}

	public static void applyBackground(BaseActivity activity, View target) {
		if (activity == null || target == null)
			return;
		Drawable custom = getCustomBackgroundDrawable(activity);
		if (custom != null) {
			target.setBackgroundDrawable(custom);
		}
	}

	public static int getPrimaryTextColor(BaseActivity activity) {
		if (activity == null || activity.settings() == null)
			return 0;
		String bgId = getBackgroundId(activity);
		if ("forest".equals(bgId) || "harvest".equals(bgId))
			return 0xFFFFFFFF;
		if ("village".equals(bgId))
			return 0xFF30BA4B;
		if ("horizon".equals(bgId))
			return 0xFF1C1511;
		if ("sunset".equals(bgId))
			return 0xFF240000;
		if ("mountains".equals(bgId))
			return 0xFF000000;
		String themeName = activity.settings().getProperty(Settings.PROP_APP_THEME, "LIGHT");
		if ("".equals(bgId)) {
			if ("BLACK".equals(themeName))
				return 0xFFFFFFFF;
			if ("LIGHT".equals(themeName))
				return 0xFF000000;
			if ("WHITE".equals(themeName))
				return 0xFF46372C;
		}
		return 0;
	}

	public static int getSecondaryTextColor(BaseActivity activity) {
		if (activity == null || activity.settings() == null)
			return 0;
		String bgId = getBackgroundId(activity);
		if ("forest".equals(bgId))
			return 0xFFFFFFFF;
		if ("horizon".equals(bgId))
			return 0xFF5F56C2;
		if ("sunset".equals(bgId))
			return 0xFF5D4A3E;
		if ("mountains".equals(bgId))
			return 0xFF5E4D40;
		if ("village".equals(bgId) || "harvest".equals(bgId))
			return 0xFFFFFF0F;
		String themeName = activity.settings().getProperty(Settings.PROP_APP_THEME, "LIGHT");
		if ("".equals(bgId)) {
			if ("BLACK".equals(themeName))
				return 0xFF9CA3AF;
			if ("LIGHT".equals(themeName))
				return 0xFF151515;
			if ("WHITE".equals(themeName))
				return 0xFF66513B;
		}
		return 0;
	}

	public static void applyAdaptiveTextColor(View view, final int primaryColor, final int secondaryColor) {
		if (view == null || (primaryColor == 0 && secondaryColor == 0))
			return;
		if (view instanceof TextView) {
			TextView tv = (TextView) view;
			boolean isSecondary = isSecondaryTextView(tv);
			int targetColor = isSecondary && secondaryColor != 0 ? secondaryColor : primaryColor;
			if (targetColor != 0) {
				tv.setTextColor(targetColor);
			}
		}
		if (view instanceof AdapterView) {
			((AdapterView<?>) view).setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener() {
				@Override
				public void onChildViewAdded(View parent, View child) {
					applyAdaptiveTextColor(child, primaryColor, secondaryColor);
				}

				@Override
				public void onChildViewRemoved(View parent, View child) {
				}
			});
		}
		if (view instanceof ViewGroup) {
			ViewGroup vg = (ViewGroup) view;
			for (int i = 0; i < vg.getChildCount(); i++) {
				applyAdaptiveTextColor(vg.getChildAt(i), primaryColor, secondaryColor);
			}
		}
	}

	private static boolean isSecondaryTextView(TextView tv) {
		int id = tv.getId();
		if (id == R.id.lbl_book_author || id == R.id.lbl_book_series || id == R.id.lbl_book_info)
			return true;
		float density = tv.getResources().getDisplayMetrics().scaledDensity;
		return density > 0f && (tv.getTextSize() / density) <= 13.5f;
	}

	private static synchronized Bitmap getOrBuildBlurredBitmap(BaseActivity activity, String key, int resId, int radius) {
		if (key.equals(sCachedBgKey) && sCachedBlurredBitmap != null && !sCachedBlurredBitmap.isRecycled()) {
			return sCachedBlurredBitmap;
		}
		try {
			Bitmap src = BitmapFactory.decodeResource(activity.getResources(), resId);
			if (src == null)
				return null;
			// Downscale slightly + fast box blur for subtle softening with minimal memory
			int w = Math.max(1, src.getWidth() / 2);
			int h = Math.max(1, src.getHeight() / 2);
			Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
			if (small != src)
				src.recycle();
			Bitmap blurred = fastBoxBlur(small, radius);
			if (blurred != small)
				small.recycle();
			sCachedBgKey = key;
			sCachedBlurredBitmap = blurred;
			return blurred;
		} catch (Throwable t) {
			return null;
		}
	}

	private static Bitmap fastBoxBlur(Bitmap src, int radius) {
		int w = src.getWidth();
		int h = src.getHeight();
		int[] in = new int[w * h];
		int[] out = new int[w * h];
		src.getPixels(in, 0, w, 0, 0, w, h);
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int r = 0, g = 0, b = 0, count = 0;
				for (int dy = -radius; dy <= radius; dy++) {
					int ny = y + dy;
					if (ny < 0 || ny >= h) continue;
					for (int dx = -radius; dx <= radius; dx++) {
						int nx = x + dx;
						if (nx < 0 || nx >= w) continue;
						int c = in[ny * w + nx];
						r += (c >> 16) & 0xFF;
						g += (c >> 8) & 0xFF;
						b += c & 0xFF;
						count++;
					}
				}
				out[y * w + x] = 0xFF000000 | ((r / count) << 16) | ((g / count) << 8) | (b / count);
			}
		}
		Bitmap res = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
		res.setPixels(out, 0, w, 0, 0, w, h);
		return res;
	}
}
