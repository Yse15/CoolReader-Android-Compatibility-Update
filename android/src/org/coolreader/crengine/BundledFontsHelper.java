/*
 * CoolReader for Android
 * Copyright (C) 2010-2022 Vadim Lopatin <coolreader.org@gmail.com>, Aleksey Chernov <valexlin@gmail.com>
 *
 * Modified 2026-12-06: Added bundled OFL fonts extractor (Literata, PT Serif, Spectral, PT Sans).
 *   (This fork: https://github.com/Yse15/CoolReader-Android-Compatibility-Update)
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
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */

package org.coolreader.crengine;

import android.content.Context;
import android.content.res.AssetManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/**
 * Extracts bundled OFL book fonts from APK assets to app-internal storage before Engine initializes.
 */
public final class BundledFontsHelper {

	private static final Logger log = L.create("bf");
	private static final String ASSET_FONTS_DIR = "fonts";
	private static final String MARKER_FILE = ".bundled_fonts_v1";
	private static volatile File sBundledFontsDir = null;

	private BundledFontsHelper() {
	}

	public static File getBundledFontsDir() {
		return sBundledFontsDir;
	}

	public static synchronized void extract(Context context) {
		if (context == null)
			return;
		File targetDir = new File(context.getFilesDir(), ASSET_FONTS_DIR);
		if (!targetDir.exists() && !targetDir.mkdirs()) {
			log.w("Failed to create bundled fonts dir: " + targetDir);
			return;
		}
		sBundledFontsDir = targetDir;
		AssetManager assets = context.getAssets();
		String[] files;
		try {
			files = assets.list(ASSET_FONTS_DIR);
		} catch (IOException e) {
			log.w("Failed to list bundled fonts assets: " + e.getMessage());
			return;
		}
		if (files == null || files.length == 0)
			return;

		File marker = new File(targetDir, MARKER_FILE);
		boolean markerExists = marker.exists();
		byte[] buffer = new byte[16384];
		boolean allOk = true;
		for (String name : files) {
			String lower = name.toLowerCase(Locale.ROOT);
			if (!lower.endsWith(".ttf") && !lower.endsWith(".otf"))
				continue;
			File outFile = new File(targetDir, name);
			if (markerExists && outFile.isFile() && outFile.length() > 0)
				continue;
			File tmpFile = new File(targetDir, name + ".tmp");
			try (InputStream in = assets.open(ASSET_FONTS_DIR + "/" + name);
				 FileOutputStream out = new FileOutputStream(tmpFile)) {
				int read;
				while ((read = in.read(buffer)) != -1) {
					out.write(buffer, 0, read);
				}
				out.getFD().sync();
			} catch (IOException e) {
				allOk = false;
				log.e("Failed to extract bundled font " + name + ": " + e.getMessage());
				if (tmpFile.exists())
					tmpFile.delete();
				continue;
			}
			if (outFile.exists())
				outFile.delete();
			if (!tmpFile.renameTo(outFile)) {
				allOk = false;
				log.e("Failed to rename extracted font " + tmpFile + " -> " + outFile);
				tmpFile.delete();
			}
		}
		if (allOk && !markerExists) {
			try (FileOutputStream fos = new FileOutputStream(marker)) {
				fos.write('1');
			} catch (IOException ignored) {
			}
		}
	}
}

