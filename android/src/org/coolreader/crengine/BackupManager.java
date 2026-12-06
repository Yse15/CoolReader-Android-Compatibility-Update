/*
 * CoolReader for Android
 * Copyright (C) 2010-2022 Vadim Lopatin <coolreader.org@gmail.com>, Aleksey Chernov <valexlin@gmail.com>
 *
 * Modified 2026-12-06: Added one-click ZIP backup & restore via Android Storage Access Framework (SAF).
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

import android.net.Uri;

import org.coolreader.CoolReader;
import org.coolreader.R;
import org.coolreader.db.CRDBService;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Handles one-click ZIP export and import of CoolReader settings (cr3.ini + profiles)
 * and database (cr3db.sqlite: reading progress, bookmarks, reading calendar, OPDS catalogs).
 */
public final class BackupManager {

	private static final Logger log = L.create("bkp");

	static final Set<String> ALLOWED_ENTRIES = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
			"cr3.ini",
			"cr3.ini.profile1",
			"cr3.ini.profile2",
			"cr3.ini.profile3",
			"cr3.ini.profile4",
			"cr3db.sqlite"
	)));

	static final byte[] SQLITE_HEADER = "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
	static final long MAX_INI_BYTES = 2L * 1024 * 1024;
	static final long MAX_DB_BYTES = 256L * 1024 * 1024;

	private BackupManager() {
	}

	static boolean isAllowedEntryName(String name) {
		return name != null && ALLOWED_ENTRIES.contains(name);
	}

	static boolean isValidSqliteHeader(File file) {
		if (file == null || !file.isFile() || file.length() < SQLITE_HEADER.length)
			return false;
		byte[] header = new byte[SQLITE_HEADER.length];
		try (FileInputStream in = new FileInputStream(file)) {
			int total = 0;
			while (total < header.length) {
				int r = in.read(header, total, header.length - total);
				if (r < 0)
					return false;
				total += r;
			}
			return Arrays.equals(header, SQLITE_HEADER);
		} catch (IOException e) {
			return false;
		}
	}

	public static String buildDefaultBackupFileName() {
		String date = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
		return "CoolReader_backup_" + date + ".zip";
	}

	private static void writeFileToZip(ZipOutputStream zos, File file, String entryName) throws IOException {
		if (file == null || !file.isFile())
			return;
		ZipEntry entry = new ZipEntry(entryName);
		entry.setTime(file.lastModified());
		zos.putNextEntry(entry);
		byte[] buf = new byte[16384];
		try (FileInputStream in = new FileInputStream(file)) {
			int len;
			while ((len = in.read(buf)) != -1) {
				zos.write(buf, 0, len);
			}
		}
		zos.closeEntry();
	}

	private static void copyAtomically(File src, File dst) throws IOException {
		File parent = dst.getParentFile();
		if (parent != null && !parent.exists())
			parent.mkdirs();
		File tmp = new File(parent, dst.getName() + ".tmp");
		byte[] buf = new byte[16384];
		try (FileInputStream in = new FileInputStream(src);
			 FileOutputStream out = new FileOutputStream(tmp)) {
			int len;
			while ((len = in.read(buf)) != -1) {
				out.write(buf, 0, len);
			}
			out.getFD().sync();
		}
		if (dst.exists())
			dst.delete();
		if (!tmp.renameTo(dst)) {
			tmp.delete();
			throw new IOException("Failed to replace " + dst.getAbsolutePath());
		}
	}

	private static void deleteRecursive(File file) {
		if (file == null || !file.exists())
			return;
		if (file.isDirectory()) {
			File[] children = file.listFiles();
			if (children != null) {
				for (File child : children) {
					deleteRecursive(child);
				}
			}
		}
		file.delete();
	}

	public static void exportBackup(final CoolReader activity, final Uri targetUri) {
		if (activity == null || targetUri == null)
			return;
		final CRDBService.LocalBinder db = activity.getDB();
		if (db == null) {
			activity.showToast(activity.getString(R.string.backup_export_error, "DB service unavailable"));
			return;
		}
		db.prepareMainDBForBackup(mainDbFile -> BackgroundThread.instance().postBackground(() -> {
			try {
				OutputStream os = activity.getContentResolver().openOutputStream(targetUri);
				if (os == null)
					throw new IOException("Cannot open destination URI");
				try (ZipOutputStream zos = new ZipOutputStream(new BufferedOutputStream(os))) {
					writeFileToZip(zos, activity.getSettingsFileObject(0), "cr3.ini");
					for (int p = 1; p <= 4; p++) {
						writeFileToZip(zos, activity.getSettingsFileObject(p), "cr3.ini.profile" + p);
					}
					if (mainDbFile != null && mainDbFile.isFile()) {
						writeFileToZip(zos, mainDbFile, "cr3db.sqlite");
					}
					zos.finish();
				}
				BackgroundThread.instance().postGUI(() -> activity.showToast(R.string.backup_export_success));
			} catch (Exception e) {
				log.e("Backup export failed", e);
				final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
				BackgroundThread.instance().postGUI(() -> activity.showToast(activity.getString(R.string.backup_export_error, msg)));
			}
		}));
	}

	public static void importBackup(final CoolReader activity, final Uri sourceUri) {
		if (activity == null || sourceUri == null)
			return;
		BackgroundThread.instance().postBackground(() -> {
			File tempDir = new File(activity.getCacheDir(), "backup_import_" + System.currentTimeMillis());
			if (!tempDir.mkdirs() && !tempDir.isDirectory()) {
				BackgroundThread.instance().postGUI(() -> activity.showToast(activity.getString(R.string.backup_import_error, "Cannot create temp dir")));
				return;
			}
			boolean cleanupNow = true;
			try {
				InputStream is = activity.getContentResolver().openInputStream(sourceUri);
				if (is == null)
					throw new IOException("Cannot open backup archive");

				Map<String, File> extracted = new HashMap<>();
				byte[] buf = new byte[16384];
				try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(is))) {
					ZipEntry entry;
					while ((entry = zis.getNextEntry()) != null) {
						String name = entry.getName();
						if (!entry.isDirectory() && isAllowedEntryName(name)) {
							long maxBytes = "cr3db.sqlite".equals(name) ? MAX_DB_BYTES : MAX_INI_BYTES;
							File outFile = new File(tempDir, name);
							long total = 0;
							try (FileOutputStream out = new FileOutputStream(outFile)) {
								int len;
								while ((len = zis.read(buf)) != -1) {
									total += len;
									if (total > maxBytes)
										throw new IOException("Archive entry exceeds size limit: " + name);
									out.write(buf, 0, len);
								}
							}
							extracted.put(name, outFile);
						}
						zis.closeEntry();
					}
				}

				if (!extracted.containsKey("cr3.ini") && !extracted.containsKey("cr3db.sqlite")) {
					BackgroundThread.instance().postGUI(() -> activity.showToast(R.string.backup_invalid_archive));
					return;
				}

				final File tempDb = extracted.get("cr3db.sqlite");
				if (tempDb != null && !isValidSqliteHeader(tempDb)) {
					BackgroundThread.instance().postGUI(() -> activity.showToast(R.string.backup_invalid_archive));
					return;
				}

				// Restore settings files atomically before DB restore/recreate
				File iniFile = extracted.get("cr3.ini");
				if (iniFile != null) {
					copyAtomically(iniFile, activity.getSettingsFileObject(0));
				}
				for (int p = 1; p <= 4; p++) {
					File pf = extracted.get("cr3.ini.profile" + p);
					if (pf != null) {
						copyAtomically(pf, activity.getSettingsFileObject(p));
					}
				}

				if (tempDb != null && activity.getDB() != null) {
					cleanupNow = false; // restoreMainDBFromFile consumes and deletes tempDb
					final File dirToClean = tempDir;
					activity.getDB().restoreMainDBFromFile(tempDb, (ok, err) -> {
						deleteRecursive(dirToClean);
						if (!ok) {
							String msg = err != null ? err : "Unknown DB error";
							activity.showToast(activity.getString(R.string.backup_import_error, msg));
							return;
						}
						finishImportOnGui(activity);
					});
				} else {
					BackgroundThread.instance().postGUI(() -> finishImportOnGui(activity));
				}
			} catch (Exception e) {
				log.e("Backup import failed", e);
				final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
				BackgroundThread.instance().postGUI(() -> activity.showToast(activity.getString(R.string.backup_import_error, msg)));
			} finally {
				if (cleanupNow) {
					deleteRecursive(tempDir);
				}
			}
		});
	}

	private static void finishImportOnGui(CoolReader activity) {
		activity.reloadSettingsFromDisk();
		if (Services.getHistory() != null && activity.getDB() != null) {
			Services.getHistory().loadFromDB(activity.getDB(), 200);
		}
		activity.refreshOPDSRootDirectory(false);
		activity.showToast(R.string.backup_import_success);
		activity.recreate();
	}
}

