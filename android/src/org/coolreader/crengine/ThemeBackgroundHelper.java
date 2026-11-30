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

import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ListView;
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

	public static BaseActivity unwrapActivity(Context context) {
		while (context instanceof ContextWrapper) {
			if (context instanceof BaseActivity)
				return (BaseActivity) context;
			context = ((ContextWrapper) context).getBaseContext();
		}
		return null;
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
		if ("white".equals(bgId))
			return new ColorDrawable(Color.WHITE);
		int resId = getCustomBackgroundResId(activity);
		if (resId == 0)
			return null;

		int blurRadius = 0;
		if ("mountains".equals(bgId))
			blurRadius = 1;
		else if ("sunset".equals(bgId))
			blurRadius = 2;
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

		Drawable croppedBase = baseDrawable != null ? new CenterCropDrawable(baseDrawable) : null;
		if (overlayColor != 0 && croppedBase != null) {
			return new LayerDrawable(new Drawable[] { croppedBase, new ColorDrawable(overlayColor) });
		}
		return croppedBase;
	}

	private static final class CenterCropDrawable extends Drawable {
		private final Drawable mInner;

		CenterCropDrawable(Drawable inner) {
			this.mInner = inner;
		}

		@Override
		public void draw(Canvas canvas) {
			Rect bounds = getBounds();
			if (bounds.isEmpty() || mInner == null)
				return;
			int iw = mInner.getIntrinsicWidth();
			int ih = mInner.getIntrinsicHeight();
			if (iw <= 0 || ih <= 0) {
				mInner.setBounds(bounds);
				mInner.draw(canvas);
				return;
			}
			int vw = bounds.width();
			int vh = bounds.height();
			float scale = Math.max((float) vw / iw, (float) vh / ih);
			int dw = Math.round(iw * scale);
			int dh = Math.round(ih * scale);
			int left = bounds.left + (vw - dw) / 2;
			int top = bounds.top + (vh - dh) / 2;
			canvas.save();
			canvas.clipRect(bounds);
			mInner.setBounds(left, top, left + dw, top + dh);
			mInner.draw(canvas);
			canvas.restore();
		}

		@Override
		public void setAlpha(int alpha) {
			if (mInner != null)
				mInner.setAlpha(alpha);
		}

		@Override
		public void setColorFilter(ColorFilter colorFilter) {
			if (mInner != null)
				mInner.setColorFilter(colorFilter);
		}

		@Override
		public int getOpacity() {
			return mInner != null ? mInner.getOpacity() : PixelFormat.OPAQUE;
		}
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
			return 0xFF8CC6C6;
		if ("horizon".equals(bgId))
			return 0xFF46372C;
		if ("sunset".equals(bgId))
			return 0xFF240000;
		if ("mountains".equals(bgId))
			return 0xFF000000;
		if ("white".equals(bgId))
			return 0xFF46372C;
		return 0;
	}

	public static int getSecondaryTextColor(BaseActivity activity) {
		if (activity == null || activity.settings() == null)
			return 0;
		String bgId = getBackgroundId(activity);
		if ("forest".equals(bgId))
			return 0xFFFFFFFF;
		if ("horizon".equals(bgId))
			return 0xFF66513B;
		if ("sunset".equals(bgId))
			return 0xFF5D4A3E;
		if ("mountains".equals(bgId))
			return 0xFF5E4D40;
		if ("village".equals(bgId))
			return 0xFF000000;
		if ("harvest".equals(bgId))
			return 0xFFFFFF0F;
		if ("white".equals(bgId))
			return 0xFF66513B;
		return 0;
	}

	public static int getCustomDividerColor(BaseActivity activity) {
		String bgId = getBackgroundId(activity);
		if ("horizon".equals(bgId))
			return Color.argb(Math.round(0.24f * 255), 0x00, 0x80, 0xFF);
		if ("forest".equals(bgId))
			return Color.argb(Math.round(0.57f * 255), 0x79, 0x3D, 0x00);
		if ("harvest".equals(bgId))
			return Color.argb(Math.round(0.39f * 255), 0xFF, 0xFF, 0x80);
		if ("mountains".equals(bgId))
			return Color.argb(Math.round(0.39f * 255), 0x40, 0x80, 0x80);
		if ("village".equals(bgId))
			return Color.argb(Math.round(0.59f * 255), 0x03, 0x03, 0x03);
		return 0;
	}

	public static int getCustomDividerHeightDp(BaseActivity activity) {
		return getCustomDividerColor(activity) != 0 ? 2 : 0;
	}

	public static ColorMatrixColorFilter getRootIconColorFilter(BaseActivity activity) {
		if (activity == null)
			return null;
		if (activity.getCurrentTheme() == InterfaceTheme.HICONTRAST2) {
			return buildIconFilter(0f, 1.35f, 15f, 0f);
		}
		String bgId = getBackgroundId(activity);
		if ("horizon".equals(bgId)) {
			float contrast = 1.43f;
			return buildIconFilter(0.68f, contrast, 128f * (1f - contrast), 0f);
		}
		if ("forest".equals(bgId)) {
			float contrast = 1.80f;
			return buildIconFilter(0.32f, contrast, 128f * (1f - contrast), 0f);
		}
		if ("harvest".equals(bgId)) {
			float contrast = 1.28f;
			return buildIconFilter(1.16f, contrast, 128f * (1f - contrast), 224f);
		}
		if ("village".equals(bgId)) {
			float contrast = 1.80f;
			return buildIconFilter(0.30f, contrast, 128f * (1f - contrast), 0f);
		}
		return null;
	}

	private static ColorMatrixColorFilter buildIconFilter(float saturation, float contrast, float translate, float hueDeg) {
		ColorMatrix cm = new ColorMatrix();
		if (hueDeg != 0f) {
			double rad = Math.toRadians(hueDeg);
			float cos = (float) Math.cos(rad);
			float sin = (float) Math.sin(rad);
			float lumR = 0.213f, lumG = 0.715f, lumB = 0.072f;
			cm.set(new float[] {
					lumR + cos * (1f - lumR) + sin * (-lumR), lumG + cos * (-lumG) + sin * (-lumG), lumB + cos * (-lumB) + sin * (1f - lumB), 0f, 0f,
					lumR + cos * (-lumR) + sin * 0.143f, lumG + cos * (1f - lumG) + sin * 0.140f, lumB + cos * (-lumB) + sin * (-0.283f), 0f, 0f,
					lumR + cos * (-lumR) + sin * (-(1f - lumR)), lumG + cos * (-lumG) + sin * lumG, lumB + cos * (1f - lumB) + sin * lumB, 0f, 0f,
					0f, 0f, 0f, 1f, 0f
			});
		}
		ColorMatrix satMat = new ColorMatrix();
		satMat.setSaturation(saturation);
		cm.postConcat(satMat);
		ColorMatrix cMat = new ColorMatrix(new float[] {
				contrast, 0, 0, 0, translate,
				0, contrast, 0, 0, translate,
				0, 0, contrast, 0, translate,
				0, 0, 0, 1f, 0
		});
		cm.postConcat(cMat);
		return new ColorMatrixColorFilter(cm);
	}

	public static void applyAdaptiveTheme(BaseActivity activity, View view) {
		if (activity == null || view == null)
			return;
		int primaryColor = getPrimaryTextColor(activity);
		int secondaryColor = getSecondaryTextColor(activity);
		if (primaryColor != 0 || secondaryColor != 0) {
			applyAdaptiveTextColor(view, primaryColor, secondaryColor);
		}
		applyListViewDividersRecursive(activity, view);
	}

	private static void applyListViewDividersRecursive(BaseActivity activity, View view) {
		if (view instanceof ListView) {
			applyListViewDivider(activity, (ListView) view);
		}
		if (view instanceof ViewGroup) {
			ViewGroup vg = (ViewGroup) view;
			for (int i = 0; i < vg.getChildCount(); i++) {
				applyListViewDividersRecursive(activity, vg.getChildAt(i));
			}
		}
	}

	public static void applyListViewDivider(BaseActivity activity, ListView lv) {
		if (activity == null || lv == null)
			return;
		int dividerColor = getCustomDividerColor(activity);
		int dividerHeightDp = getCustomDividerHeightDp(activity);
		if (dividerColor != 0 && dividerHeightDp > 0) {
			int heightPx = Math.max(1, Math.round(dividerHeightDp * activity.getResources().getDisplayMetrics().density));
			lv.setDivider(new ColorDrawable(dividerColor));
			lv.setDividerHeight(heightPx);
		}
	}

	public static void applyAdaptiveTextColor(View view, final int primaryColor, final int secondaryColor) {
		if (view == null || (primaryColor == 0 && secondaryColor == 0))
			return;
		if (view instanceof TextView) {
			TextView tv = (TextView) view;
			boolean isSecondary = isSecondaryTextView(tv);
			int targetColor = isSecondary && secondaryColor != 0 ? secondaryColor : primaryColor;
			if (targetColor != 0) {
				int disabledColor = Color.argb(
						Math.max(40, Math.round(Color.alpha(targetColor) * 0.42f)),
						Color.red(targetColor), Color.green(targetColor), Color.blue(targetColor));
				ColorStateList csl = new ColorStateList(
						new int[][] {
								new int[] { -android.R.attr.state_enabled },
								new int[] {}
						},
						new int[] { disabledColor, targetColor }
				);
				tv.setTextColor(csl);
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
