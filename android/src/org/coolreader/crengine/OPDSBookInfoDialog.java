/*
 * CoolReader for Android
 * Copyright (C) 2011-2022 Vadim Lopatin <coolreader.org@gmail.com>, Aleksey Chernov <valexlin@gmail.com>
 *
 * Modified 2026-12-10: Added OPDS book detail card dialog with annotation, cover preview,
 *   format selection, and Download & Read / Download only actions.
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

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import org.coolreader.CoolReader;
import org.coolreader.R;

import java.util.ArrayList;

public class OPDSBookInfoDialog extends BaseDialog {

	public interface ActionListener {
		void onOpenLocal(FileInfo localCopy);
		void onDownload(FileInfo opdsItem, OPDSUtil.LinkInfo chosenLink, boolean openAfterDownload);
	}

	private final CoolReader mCoolReader;
	private final FileInfo mOpdsItem;
	private final ActionListener mListener;
	private OPDSUtil.LinkInfo mSelectedLink;

	public OPDSBookInfoDialog(CoolReader activity, FileInfo opdsItem, String refererUrl,
			String preferredFormat, ActionListener listener) {
		super(activity,
				opdsItem.title != null && !opdsItem.title.isEmpty() ? opdsItem.title : opdsItem.filename,
				false, false);
		mCoolReader = activity;
		mOpdsItem = opdsItem;
		mListener = listener;

		View root = LayoutInflater.from(getContext()).inflate(R.layout.opds_book_info_dialog, null);
		ImageView coverView = root.findViewById(R.id.opds_book_cover);
		TextView titleView = root.findViewById(R.id.opds_book_title);
		TextView authorsView = root.findViewById(R.id.opds_book_authors);
		TextView metaView = root.findViewById(R.id.opds_book_meta);
		TextView localStatusView = root.findViewById(R.id.opds_book_local_status);
		LinearLayout formatContainer = root.findViewById(R.id.opds_format_container);
		RadioGroup formatGroup = root.findViewById(R.id.opds_format_group);
		TextView descView = root.findViewById(R.id.opds_book_description);
		Button btnPrimary = root.findViewById(R.id.opds_btn_primary);
		Button btnSecondary = root.findViewById(R.id.opds_btn_secondary);

		String title = (opdsItem.title != null && !opdsItem.title.trim().isEmpty())
				? opdsItem.title.trim()
				: opdsItem.filename;
		titleView.setText(title);

		String authors = Utils.formatAuthors(opdsItem.authors);
		if (authors != null && !authors.trim().isEmpty()) {
			authorsView.setText(authors);
		} else {
			authorsView.setVisibility(View.GONE);
		}

		OPDSUtil.EntryInfo entry = opdsItem.getOPDSEntryInfo();
		StringBuilder metaBuf = new StringBuilder();
		if (entry != null && entry.categories != null && !entry.categories.isEmpty()) {
			for (int i = 0; i < entry.categories.size(); i++) {
				String cat = entry.categories.get(i);
				if (cat != null && !cat.trim().isEmpty()) {
					if (metaBuf.length() > 0)
						metaBuf.append(", ");
					metaBuf.append(cat.trim());
				}
			}
		}
		if (entry != null && entry.language != null && !entry.language.trim().isEmpty()) {
			if (metaBuf.length() > 0)
				metaBuf.append(" • ");
			metaBuf.append(entry.language.trim());
		}
		if (metaBuf.length() > 0) {
			metaView.setText(metaBuf.toString());
			metaView.setVisibility(View.VISIBLE);
		}

		String description = entry != null ? entry.getDescription() : "";
		if (description.isEmpty() && opdsItem.filename != null && !opdsItem.filename.equals(title)) {
			description = opdsItem.filename;
		}
		if (!description.isEmpty()) {
			descView.setText(description);
		} else {
			descView.setText(R.string.opds_no_description);
		}

		final ArrayList<OPDSUtil.LinkInfo> acqLinks = entry != null ? entry.getAllAcquisitionLinks() : new ArrayList<>();
		mSelectedLink = entry != null ? entry.getPreferredAcquisitionLink(preferredFormat) : null;
		if (mSelectedLink == null && !acqLinks.isEmpty()) {
			mSelectedLink = acqLinks.get(0);
		}
		final boolean hasLocal = opdsItem.localCopy != null && opdsItem.localCopy.fileExists();
		final Runnable updateDownloadButtons = () -> {
			if (hasLocal)
				return;
			boolean supported = mSelectedLink != null && DocumentFormat.byMimeType(mSelectedLink.type) != null;
			btnPrimary.setVisibility(supported ? View.VISIBLE : View.GONE);
		};
		if (!acqLinks.isEmpty()) {
			for (int i = 0; i < acqLinks.size(); i++) {
				final OPDSUtil.LinkInfo link = acqLinks.get(i);
				RadioButton rb = new RadioButton(getContext());
				rb.setId(View.generateViewId());
				rb.setText(formatAcquisitionLabel(activity, link));
				formatGroup.addView(rb);
				if (mSelectedLink != null && link.href != null && link.href.equals(mSelectedLink.href)) {
					rb.setChecked(true);
				}
				rb.setOnCheckedChangeListener((buttonView, isChecked) -> {
					if (isChecked) {
						mSelectedLink = link;
						updateDownloadButtons.run();
					}
				});
			}
		} else {
			formatContainer.setVisibility(View.GONE);
		}

		if (hasLocal) {
			String name = opdsItem.localCopy.getFileNameToDisplay();
			localStatusView.setText("✓ " + activity.getString(R.string.opds_already_downloaded_msg, name));
			localStatusView.setVisibility(View.VISIBLE);
			btnPrimary.setText(R.string.opds_open_local);
			btnSecondary.setText(R.string.opds_download_again);
			btnPrimary.setOnClickListener(v -> {
				dismiss();
				if (mListener != null)
					mListener.onOpenLocal(opdsItem.localCopy);
			});
			btnSecondary.setOnClickListener(v -> {
				dismiss();
				if (mListener != null)
					mListener.onDownload(mOpdsItem, mSelectedLink, false);
			});
		} else {
			btnPrimary.setText(R.string.opds_download_and_read);
			btnSecondary.setText(R.string.opds_download_only);
			updateDownloadButtons.run();
			btnPrimary.setOnClickListener(v -> {
				dismiss();
				if (mListener != null)
					mListener.onDownload(mOpdsItem, mSelectedLink, true);
			});
			btnSecondary.setOnClickListener(v -> {
				dismiss();
				if (mListener != null)
					mListener.onDownload(mOpdsItem, mSelectedLink, false);
			});
		}

		if (entry != null) {
			String coverUrl = (entry.coverImage != null && !entry.coverImage.trim().isEmpty())
					? entry.coverImage
					: entry.icon;
			if (coverUrl != null && !coverUrl.trim().isEmpty()) {
				OPDSUtil.fetchCoverAsync(activity, coverUrl, refererUrl,
						opdsItem.getOPDSUsername(), opdsItem.getOPDSPassword(),
						() -> isShowing(),
						data -> {
							Bitmap bmp = decodeSampledBitmap(data, 512, 512);
							if (bmp != null) {
								coverView.setImageBitmap(bmp);
								coverView.setVisibility(View.VISIBLE);
							}
						});
			}
		}

		setView(root);
		ThemeBackgroundHelper.applyAdaptiveTheme(activity, root);
	}

	private static String formatAcquisitionLabel(CoolReader activity, OPDSUtil.LinkInfo link) {
		DocumentFormat fmt = DocumentFormat.byMimeType(link.type);
		if (fmt == null) {
			String label = OPDSUtil.formatLabelFromMimeType(link.type);
			return activity.getString(R.string.opds_unsupported_format, label);
		}
		String fmtName = fmt.name();
		if (link.type != null && link.type.contains("zip") && fmt == DocumentFormat.FB2) {
			return "FB2 (.fb2.zip)";
		}
		if (fmt.getExtensions() != null && fmt.getExtensions().length > 0) {
			return fmtName + " (" + fmt.getExtensions()[0] + ")";
		}
		return fmtName;
	}

	private static Bitmap decodeSampledBitmap(byte[] data, int maxWidth, int maxHeight) {
		if (data == null || data.length == 0)
			return null;
		try {
			BitmapFactory.Options opts = new BitmapFactory.Options();
			opts.inJustDecodeBounds = true;
			BitmapFactory.decodeByteArray(data, 0, data.length, opts);
			int inSampleSize = 1;
			if (opts.outHeight > maxHeight || opts.outWidth > maxWidth) {
				int halfH = opts.outHeight / 2;
				int halfW = opts.outWidth / 2;
				while ((halfH / inSampleSize) >= maxHeight && (halfW / inSampleSize) >= maxWidth) {
					inSampleSize *= 2;
				}
			}
			opts.inJustDecodeBounds = false;
			opts.inSampleSize = inSampleSize;
			return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
		} catch (Exception e) {
			return null;
		}
	}
}

