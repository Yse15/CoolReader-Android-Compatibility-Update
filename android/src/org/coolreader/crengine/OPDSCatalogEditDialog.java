/*
 * CoolReader for Android
 * Copyright (C) 2011-2014 Vadim Lopatin <coolreader.org@gmail.com>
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

import org.coolreader.CoolReader;
import org.coolreader.R;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import java.net.URL;
import java.util.Locale;

public class OPDSCatalogEditDialog extends BaseDialog {

	private final CoolReader mActivity;
	private final LayoutInflater mInflater;
	private final FileInfo mItem;
	private final EditText nameEdit;
	private final EditText urlEdit;
	private final EditText usernameEdit;
	private final EditText passwordEdit;
	private final Button testButton;
	private final TextView testStatus;
	private final Runnable mOnUpdate;

	public OPDSCatalogEditDialog(CoolReader activity, FileInfo item, Runnable onUpdate) {
		super(activity, activity.getString((item.id == null) ? R.string.dlg_catalog_add_title
				: R.string.dlg_catalog_edit_title), true,
				false);
		mActivity = activity;
		mItem = item;
		mOnUpdate = onUpdate;
		mInflater = LayoutInflater.from(getContext());
		View view = mInflater.inflate(R.layout.catalog_edit_dialog, null);
		nameEdit = view.findViewById(R.id.catalog_name);
		urlEdit = view.findViewById(R.id.catalog_url);
		usernameEdit = view.findViewById(R.id.catalog_username);
		passwordEdit = view.findViewById(R.id.catalog_password);
		testButton = view.findViewById(R.id.btn_catalog_test);
		testStatus = view.findViewById(R.id.catalog_test_status);

		if (mItem.filename != null && !mItem.filename.isEmpty())
			nameEdit.setText(mItem.filename);
		String existingUrl = mItem.getOPDSUrl();
		if (existingUrl != null && !existingUrl.isEmpty())
			urlEdit.setText(existingUrl);
		if (mItem.username != null && !mItem.username.isEmpty())
			usernameEdit.setText(mItem.username);
		if (mItem.password != null && !mItem.password.isEmpty())
			passwordEdit.setText(mItem.password);

		testButton.setOnClickListener(v -> runConnectionTest());

		setThirdButtonImage(Utils.resolveResourceIdByAttr(activity, R.attr.cr3_button_remove_drawable, R.drawable.cr3_button_remove),
				R.string.mi_catalog_delete);
		setView(view);
	}

	public static String normalizeCatalogUrl(String rawUrl) {
		return OPDSUtil.normalizeCatalogUrl(rawUrl);
	}

	private void runConnectionTest() {
		String rawUrl = urlEdit.getText() != null ? urlEdit.getText().toString() : "";
		final String normalized = normalizeCatalogUrl(rawUrl);
		if (normalized == null) {
			testStatus.setText(R.string.opds_invalid_url);
			testStatus.setVisibility(View.VISIBLE);
			return;
		}
		urlEdit.setText(normalized);
		String user = usernameEdit.getText() != null ? usernameEdit.getText().toString().trim() : "";
		String pass = passwordEdit.getText() != null ? passwordEdit.getText().toString() : "";
		testButton.setEnabled(false);
		testStatus.setText(R.string.opds_testing_connection);
		testStatus.setVisibility(View.VISIBLE);
		OPDSUtil.probeCatalogAsync(mActivity, normalized, user, pass, (success, catalogTitle, errorMessage) -> {
			if (!isShowing())
				return;
			testButton.setEnabled(true);
			if (success) {
				if (catalogTitle != null && !catalogTitle.isEmpty()) {
					testStatus.setText(mActivity.getString(R.string.opds_test_success, catalogTitle));
					if (nameEdit.getText() == null || nameEdit.getText().toString().trim().isEmpty()) {
						nameEdit.setText(catalogTitle);
					}
				} else {
					testStatus.setText(R.string.opds_test_success_no_title);
				}
			} else {
				testStatus.setText(errorMessage != null ? errorMessage : mActivity.getString(R.string.opds_invalid_url));
			}
			testStatus.setVisibility(View.VISIBLE);
		});
	}

	@Override
	protected void onPositiveButtonClick() {
		String rawUrl = urlEdit.getText() != null ? urlEdit.getText().toString() : "";
		String normalizedUrl = normalizeCatalogUrl(rawUrl);
		if (normalizedUrl == null) {
			mActivity.showToast(R.string.opds_invalid_url);
			return;
		}
		urlEdit.setText(normalizedUrl);
		boolean blacklist = checkBlackList(normalizedUrl);
		if (blacklist && OPDSConst.BLACK_LIST_MODE == OPDSConst.BLACK_LIST_MODE_FORCE) {
			mActivity.showToast(R.string.black_list_enforced);
		} else if (blacklist && OPDSConst.BLACK_LIST_MODE == OPDSConst.BLACK_LIST_MODE_WARN) {
			mActivity.askConfirmation(R.string.black_list_warning, () -> {
				save(normalizedUrl);
				OPDSCatalogEditDialog.super.onPositiveButtonClick();
			}, this::onNegativeButtonClick);
		} else {
			save(normalizedUrl);
			super.onPositiveButtonClick();
		}
	}
	
	private boolean checkBlackList(String url) {
		for (String s : OPDSConst.BLACK_LIST) {
			if (s.equals(url))
				return true;
		}
		return false;
	}
	
	private void save(String normalizedUrl) {
		String name = nameEdit.getText() != null ? nameEdit.getText().toString().trim() : "";
		if (name.isEmpty()) {
			try {
				String parseTarget = normalizedUrl.replaceFirst("(?i)^orobots?://", "http://");
				String host = new URL(parseTarget).getHost();
				name = (host != null && !host.isEmpty()) ? host : normalizedUrl;
			} catch (Exception e) {
				name = normalizedUrl;
			}
		}
		String user = usernameEdit.getText() != null ? usernameEdit.getText().toString().trim() : "";
		String pass = passwordEdit.getText() != null ? passwordEdit.getText().toString() : "";
		activity.getDB().saveOPDSCatalog(mItem.id, normalizedUrl, name, user, pass);
		mOnUpdate.run();
		super.onPositiveButtonClick();
	}

	@Override
	protected void onNegativeButtonClick() {
		super.onNegativeButtonClick();
	}

	@Override
	protected void onThirdButtonClick() {
		mActivity.askDeleteCatalog(mItem);
		super.onThirdButtonClick();
	}

	
}
