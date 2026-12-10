/*
 * CoolReader for Android
 * Copyright (C) 2010-2014 Vadim Lopatin <coolreader.org@gmail.com>
 * Copyright (C) 2012 Michael Berganovsky <mike0berg@gmail.com>
 * Copyright (C) 2012 Jeff Doozan <jeff@doozan.com>
 * Copyright (C) 2013 Alexey Kabelitskiy <akabelytskyi@hmstn.com>
 * Copyright (C) 2018,2020,2021 Aleksey Chernov <valexlin@gmail.com>
 *
 * Modified 2024-11-26: Added OPDS catalog OpenSearch support in showFindBookDialog().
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
import android.content.SharedPreferences;
import android.view.ContextMenu;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.GestureDetector.SimpleOnGestureListener;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.coolreader.CoolReader;
import org.coolreader.R;
import org.coolreader.crengine.OPDSUtil.DocInfo;
import org.coolreader.crengine.OPDSUtil.DownloadCallback;
import org.coolreader.crengine.OPDSUtil.EntryInfo;
import org.coolreader.db.CRDBService;
import org.coolreader.plugins.AuthenticationCallback;
import org.coolreader.plugins.BookInfoCallback;
import org.coolreader.plugins.FileInfoCallback;
import org.coolreader.plugins.OnlineStoreBook;
import org.coolreader.plugins.OnlineStoreBookInfo;
import org.coolreader.plugins.OnlineStorePluginManager;
import org.coolreader.plugins.OnlineStoreWrapper;
import org.koekak.android.ebookdownloader.SonyBookSelector;

import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class FileBrowser extends LinearLayout implements FileInfoChangeListener {

	public static final Logger log = L.create("fb");
	
	Engine mEngine;
	Scanner mScanner;
	Scanner.ScanControl mScanControl;
	CoolReader mActivity;
	LayoutInflater mInflater;
	History mHistory;
	ListView mListView;
	boolean mHideEmptyGenres;

	public static final int MAX_SUBDIR_LEN = 32;
	
	private class FileBrowserListView extends BaseListView {

		public FileBrowserListView(Context context) {
			super(context, true);
	        setLongClickable(true);
	        //registerForContextMenu(this);
	        //final FileBrowser _this = this;
	        setFocusable(true);
	        setFocusableInTouchMode(true);
	        requestFocus();
	        
	        setOnItemLongClickListener((arg0, arg1, position, id) -> {
				log.d("onItemLongClick("+position+")");
				//return super.performItemClick(view, position, id);
				FileInfo item = (FileInfo) getAdapter().getItem(position);
				if ( item==null )
					return false;
				//openContextMenu(_this);
				//mActivity.loadDocument(item);
				selectedItem = item;

				boolean bookInfoDialogEnabled = true; // TODO: it's for debug
				if (!item.isDirectory && !item.isOPDSBook() && bookInfoDialogEnabled && !item.isOnlineCatalogPluginDir()) {
					mActivity.editBookInfo(currDirectory, item);
					return true;
				}

				showContextMenu();
				return true;
			});
			setChoiceMode(CHOICE_MODE_SINGLE);
		}
		
		@Override
		public void createContextMenu(ContextMenu menu) {
			log.d("createContextMenu()");
			menu.clear();
		    MenuInflater inflater = mActivity.getMenuInflater();
		    if ( isRecentDir() ) {
			    inflater.inflate(R.menu.cr3_file_browser_recent_context_menu, menu);
			    menu.setHeaderTitle(mActivity.getString(R.string.context_menu_title_recent_book));
		    } else if (currDirectory != null && currDirectory.isOPDSRoot()) {
			    inflater.inflate(R.menu.cr3_file_browser_opds_context_menu, menu);
			    menu.setHeaderTitle(mActivity.getString(R.string.menu_title_catalog));
		    } else if (selectedItem!=null && selectedItem.isOPDSDir()) {
			    inflater.inflate(R.menu.cr3_file_browser_opds_dir_context_menu, menu);
			    menu.setHeaderTitle(mActivity.getString(R.string.menu_title_catalog));
		    } else if (selectedItem!=null && selectedItem.isOPDSBook()) {
			    inflater.inflate(R.menu.cr3_file_browser_opds_book_context_menu, menu);
			    menu.setHeaderTitle(mActivity.getString(R.string.menu_title_catalog));
            } else if (selectedItem!=null && selectedItem.isDirectory && !selectedItem.isOPDSDir()) {
                inflater.inflate(R.menu.cr3_file_browser_file_folder_context_menu, menu);
                menu.setHeaderTitle(mActivity.getString(R.string.context_menu_title_folder));
		    } else if (selectedItem!=null && selectedItem.isDirectory) {
			    inflater.inflate(R.menu.cr3_file_browser_folder_context_menu, menu);
			    menu.setHeaderTitle(mActivity.getString(R.string.context_menu_title_book));
		    } else {
			    inflater.inflate(R.menu.cr3_file_browser_context_menu, menu);
			    menu.setHeaderTitle(mActivity.getString(R.string.context_menu_title_book));
		    }
			for ( int i=0; i<menu.size(); i++ ) {
				MenuItem menuItem = menu.getItem(i);
				if (selectedItem!=null && selectedItem.isDirectory && selectedItem.isSpecialDir()) {
					if (menuItem.getItemId() == R.id.folder_delete || menuItem.getItemId() == R.id.folder_to_favorites) {
						menuItem.setVisible(false);
					}
				}
				menu.getItem(i).setOnMenuItemClickListener(item -> {
					onContextItemSelected(item);
					return true;
				});
		    }
		}


		@Override
		public boolean performItemClick(View view, int position, long id) {
			log.d("performItemClick("+position+")");
			//return super.performItemClick(view, position, id);
			FileInfo item = (FileInfo) getAdapter().getItem(position);
			if ( item==null )
				return false;
			if ( item.isDirectory ) {
				showDirectory(item, null);
				return true;
			}
			if (item.isOPDSLoadMore()) {
				if (currDirectory != null && currDirectory.opdsNextPageUrl != null) {
					loadOPDSDir(currDirectory, null, false, true, currDirectory.opdsNextPageUrl);
				}
				return true;
			}
			if (item.isOPDSBook())
				handleOPDSBookClick(item);
			else if (item.isOPDSDir())
				showOPDSDir(item, null);
			else if (item.isOnlineCatalogPluginBook())
				showOnlineCatalogBookDialog(item);
			else
				mActivity.loadDocument(item, true);
			return true;
		}

		@Override
		public boolean onKeyDown(int keyCode, KeyEvent event) {
			//log.d("FileBrowser.ListView.onKeyDown(" + keyCode + ")");
			if (keyCode == KeyEvent.KEYCODE_BACK) {
				if ( isRootDir() ) {
					mActivity.showRootWindow();
//					if (mActivity.isBookOpened()) {
//						mActivity.showReader();
//						return true;
//					} else
//						return super.onKeyDown(keyCode, event);
				}
				showParentDirectory();
				return true;
			}
			if (keyCode == KeyEvent.KEYCODE_SEARCH) {
				showFindBookDialog();
				return true;
			}
			return super.onKeyDown(keyCode, event);
		}

		@Override
		public void setSelection(int position) {
			super.setSelection(position);
		}
		
	}

	private void invalidateAdapter(final FileListAdapter adapter) {
		adapter.notifyInvalidated();
	}
	
	CoverpageManager.CoverpageReadyListener coverpageListener;
	public FileBrowser(CoolReader activity, Engine engine, Scanner scanner, History history, boolean hideEmptyGenres) {
		super(activity);
		this.mActivity = activity;
		this.mEngine = engine;
		this.mScanner = scanner;
		this.mScanControl = new Scanner.ScanControl();
		this.mInflater = LayoutInflater.from(activity);// activity.getLayoutInflater();
		this.mHistory = history;
		this.mCoverpageManager = Services.getCoverpageManager();
		this.mHideEmptyGenres = hideEmptyGenres;

		coverpageListener = files -> {
			if (currDirectory == null)
				return;
			boolean found = false;
			for (CoverpageManager.ImageItem file : files) {
				if (currDirectory.findItemByPathName(file.file.getPathName()) != null)
					found = true;
			}
			if (found) // && mListView.getS
				invalidateAdapter(currentListAdapter);
		};
		this.mCoverpageManager.addCoverpageReadyListener(coverpageListener);
		super.onAttachedToWindow();
		
		setLayoutParams(new LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.FILL_PARENT));
		createListView(true);
		history.addListener(this);
		scanner.addListener(this);
		showDirectory( null, null );

	}

	public void setHideEmptyGenres(boolean value) {
		mHideEmptyGenres = value;
		if (null != currDirectory && (currDirectory.isBooksByGenreDir() || currDirectory.isBooksByGenreRoot())) {
			// update
			showDirectory(currDirectory, null);
		}
	}

	public void onClose() {
		mScanControl.stop();
		this.mCoverpageManager.removeCoverpageReadyListener(coverpageListener);
		coverpageListener = null;
		super.onDetachedFromWindow();
	}

	public void stopCurrentScan() {
		mScanControl.stop();
	}

	public CoverpageManager getCoverpageManager() {
		return mCoverpageManager;
	}
	private CoverpageManager mCoverpageManager;
	
	private ProgressPopup progress;
	private void createListView(boolean recreateAdapter) {
		if (progress != null)
			progress.hide();
		mListView = new FileBrowserListView(mActivity);
		final GestureDetector detector = new GestureDetector(new MyGestureListener());
		mListView.setOnTouchListener((v, event) -> {
			try {
				return detector.onTouchEvent(event);
			} catch (Exception e) {
				L.e("Exception in onTouch", e);
				return false;
			}
		});
		if (currentListAdapter == null || recreateAdapter) {
			currentListAdapter = new FileListAdapter();
			mListView.setAdapter(currentListAdapter);
		} else {
			currentListAdapter.notifyDataSetChanged();
		}
		mListView.setLayoutParams(new LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.FILL_PARENT));
		mListView.setCacheColorHint(0);
		//mListView.setBackgroundResource(R.drawable.background_tiled_light);
		removeAllViews();
		addView(mListView);
		mListView.setVisibility(VISIBLE);
		progress = new ProgressPopup(mActivity, mListView);
	}
	
	public void onThemeChanged() {
		createListView(true);
		currentListAdapter.notifyDataSetChanged();
	}
	
	FileInfo selectedItem = null;
	
	public boolean onContextItemSelected(MenuItem item) {
		
		if ( selectedItem==null )
			return false;
			
		switch (item.getItemId()) {
		case R.id.book_open:
			log.d("book_open menu item selected");
			if ( selectedItem.isOPDSDir() )
				showOPDSDir(selectedItem, null);
			else
				mActivity.loadDocument(selectedItem, true);
			return true;
		case R.id.book_sort_order:
			mActivity.showToast("Sorry, sort order selection is not yet implemented");
			return true;
		case R.id.book_recent_books:
			showRecentBooks();
			return true;
		case R.id.book_opds_root:
			showOPDSRootDirectory();
			return true;
		case R.id.book_root:
			showRootDirectory();
			return true;
		case R.id.book_back_to_reading:
			if (mActivity.isBookOpened())
				mActivity.showReader();
			else
				mActivity.showToast("No book opened");
			return true;
		case R.id.book_delete:
			log.d("book_delete menu item selected");
			mActivity.askDeleteBook(selectedItem);
			return true;
		case R.id.book_recent_goto:
			log.d("book_recent_goto menu item selected");
			showDirectory(selectedItem, selectedItem);
			return true;
		case R.id.book_recent_remove:
			log.d("book_recent_remove menu item selected");
			mActivity.askDeleteRecent(selectedItem);
			return true;
		case R.id.catalog_add:
			log.d("catalog_add menu item selected");
			mActivity.editOPDSCatalog(null);
			return true;
		case R.id.catalog_delete:
			log.d("catalog_delete menu item selected");
			mActivity.askDeleteCatalog(selectedItem);
			return true;
		case R.id.catalog_edit:
			log.d("catalog_edit menu item selected");
			mActivity.editOPDSCatalog(selectedItem);
			return true;
		case R.id.catalog_open:
			log.d("catalog_open menu item selected");
			showOPDSDir(selectedItem, null);
			return true;
		case R.id.opds_refresh:
			refreshCurrentOPDSDirectory();
			return true;
		case R.id.opds_quick_download:
			if (selectedItem != null && selectedItem.isOPDSBook()) {
				OPDSUtil.EntryInfo entry = selectedItem.getOPDSEntryInfo();
				String prefFmt = mActivity.settings().getProperty(Settings.PROP_APP_OPDS_PREFERRED_FORMAT, "");
				OPDSUtil.LinkInfo chosen = entry != null ? entry.getPreferredAcquisitionLink(prefFmt) : null;
				downloadOPDSBook(selectedItem, chosen, false);
			}
			return true;
        case R.id.folder_open:
            log.d("folder_open menu item selected");
            showDirectory(selectedItem, null);
            return true;
        case R.id.folder_to_favorites:
            log.d("folder_to_favorites menu item selected");
            addToFavorites(selectedItem);
            return true;
		case R.id.folder_delete:
			mActivity.askDeleteFolder(selectedItem);
			return true;
		}
		return false;
	}

    private void addToFavorites(FileInfo folder) {
        Services.getFileSystemFolders().addFavoriteFolder(mActivity.getDB(), folder);
    }

    public void refreshOPDSRootDirectory(final boolean showInBrowser) {
		final FileInfo opdsRoot = mScanner.getOPDSRoot();
		if (opdsRoot != null) {
			mActivity.getDB().loadOPDSCatalogs(catalogs -> {
				opdsRoot.clear();
				for (FileInfo f : catalogs)
					opdsRoot.addDir(f);
				if (showInBrowser || (currDirectory!=null && currDirectory.isOPDSRoot()))
					showDirectory(opdsRoot, null);
			});
		}
	}
	
	public void refreshDirectory(FileInfo dir, FileInfo selected) {
		if (dir.isSpecialDir()) {
			if (dir.isOPDSRoot())
				refreshOPDSRootDirectory(false);
		} else {
			if (dir.pathNameEquals(currDirectory))
				showDirectory(currDirectory, selected);
		}
	}

	public void showParentDirectory()
	{
		if (currDirectory == null || currDirectory.parent == null || currDirectory.parent.isRootDir()) {
			mScanControl.stop();
			mActivity.showRootWindow();
		} else
			showDirectory(currDirectory.parent, currDirectory);
	}
	
	boolean mInitStarted = false;
	public void init()
	{
		if ( mInitStarted )
			return;
		log.e("FileBrowser.init() called");
		mInitStarted = true;
		
		//showDirectory( mScanner.mRoot, null );
		mListView.setSelection(0);
	}
	
	private FileInfo currDirectory;

	public boolean isRootDir()
	{
		return currDirectory != null && (currDirectory == mScanner.getRoot() || currDirectory.parent == mScanner.getRoot());
	}

	public boolean isRecentDir()
	{
		return currDirectory!=null && currDirectory.isRecentDir();
	}

	public void showRecentBooks()
	{
		showDirectory(mScanner.getRecentDir(), null);
	}

	public boolean isBookShownInRecentList(FileInfo book) {
		if (currDirectory==null || !currDirectory.isRecentDir())
			return false;
		return currDirectory.findItemByPathName(book.getPathName())!=null;
	}
	
	public void showLastDirectory()
	{
		if ( currDirectory==null || currDirectory==mScanner.getRoot() )
			showRecentBooks();
		else
			showDirectory(currDirectory, null);
	}

	public void showSearchResult( FileInfo[] books ) {
		FileInfo dir = mScanner.setSearchResults( books );
		showDirectory(dir, null);
	}
	
	private static final String OPDS_SEARCH_PREFS = "opds_search_prefs";
	private static final String OPDS_SEARCH_HISTORY_KEY = "history";
	private static final int OPDS_SEARCH_HISTORY_MAX = 12;

	private final AtomicInteger mOpdsCoverGeneration = new AtomicInteger(0);
	private final Set<String> mRequestedOpdsCovers = Collections.synchronizedSet(new HashSet<>());

	public void showFindBookDialog()
	{
		if (currDirectory != null && (currDirectory.isOPDSDir() || currDirectory.isOPDSBook())) {
			final String searchTemplate = currDirectory.getOPDSSearchUrl();
			if (searchTemplate != null) {
				if (currDirectory.isOPDSSearchDescriptor()) {
					final FileInfo targetDir = currDirectory;
					OPDSUtil.resolveOpenSearchTemplateAsync(mActivity, searchTemplate,
							targetDir.getOPDSUsername(), targetDir.getOPDSPassword(),
							resolved -> {
								if (resolved != null && !resolved.isEmpty()) {
									targetDir.opdsSearchUrl = resolved;
									targetDir.opdsSearchIsDescriptor = false;
									showOPDSSearchDialog(resolved);
								} else {
									showOPDSLocalFilterDialog();
								}
							});
				} else {
					showOPDSSearchDialog(searchTemplate);
				}
				return;
			}
			showOPDSLocalFilterDialog();
			return;
		}
		BookSearchDialog dlg = new BookSearchDialog( mActivity, results -> {
			if (results != null) {
				if (results.length == 0) {
					mActivity.showToast(R.string.dlg_book_search_not_found);
				} else {
					showSearchResult(results);
				}
			} else {
				if (currDirectory == null || currDirectory.isRootDir())
					mActivity.showRootWindow();
			}
		});
		dlg.show();
	}

	private ArrayList<String> loadOPDSSearchHistory() {
		ArrayList<String> history = new ArrayList<>();
		SharedPreferences prefs = mActivity.getSharedPreferences(OPDS_SEARCH_PREFS, Context.MODE_PRIVATE);
		String raw = prefs.getString(OPDS_SEARCH_HISTORY_KEY, "");
		if (raw != null && !raw.isEmpty()) {
			String[] parts = raw.split("\n");
			for (String p : parts) {
				String trimmed = p.trim();
				if (!trimmed.isEmpty() && !history.contains(trimmed)) {
					history.add(trimmed);
				}
			}
		}
		return history;
	}

	private void saveOPDSSearchQuery(String query) {
		if (query == null)
			return;
		String trimmed = query.trim();
		if (trimmed.isEmpty())
			return;
		ArrayList<String> history = loadOPDSSearchHistory();
		history.remove(trimmed);
		history.add(0, trimmed);
		while (history.size() > OPDS_SEARCH_HISTORY_MAX) {
			history.remove(history.size() - 1);
		}
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < history.size(); i++) {
			if (i > 0)
				sb.append('\n');
			sb.append(history.get(i));
		}
		mActivity.getSharedPreferences(OPDS_SEARCH_PREFS, Context.MODE_PRIVATE)
				.edit().putString(OPDS_SEARCH_HISTORY_KEY, sb.toString()).apply();
	}

	private void showOPDSLocalFilterDialog() {
		if (currDirectory == null)
			return;
		android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(mActivity);
		builder.setTitle(R.string.opds_filter_list);
		final android.widget.EditText input = new android.widget.EditText(mActivity);
		input.setSingleLine(true);
		input.setHint(R.string.opds_filter_hint);
		int pad = (int) (16 * mActivity.getResources().getDisplayMetrics().density);
		LinearLayout container = new LinearLayout(mActivity);
		container.setOrientation(LinearLayout.VERTICAL);
		container.setPadding(pad, pad / 2, pad, 0);
		container.addView(input);
		builder.setView(container);
		Runnable applyFilter = () -> {
			String query = input.getText() != null ? input.getText().toString().trim().toLowerCase(Locale.ROOT) : "";
			if (query.isEmpty())
				return;
			FileInfo filteredDir = new FileInfo();
			filteredDir.isDirectory = true;
			filteredDir.pathname = FileInfo.OPDS_DIR_PREFIX + (currDirectory.getOPDSUrl() != null ? currDirectory.getOPDSUrl() : "") + "#filter";
			filteredDir.filename = currDirectory.filename + ": " + query;
			filteredDir.parent = currDirectory;
			filteredDir.opdsSearchUrl = currDirectory.getOPDSSearchUrl();
			filteredDir.opdsSearchIsDescriptor = currDirectory.isOPDSSearchDescriptor();
			filteredDir.username = currDirectory.getOPDSUsername();
			filteredDir.password = currDirectory.getOPDSPassword();
			ArrayList<FileInfo> matched = new ArrayList<>();
			for (int i = 0; i < currDirectory.dirCount(); i++) {
				FileInfo d = currDirectory.getDir(i);
				String name = d.filename != null ? d.filename.toLowerCase(Locale.ROOT) : "";
				String title = d.title != null ? d.title.toLowerCase(Locale.ROOT) : "";
				if (name.contains(query) || title.contains(query))
					matched.add(d);
			}
			for (int i = 0; i < currDirectory.fileCount(); i++) {
				FileInfo f = currDirectory.getFile(i);
				if (f.isOPDSLoadMore())
					continue;
				String title = f.title != null ? f.title.toLowerCase(Locale.ROOT) : "";
				String authors = f.authors != null ? f.authors.toLowerCase(Locale.ROOT) : "";
				String name = f.filename != null ? f.filename.toLowerCase(Locale.ROOT) : "";
				if (title.contains(query) || authors.contains(query) || name.contains(query))
					matched.add(f);
			}
			if (matched.isEmpty()) {
				mActivity.showToast(R.string.dlg_book_search_not_found);
				return;
			}
			filteredDir.addItems(matched);
			showDirectoryInternal(filteredDir, null);
		};
		builder.setPositiveButton(android.R.string.ok, (dialog, which) -> applyFilter.run());
		builder.setNegativeButton(android.R.string.cancel, (dialog, which) -> dialog.cancel());
		final android.app.AlertDialog dlg = builder.create();
		input.setOnEditorActionListener((v, actionId, event) -> {
			dlg.dismiss();
			applyFilter.run();
			return true;
		});
		dlg.show();
	}

	private void showOPDSSearchDialog(final String searchTemplate) {
		android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(mActivity);
		builder.setTitle(R.string.dlg_book_search);
		final android.widget.EditText input = new android.widget.EditText(mActivity);
		input.setSingleLine(true);
		input.setHint(R.string.opds_search_hint);
		int pad = (int) (16 * mActivity.getResources().getDisplayMetrics().density);
		LinearLayout container = new LinearLayout(mActivity);
		container.setOrientation(LinearLayout.VERTICAL);
		container.setPadding(pad, pad / 2, pad, 0);
		container.addView(input);

		final ArrayList<String> history = loadOPDSSearchHistory();
		final LinearLayout historySection = new LinearLayout(mActivity);
		historySection.setOrientation(LinearLayout.VERTICAL);
		if (!history.isEmpty()) {
			LinearLayout headerRow = new LinearLayout(mActivity);
			headerRow.setOrientation(LinearLayout.HORIZONTAL);
			headerRow.setGravity(Gravity.CENTER_VERTICAL);
			headerRow.setPadding(0, pad / 2, 0, pad / 4);
			TextView histLabel = new TextView(mActivity);
			histLabel.setText(R.string.opds_search_history);
			histLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
			Button clearBtn = new Button(mActivity, null, android.R.attr.buttonStyleSmall);
			clearBtn.setText(R.string.opds_clear_history);
			headerRow.addView(histLabel);
			headerRow.addView(clearBtn);
			historySection.addView(headerRow);

			ListView historyList = new ListView(mActivity);
			ArrayAdapter<String> histAdapter = new ArrayAdapter<>(mActivity, android.R.layout.simple_list_item_1, history);
			historyList.setAdapter(histAdapter);
			historyList.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
					(int) (160 * mActivity.getResources().getDisplayMetrics().density)));
			historySection.addView(historyList);

			clearBtn.setOnClickListener(v -> {
				mActivity.getSharedPreferences(OPDS_SEARCH_PREFS, Context.MODE_PRIVATE)
						.edit().remove(OPDS_SEARCH_HISTORY_KEY).apply();
				historySection.setVisibility(View.GONE);
			});

			container.addView(historySection);
		}

		builder.setView(container);
		final FileInfo originDir = currDirectory;
		Runnable performSearch = () -> {
			String query = input.getText() != null ? input.getText().toString().trim() : "";
			if (query.length() == 0)
				return;
			saveOPDSSearchQuery(query);
			try {
				String encoded = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20");
				String searchUrl = searchTemplate.contains("{searchTerms}")
						? searchTemplate.replace("{searchTerms}", encoded)
						: (searchTemplate + encoded);
				FileInfo searchDir = new FileInfo();
				searchDir.isDirectory = true;
				searchDir.pathname = FileInfo.OPDS_DIR_PREFIX + searchUrl;
				searchDir.filename = query;
				searchDir.parent = originDir;
				searchDir.opdsSearchUrl = searchTemplate;
				searchDir.opdsSearchIsDescriptor = false;
				if (originDir != null) {
					searchDir.username = originDir.getOPDSUsername();
					searchDir.password = originDir.getOPDSPassword();
				}
				showOPDSDir(searchDir, null);
			} catch (Exception e) {
				log.e("OPDS search error", e);
				mActivity.showToast("OPDS search error");
			}
		};
		builder.setPositiveButton(android.R.string.ok, (dialog, which) -> performSearch.run());
		builder.setNegativeButton(android.R.string.cancel, (dialog, which) -> dialog.cancel());
		final android.app.AlertDialog dlg = builder.create();
		if (!history.isEmpty()) {
			ListView histView = (ListView) historySection.getChildAt(1);
			histView.setOnItemClickListener((parent, view, position, id) -> {
				input.setText(history.get(position));
				dlg.dismiss();
				performSearch.run();
			});
		}
		input.setOnEditorActionListener((v, actionId, event) -> {
			dlg.dismiss();
			performSearch.run();
			return true;
		});
		dlg.show();
	}

	public void showRootDirectory()
	{
		log.v("showRootDirectory()");
		showDirectory(mScanner.getRoot(), null);
	}

	private OnlineStoreWrapper getPlugin(FileInfo dir) {
		return OnlineStorePluginManager.getPlugin(mActivity, dir.getOnlineCatalogPluginPackage());
	}

	private void openPluginDirectory(OnlineStoreWrapper plugin, FileInfo dir) {
		progress.show();
		plugin.openDirectory(dir, new FileInfoCallback() {
			@Override
			public void onFileInfoReady(FileInfo fileInfo) {
				progress.hide();
				showDirectoryInternal(fileInfo, null);
			}
			@Override
			public void onError(int errorCode, String description) {
				progress.hide();
				mActivity.showToast("Cannot read from server");
			}
		});
	}
	
	private void openPluginDirectoryWithLoginDialog(final OnlineStoreWrapper plugin, final FileInfo dir) {
		OnlineStoreLoginDialog dlg = new OnlineStoreLoginDialog(mActivity, plugin, () -> openPluginDirectory(plugin, dir));
		dlg.show();
	}

	public void showOnlineStoreDirectory(final FileInfo dir)
	{
		log.v("showOnlineStoreDirectory(" + dir.pathname + ")");
		final OnlineStoreWrapper plugin = getPlugin(dir);
		if (plugin != null) {
			if (dir.fileCount() > 0 || dir.dirCount() > 0) {
				showDirectoryInternal(dir, null);
				return;
			}
			String path = dir.getOnlineCatalogPluginPath();
			String id = dir.getOnlineCatalogPluginId();
			if ("my".equals(path)) {
				String login = plugin.getLogin();
				String password = plugin.getPassword();
				if (login != null && password != null) {
					progress.show();
					plugin.authenticate(login, password, new AuthenticationCallback() {
						@Override
						public void onError(int errorCode, String errorMessage) {
							// ignore error 
							progress.hide();
							openPluginDirectoryWithLoginDialog(plugin, dir);
						}
						@Override
						public void onSuccess() {
							progress.hide();
							openPluginDirectory(plugin, dir);
						}
					});
					return;
				} else {
					openPluginDirectoryWithLoginDialog(plugin, dir);
				}
			}
			if ("genres".equals(path) || "popular".equals(path) || "new".equals(path) || (path.startsWith("genre=") && id != null) || (path.startsWith("authors=") && id != null) || (path.startsWith("author=") && id != null)) {
				openPluginDirectory(plugin, dir);
			}
		}
	}

	public void showOPDSRootDirectory()
	{
		log.v("showOPDSRootDirectory()");
		final FileInfo opdsRoot = mScanner.getOPDSRoot();
		if (opdsRoot != null) {
			mActivity.getDB().loadOPDSCatalogs(catalogs -> {
				opdsRoot.setItems(catalogs);
				showDirectoryInternal(opdsRoot, null);
			});
		}
	}

	private FileInfo.SortOrder mSortOrder = FileInfo.DEF_SORT_ORDER; 
	public void setSortOrder(FileInfo.SortOrder order) {
		if ( mSortOrder == order )
			return;
		mSortOrder = order!=null ? order : FileInfo.DEF_SORT_ORDER;
		if (currDirectory != null && currDirectory.allowSorting()) {
			currDirectory.sort(mSortOrder);
			showDirectory(currDirectory, selectedItem);
			mActivity.setSetting(ReaderView.PROP_APP_BOOK_SORT_ORDER, mSortOrder.name(), false);
		}
	}
	public void setSortOrder(String orderName) {
		setSortOrder(FileInfo.SortOrder.fromName(orderName));
	}
	public void showSortOrderMenu() {
		final Properties properties = new Properties();
		properties.setProperty(ReaderView.PROP_APP_BOOK_SORT_ORDER, mActivity.settings().getProperty(ReaderView.PROP_APP_BOOK_SORT_ORDER));
		final String oldValue = properties.getProperty(ReaderView.PROP_APP_BOOK_SORT_ORDER);
		int[] optionLabels = {
			FileInfo.SortOrder.FILENAME.resourceId,	
			FileInfo.SortOrder.FILENAME_DESC.resourceId,	
			FileInfo.SortOrder.AUTHOR_TITLE.resourceId,	
			FileInfo.SortOrder.AUTHOR_TITLE_DESC.resourceId,	
			FileInfo.SortOrder.TITLE_AUTHOR.resourceId,	
			FileInfo.SortOrder.TITLE_AUTHOR_DESC.resourceId,
			FileInfo.SortOrder.TIMESTAMP.resourceId,	
			FileInfo.SortOrder.TIMESTAMP_DESC.resourceId,	
		};
		String[] optionValues = {
			FileInfo.SortOrder.FILENAME.name(),	
			FileInfo.SortOrder.FILENAME_DESC.name(),	
			FileInfo.SortOrder.AUTHOR_TITLE.name(),	
			FileInfo.SortOrder.AUTHOR_TITLE_DESC.name(),
			FileInfo.SortOrder.TITLE_AUTHOR.name(),	
			FileInfo.SortOrder.TITLE_AUTHOR_DESC.name(),	
			FileInfo.SortOrder.TIMESTAMP.name(),	
			FileInfo.SortOrder.TIMESTAMP_DESC.name(),	
		};
		OptionsDialog.ListOption dlg = new OptionsDialog.ListOption(
			new OptionOwner() {
				public BaseActivity getActivity() { return mActivity; }
				public Properties getProperties() { return properties; }
				public LayoutInflater getInflater() { return mInflater; }
			}, 
			mActivity.getString(R.string.mi_book_sort_order), 
			ReaderView.PROP_APP_BOOK_SORT_ORDER).add(optionValues, optionLabels); 
		dlg.setOnChangeHandler(() -> {
			final String newValue = properties.getProperty(ReaderView.PROP_APP_BOOK_SORT_ORDER);
			if ( newValue!=null && oldValue!=null && !newValue.equals(oldValue) ) {
				log.d("New sort order: " + newValue);
				setSortOrder(newValue);
			}
		});
		dlg.onSelect();
	}
	
	private static String normalizeBookKey(String s) {
		if (s == null)
			return "";
		return s.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
	}

	private FileInfo findDownloadedFileOnDisk(FileInfo opdsItem) {
		if (opdsItem == null)
			return null;
		FileInfo downloadDir = Services.getScanner().getDownloadDirectory();
		if (downloadDir == null)
			return null;
		String subdir = (opdsItem.authors != null && !opdsItem.authors.isEmpty())
				? Utils.transcribeFileName(opdsItem.authors)
				: "NoAuthor";
		if (subdir.length() > MAX_SUBDIR_LEN)
			subdir = subdir.substring(0, MAX_SUBDIR_LEN);
		File authorDir = new File(downloadDir.getPathName(), subdir);
		if (!authorDir.isDirectory())
			return null;
		File[] files = authorDir.listFiles();
		if (files == null || files.length == 0)
			return null;
		String expectedTitle = Utils.transcribeFileName(opdsItem.title != null ? opdsItem.title : opdsItem.filename);
		if (expectedTitle == null || expectedTitle.isEmpty())
			return null;
		String expectedLower = expectedTitle.toLowerCase(java.util.Locale.ROOT);
		for (File f : files) {
			if (!f.isFile())
				continue;
			String nameLower = f.getName().toLowerCase(java.util.Locale.ROOT);
			if (nameLower.startsWith(expectedLower + ".") || nameLower.startsWith(expectedLower + "(")) {
				return new FileInfo(f);
			}
		}
		return null;
	}

	private void checkLocalCopiesForOPDSItems(final ArrayList<FileInfo> items) {
		if (items == null || items.isEmpty() || mActivity.getDB() == null)
			return;
		final ArrayList<FileInfo> opdsBooks = new ArrayList<>();
		final ArrayList<String> titles = new ArrayList<>();
		for (FileInfo fi : items) {
			if (fi != null && fi.isOPDSBook()) {
				opdsBooks.add(fi);
				if (fi.title != null && !fi.title.trim().isEmpty()) {
					titles.add(fi.title.trim());
				}
			}
		}
		if (opdsBooks.isEmpty())
			return;
		mActivity.getDB().findBooksByTitles(titles, dbMatches -> BackgroundThread.instance().postBackground(() -> {
			boolean anyUpdated = false;
			for (FileInfo opdsItem : opdsBooks) {
				FileInfo matched = null;
				String opdsTitle = normalizeBookKey(opdsItem.title);
				if (dbMatches != null && !opdsTitle.isEmpty()) {
					matched = dbMatches.get(opdsTitle);
					if (matched != null && !matched.fileExists())
						matched = null;
				}
				if (matched == null) {
					matched = findDownloadedFileOnDisk(opdsItem);
				}
				if (matched != null) {
					opdsItem.localCopy = matched;
					anyUpdated = true;
				}
			}
			if (anyUpdated) {
				BackgroundThread.instance().postGUI(() -> {
					if (currentListAdapter != null)
						currentListAdapter.notifyDataSetChanged();
				});
			}
		}));
	}

	private void handleOPDSBookClick(final FileInfo item) {
		if (item == null)
			return;
		if (item.localCopy == null) {
			item.localCopy = findDownloadedFileOnDisk(item);
		}
		String prefFmt = mActivity.settings().getProperty(Settings.PROP_APP_OPDS_PREFERRED_FORMAT, "");
		String referer = currDirectory != null ? currDirectory.getOPDSUrl() : null;
		new OPDSBookInfoDialog(mActivity, item, referer, prefFmt, new OPDSBookInfoDialog.ActionListener() {
			@Override
			public void onOpenLocal(FileInfo localCopy) {
				mActivity.loadDocument(localCopy, true);
			}

			@Override
			public void onDownload(FileInfo opdsItem, OPDSUtil.LinkInfo chosenLink, boolean openAfterDownload) {
				downloadOPDSBook(opdsItem, chosenLink, openAfterDownload);
			}
		}).show();
	}

	private void downloadOPDSBook(final FileInfo item, final OPDSUtil.LinkInfo chosenLink, final boolean openAfterDownload) {
		if (item == null)
			return;
		String targetUrl = chosenLink != null && chosenLink.href != null ? chosenLink.href : item.getOPDSUrl();
		if (targetUrl == null || targetUrl.isEmpty())
			return;
		DocumentFormat chosenFmt = (chosenLink != null && chosenLink.type != null)
				? DocumentFormat.byMimeType(chosenLink.type)
				: item.format;
		final String username = item.getOPDSUsername();
		final String password = item.getOPDSPassword();
		final String referer = currDirectory != null ? currDirectory.getOPDSUrl() : null;
		try {
			final URL uri = new URL(targetUrl);
			final OPDSUtil.DownloadTask[] downloadTaskHolder = new OPDSUtil.DownloadTask[1];
			DownloadCallback callback = new DownloadCallback() {
				@Override
				public boolean onEntries(DocInfo doc, Collection<EntryInfo> entries) {
					return false;
				}

				@Override
				public boolean onFinish(DocInfo doc, Collection<EntryInfo> entries) {
					return false;
				}

				FileInfo downloadDir;
				@Override
				public File onDownloadStart(String type, String url) {
					downloadDir = Services.getScanner().getDownloadDirectory();
					String subdir;
					if (item.authors != null && !item.authors.isEmpty()) {
						subdir = Utils.transcribeFileName(item.authors);
						if (subdir.length() > MAX_SUBDIR_LEN)
							subdir = subdir.substring(0, MAX_SUBDIR_LEN);
					} else {
						subdir = "NoAuthor";
					}
					if (downloadDir == null)
						return null;
					File result = new File(downloadDir.getPathName(), subdir);
					result.mkdirs();
					downloadDir.findItemByPathName(result.getAbsolutePath());
					return result;
				}

				@Override
				public void onDownloadEnd(String type, String url, File file) {
					if (DeviceInfo.EINK_SONY) {
						SonyBookSelector selector = new SonyBookSelector(mActivity);
						selector.notifyScanner(file.getAbsolutePath());
					}
					mEngine.hideProgress();
					FileInfo fi = new FileInfo(file);
					FileInfo dir = mScanner.findParent(fi, downloadDir);
					if (dir == null)
						dir = downloadDir;
					mScanner.listDirectory(dir);
					FileInfo savedItem = dir.findItemByPathName(file.getAbsolutePath());
					FileInfo toUse = savedItem != null ? savedItem : fi;
					item.localCopy = toUse;
					if (currentListAdapter != null)
						currentListAdapter.notifyDataSetChanged();
					if (openAfterDownload) {
						mActivity.loadDocument(toUse, true);
					} else {
						mActivity.showToast(mActivity.getString(R.string.opds_download_complete_toast, toUse.getFileNameToDisplay()));
					}
				}

				@Override
				public void onDownloadProgress(String type, String url, int percent) {
					mEngine.showProgress(percent * 100, "Downloading", () -> {
						if (downloadTaskHolder[0] != null)
							downloadTaskHolder[0].cancel();
					});
				}

				@Override
				public void onError(String message) {
					mEngine.hideProgress();
					new android.app.AlertDialog.Builder(mActivity)
							.setTitle(R.string.opds_error_title)
							.setMessage(message)
							.setPositiveButton(R.string.opds_retry, (d, w) -> downloadOPDSBook(item, chosenLink, openAfterDownload))
							.setNegativeButton(R.string.dlg_button_cancel, null)
							.show();
				}
			};
			String fileMimeType = (chosenLink != null && chosenLink.type != null)
					? chosenLink.type
					: (chosenFmt != null ? chosenFmt.getMimeFormat() : null);
			String defFileName = Utils.transcribeFileName(item.title != null && !item.title.isEmpty() ? item.title : item.filename);
			if (chosenFmt != null && chosenFmt.getExtensions() != null && chosenFmt.getExtensions().length > 0)
				defFileName = defFileName + chosenFmt.getExtensions()[0];
			final OPDSUtil.DownloadTask downloadTask = OPDSUtil.create(mActivity, uri, defFileName, fileMimeType,
					referer, callback, username, password, false);
			downloadTaskHolder[0] = downloadTask;
			downloadTask.run();
		} catch (MalformedURLException e) {
			log.e("MalformedURLException: " + targetUrl);
			mActivity.showToast(R.string.opds_invalid_url);
		}
	}

	public void refreshCurrentOPDSDirectory() {
		if (currDirectory != null && currDirectory.isOPDSDir()) {
			currDirectory.clear();
			currDirectory.opdsNextPageUrl = null;
			mOpdsCoverGeneration.incrementAndGet();
			mRequestedOpdsCovers.clear();
			if (currentListAdapter != null)
				currentListAdapter.notifyDataSetChanged();
			loadOPDSDir(currDirectory, null, true, false, null);
		}
	}

	private void showOPDSDir( final FileInfo fileOrDir, final FileInfo itemToSelect ) {
		loadOPDSDir(fileOrDir, itemToSelect, false, false, null);
	}

	private void loadOPDSDir( final FileInfo fileOrDir, final FileInfo itemToSelect,
			final boolean bypassCache, final boolean appendNextPage, final String overrideUrl ) {
		loadOPDSDir(fileOrDir, itemToSelect, bypassCache, appendNextPage, overrideUrl, false, null, null);
	}

	private void prioritizeFallbackMatches(ArrayList<FileInfo> items, String originalQuery) {
		if (items == null || items.size() <= 1 || originalQuery == null)
			return;
		String[] tokens = originalQuery.trim().toLowerCase(Locale.ROOT).split("\\s+");
		if (tokens.length < 2)
			return;
		ArrayList<FileInfo> exact = new ArrayList<>();
		ArrayList<FileInfo> rest = new ArrayList<>();
		for (FileInfo item : items) {
			String haystack = ((item.title != null ? item.title : "") + " "
					+ (item.filename != null ? item.filename : "") + " "
					+ (item.authors != null ? item.authors : "")).toLowerCase(Locale.ROOT);
			boolean allMatch = true;
			for (String tok : tokens) {
				if (!tok.isEmpty() && !haystack.contains(tok)) {
					allMatch = false;
					break;
				}
			}
			if (allMatch)
				exact.add(item);
			else
				rest.add(item);
		}
		if (!exact.isEmpty() && !rest.isEmpty()) {
			items.clear();
			items.addAll(exact);
			items.addAll(rest);
		}
	}

	private void loadOPDSDir( final FileInfo fileOrDir, final FileInfo itemToSelect,
			final boolean bypassCache, final boolean appendNextPage, final String overrideUrl,
			final boolean fallbackAttempted, final String fallbackOriginalQuery, final String fallbackUsedTerm ) {
		if ( !bypassCache && !appendNextPage && (fileOrDir.fileCount()>0 || fileOrDir.dirCount()>0) ) {
			// already downloaded
			BackgroundThread.instance().executeGUI(() -> showDirectoryInternal(fileOrDir, itemToSelect));
			return;
		}
		
		final FileInfo prevDir = currDirectory;
		if (!appendNextPage && (currDirectory == null || (!currDirectory.isOPDSRoot() && !currDirectory.isOPDSBook() && !currDirectory.isOPDSDir()))) {
			// show empty directory before trying to download catalog
			showDirectoryInternal(fileOrDir, itemToSelect);
			// update last usage
			if (fileOrDir.getOPDSUrl() != null)
				mActivity.getDB().updateOPDSCatalogLastUsage(fileOrDir.getOPDSUrl());
			mActivity.refreshOPDSRootDirectory(false);
		}
		
		final String url = overrideUrl != null ? overrideUrl : fileOrDir.getOPDSUrl();
		final FileInfo myCurrDirectory = prevDir;
		final String authUser = fileOrDir.getOPDSUsername();
		final String authPass = fileOrDir.getOPDSPassword();
		if ( url!=null ) {
			try {
				final URL uri = new URL(url);
				final boolean[] mirrorRotated = { false };
				DownloadCallback callback = new DownloadCallback() {

					private boolean processNewEntries(DocInfo doc,
							Collection<EntryInfo> entries, boolean notifyNoEntries) {
						log.d("OPDS: processNewEntries: " + entries.size() + (notifyNoEntries ? " - done":" - to continue"));
						if (doc != null) {
							if (doc.searchLink != null && doc.searchLink.href != null) {
								fileOrDir.opdsSearchUrl = doc.searchLink.href;
								fileOrDir.opdsSearchIsDescriptor = false;
							} else if (doc.openSearchDescriptionLink != null && doc.openSearchDescriptionLink.href != null) {
								fileOrDir.opdsSearchUrl = doc.openSearchDescriptionLink.href;
								fileOrDir.opdsSearchIsDescriptor = true;
							}
						}
						if (myCurrDirectory != currDirectory && currDirectory != fileOrDir) {
							log.w("current directory has been changed: ignore downloaded items");
							return false;
						}
						ArrayList<FileInfo> items = new ArrayList<>();
						for ( EntryInfo entry : entries ) {
							if ( entry.hasAnyAcquisitionLink() ) {
								OPDSUtil.LinkInfo acquisition = entry.getBestAcquisitionLink();
								if (acquisition == null) {
									ArrayList<OPDSUtil.LinkInfo> allAcq = entry.getAllAcquisitionLinks();
									if (!allAcq.isEmpty())
										acquisition = allAcq.get(0);
								}
								if (acquisition != null) {
									FileInfo file = new FileInfo();
									file.isDirectory = false;
									file.pathname = FileInfo.OPDS_DIR_PREFIX + acquisition.href;
									file.filename = Utils.cleanupHtmlTags(entry.content);
									file.title = entry.title;
									file.format = DocumentFormat.byMimeType(acquisition.type);
									file.authors = entry.getAuthors();
									file.username = authUser;
									file.password = authPass;
									file.isListed = true;
									file.isScanned = true;
									file.parent = fileOrDir;
									file.tag = entry;
									items.add(file);
								}
							} else if ( entry.link != null && entry.link.type!=null && entry.link.type.startsWith("application/atom+xml") ) {
								FileInfo file = new FileInfo();
								file.isDirectory = true;
								file.pathname = FileInfo.OPDS_DIR_PREFIX + entry.link.href;
								file.title = Utils.cleanupHtmlTags(entry.content);
								file.filename = entry.title;
								file.username = authUser;
								file.password = authPass;
								file.isListed = true;
								file.isScanned = true;
								file.tag = entry;
								file.parent = fileOrDir;
								items.add(file);
							}
						}
						fileOrDir.removeOPDSLoadMoreItem();
						if ( items.size()>0 ) {
							if (fallbackOriginalQuery != null) {
								prioritizeFallbackMatches(items, fallbackOriginalQuery);
							}
							if (appendNextPage)
								fileOrDir.addItems(items);
							else
								fileOrDir.replaceItems(items);
							if (doc != null && doc.nextLink != null && doc.nextLink.isValid()
									&& (fileOrDir.fileCount() + fileOrDir.dirCount()) < OPDSUtil.MAX_OPDS_ITEMS) {
								fileOrDir.opdsNextPageUrl = doc.nextLink.href;
								FileInfo loadMore = new FileInfo();
								loadMore.isDirectory = false;
								loadMore.pathname = FileInfo.OPDS_LOAD_MORE_TAG + doc.nextLink.href;
								loadMore.filename = mActivity.getString(R.string.opds_load_more);
								loadMore.parent = fileOrDir;
								fileOrDir.addFile(loadMore);
							} else {
								fileOrDir.opdsNextPageUrl = null;
							}
							if (currDirectory == fileOrDir)
								currentListAdapter.notifyDataSetChanged();
							else
								showDirectoryInternal(fileOrDir, null);
							if (notifyNoEntries && fallbackOriginalQuery != null && fallbackUsedTerm != null) {
								mActivity.showToast(mActivity.getString(R.string.opds_search_fallback_notice,
										fallbackOriginalQuery, fallbackUsedTerm));
							}
							checkLocalCopiesForOPDSItems(items);
						} else {
							fileOrDir.opdsNextPageUrl = null;
							if (notifyNoEntries && !appendNextPage && !fallbackAttempted
									&& (url.contains("searchTerm=") || url.contains("q=") || url.contains("query=") || url.contains("searchType=authors"))) {
								String orig = OPDSUtil.extractSearchTermFromUrl(url);
								ArrayList<String> fallbacks = OPDSUtil.buildFallbackSearchTerms(orig);
								if (!fallbacks.isEmpty()) {
									String fbTerm = fallbacks.get(0);
									String fbUrl = OPDSUtil.replaceSearchTermInUrl(url, fbTerm);
									if (fbUrl != null) {
										loadOPDSDir(fileOrDir, itemToSelect, bypassCache, false, fbUrl, true, orig, fbTerm);
										return true;
									}
								}
							}
							if (currDirectory == fileOrDir)
								currentListAdapter.notifyDataSetChanged();
							if (notifyNoEntries)
								mActivity.showToast("No OPDS entries found");
						}
						return true;
					}
					
					@Override
					public boolean onEntries(DocInfo doc,
							Collection<EntryInfo> entries) {
						return processNewEntries(doc, entries, false);
					}

					@Override
					public boolean onFinish(DocInfo doc,
							Collection<EntryInfo> entries) {
						return processNewEntries(doc, entries, true);
					}

					@Override
					public void onError(String message) {
						if (!appendNextPage && !fallbackAttempted
								&& (url.contains("searchTerm=") || url.contains("q=") || url.contains("query=") || url.contains("searchType=authors"))) {
							String orig = OPDSUtil.extractSearchTermFromUrl(url);
							ArrayList<String> fallbacks = OPDSUtil.buildFallbackSearchTerms(orig);
							if (!fallbacks.isEmpty()) {
								String fbTerm = fallbacks.get(0);
								String fbUrl = OPDSUtil.replaceSearchTermInUrl(url, fbTerm);
								if (fbUrl != null) {
									loadOPDSDir(fileOrDir, itemToSelect, bypassCache, false, fbUrl, true, orig, fbTerm);
									return;
								}
							}
						}
						if (!mirrorRotated[0] && OPDSMirrorManager.isFlibustaMirrorUrl(url)) {
							mirrorRotated[0] = true;
							mEngine.showProgress(-1, mActivity.getString(R.string.opds_status_probing_mirrors));
							OPDSMirrorManager.probeMirrorsAsync(mActivity, url, new OPDSMirrorManager.ProbeCallback() {
								@Override
								public void onMirrorFound(String workingBaseUrl) {
									String rotatedUrl = OPDSMirrorManager.replaceMirrorBase(url, workingBaseUrl);
									if (overrideUrl == null) {
										fileOrDir.pathname = FileInfo.OPDS_DIR_PREFIX + rotatedUrl;
										if (fileOrDir.id != null && fileOrDir.id > 0) {
											mActivity.getDB().saveOPDSCatalog(fileOrDir.id, workingBaseUrl, fileOrDir.filename, fileOrDir.username, fileOrDir.password);
											mActivity.refreshOPDSRootDirectory(false);
										}
									}
									loadOPDSDir(fileOrDir, itemToSelect, bypassCache, appendNextPage, overrideUrl != null ? rotatedUrl : null);
								}

								@Override
								public void onNoMirrorFound() {
									mEngine.hideProgress();
									showOPDSErrorDialog(message, fileOrDir, itemToSelect, appendNextPage, overrideUrl);
								}
							});
							return;
						}
						mEngine.hideProgress();
						showOPDSErrorDialog(message, fileOrDir, itemToSelect, appendNextPage, overrideUrl);
					}

					@Override
					public File onDownloadStart(String type, String url) {
						return null;
					}

					@Override
					public void onDownloadEnd(String type, String url, File file) {
					}

					@Override
					public void onDownloadProgress(String type, String url, int percent) {
					}
					
				};
				String referer = myCurrDirectory != null ? myCurrDirectory.getOPDSUrl() : null;
				final OPDSUtil.DownloadTask downloadTask = OPDSUtil.create(mActivity, uri, fileOrDir.filename, "application/atom+xml",
						referer, callback, authUser, authPass, bypassCache);
				downloadTask.run();
			} catch (MalformedURLException e) {
				log.e("MalformedURLException: " + url);
				mActivity.showToast(R.string.opds_invalid_url);
			}
		}
	}

	private void showOPDSErrorDialog(String message, FileInfo fileOrDir, FileInfo itemToSelect,
			boolean appendNextPage, String overrideUrl) {
		new android.app.AlertDialog.Builder(mActivity)
				.setTitle(R.string.opds_error_title)
				.setMessage(message)
				.setPositiveButton(R.string.opds_retry, (dialog, which) ->
						loadOPDSDir(fileOrDir, itemToSelect, true, appendNextPage, overrideUrl))
				.setNegativeButton(R.string.dlg_button_cancel, null)
				.show();
	}
	
	private class ItemGroupsLoadingCallback implements CRDBService.ItemGroupsLoadingCallback {
		private final FileInfo baseDir;
		private final FileInfo itemToSelect;
		public ItemGroupsLoadingCallback(FileInfo baseDir, FileInfo itemToSelect) {
			this.baseDir = baseDir;
			this.itemToSelect = itemToSelect;
		}
		@Override
		public void onItemGroupsLoaded(FileInfo parent) {
			baseDir.setItems(parent);
			showDirectoryInternal(baseDir, itemToSelect);
		}
	};
	
	private class FileInfoLoadingCallback implements CRDBService.FileInfoLoadingCallback {
		private final FileInfo baseDir;
		private final FileInfo itemToSelect;
		public FileInfoLoadingCallback(FileInfo baseDir, FileInfo itemToSelect) {
			this.baseDir = baseDir;
			this.itemToSelect = itemToSelect;
		}
		@Override
		public void onFileInfoListLoaded(ArrayList<FileInfo> list) {
			baseDir.setItems(list);
			showDirectoryInternal(baseDir, itemToSelect);
		}
	};

	@Override
	public void onChange(FileInfo object, boolean filePropsOnly) {
		if (currDirectory == null)
			return;
		if (!currDirectory.pathNameEquals(object) && !currDirectory.hasItem(object))
			return;
		if (currDirectory != object) {
			if (currDirectory.pathNameEquals(object)) {
				currDirectory.setItems(object);
			} else if (currDirectory.hasItem(object)) {
				currDirectory.updateItem(object);
			}
		}
		// refresh
		if (filePropsOnly)
			currentListAdapter.notifyInvalidated();
		else
			showDirectoryInternal(currDirectory, null);
	}

	public void showDirectory(FileInfo fileOrDir, FileInfo itemToSelect)
	{
		BackgroundThread.ensureGUI();
		if (fileOrDir != null) {
			if (fileOrDir.isRootDir()) {
				mActivity.showRootWindow();
				return;
			}
			if (fileOrDir.isOnlineCatalogPluginDir()) {
				if (fileOrDir.getOnlineCatalogPluginPath() == null) {
					// root
					OnlineStoreWrapper plugin = OnlineStorePluginManager.getPlugin(mActivity, fileOrDir.getOnlineCatalogPluginPackage());
					if (plugin != null) {
						String login = plugin.getLogin();
						String password = plugin.getPassword();
						if (login != null && password != null) {
							final FileInfo dir = fileOrDir;
							// just do authentication in background
							plugin.authenticate(login, password, new AuthenticationCallback() {
								@Override
								public void onError(int errorCode, String errorMessage) {
									// ignore error 
								}
								@Override
								public void onSuccess() {
									// ignore result
								}
							});
							showOnlineStoreDirectory(dir);
							return;
						}
					}
				}
				showOnlineStoreDirectory(fileOrDir);
				return;
			}
			if (fileOrDir.isOPDSRoot()) {
				showOPDSRootDirectory();
				return;
			}
			if (fileOrDir.isOPDSDir()) {
				showOPDSDir(fileOrDir, itemToSelect);
				return;
			}
			if (fileOrDir.isSearchShortcut()) {
				showFindBookDialog();
				return;
			}
			if (fileOrDir.isBooksByGenreRoot()) {
				// Display genres list
				log.d("Show genres list");
				mActivity.getDB().loadGenresList(fileOrDir, !mHideEmptyGenres, new ItemGroupsLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByAuthorRoot()) {
				// refresh authors list
				log.d("Updating authors list");
				mActivity.getDB().loadAuthorsList(fileOrDir, new ItemGroupsLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksBySeriesRoot()) {
				// refresh authors list
				log.d("Updating series list");
				mActivity.getDB().loadSeriesList(fileOrDir, new ItemGroupsLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByRatingRoot()) {
				log.d("Updating rated books list");
				mActivity.getDB().loadBooksByRating(1, 10, new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByStateFinishedRoot()) {
				log.d("Updating books by state=finished");
				mActivity.getDB().loadBooksByState(FileInfo.STATE_FINISHED, new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByStateReadingRoot()) {
				log.d("Updating books by state=reading");
				mActivity.getDB().loadBooksByState(FileInfo.STATE_READING, new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByStateToReadRoot()) {
				log.d("Updating books by state=toRead");
				mActivity.getDB().loadBooksByState(FileInfo.STATE_TO_READ, new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByTitleRoot()) {
				// refresh authors list
				log.d("Updating title list");
				mActivity.getDB().loadTitleList(fileOrDir, new ItemGroupsLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByGenreDir()) {
				log.d("Updating genres book list");
				mActivity.getDB().loadGenresBooks(fileOrDir.getGenreCode(), !mHideEmptyGenres, new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksByAuthorDir()) {
				log.d("Updating author book list");
				mActivity.getDB().loadAuthorBooks(fileOrDir.getAuthorId(), new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
			if (fileOrDir.isBooksBySeriesDir()) {
				log.d("Updating series book list");
				mActivity.getDB().loadSeriesBooks(fileOrDir.getSeriesId(), new FileInfoLoadingCallback(fileOrDir, itemToSelect));
				return;
			}
		} else {
			// fileOrDir == null
			if (currDirectory != null)
				return; // just show current directory
			if (mScanner.getRoot() != null && mScanner.getRoot().dirCount() > 0) {
				if ( mScanner.getRoot().getDir(0).fileCount()>0 ) {
					fileOrDir = mScanner.getRoot().getDir(0);
					itemToSelect = mScanner.getRoot().getDir(0).getFile(0);
				} else {
					fileOrDir = mScanner.getRoot();
					itemToSelect = mScanner.getRoot().dirCount()>1 ? mScanner.getRoot().getDir(1) : null;
				}
			}
		}
		final FileInfo file = fileOrDir==null || fileOrDir.isDirectory ? itemToSelect : fileOrDir;
		final FileInfo dir = fileOrDir!=null && !fileOrDir.isDirectory ? mScanner.findParent(file, mScanner.getRoot()) : fileOrDir;
		if ( dir!=null ) {
			if (dir.isSpecialDir()) {
				showDirectoryInternal(dir, file);
			} else {
				// if previous scan is in progress, interrupt it
				if (!mScanControl.isStopped())
					mScanControl.stop();
				mScanControl = new Scanner.ScanControl();
				mScanner.scanDirectory(mActivity.getDB(), dir, () -> {
					if (dir.allowSorting())
						dir.sort(mSortOrder);
					showDirectoryInternal(dir, file);
					mActivity.setBrowserProgressStatus(true);
				}, (scanControl) -> {
					if (!scanControl.isStopped()) {
						if (dir.allowSorting())
							dir.sort(mSortOrder);
						showDirectoryInternal(dir, file);
					}
					mActivity.setBrowserProgressStatus(false);
				}, false, mScanControl);
			}
		} else
			showDirectoryInternal(null, file);
	}
	
	public void scanCurrentDirectoryRecursive() {
		if (currDirectory == null || currDirectory.isSpecialDir())
			return;
		log.i("scanCurrentDirectoryRecursive started");
		if (!mScanControl.isStopped())
			mScanControl.stop();
		mScanControl = new Scanner.ScanControl();
		final ProgressDialog dlg = ProgressDialog.show(mActivity,
				mActivity.getString(R.string.dlg_scan_title), 
				mActivity.getString(R.string.dlg_scan_message),
				true, true, dialog -> {
					log.i("scanCurrentDirectoryRecursive : stop handler");
					mScanControl.stop();
				});
		mScanner.scanDirectory(mActivity.getDB(), currDirectory, () -> {
			showDirectoryInternal(currDirectory, null);
		}, (scanControl) -> {
			log.i("scanCurrentDirectoryRecursive : finish handler");
			if (!scanControl.isStopped()) {
				if (currDirectory.allowSorting())
					currDirectory.sort(mSortOrder);
				showDirectoryInternal(currDirectory, null);
			}
			if (dlg.isShowing())
				dlg.dismiss();
		}, true, mScanControl);
	}


	public boolean isSimpleViewMode() {
		return isSimpleViewMode;
	}

	public void setSimpleViewMode( boolean isSimple ) {
		if ( isSimpleViewMode!=isSimple ) {
			isSimpleViewMode = isSimple;
			if (isSimple) {
				mSortOrder = FileInfo.SortOrder.FILENAME;
				mActivity.saveSetting(ReaderView.PROP_APP_BOOK_SORT_ORDER, mSortOrder.name());
			}
			if ( isShown() && currDirectory!=null ) {
				showDirectory(currDirectory, null);
			}
		}
	}
	private boolean isSimpleViewMode = true;

	private FileListAdapter currentListAdapter;
	
	private class FileListAdapter extends BaseListAdapter {
		public boolean areAllItemsEnabled() {
			return true;
		}

		public boolean isEnabled(int arg0) {
			return true;
		}

		public int getCount() {
			if (currDirectory == null)
				return 0;
			return currDirectory.fileCount() + currDirectory.dirCount();
		}

		public Object getItem(int position) {
			if (currDirectory == null)
				return null;
			if ( position<0 )
				return null;
			return currDirectory.getItem(position);
		}

		public long getItemId(int position) {
			if (currDirectory == null)
				return 0;
			return position;
		}

		public final int VIEW_TYPE_LEVEL_UP = 0;
		public final int VIEW_TYPE_DIRECTORY = 1;
		public final int VIEW_TYPE_FILE = 2;
		public final int VIEW_TYPE_FILE_SIMPLE = 3;
		public final int VIEW_TYPE_OPDS_BOOK = 4;
		public final int VIEW_TYPE_OPDS_LOAD_MORE = 5;
		public final int VIEW_TYPE_COUNT = 6;
		public int getItemViewType(int position) {
			if (currDirectory == null)
				return 0;
			if (position < 0)
				return Adapter.IGNORE_ITEM_VIEW_TYPE;
			if (position < currDirectory.dirCount())
				return VIEW_TYPE_DIRECTORY;
			position -= currDirectory.dirCount();
			if (position < currDirectory.fileCount()) {
				FileInfo fi = currDirectory.getFile(position);
				if (fi != null) {
					if (fi.isOPDSLoadMore())
						return VIEW_TYPE_OPDS_LOAD_MORE;
					if (fi.isOPDSBook())
						return VIEW_TYPE_OPDS_BOOK;
				}
				return isSimpleViewMode ? VIEW_TYPE_FILE_SIMPLE : VIEW_TYPE_FILE;
			}
			return Adapter.IGNORE_ITEM_VIEW_TYPE;
		}

		class ViewHolder {
			int viewType;
			ImageView image;
			TextView name;
			TextView author;
			TextView series;
			TextView filename;
			TextView field1;
			TextView field2;
			//TextView field3;
			ImageView infoButton;
			void setText( TextView view, String text )
			{
				if ( view==null )
					return;
				if ( text!=null && text.length()>0 ) {
					view.setText(text);
					view.setVisibility(ViewGroup.VISIBLE);
				} else {
					view.setText(null);
					view.setVisibility(ViewGroup.INVISIBLE);
				}
			}
			void setItem(FileInfo item, FileInfo parentItem)
			{
				if (viewType == VIEW_TYPE_OPDS_LOAD_MORE) {
					if (name != null)
						name.setText(item != null && item.filename != null ? item.filename : mActivity.getString(R.string.opds_load_more));
					return;
				}
				if ( item==null ) {
					image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_back_drawable, R.drawable.cr3_browser_back));
					String thisDir = "";
					if ( parentItem!=null ) {
						if ( parentItem.pathname.startsWith("@") )
							thisDir = "/" + parentItem.filename;
//						else if ( parentItem.isArchive )
//							thisDir = parentItem.arcname;
						else
							thisDir = parentItem.pathname;
						//parentDir = parentItem.path;
					}
					name.setText(thisDir);
					return;
				}
				if ( item.isDirectory ) {
					if (item.isBooksByGenreRoot() || item.isBooksByGenreDir())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_authors_drawable, R.drawable.cr3_browser_folder_authors));
					else if (item.isBooksByAuthorRoot())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_authors_drawable, R.drawable.cr3_browser_folder_authors));
					else if (item.isBooksBySeriesRoot())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_authors_drawable, R.drawable.cr3_browser_folder_authors));
					else if (item.isBooksByTitleRoot())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_authors_drawable, R.drawable.cr3_browser_folder_authors));
					else if (item.isBooksByRatingRoot() || item.isBooksByStateReadingRoot() || item.isBooksByStateToReadRoot() || item.isBooksByStateFinishedRoot())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_authors_drawable, R.drawable.cr3_browser_folder_authors));
					else if (item.isOPDSRoot() || item.isOPDSDir())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_opds_drawable, R.drawable.cr3_browser_folder_opds));
					else if (item.isOnlineCatalogPluginDir())
						image.setImageResource(R.drawable.plugins_logo_litres);
					else if (item.isSearchShortcut())
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_find_drawable, R.drawable.cr3_browser_find));
					else if ( item.isRecentDir() )
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_recent_drawable, R.drawable.cr3_browser_folder_recent));
					else if ( item.isArchive )
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_zip_drawable, R.drawable.cr3_browser_folder_zip));
					else
						image.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_browser_folder_drawable, R.drawable.cr3_browser_folder));

					String title = item.filename;
					
					if (item.isOnlineCatalogPluginDir())
						title = translateOnlineStorePluginItem(item);
					
					setText(name, title);

					if ( item.isBooksByGenreDir() ) {
						if (item.tag instanceof Integer) {
							int code = (Integer) item.tag;
							setText(field1, "books: " + (code & FileInfo.GENRE_DATA_BOOKCOUNT_MASK));
							if ((code & FileInfo.GENRE_DATA_INCCHILD_MASK) == FileInfo.GENRE_DATA_INCCHILD_MASK) {
								setText(field2, mActivity.getString(R.string.including_subgenres));
							} else {
								setText(field2, "");
							}
						} else {
							setText(field1, "");
							setText(field2, "");
						}
					} else if ( item.isBooksByAuthorDir() ) {
						int bookCount = 0;
						if (item.fileCount() > 0)
							bookCount = item.fileCount();
						else if (item.tag != null && item.tag instanceof Integer)
							bookCount = (Integer)item.tag;
						setText(field1, "books: " + String.valueOf(bookCount));
						setText(field2, "folders: 0");
					} else if ( item.isBooksBySeriesDir() ) {
						int bookCount = 0;
						if (item.fileCount() > 0)
							bookCount = item.fileCount();
						else if (item.tag != null && item.tag instanceof Integer)
							bookCount = (Integer)item.tag;
						setText(field1, "books: " + String.valueOf(bookCount));
						setText(field2, "folders: 0");
					} else  if (item.isOPDSDir()) {
						setText(field1, item.title);
						setText(field2, "");
					} else  if ( !item.isOPDSDir() && !item.isSearchShortcut() && ((!item.isOPDSRoot() && !item.isBooksByAuthorRoot() && !item.isBooksBySeriesRoot() && !item.isBooksByTitleRoot()) || item.dirCount()>0) && !item.isOnlineCatalogPluginDir()) {
						setText(field1, "books: " + String.valueOf(item.fileCount()));
						setText(field2, "folders: " + String.valueOf(item.dirCount()));
					} else {
						setText(field1, "");
						setText(field2, "");
					}
				} else {
					boolean isSimple = (viewType == VIEW_TYPE_FILE_SIMPLE);
					if ( image!=null ) {
						if ( isSimple ) {
							image.setImageResource(item.format.getIconResourceId());
						} else {
							if (coverPagesEnabled) {
								image.setImageDrawable(mCoverpageManager.getCoverpageDrawableFor(mActivity.getDB(), item));
								image.setMinimumHeight(coverPageHeight);
								image.setMinimumWidth(coverPageWidth);
								image.setMaxHeight(coverPageHeight);
								image.setMaxWidth(coverPageWidth);
								image.setTag(item);
							} else {
								image.setImageDrawable(null);
								image.setMinimumHeight(0);
								image.setMinimumWidth(0);
								image.setMaxHeight(0);
								image.setMaxWidth(0);
							}
						}
					}
					if ( isSimple && !item.isOPDSBook() ) {
						String fn = item.getFileNameToDisplay();
						setText( filename, fn );
					} else {
						if (item.isOPDSBook() && coverPagesEnabled) {
							OPDSUtil.EntryInfo entry = item.getOPDSEntryInfo();
							if (entry != null && entry.icon != null && item.pathname != null
									&& mRequestedOpdsCovers.add(item.pathname)) {
								final int gen = mOpdsCoverGeneration.get();
								final FileInfo coverFile = item;
								final String refererUrl = item.parent != null ? item.parent.getOPDSUrl() : null;
								OPDSUtil.fetchCoverAsync(mActivity, entry.icon, refererUrl,
										item.getOPDSUsername(), item.getOPDSPassword(),
										() -> mOpdsCoverGeneration.get() == gen,
										data -> setCoverpageData(coverFile, data));
							}
						}
						setText( author, Utils.formatAuthors(item.authors) );
						String seriesName = Utils.formatSeries(item.series, item.seriesNumber);
						String title = item.title;
						String filename1 = item.filename;
						String filename2 = item.isArchive && item.arcname != null /*&& !item.isDirectory */
								? new File(item.arcname).getName() : null;
								
						String onlineBookInfo = "";
						if (item.getOnlineStoreBookInfo() != null) {
							OnlineStoreBook book = item.getOnlineStoreBookInfo();
							onlineBookInfo = "";
							if (book.rating > 0)
								onlineBookInfo = onlineBookInfo + "rating:" + book.rating + "  ";
							if (book.price > 0)
								onlineBookInfo = onlineBookInfo + "price:" + book.price + "  ";
							
						}
						if ( title==null || title.length()==0 ) {
							title = filename1;
							if (seriesName==null)
								seriesName = filename2;
						} else if (seriesName==null) 
							seriesName = filename1;
						
						setText( name, title );
						setText( series, seriesName );

						String state = Utils.formatReadingState(mActivity, item);
						if (item.isOPDSBook()) {
							StringBuilder opdsMeta = new StringBuilder();
							if (item.localCopy != null) {
								Bookmark pos = mHistory.getLastPos(item.localCopy);
								int pct = pos != null ? pos.getPercent() / 100 : 0;
								if (pct > 0) {
									opdsMeta.append("✓ ").append(mActivity.getString(R.string.opds_local_badge_progress, pct));
								} else {
									opdsMeta.append("✓ ").append(mActivity.getString(R.string.opds_already_downloaded));
								}
							}
							if (item.format != null && item.format != DocumentFormat.NONE) {
								if (opdsMeta.length() > 0)
									opdsMeta.append("  •  ");
								opdsMeta.append(item.format.name());
							} else {
								OPDSUtil.EntryInfo entry = item.getOPDSEntryInfo();
								ArrayList<OPDSUtil.LinkInfo> allAcq = entry != null ? entry.getAllAcquisitionLinks() : null;
								if (allAcq != null && !allAcq.isEmpty()) {
									String lbl = OPDSUtil.formatLabelFromMimeType(allAcq.get(0).type);
									if (!lbl.isEmpty()) {
										if (opdsMeta.length() > 0)
											opdsMeta.append("  •  ");
										opdsMeta.append(mActivity.getString(R.string.opds_unsupported_badge, lbl));
									}
								}
							}
							setText(field1, opdsMeta.toString());
						} else {
							if (field1 != null)
								field1.setText(onlineBookInfo + "  " + state + " " + Utils.formatFileInfo(mActivity, item));
						}
						if (field2 != null)
							field2.setText(Utils.formatLastPosition(mActivity, mHistory.getLastPos(item)));
						if (infoButton != null)
							infoButton.setOnClickListener(v -> mActivity.editBookInfo(Services.getScanner().createRecentRoot(), item));
					} 
					
				}
			}
		}
		
		public View getView(int position, View convertView, ViewGroup parent) {
			if (currDirectory == null)
				return null;
			View view;
			ViewHolder holder;
			int vt = getItemViewType(position);
			if (convertView == null) {
				if ( vt==VIEW_TYPE_LEVEL_UP )
					view = mInflater.inflate(R.layout.browser_item_parent_dir, null);
				else if ( vt==VIEW_TYPE_OPDS_LOAD_MORE ) {
					view = mInflater.inflate(android.R.layout.simple_list_item_1, null);
					TextView tv = view.findViewById(android.R.id.text1);
					tv.setGravity(Gravity.CENTER);
					int pad = (int) (14 * mActivity.getResources().getDisplayMetrics().density);
					tv.setPadding(pad, pad, pad, pad);
				} else if ( vt==VIEW_TYPE_DIRECTORY )
					view = mInflater.inflate(R.layout.browser_item_folder, null);
				else if ( vt==VIEW_TYPE_FILE_SIMPLE )
					view = mInflater.inflate(R.layout.browser_item_book_simple, null);
				else if (vt == VIEW_TYPE_OPDS_BOOK)
					view = mInflater.inflate(R.layout.browser_item_opds_book, null);
				else
					view = mInflater.inflate(R.layout.browser_item_book, null);
				holder = new ViewHolder();
				holder.image = view.findViewById(R.id.book_icon);
				holder.name = vt == VIEW_TYPE_OPDS_LOAD_MORE ? view.findViewById(android.R.id.text1) : view.findViewById(R.id.book_name);
				holder.author = view.findViewById(R.id.book_author);
				holder.series = view.findViewById(R.id.book_series);
				holder.filename = view.findViewById(R.id.book_filename);
				holder.field1 = view.findViewById(R.id.browser_item_field1);
				holder.field2 = view.findViewById(R.id.browser_item_field2);
				//holder.field3 = (TextView)view.findViewById(R.id.browser_item_field3);
				holder.infoButton = view.findViewById(R.id.browser_item_button_info);
				view.setTag(holder);
			} else {
				view = convertView;
				holder = (ViewHolder)view.getTag();
			}
			holder.viewType = vt;
			FileInfo item = (FileInfo)getItem(position);
			FileInfo parentItem = null;//item!=null ? item.parent : null;
			if ( vt == VIEW_TYPE_LEVEL_UP ) {
				item = null;
				parentItem = currDirectory;
			}
			holder.setItem(item, parentItem);
//			if ( DeviceInfo.FORCE_HC_THEME ) {
//				view.setBackgroundColor(Color.WHITE);
//			}
			return view;
		}

		public int getViewTypeCount() {
			if (currDirectory == null)
				return 1;
			return VIEW_TYPE_COUNT;
		}

		public boolean hasStableIds() {
			return true;
		}

		public boolean isEmpty() {
			if (currDirectory == null)
				return true;
			return mScanner.mFileList.size()==0;
		}

	}
	
	private String translateOnlineStorePluginItem(FileInfo item) {
		String path = item.getOnlineCatalogPluginPath();
		int resourceId = 0;
		if ("genres".equals(path))
			resourceId = R.string.online_store_genres;
		else if ("authors".equals(path))
			resourceId = R.string.online_store_authors;
		else if ("my".equals(path))
			resourceId = R.string.online_store_my;
		else if ("popular".equals(path))
			resourceId = R.string.online_store_popular;
		else if ("new".equals(path))
			resourceId = R.string.online_store_new;
		if (resourceId != 0)
			return mActivity.getString(resourceId);
		return item.filename;
	}
	
	private void setCurrDirectory(FileInfo newCurrDirectory) {
		if (currDirectory != null && currDirectory != newCurrDirectory) {
			ArrayList<CoverpageManager.ImageItem> filesToUqueue = new ArrayList<CoverpageManager.ImageItem>();
			for (int i=0; i<currDirectory.fileCount(); i++)
				filesToUqueue.add(new CoverpageManager.ImageItem(currDirectory.getFile(i), -1, -1));
			mCoverpageManager.unqueue(filesToUqueue);
			mOpdsCoverGeneration.incrementAndGet();
			mRequestedOpdsCovers.clear();
		} else if (currDirectory == null && newCurrDirectory != null) {
			mOpdsCoverGeneration.incrementAndGet();
			mRequestedOpdsCovers.clear();
		}
		currDirectory = newCurrDirectory;
		boolean showOpdsActions = currDirectory != null && currDirectory.isOPDSDir();
		mActivity.updateBrowserOpdsActions(showOpdsActions, showOpdsActions);
	}
	
	private void showDirectoryInternal( final FileInfo dir, final FileInfo file )
	{
		BackgroundThread.ensureGUI();
		setCurrDirectory(dir);
		
		if (dir!=null && dir != currDirectory) {
			log.i("Showing directory " + dir + " " + Thread.currentThread().getName());
			if (dir.isRecentDir())
				mActivity.setLastLocation(dir.getPathName());
			else if (!dir.isSpecialDir())
				mActivity.setLastDirectory(dir.getPathName());
		}
		if ( !BackgroundThread.isGUIThread() )
			throw new IllegalStateException("showDirectoryInternal should be called from GUI thread!");
		int index = dir!=null ? dir.getItemIndex(file) : -1;

		String title = "";
		if (dir != null) {
			title = dir.filename;
			if (!dir.isSpecialDir())
				title = dir.getPathName();
			if (dir.isOnlineCatalogPluginDir())
				title = translateOnlineStorePluginItem(dir);
		}
		
		mActivity.setBrowserTitle(title);
		if (mListView.getAdapter() != currentListAdapter)
			mListView.setAdapter(currentListAdapter);
		currentListAdapter.notifyDataSetChanged();
		mListView.setSelection(index);
		mListView.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
		mListView.invalidate();
	}

	private class MyGestureListener extends SimpleOnGestureListener {

		@Override
		public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX,
				float velocityY) {
			if (e1 == null || e2 == null)
				return false;
			int thresholdDistance = mActivity.getPalmTipPixels() * 2;
			int thresholdVelocity = mActivity.getPalmTipPixels();
			int x1 = (int)e1.getX();
			int x2 = (int)e2.getX();
			int y1 = (int)e1.getY();
			int y2 = (int)e2.getY();
			int dist = x2 - x1;
			int adist = dist > 0 ? dist : -dist;
			int ydist = y2 - y1;
			int aydist = ydist > 0 ? ydist : -ydist;
			int vel = (int)velocityX;
			if (vel<0)
				vel = -vel;
			if (vel > thresholdVelocity && adist > thresholdDistance && adist > aydist * 2) {
				if (dist > 0) {
					log.d("LTR fling detected: moving to parent");
					showParentDirectory();
					return true;
				} else {
					log.d("RTL fling detected: show menu");
					mActivity.openOptionsMenu();
					return true;
				}
			}
			return false;
		}
		
	}
	
    private abstract class Task implements Engine.EngineTask {
    	
		public void done() {
			// override to do something useful
		}

		public void fail(Exception e) {
			// do nothing, just log exception
			// override to do custom action
			log.e("Task " + this.getClass().getSimpleName() + " is failed with exception " + e.getMessage(), e);
		}
    }

    public FileInfo getCurrentDir() {
    	return currDirectory;
    }

    private boolean coverPagesEnabled = true;
    private int coverPageHeight = 120;
    private int coverPageWidth = 90;
    private int coverPageSizeOption = 1; // 0==small, 2==BIG
    private int screenWidth = 480;
    private int screenHeight = 320;
    private void setCoverSizes(int screenWidth, int screenHeight) {
    	this.screenWidth = screenWidth;
    	this.screenHeight = screenHeight;
    	int minScreenSize = Math.min(screenWidth, screenHeight);
    	int minh = 80;
    	int maxh = minScreenSize / 3;
    	int avgh = (minh + maxh) / 2;  
    	int h = avgh; // medium
    	if (coverPageSizeOption == 2)
    		h = maxh; // big
    	else if (coverPageSizeOption == 0)
    		h = minh; // small
    	int w = h * 3 / 4;
    	if (coverPageHeight != h) {
	    	coverPageHeight = h;
	    	coverPageWidth = w;
	    	if (mCoverpageManager.setCoverpageSize(coverPageWidth, coverPageHeight))
	    		currentListAdapter.notifyDataSetChanged();
    	}
    }

    @Override
	protected void onSizeChanged(final int w, final int h, int oldw, int oldh) {
    	setCoverSizes(w, h);
	}
    
    public void setCoverPageSizeOption(int coverPageSizeOption) {
    	if (this.coverPageSizeOption == coverPageSizeOption)
    		return;
    	this.coverPageSizeOption = coverPageSizeOption;
    	setCoverSizes(screenWidth, screenHeight);
    }

    public void setCoverPageFontFace(String face) {
    	if (mCoverpageManager.setFontFace(face))
    		currentListAdapter.notifyDataSetChanged();
    }

	public void setCoverPagesEnabled(boolean coverPagesEnabled)
	{
		this.coverPagesEnabled = coverPagesEnabled;
		if ( !coverPagesEnabled ) {
			//mCoverpageManager.clear();
		}
		currentListAdapter.notifyDataSetChanged();
	}

	public void setCoverpageData(FileInfo fileInfo, byte[] data) {
		mCoverpageManager.setCoverpageData(mActivity.getDB(), fileInfo, data);
		currentListAdapter.notifyInvalidated();
	}
	
	protected void showOnlineCatalogBookDialog(final FileInfo book) {
		OnlineStoreWrapper plugin = getPlugin(book);
		if (plugin == null) {
			mActivity.showToast("cannot find plugin");
			return;
		}
		String bookId = book.getOnlineCatalogPluginId();
		progress.show();
		plugin.loadBookInfo(bookId, new BookInfoCallback() {
			@Override
			public void onError(int errorCode, String errorMessage) {
				progress.hide();
				mActivity.showToast("Error while loading book info");
			}
			
			@Override
			public void onBookInfoReady(OnlineStoreBookInfo bookInfo) {
				progress.hide();
				OnlineStoreBookInfoDialog dlg = new OnlineStoreBookInfoDialog(mActivity, bookInfo, book);
				dlg.show();
			}
		});
	}

	@Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
		mActivity.onUserActivity();
       if( this.mListView != null ) {
            if (this.mListView.onKeyDown(keyCode, event))
            	return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}

