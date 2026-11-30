/*
 * CoolReader for Android
 * Copyright (C) 2012-2015 Vadim Lopatin <coolreader.org@gmail.com>
 * Copyright (C) 2013 Alexey Kabelitskiy <akabelytskyi@hmstn.com>
 * Copyright (C) 2018-2021 Aleksey Chernov <valexlin@gmail.com>
 *
 * Modified 2024-11-25: Added onAttachedToWindow, cover listener re-registration
 *   in refreshRecentBooks, postInvalidate on attach.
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

import android.graphics.drawable.Drawable;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.coolreader.CoolReader;
import org.coolreader.R;
import org.coolreader.crengine.CoverpageManager.CoverpageReadyListener;
import org.coolreader.plugins.OnlineStorePluginManager;
import org.coolreader.plugins.OnlineStoreWrapper;
import org.coolreader.plugins.litres.LitresPlugin;

import java.util.ArrayList;
import java.util.List;

public class CRRootView extends ViewGroup implements CoverpageReadyListener {

	public static final Logger log = L.create("cr");

	private final CoolReader mActivity;
	private ViewGroup mView;
	private LinearLayout mRecentBooksScroll;
	private LinearLayout mFilesystemScroll;
	private LinearLayout mLibraryScroll;
	private LinearLayout mOnlineCatalogsScroll;
	private CoverpageManager mCoverpageManager;
	private int coverWidth;
	private int coverHeight;
	private BookInfo currentBook;
	private CoverpageReadyListener coverpageListener;
	public CRRootView(CoolReader activity) {
		super(activity);
		this.mActivity = activity;
		this.setLayoutParams(new LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.FILL_PARENT));
		this.mCoverpageManager = Services.getCoverpageManager();
		if (this.mCoverpageManager != null)
			this.mCoverpageManager.addCoverpageReadyListener(this);


		int screenHeight = mActivity.getWindowManager().getDefaultDisplay().getHeight();
		int screenWidth = mActivity.getWindowManager().getDefaultDisplay().getWidth();
		int h = screenHeight / 4;
		int w = screenWidth / 4;
		if (h > w)
			h = w;
    	w = h * 3 / 4;
    	coverWidth = w;
    	coverHeight = h;
    	setFocusable(true);
    	setFocusableInTouchMode(true);
		createViews();
		
	}
	
	
	
	private long menuDownTs = 0;
	private long backDownTs = 0;

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
			//L.v("CRRootView.onKeyDown(" + keyCode + ")");
			if (event.getRepeatCount() == 0)
				menuDownTs = Utils.timeStamp();
			return true;
		}
		if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
			//L.v("CRRootView.onKeyDown(" + keyCode + ")");
			if (event.getRepeatCount() == 0)
				backDownTs = Utils.timeStamp();
			return true;
		}
		return super.onKeyDown(keyCode, event);
	}

	@Override
	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (event.getKeyCode() == KeyEvent.KEYCODE_MENU) {
			long duration = Utils.timeInterval(menuDownTs);
			L.v("CRRootView.onKeyUp(" + keyCode + ") duration = " + duration);
			if (duration > 700 && duration < 10000)
				mActivity.showBrowserOptionsDialog();
			else
				showMenu();
			return true;
		}
		if (event.getKeyCode() == KeyEvent.KEYCODE_BACK) {
			long duration = Utils.timeInterval(backDownTs);
			L.v("CRRootView.onKeyUp(" + keyCode + ") duration = " + duration);
			if (duration > 700 && duration < 10000 || !mActivity.isBookOpened()) {
				mActivity.finish();
				return true;
			} else {
				mActivity.showReader();
				return true;
			}
		}
		return super.onKeyUp(keyCode, event);
	}



	private InterfaceTheme lastTheme;
	public void onThemeChange(InterfaceTheme theme) {
		if (lastTheme != theme) {
			lastTheme = theme;
			createViews();
		} else {
			applyRootBackground();
		}
	}

	private void applyRootIconFilter(ImageView icon) {
		if (icon == null)
			return;
		android.graphics.ColorMatrixColorFilter filter = ThemeBackgroundHelper.getRootIconColorFilter(mActivity);
		if (filter != null) {
			icon.setColorFilter(filter);
		} else {
			icon.clearColorFilter();
		}
	}

	private int lastPrimaryColor = 0;
	private int lastSecondaryColor = 0;

	public void applyRootBackground() {
		if (mView == null)
			return;
		int primaryColor = ThemeBackgroundHelper.getPrimaryTextColor(mActivity);
		int secondaryColor = ThemeBackgroundHelper.getSecondaryTextColor(mActivity);
		if (primaryColor == 0 && secondaryColor == 0 && (lastPrimaryColor != 0 || lastSecondaryColor != 0)) {
			lastPrimaryColor = 0;
			lastSecondaryColor = 0;
			createViews();
			return;
		}
		Drawable customBg = ThemeBackgroundHelper.getCustomBackgroundDrawable(mActivity);
		if (customBg != null) {
			mView.setBackgroundDrawable(customBg);
		} else {
			mView.setBackgroundDrawable(null);
		}
		lastPrimaryColor = primaryColor;
		lastSecondaryColor = secondaryColor;
		if (primaryColor != 0 || secondaryColor != 0) {
			ThemeBackgroundHelper.applyAdaptiveTextColor(mView, primaryColor, secondaryColor);
		}
		InterfaceTheme curTheme = mActivity.getCurrentTheme();
		int iconColor = primaryColor != 0 ? primaryColor
				: ((curTheme == InterfaceTheme.DARK || curTheme == InterfaceTheme.BLACK || curTheme == InterfaceTheme.GRAY1)
					? 0xFFFFFFFF : 0xFF1A1A1A);
		ImageButton btnTheme = mView.findViewById(R.id.btn_theme);
		if (btnTheme != null) {
			btnTheme.setColorFilter(iconColor, android.graphics.PorterDuff.Mode.SRC_IN);
		}
		ImageButton btnMenu = mView.findViewById(R.id.btn_menu);
		if (btnMenu != null) {
			btnMenu.setColorFilter(iconColor, android.graphics.PorterDuff.Mode.SRC_IN);
		}
		ImageButton btnCalendar = mView.findViewById(R.id.btn_calendar);
		if (btnCalendar != null) {
			btnCalendar.setColorFilter(iconColor, android.graphics.PorterDuff.Mode.SRC_IN);
		}
		updateDelimiterTheme(R.id.delimiter1);
		updateDelimiterTheme(R.id.delimiter2);
		updateDelimiterTheme(R.id.delimiter3);
		updateDelimiterTheme(R.id.delimiter4);
		updateDelimiterTheme(R.id.delimiter5);
	}
	
	private final FileInfoChangeListener mFoldersListener = (object, onlyProperties) ->
			BackgroundThread.instance().postGUI(this::refreshFileSystemFolders);

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		if (this.mCoverpageManager != null)
			this.mCoverpageManager.addCoverpageReadyListener(this);
	}

	@Override
	protected void onDetachedFromWindow() {
		if (this.mCoverpageManager != null)
			this.mCoverpageManager.removeCoverpageReadyListener(this);
		if (!Services.isStopped() && Services.getFileSystemFolders() != null)
			Services.getFileSystemFolders().removeListener(mFoldersListener);
		super.onDetachedFromWindow();
	}

	public void onClose() {
		if (this.mCoverpageManager != null)
			this.mCoverpageManager.removeCoverpageReadyListener(this);
		if (!Services.isStopped() && Services.getFileSystemFolders() != null)
			Services.getFileSystemFolders().removeListener(mFoldersListener);
		coverpageListener = null;
	}

	private void setBookInfoItem(ViewGroup baseView, int viewId, String value) {
		TextView view = (TextView)baseView.findViewById(viewId);
		if (view != null) {
			if (value != null && value.length() > 0) {
				view.setText(value);
			} else {
				view.setText("");
			}
		}
	}
	
	private void updateCurrentBook(BookInfo book) {
    	currentBook = book;
    	
    	// set current book cover page
		ImageView cover = (ImageView)mView.findViewById(R.id.book_cover);
		if (currentBook != null) {
			FileInfo item = currentBook.getFileInfo();
			if (mCoverpageManager != null) {
				cover.setImageDrawable(mCoverpageManager.getCoverpageDrawableFor(mActivity.getDB(), item, coverWidth, coverHeight));
			}
			cover.setMinimumHeight(coverHeight);
			cover.setMinimumWidth(coverWidth);
			cover.setMaxHeight(coverHeight);
			cover.setMaxWidth(coverWidth);
			cover.setTag(new CoverpageManager.ImageItem(item, coverWidth, coverHeight));

			setBookInfoItem(mView, R.id.lbl_book_author, Utils.formatAuthors(item.authors));
			setBookInfoItem(mView, R.id.lbl_book_title, currentBook.getFileInfo().title);
			setBookInfoItem(mView, R.id.lbl_book_series, Utils.formatSeries(item.series, item.seriesNumber));
			String state = Utils.formatReadingState(mActivity, item);
			state = state + " " + Utils.formatFileInfo(mActivity, item) + " ";
			if (Services.getHistory() != null)
				state = state + " " + Utils.formatLastPosition(mActivity, Services.getHistory().getLastPos(item));
			setBookInfoItem(mView, R.id.lbl_book_info, state);
		} else {
			log.w("No current book in history");
			cover.setImageDrawable(null);
			cover.setMinimumHeight(0);
			cover.setMinimumWidth(0);
			cover.setMaxHeight(0);
			cover.setMaxWidth(0);

			setBookInfoItem(mView, R.id.lbl_book_author, "");
			setBookInfoItem(mView, R.id.lbl_book_title, "No last book"); // TODO: i18n
			setBookInfoItem(mView, R.id.lbl_book_series, "");
			setBookInfoItem(mView, R.id.lbl_book_info, "");
		}
	}	
	
	private final static int MAX_RECENT_BOOKS = 12;
	private void updateRecentBooks(ArrayList<BookInfo> books) {
		if (books == null)
			return;
		ArrayList<FileInfo> files = new ArrayList<>();
		for (int i = 1; i <= MAX_RECENT_BOOKS && i < books.size(); i++)
			files.add(books.get(i).getFileInfo());
		if (books.size() > MAX_RECENT_BOOKS && Services.getScanner() != null)
			files.add(Services.getScanner().createRecentRoot());
		LayoutInflater inflater = LayoutInflater.from(mActivity);
		mRecentBooksScroll.removeAllViews();
		for (final FileInfo item : files) {
			final View view = inflater.inflate(R.layout.root_item_recent_book, null);
			ImageView cover = view.findViewById(R.id.book_cover);
			TextView label = view.findViewById(R.id.book_name);
			cover.setMinimumHeight(coverHeight);
			cover.setMaxHeight(coverHeight);
			cover.setMaxWidth(coverWidth);
			if (item.isRecentDir()) {
				cover.setImageResource(Utils.resolveResourceIdByAttr(mActivity, R.attr.cr3_button_next_drawable, R.drawable.cr3_button_next));
				if (label != null) {
					label.setText("More...");
				}
				view.setOnClickListener(v -> mActivity.showRecentBooks());
			} else {
				cover.setMinimumWidth(coverWidth);
				cover.setTag(new CoverpageManager.ImageItem(item, coverWidth, coverHeight));
				cover.setImageDrawable(mCoverpageManager.getCoverpageDrawableFor(mActivity.getDB(), item, coverWidth, coverHeight));
				if (label != null) {
					String title = item.title;
					String authors = Utils.formatAuthors(item.authors);
					String s = item.getFileNameToDisplay();
					if (!Utils.empty(title) && !Utils.empty(authors))
						s = title + " - " + authors;
					else if (!Utils.empty(title))
						s = title;
					else if (!Utils.empty(authors))
						s = authors;
					label.setText(s != null ? s : "");
					label.setMaxWidth(coverWidth);
				}
				view.setOnClickListener(v -> mActivity.loadDocument(item, true));
				view.setOnLongClickListener(v -> {
					mActivity.editBookInfo(Services.getScanner().createRecentRoot(), item);
					return true;
				});
			}
			mRecentBooksScroll.addView(view);
		}
		if (lastPrimaryColor != 0 || lastSecondaryColor != 0)
			ThemeBackgroundHelper.applyAdaptiveTextColor(mRecentBooksScroll, lastPrimaryColor, lastSecondaryColor);
		mRecentBooksScroll.invalidate();
	}

	public void refreshRecentBooks() {
		BackgroundThread.instance().postGUI(() -> mActivity.waitForCRDBService(() -> {
			if (!Services.isStopped() && Services.getHistory() != null && mActivity.getDB() != null)
				Services.getHistory().getOrLoadRecentBooks(mActivity.getDB(), bookList -> {
					updateCurrentBook(bookList != null && bookList.size() > 0 ? bookList.get(0) : null);
					updateRecentBooks(bookList);
				});
		}));
	}

	public void refreshOnlineCatalogs() {
		mActivity.waitForCRDBService(() -> {
			if (!Services.isStopped() && mActivity.getDB() != null) {
				OPDSMirrorManager.ensureLocalPresets(mActivity, mActivity.getDB(), () -> {
					if (!Services.isStopped() && mActivity.getDB() != null)
						mActivity.getDB().loadOPDSCatalogs(this::updateOnlineCatalogs);
				});
			}
		});
	}

    public void refreshFileSystemFolders() {
        if (Services.isStopped())
            return;
        ArrayList<FileInfo> folders = Services.getFileSystemFolders().getFileSystemFolders();
        updateFilesystems(folders);
    }

	ArrayList<FileInfo> lastCatalogs = new ArrayList<>();
	private void updateOnlineCatalogs(ArrayList<FileInfo> catalogs) {
		if (Services.isStopped() || Services.getScanner() == null)
			return;
		String lang = mActivity.getCurrentLanguage();
		boolean defEnableLitres = lang.toLowerCase().startsWith("ru") && !DeviceInfo.POCKETBOOK;
		boolean enableLitres = mActivity.settings().getBool(Settings.PROP_APP_PLUGIN_ENABLED + "." + OnlineStorePluginManager.PLUGIN_PKG_LITRES, defEnableLitres);
		if (enableLitres)
			catalogs.add(0, Scanner.createOnlineLibraryPluginItem(OnlineStorePluginManager.PLUGIN_PKG_LITRES, "LitRes"));
		FileInfo opdsRoot = Services.getScanner().getOPDSRoot();
		if (opdsRoot.dirCount() == 0)
			opdsRoot.addItems(catalogs);
		catalogs.add(0, opdsRoot);
		
//		if (lastCatalogs.equals(catalogs)) {
//			return; // not changed
//		}
		lastCatalogs = catalogs;
		
		LayoutInflater inflater = LayoutInflater.from(mActivity);
		mOnlineCatalogsScroll.removeAllViews();
		for (final FileInfo item : catalogs) {
			final View view = inflater.inflate(R.layout.root_item_online_catalog, null);
			ImageView icon = view.findViewById(R.id.item_icon);
			TextView label = view.findViewById(R.id.item_name);
			if (item.isOPDSRoot()) {
				icon.setImageResource(R.drawable.ic_opds_add_modern);
				label.setText("Add");
				view.setOnClickListener(v -> mActivity.editOPDSCatalog(null));
			} else if (item.isOnlineCatalogPluginDir()) {
				icon.setImageResource(R.drawable.plugins_logo_litres);
				label.setText(item.filename);
				view.setOnLongClickListener(v -> {
					OnlineStoreWrapper plugin = OnlineStorePluginManager.getPlugin(mActivity, FileInfo.ONLINE_CATALOG_PLUGIN_PREFIX + LitresPlugin.PACKAGE_NAME);
					if (plugin != null) {
						OnlineStoreLoginDialog dlg = new OnlineStoreLoginDialog(mActivity, plugin, () -> mActivity.showBrowser(FileInfo.ONLINE_CATALOG_PLUGIN_PREFIX + LitresPlugin.PACKAGE_NAME));
						dlg.show();
					}
					return true;
				});
				view.setOnClickListener(v -> {
					mActivity.showBrowser(FileInfo.ONLINE_CATALOG_PLUGIN_PREFIX + LitresPlugin.PACKAGE_NAME);
//						LitresConnection.instance().loadGenres(new ResultHandler() {
//							@Override
//							public void onResponse(LitresResponse response) {
//								if (response instanceof LitresConnection.LitresGenre) {
//									LitresConnection.LitresGenre result = (LitresConnection.LitresGenre)response;
//									log.d("genres found: " + result.getChildCount() + " on top level");
//								}
//							}
//						});
//						LitresConnection.instance().authorize("login", "password", new ResultHandler() {
//							@Override
//							public void onResponse(LitresResponse response) {
//								if (response instanceof LitresConnection.LitresAuthInfo) {
//									LitresConnection.LitresAuthInfo result = (LitresConnection.LitresAuthInfo)response;
//									log.d("authorization successful: " + result);
//								} else {
//									log.d("authorization failed");
//								}
//							}
//						});
//						LitresConnection.instance().loadAuthorsByLastName("л", new ResultHandler() {
//							@Override
//							public void onResponse(LitresResponse response) {
//								if (response instanceof LitresConnection.LitresAuthors) {
//									LitresConnection.LitresAuthors result = (LitresConnection.LitresAuthors)response;
//									log.d("authors found: " + result.size());
//									for (int i=0; i<result.size() && i<10; i++) {
//										log.d(result.get(i).toString());
//									}
//								}
//							}
//						});
//						mActivity.showToast("TODO");
				});
			} else {
				if (icon != null) {
					icon.setImageResource(R.drawable.ic_opds_globe_modern);
				}
				if (label != null) {
					label.setText(item.getFileNameToDisplay());
					label.setMaxWidth(coverWidth * 3 / 2);
				}
				view.setOnClickListener(v -> mActivity.showCatalog(item));
				view.setOnLongClickListener(v -> {
					mActivity.editOPDSCatalog(item);
					return true;
				});
			}
			applyRootIconFilter(icon);
			mOnlineCatalogsScroll.addView(view);
		}
		if (lastPrimaryColor != 0 || lastSecondaryColor != 0)
			ThemeBackgroundHelper.applyAdaptiveTextColor(mOnlineCatalogsScroll, lastPrimaryColor, lastSecondaryColor);
		mOnlineCatalogsScroll.invalidate();
	}

	private void updateFilesystems(List<FileInfo> dirs) {
		LayoutInflater inflater = LayoutInflater.from(mActivity);
		mFilesystemScroll.removeAllViews();
        int idx = 0;
        for (final FileInfo item : dirs) {
            if (item == null)
                continue;
            final View view = inflater.inflate(R.layout.root_item_dir, null);
            ImageView icon = view.findViewById(R.id.item_icon);
            TextView label = view.findViewById(R.id.item_name);
            if (item.getType() == FileInfo.TYPE_DOWNLOAD_DIR)
                icon.setImageResource(R.drawable.ic_fs_books_modern);
            else if (item.getType() == FileInfo.TYPE_FS_ROOT)
                icon.setImageResource(R.drawable.ic_fs_storage_modern);
            else
                icon.setImageResource(R.drawable.ic_fs_folder_modern);
            applyRootIconFilter(icon);
            if (item.title != null)
            	label.setText(item.title); //  filename
            else if (item.getType() == FileInfo.TYPE_FS_ROOT || item.getType() == FileInfo.TYPE_DOWNLOAD_DIR)
            	label.setText(item.filename); //  filename
            else
            	label.setText(item.pathname); //  filename
            label.setMaxWidth(coverWidth * 25 / 10);
            view.setOnClickListener(v -> mActivity.showDirectory(item));
            view.setOnLongClickListener(view1 -> {
				registerFoldersContextMenu(item);
				return false;
			});
            mFilesystemScroll.addView(view);
            ++idx;
        }
		if (lastPrimaryColor != 0 || lastSecondaryColor != 0)
			ThemeBackgroundHelper.applyAdaptiveTextColor(mFilesystemScroll, lastPrimaryColor, lastSecondaryColor);
		mFilesystemScroll.invalidate();
	}

    private void registerFoldersContextMenu(final FileInfo folder) {
        mActivity.registerForContextMenu(mFilesystemScroll);
        mFilesystemScroll.setOnCreateContextMenuListener((contextMenu, view, contextMenuInfo) -> {
			MenuInflater inflater = mActivity.getMenuInflater();
			inflater.inflate(R.menu.cr3_favorite_folder_context_menu,contextMenu);
			boolean isFavorite = folder.getType() == FileInfo.TYPE_NOT_SET;
			final FileSystemFolders service = Services.getFileSystemFolders();
			for(int idx = 0 ; idx< contextMenu.size(); ++idx){
				MenuItem item = contextMenu.getItem(idx);
				boolean enabled = isFavorite;
				if(item.getItemId() == R.id.folder_left) {
					enabled = enabled && service.canMove(folder, true);
					if(enabled)
						item.setOnMenuItemClickListener(menuItem -> {
							service.moveFavoriteFolder(mActivity.getDB(), folder, true);
							return true;
						});
				} else if(item.getItemId() == R.id.folder_right) {
					enabled = enabled && service.canMove(folder, false);
					if(enabled)
						item.setOnMenuItemClickListener(menuItem -> {
							service.moveFavoriteFolder(mActivity.getDB(), folder, false);
							return true;
						});
				} else if(item.getItemId() == R.id.folder_remove) {
					if(enabled)
						item.setOnMenuItemClickListener(menuItem -> {
							service.removeFavoriteFolder(mActivity.getDB(), folder);
							return true;
						});
				}
				item.setEnabled(enabled);
			}
		});
    }

    private void updateLibraryItems(ArrayList<FileInfo> dirs) {
		LayoutInflater inflater = LayoutInflater.from(mActivity);
		mLibraryScroll.removeAllViews();
		for (final FileInfo item : dirs) {
			final View view = inflater.inflate(R.layout.root_item_library, null);
			ImageView image = view.findViewById(R.id.item_icon);
			TextView label = view.findViewById(R.id.item_name);
			if (item.isSearchShortcut())
				image.setImageResource(R.drawable.ic_lib_search);
			else if (item.isBooksByGenreRoot())
				image.setImageResource(R.drawable.ic_lib_genres);
			else if (item.isBooksByAuthorRoot())
				image.setImageResource(R.drawable.ic_lib_authors);
			else if (item.isBooksByTitleRoot())
				image.setImageResource(R.drawable.ic_lib_titles);
			else if (item.isBooksBySeriesRoot())
				image.setImageResource(R.drawable.ic_lib_series);
			else if (item.isBooksByRatingRoot())
				image.setImageResource(R.drawable.ic_lib_rating);
			else if (item.isBooksByStateToReadRoot())
				image.setImageResource(R.drawable.ic_lib_to_read);
			else if (item.isBooksByStateReadingRoot())
				image.setImageResource(R.drawable.ic_lib_reading);
			else if (item.isBooksByStateFinishedRoot())
				image.setImageResource(R.drawable.ic_lib_finished);
			applyRootIconFilter(image);
			if (label != null) {
				label.setText(item.filename);
				label.setMinWidth(coverWidth);
				label.setMaxWidth(coverWidth * 2);
			}
			view.setOnClickListener(v -> mActivity.showDirectory(item));
			mLibraryScroll.addView(view);
		}
		if (lastPrimaryColor != 0 || lastSecondaryColor != 0)
			ThemeBackgroundHelper.applyAdaptiveTextColor(mLibraryScroll, lastPrimaryColor, lastSecondaryColor);
		mLibraryScroll.invalidate();
	}

//	private HorizontalListView createHScroll(int layoutId, OnLongClickListener longClickListener) {
//		LinearLayout layout = (LinearLayout)mView.findViewById(layoutId);
//		layout.removeAllViews();
//		HorizontalListView view = new HorizontalListView(mActivity, null);
//		view.setLayoutParams(new LayoutParams(LayoutParams.FILL_PARENT, LayoutParams.WRAP_CONTENT));
////		view.setFadingEdgeLength(10);
////		view.setHorizontalFadingEdgeEnabled(true);
//		layout.addView(view);
//		if (longClickListener != null)
//			layout.setOnLongClickListener(longClickListener); 
//		return view;
//	}
	
	private void updateDelimiterTheme(int viewId) {
		View view = mView.findViewById(viewId);
		if (view == null)
			return;
		int customColor = ThemeBackgroundHelper.getCustomDividerColor(mActivity);
		if (customColor != 0) {
			int dp = ThemeBackgroundHelper.getCustomDividerHeightDp(mActivity);
			int h = Math.max(1, Math.round(dp * getResources().getDisplayMetrics().density));
			view.setBackgroundColor(customColor);
			view.setMinimumHeight(h);
			view.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, h));
		} else {
			InterfaceTheme theme = mActivity.getCurrentTheme();
			view.setBackgroundResource(theme.getRootDelimiterResourceId());
			view.setMinimumHeight(theme.getRootDelimiterHeight());
			view.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, theme.getRootDelimiterHeight()));
		}
	}
	
	private void createViews() {
		LayoutInflater inflater = LayoutInflater.from(mActivity);
		View view = inflater.inflate(R.layout.root_window, null);
		mView = (ViewGroup)view;
		
		updateDelimiterTheme(R.id.delimiter1);
		updateDelimiterTheme(R.id.delimiter2);
		updateDelimiterTheme(R.id.delimiter3);
		updateDelimiterTheme(R.id.delimiter4);
		updateDelimiterTheme(R.id.delimiter5);
		
		mRecentBooksScroll = mView.findViewById(R.id.scroll_recent_books);
		
		mFilesystemScroll = mView.findViewById(R.id.scroll_filesystem);

		mLibraryScroll = mView.findViewById(R.id.scroll_library);
		
		mOnlineCatalogsScroll = mView.findViewById(R.id.scroll_online_catalogs);

		updateCurrentBook(Services.getHistory().getLastBook());
		
//		((ImageButton)mView.findViewById(R.id.btn_recent_books)).setOnClickListener(new OnClickListener() {
//			@Override
//			public void onClick(View v) {
//				Activities.showRecentBooks();
//			}
//		});
//
//		((ImageButton)mView.findViewById(R.id.btn_online_catalogs)).setOnClickListener(new OnClickListener() {
//			@Override
//			public void onClick(View v) {
//				Activities.showOnlineCatalogs();
//			}
//		});
		
//		((ImageButton)mView.findViewById(R.id.btn_settings)).setOnClickListener(new OnClickListener() {
//			@Override
//			public void onClick(View v) {
//				showSettings();
//			}
//		});

		View btnTheme = mView.findViewById(R.id.btn_theme);
		if (btnTheme != null) {
			btnTheme.setOnClickListener(v -> new RootThemeDialog(mActivity, this).show());
		}

		((ImageButton)mView.findViewById(R.id.btn_menu)).setOnClickListener(v -> showMenu());

		View btnCalendar = mView.findViewById(R.id.btn_calendar);
		if (btnCalendar != null) {
			btnCalendar.setOnClickListener(v -> mActivity.showReadingCalendarDialog());
		}

		mView.findViewById(R.id.current_book).setOnClickListener(v -> {
			if (currentBook != null) {
				mActivity.loadDocument(currentBook.getFileInfo(), true);
			}

		});
		mView.findViewById(R.id.current_book).setOnLongClickListener(v -> {
			if (currentBook != null)
				mActivity.editBookInfo(Services.getScanner().createRecentRoot(), currentBook.getFileInfo());
			return true;
		});

		refreshRecentBooks();

		// Must be initialized FileSystemFolders.favoriteFolders firstly to exclude NullPointerException.
		mActivity.waitForCRDBService(() -> {
			if (!Services.isStopped())
				Services.getFileSystemFolders().loadFavoriteFolders(mActivity.getDB());
		});

        if (Services.getFileSystemFolders() != null) {
            Services.getFileSystemFolders().removeListener(mFoldersListener);
            Services.getFileSystemFolders().addListener(mFoldersListener);
        }

		BackgroundThread.instance().postGUI(this::refreshFileSystemFolders);

		BackgroundThread.instance().postGUI(this::refreshOnlineCatalogs);

		BackgroundThread.instance().postGUI(() -> {
			if (!Services.isStopped() && Services.getScanner() != null)
				updateLibraryItems(Services.getScanner().getLibraryItems());
		});

		removeAllViews();
		addView(mView);
		applyRootBackground();
		//setFocusable(false);
		//setFocusableInTouchMode(false);
//		requestFocus();
//		setOnTouchListener(new OnTouchListener() {
//			@Override
//			public boolean onTouch(View v, MotionEvent event) {
//				return true;
//			}
//		});
	}

	// called after user grant permissions for external storage
	public void refreshView() {
		updateDelimiterTheme(R.id.delimiter1);
		updateDelimiterTheme(R.id.delimiter2);
		updateDelimiterTheme(R.id.delimiter3);
		updateDelimiterTheme(R.id.delimiter4);
		updateDelimiterTheme(R.id.delimiter5);

		// Must be initialized FileSystemFolders.favoriteFolders firstly to exclude NullPointerException.
		mActivity.waitForCRDBService(() -> {
			if (!Services.isStopped())
				Services.getFileSystemFolders().loadFavoriteFolders(mActivity.getDB());
		});

		if (!Services.isStopped())
			updateCurrentBook(Services.getHistory().getLastBook());
		refreshRecentBooks();

		BackgroundThread.instance().postGUI(this::refreshFileSystemFolders);

		BackgroundThread.instance().postGUI(() -> {
			refreshOnlineCatalogs();
			if (!Services.isStopped() && Services.getScanner() != null)
				updateLibraryItems(Services.getScanner().getLibraryItems());
		});
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		log.d("CRRootView.onTouchEvent(" + event.getAction() + ")");
		return false;
	}
	
	

	@Override
	public void onWindowFocusChanged(boolean hasWindowFocus) {
		log.d("CRRootView.onWindowFocusChanged(" + hasWindowFocus + ")");
		super.onWindowFocusChanged(hasWindowFocus);
		if (hasWindowFocus) {
			postInvalidate();
		}
	}

	@Override
	public void onCoverpagesReady(ArrayList<CoverpageManager.ImageItem> files) {
		log.d("CRRootView.onCoverpagesReady(" + files + ")");
		CoverpageManager.invalidateChildImages(mView, files);
		if (mView != null) {
			ImageView currentCover = mView.findViewById(R.id.book_cover);
			if (currentCover != null) {
				Drawable d = currentCover.getDrawable();
				if (d != null)
					d.invalidateSelf();
				currentCover.invalidate();
				currentCover.postInvalidate();
			}
		}
		if (mRecentBooksScroll != null) {
			for (int i = 0; i < mRecentBooksScroll.getChildCount(); i++) {
				View child = mRecentBooksScroll.getChildAt(i);
				if (child != null) {
					ImageView iv = child.findViewById(R.id.book_cover);
					if (iv != null) {
						Drawable d = iv.getDrawable();
						if (d != null)
							d.invalidateSelf();
						iv.invalidate();
						iv.postInvalidate();
					}
					child.invalidate();
					child.postInvalidate();
				}
			}
			if (lastPrimaryColor != 0 || lastSecondaryColor != 0)
			ThemeBackgroundHelper.applyAdaptiveTextColor(mRecentBooksScroll, lastPrimaryColor, lastSecondaryColor);
		mRecentBooksScroll.invalidate();
			mRecentBooksScroll.postInvalidate();
		}
		if (mView != null) {
			mView.invalidate();
			mView.postInvalidate();
		}
		postInvalidate();
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		r -= l;
		b -= t;
		t = 0;
		l = 0;
		mView.layout(l, t, r, b);
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		mView.measure(widthMeasureSpec, heightMeasureSpec);
        setMeasuredDimension(mView.getMeasuredWidth(), mView.getMeasuredHeight());
	}
	
	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
	}

	public void showMenu() {
		ReaderAction[] actions = {
			ReaderAction.ABOUT,
			ReaderAction.CURRENT_BOOK,
			ReaderAction.RECENT_BOOKS,
			ReaderAction.READING_CALENDAR,
			ReaderAction.USER_MANUAL,
			ReaderAction.OPTIONS,
			ReaderAction.SAVE_LOGCAT,
			ReaderAction.EXIT,	
		};
		mActivity.showActionsPopupMenu(actions, item -> {
			if (item == ReaderAction.EXIT) {
				mActivity.finish();
				return true;
			} else if (item == ReaderAction.ABOUT) {
				mActivity.showAboutDialog();
				return true;
			} else if (item == ReaderAction.RECENT_BOOKS) {
				mActivity.showRecentBooks();
				return true;
			} else if (item == ReaderAction.READING_CALENDAR) {
				mActivity.showReadingCalendarDialog();
				return true;
			} else if (item == ReaderAction.CURRENT_BOOK) {
				mActivity.showCurrentBook();
				return true;
			} else if (item == ReaderAction.USER_MANUAL) {
				mActivity.showManual();
				return true;
			} else if (item == ReaderAction.OPTIONS) {
				mActivity.showBrowserOptionsDialog();
				return true;
			} else if (item == ReaderAction.SAVE_LOGCAT) {
				mActivity.createLogcatFile();
			}
			return false;
		});
	}
}
