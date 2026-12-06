package org.coolreader.crengine;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BackupManagerTest {

	@Rule
	public final TemporaryFolder tempFolder = new TemporaryFolder();

	@Test
	public void isAllowedEntryName_acceptsWhitelistAndRejectsTraversalOrUnknown() {
		assertTrue(BackupManager.isAllowedEntryName("cr3.ini"));
		assertTrue(BackupManager.isAllowedEntryName("cr3.ini.profile1"));
		assertTrue(BackupManager.isAllowedEntryName("cr3.ini.profile2"));
		assertTrue(BackupManager.isAllowedEntryName("cr3.ini.profile3"));
		assertTrue(BackupManager.isAllowedEntryName("cr3.ini.profile4"));
		assertTrue(BackupManager.isAllowedEntryName("cr3db.sqlite"));

		assertFalse(BackupManager.isAllowedEntryName(null));
		assertFalse(BackupManager.isAllowedEntryName(""));
		assertFalse(BackupManager.isAllowedEntryName("../cr3.ini"));
		assertFalse(BackupManager.isAllowedEntryName("sub/cr3.ini"));
		assertFalse(BackupManager.isAllowedEntryName("cr3.ini.profile5"));
		assertFalse(BackupManager.isAllowedEntryName("cr3db.sqlite-wal"));
		assertFalse(BackupManager.isAllowedEntryName("other.txt"));
	}

	@Test
	public void isValidSqliteHeader_validatesMagicBytes() throws IOException {
		File validDb = tempFolder.newFile("valid.sqlite");
		try (FileOutputStream out = new FileOutputStream(validDb)) {
			out.write("SQLite format 3\0".getBytes(StandardCharsets.US_ASCII));
			out.write(new byte[] { 0x10, 0x00, 0x01, 0x01 });
		}
		assertTrue(BackupManager.isValidSqliteHeader(validDb));

		File invalidDb = tempFolder.newFile("invalid.sqlite");
		try (FileOutputStream out = new FileOutputStream(invalidDb)) {
			out.write("Not a sqlite header!!".getBytes(StandardCharsets.US_ASCII));
		}
		assertFalse(BackupManager.isValidSqliteHeader(invalidDb));

		File shortFile = tempFolder.newFile("short.sqlite");
		try (FileOutputStream out = new FileOutputStream(shortFile)) {
			out.write("SQLite".getBytes(StandardCharsets.US_ASCII));
		}
		assertFalse(BackupManager.isValidSqliteHeader(shortFile));

		assertFalse(BackupManager.isValidSqliteHeader(new File(tempFolder.getRoot(), "missing.sqlite")));
		assertFalse(BackupManager.isValidSqliteHeader(null));
	}

	@Test
	public void buildDefaultBackupFileName_matchesExpectedPattern() {
		String name = BackupManager.buildDefaultBackupFileName();
		assertTrue("Unexpected backup file name: " + name,
				name.matches("^CoolReader_backup_\\d{4}-\\d{2}-\\d{2}\\.zip$"));
	}
}

