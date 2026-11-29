/*
 * CoolReader for Android
 * Copyright (C) 2010-2014 Vadim Lopatin <coolreader.org@gmail.com>
 * Copyright (C) 2018 S-trace <S-trace@list.ru>
 * Copyright (C) 2020-2022 Aleksey Chernov <valexlin@gmail.com>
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

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.SeekBar.OnSeekBarChangeListener;
import android.widget.TextView;

import com.s_trace.motion_watchdog.MotionWatchdogHandler;

import org.coolreader.CoolReader;
import org.coolreader.R;
import org.coolreader.tts.OnTTSStatusListener;
import org.coolreader.tts.TTSControlBinder;
import org.coolreader.tts.TTSControlService;
import org.coolreader.tts.TTSControlServiceAccessor;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TTSToolbarDlg implements Settings {
	public static final Logger log = L.create("ttsdlg");

	public static final int MEDIA_COVER_WIDTH = 300;
	public static final int MEDIA_COVER_HEIGHT = 400;

	private final PopupWindow mWindow;
	private final CoolReader mCoolReader;
	private final ReaderView mReaderView;
	private final LinearLayout glassPanel;
	private final LinearLayout toolbarBody;
	private final TTSControlServiceAccessor mTTSControl;
	private final ImageButton mPlayPauseButton;
	private final ImageButton backButton;
	private final ImageButton forwardButton;
	private final ImageButton stopButton;
	private final ImageButton optionsButton;
	private final TextView mAudioProgressTextView;
	private final TextView mVolumeTextView;
	private final TextView mSpeedTextView;
	private final SeekBar mSbSpeed;
	private final SeekBar mSbVolume;
	private final ImageButton btnDecVolume;
	private final ImageButton btnIncVolume;
	private final ImageButton btnDecSpeed;
	private final ImageButton btnIncSpeed;
	private HandlerThread mMotionWatchdog;
	private boolean changedPageMode;
	private Runnable mOnCloseListener;
	private boolean mClosed;
	private Selection mCurrentSelection;
	private boolean isSpeaking;
	private boolean isToolbarHidden;
	private int mMotionTimeout;
	private boolean mAutoSetDocLang;
	private String mBookAuthors;
	private String mBookTitle;
	private Bitmap mBookCover;
	private String mBookLanguage;
	private String mForcedLanguage;
	private String mForcedVoice;
	private String mCurrentLanguage;
	private String mCurrentVoiceName;
	private boolean mGoogleTTSAbbreviationWorkaround;
	private boolean allowUseAudiobook;
	private int mTTSSpeedPercent = 50;		// 50% (normal)

	private File wordTimingFile;
	private File sentenceInfoFile;
	private File sentenceTimingCacheFile;
	private WordTimingAudiobookMatcher wordTimingAudiobookMatcher;
	private SentenceInfo currentSentenceInfo;

	private HandlerThread wordTimingCalcHandlerThread;
	private Handler wordTimingCalcHandler;

	private Handler audioBookPosHandler = new Handler(Looper.getMainLooper());
	private Runnable audioBookPosRunnable = new Runnable() {
		@Override
		public void run() {
			if (mClosed)
				return;
			try{
				SentenceInfo currentSentence = fetchSelectedSentenceInfo();
				if(currentSentence != null){
					mTTSControl.bind(ttsbinder -> ttsbinder.isAudioBookPlaybackAfterSentence(
						currentSentence,
						isAfter -> {
							if(!mClosed && isAfter){
								moveSelection(ReaderCommand.DCMD_SELECT_NEXT_SENTENCE, null);
							}
						}
					));
				}
			} finally {
				if (!mClosed)
					audioBookPosHandler.postDelayed(this, 500);
			}
		}
	};

	static public TTSToolbarDlg showDialog( CoolReader coolReader, ReaderView readerView, TTSControlServiceAccessor ttsacc) {
		TTSToolbarDlg dlg = new TTSToolbarDlg(coolReader, readerView, ttsacc);
		log.d("popup: " + dlg.mWindow.getWidth() + "x" + dlg.mWindow.getHeight());
		return dlg;
	}

	public void setOnCloseListener(Runnable handler) {
		mOnCloseListener = handler;
	}

	public void stopAndClose() {
		if (mClosed)
			return;
		isSpeaking = false;
		mClosed = true;
		audioBookPosHandler.removeCallbacks(audioBookPosRunnable);
		if (mMotionWatchdog != null) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2)
				mMotionWatchdog.quitSafely();
			else
				mMotionWatchdog.quit();
			mMotionWatchdog = null;
		}
		if (wordTimingCalcHandlerThread != null) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2)
				wordTimingCalcHandlerThread.quitSafely();
			else
				wordTimingCalcHandlerThread.quit();
			wordTimingCalcHandlerThread = null;
			wordTimingCalcHandler = null;
		}
		mTTSControl.bind(ttsbinder -> {
			ttsbinder.stop(result -> {
				BackgroundThread.instance().postGUI(() -> {
					if (null != mTTSControl)
						mTTSControl.unbind();
					Intent intent = new Intent(mCoolReader, TTSControlService.class);
					mCoolReader.stopService(intent);
					restoreReaderMode();
					mReaderView.clearSelection();
					if (mOnCloseListener != null)
						mOnCloseListener.run();
					if ( mWindow.isShowing() )
						mWindow.dismiss();
					mReaderView.save();
				});
			});
		});
	}

	public void pause() {
		mTTSControl.bind(ttsbinder -> {
			ttsbinder.pause(null);
		});
	}

	public void hideSystemNavBar(View view){
		try{
			view.setSystemUiVisibility(
						0
						| View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
						| View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
						| View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
						| View.SYSTEM_UI_FLAG_FULLSCREEN
						| View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
			);
		}catch(Exception e){
			log.e("ERROR: failed to hide system nav bar\n" + e);
			e.printStackTrace();
		}
	}
	private void setReaderMode() {
		String oldViewSetting = mReaderView.getSetting( ReaderView.PROP_PAGE_VIEW_MODE );
		if ( "1".equals(oldViewSetting) ) {
			changedPageMode = true;
			mReaderView.setViewModeNonPermanent(ViewMode.SCROLL);
		}
		moveSelection(ReaderCommand.DCMD_SELECT_FIRST_SENTENCE, null);
	}

	private void restoreReaderMode() {
		if ( changedPageMode ) {
			mReaderView.setViewModeNonPermanent(ViewMode.PAGES);
		}
	}

	private SentenceInfo fetchSelectedSentenceInfo() {
		if(wordTimingAudiobookMatcher != null && mCurrentSelection != null){
			SentenceInfo cur = wordTimingAudiobookMatcher.getSentence(mCurrentSelection.startPos);
			if(cur == null){
				// use the previous sentenceInfo if current selection is not in sentenceinfo cache
				log.i("WARNING: reusing previous sentenceinfo for missing selection\n");
				cur = currentSentenceInfo;
			}
			currentSentenceInfo = cur;
		}else{
			currentSentenceInfo = null;
		}
		return currentSentenceInfo;
	}

	private String formatDurationHHHMMSS(double duration) {
		return String.format(Locale.getDefault(), "%3d:%02d:%02d",
			((int) duration) / 60 / 60,
			((int) duration) / 60 % 60,
			((int) duration) % 60);
	}

	private void setAudioBookProgressDisplay(SentenceInfo sentenceInfo) {
		if(sentenceInfo == null){
			mAudioProgressTextView.setVisibility(View.GONE);
			mAudioProgressTextView.setText("");

			mSbSpeed.setVisibility(View.VISIBLE);
		}else{
			mAudioProgressTextView.setVisibility(View.VISIBLE);
			mAudioProgressTextView.setText(String.format(Locale.getDefault(),
				"%s / %s",
				formatDurationHHHMMSS(sentenceInfo.sentenceTiming.startTimeInBook),
				formatDurationHHHMMSS(sentenceInfo.sentenceTiming.totalBookDuration)));

			mSbSpeed.setVisibility(View.GONE);
		}
	}

	/**
	 * Select next or previous sentence. ONLY the selection changes and the specified callback is called!
	 * Not affected to speech synthesis process.
	 * @param cmd move command. DCMD_SELECT_NEXT_SENTENCE, DCMD_SELECT_PREV_SENTENCE, DCMD_SELECT_FIRST_SENTENCE.
	 * @param callback optional completion callback
	 */
	private void moveSelection( ReaderCommand cmd, ReaderView.MoveSelectionCallback callback )
	{
		mReaderView.moveSelection(cmd, 0, new ReaderView.MoveSelectionCallback() {

			@Override
			public void onNewSelection(Selection selection) {
				log.d("onNewSelection: " + selection.text + " : " + selection.startY + " x " + selection.startX);
				mCurrentSelection = selection;
				if(allowUseAudiobook){
					SentenceInfo sentenceInfo = fetchSelectedSentenceInfo();
					setAudioBookProgressDisplay(sentenceInfo);
					if(sentenceInfo != null && sentenceInfo.sentenceTiming.audioFile != null){
						mTTSControl.bind(ttsbinder -> {
							ttsbinder.setAudioFile(sentenceInfo.sentenceTiming.audioFile, sentenceInfo.sentenceTiming.startTime);
						});
					}
				}else{
					setAudioBookProgressDisplay(null);
				}
				if (null != callback)
					callback.onNewSelection(mCurrentSelection);
			}

			@Override
			public void onFail() {
				log.e("fail()");
				if (isSpeaking) {
					mTTSControl.bind(ttsbinder ->
							ttsbinder.stop(result ->
									log.e("speech synthesis process stopped!")));
				}
				if (null != callback)
					callback.onFail();
			}
		});
	}

	private static final long HEADING_PAUSE_MS = 550;
	private static final long PARAGRAPH_PAUSE_MS = 380;
	private static final long EXPRESSIVE_SENTENCE_PAUSE_MS = 280;
	private static final long SENTENCE_PAUSE_MS = 180;
	private static final long DEFAULT_SENTENCE_PAUSE_MS = 120;
	private String mLastParagraphPath = null;
	private String mLastSentenceText = null;

	private static final Map<String, String> YO_MAP = new HashMap<>();
	private static final Map<String, String> ORDINALS_MAP = new HashMap<>();
	private static final Pattern YO_PATTERN;
	private static final Pattern ORDINALS_PATTERN;
	private static final Pattern PLUS_BETWEEN_DIGITS_PATTERN = Pattern.compile("(?<=\\d)\\s*\\+\\s*(?=\\d)");
	private static final Pattern PLUS_ISOLATED_PATTERN = Pattern.compile("(?<=\\s)\\+(?=\\s)");
	private static final Pattern FOOTNOTE_PATTERN = Pattern.compile("\\[(?:\\d+|\\*+)\\]");
	private static final Pattern LEADING_DASH_PATTERN = Pattern.compile("^[\\u2014\\u2013-]\\s+");
	private static final Pattern STANDALONE_DASH_PATTERN = Pattern.compile("\\s+[\\u2014\\u2013]\\s+");
	private static final Pattern WHITESPACE_PATTERN = Pattern.compile("\\s+");

	static {
		YO_MAP.put("еще", "ещё");
		YO_MAP.put("ее", "её");
		YO_MAP.put("мое", "моё");
		YO_MAP.put("твое", "твоё");
		YO_MAP.put("свое", "своё");
		YO_MAP.put("твоем", "твоём");
		YO_MAP.put("своем", "своём");
		YO_MAP.put("берет", "берёт");
		YO_MAP.put("дает", "даёт");
		YO_MAP.put("идет", "идёт");
		YO_MAP.put("найдет", "найдёт");
		YO_MAP.put("придет", "придёт");
		YO_MAP.put("пойдет", "пойдёт");
		YO_MAP.put("ведет", "ведёт");
		YO_MAP.put("живет", "живёт");
		YO_MAP.put("несет", "несёт");
		YO_MAP.put("зовет", "зовёт");
		YO_MAP.put("поет", "поёт");
		YO_MAP.put("пьет", "пьёт");
		YO_MAP.put("бьет", "бьёт");
		YO_MAP.put("льет", "льёт");
		YO_MAP.put("ждет", "ждёт");
		YO_MAP.put("рвет", "рвёт");
		YO_MAP.put("врет", "врёт");
		YO_MAP.put("серьезно", "серьёзно");
		YO_MAP.put("серьезный", "серьёзный");
		YO_MAP.put("серьезная", "серьёзная");
		YO_MAP.put("четко", "чётко");
		YO_MAP.put("жестко", "жёстко");
		YO_MAP.put("тяжелый", "тяжёлый");
		YO_MAP.put("свекла", "свёкла");
		YO_MAP.put("береза", "берёза");
		YO_MAP.put("шел", "шёл");
		YO_MAP.put("пошел", "пошёл");
		YO_MAP.put("пришел", "пришёл");
		YO_MAP.put("ушел", "ушёл");
		YO_MAP.put("нашел", "нашёл");
		YO_MAP.put("вперед", "вперёд");
		YO_MAP.put("темный", "тёмный");
		YO_MAP.put("зеленый", "зелёный");
		YO_MAP.put("желтый", "жёлтый");
		YO_MAP.put("надежный", "надёжный");
		YO_MAP.put("самолет", "самолёт");
		YO_MAP.put("вертолет", "вертолёт");
		YO_MAP.put("взлет", "взлёт");
		YO_MAP.put("шофер", "шофёр");
		YO_MAP.put("легкий", "лёгкий");
		YO_MAP.put("подъем", "подъём");
		YO_MAP.put("прием", "приём");
		YO_MAP.put("привел", "привёл");
		YO_MAP.put("принес", "принёс");
		YO_MAP.put("елка", "ёлка");
		YO_MAP.put("елки", "ёлки");
		YO_MAP.put("ежик", "ёжик");
		YO_MAP.put("растет", "растёт");

		ORDINALS_MAP.put("1-й", "первый");
		ORDINALS_MAP.put("1-ый", "первый");
		ORDINALS_MAP.put("1-я", "первая");
		ORDINALS_MAP.put("1-е", "первое");
		ORDINALS_MAP.put("1-го", "первого");
		ORDINALS_MAP.put("1-м", "первом");
		ORDINALS_MAP.put("2-й", "второй");
		ORDINALS_MAP.put("2-ой", "второй");
		ORDINALS_MAP.put("2-я", "вторая");
		ORDINALS_MAP.put("2-е", "второе");
		ORDINALS_MAP.put("2-го", "второго");
		ORDINALS_MAP.put("2-м", "втором");
		ORDINALS_MAP.put("3-й", "третий");
		ORDINALS_MAP.put("3-ий", "третий");
		ORDINALS_MAP.put("3-я", "третья");
		ORDINALS_MAP.put("3-е", "третье");
		ORDINALS_MAP.put("3-го", "третьего");
		ORDINALS_MAP.put("3-м", "третьем");
		ORDINALS_MAP.put("4-й", "четвёртый");
		ORDINALS_MAP.put("4-ый", "четвёртый");
		ORDINALS_MAP.put("4-го", "четвёртого");
		ORDINALS_MAP.put("4-м", "четвёртом");
		ORDINALS_MAP.put("5-й", "пятый");
		ORDINALS_MAP.put("5-ый", "пятый");
		ORDINALS_MAP.put("5-го", "пятого");
		ORDINALS_MAP.put("5-м", "пятом");
		ORDINALS_MAP.put("6-й", "шестой");
		ORDINALS_MAP.put("6-ой", "шестой");
		ORDINALS_MAP.put("6-го", "шестого");
		ORDINALS_MAP.put("6-м", "шестом");
		ORDINALS_MAP.put("7-й", "седьмой");
		ORDINALS_MAP.put("7-ой", "седьмой");
		ORDINALS_MAP.put("7-го", "седьмого");
		ORDINALS_MAP.put("7-м", "седьмом");
		ORDINALS_MAP.put("8-й", "восьмой");
		ORDINALS_MAP.put("8-ой", "восьмой");
		ORDINALS_MAP.put("8-го", "восьмого");
		ORDINALS_MAP.put("8-м", "восьмом");
		ORDINALS_MAP.put("9-й", "девятый");
		ORDINALS_MAP.put("9-ый", "девятый");
		ORDINALS_MAP.put("9-го", "девятого");
		ORDINALS_MAP.put("9-м", "девятом");
		ORDINALS_MAP.put("10-й", "десятый");
		ORDINALS_MAP.put("10-ый", "десятый");
		ORDINALS_MAP.put("10-го", "десятого");
		ORDINALS_MAP.put("10-м", "десятом");

		YO_PATTERN = compileWordMapPattern(YO_MAP);
		ORDINALS_PATTERN = compileWordMapPattern(ORDINALS_MAP);
	}

	private static Pattern compileWordMapPattern(Map<String, String> map) {
		StringBuilder sb = new StringBuilder("(?<![\\p{L}\\p{N}_])(");
		boolean first = true;
		for (String key : map.keySet()) {
			if (!first)
				sb.append('|');
			sb.append(Pattern.quote(key));
			first = false;
		}
		sb.append(")(?![\\p{L}\\p{N}_])");
		return Pattern.compile(sb.toString(), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
	}

	private static String matchCase(String orig, String replacement) {
		if (orig.length() > 1 && orig.equals(orig.toUpperCase(Locale.ROOT)))
			return replacement.toUpperCase(Locale.ROOT);
		if (!orig.isEmpty() && Character.isUpperCase(orig.charAt(0)))
			return Character.toUpperCase(replacement.charAt(0)) + replacement.substring(1);
		return replacement;
	}

	private static String replaceWithMap(String text, Pattern pattern, Map<String, String> map) {
		Matcher m = pattern.matcher(text);
		if (!m.find())
			return text;
		StringBuffer sb = new StringBuffer();
		do {
			String matched = m.group(1);
			String replacement = map.get(matched.toLowerCase(Locale.ROOT));
			if (replacement != null) {
				m.appendReplacement(sb, Matcher.quoteReplacement(matchCase(matched, replacement)));
			}
		} while (m.find());
		m.appendTail(sb);
		return sb.toString();
	}

	private String preprocessUtterance(String utterance) {
		if (utterance == null)
			return "";
		String newUtterance = replaceWithMap(utterance.trim(), ORDINALS_PATTERN, ORDINALS_MAP);
		newUtterance = replaceWithMap(newUtterance, YO_PATTERN, YO_MAP);
		newUtterance = PLUS_BETWEEN_DIGITS_PATTERN.matcher(newUtterance).replaceAll(" плюс ");
		newUtterance = PLUS_ISOLATED_PATTERN.matcher(newUtterance).replaceAll("плюс");
		newUtterance = FOOTNOTE_PATTERN.matcher(newUtterance).replaceAll("");
		newUtterance = LEADING_DASH_PATTERN.matcher(newUtterance).replaceFirst("");
		newUtterance = STANDALONE_DASH_PATTERN.matcher(newUtterance).replaceAll(", ");
		newUtterance = WHITESPACE_PATTERN.matcher(newUtterance).replaceAll(" ").trim();
		if (mGoogleTTSAbbreviationWorkaround) {
			// Add space before last char if it's dot.
			int len = newUtterance.length();
			if (len > 1) {
				if (newUtterance.charAt(len - 1) == '.') {
					newUtterance = newUtterance.substring(0, len - 1);
					newUtterance += " .";
				}
			}
		}
		return newUtterance;
	}

	private static String extractParagraphPath(Selection selection) {
		if (selection == null || selection.startPos == null)
			return null;
		int idx = selection.startPos.indexOf("/text()");
		return idx >= 0 ? selection.startPos.substring(0, idx) : selection.startPos;
	}

	private long computePauseBeforeSelection(Selection selection) {
		String prevPath = mLastParagraphPath;
		String nextPath = extractParagraphPath(selection);
		String prevText = mLastSentenceText;
		mLastParagraphPath = nextPath;
		mLastSentenceText = selection != null ? selection.text : null;
		if (prevPath == null || nextPath == null)
			return 0;
		if (!prevPath.equals(nextPath)) {
			if (nextPath.contains("/title") || nextPath.contains("/subtitle"))
				return HEADING_PAUSE_MS;
			return PARAGRAPH_PAUSE_MS;
		}
		if (prevText == null)
			return 0;
		String trimmed = prevText.trim();
		while (!trimmed.isEmpty()) {
			char last = trimmed.charAt(trimmed.length() - 1);
			if (last == '»' || last == '"' || last == '\'' || last == ')' || last == ']' || last == '”' || last == '’') {
				trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
			} else {
				break;
			}
		}
		if (trimmed.isEmpty())
			return 0;
		if (trimmed.endsWith("...") || trimmed.endsWith("…") || trimmed.endsWith("?") || trimmed.endsWith("!"))
			return EXPRESSIVE_SENTENCE_PAUSE_MS;
		if (trimmed.endsWith(".") || trimmed.endsWith(";") || trimmed.endsWith(":"))
			return SENTENCE_PAUSE_MS;
		return DEFAULT_SENTENCE_PAUSE_MS;
	}

	private static String detectLanguageFromText(String text) {
		if (text == null || text.isEmpty())
			return null;
		int cyrillic = 0;
		int ukrainian = 0;
		int latin = 0;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c >= '\u0400' && c <= '\u04FF') {
				cyrillic++;
				if (c == 'і' || c == 'І' || c == 'ї' || c == 'Ї' || c == 'є' || c == 'Є' || c == 'ґ' || c == 'Ґ') {
					ukrainian++;
				}
			} else if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
				latin++;
			}
		}
		if (cyrillic > 0 && cyrillic >= latin)
			return ukrainian > 0 ? "uk" : "ru";
		if (latin > 0)
			return "en";
		return null;
	}

	private void applyLanguageFallbackIfNeeded(String text) {
		if (mAutoSetDocLang && (mBookLanguage == null || mBookLanguage.isEmpty())) {
			String detected = detectLanguageFromText(text);
			if (detected != null) {
				mBookLanguage = detected;
				setupTTSVoice();
			}
		}
	}

	@TargetApi(Build.VERSION_CODES.ECLAIR)
	private void startMotionWatchdog(){
		String TAG = "MotionWatchdog";
		log.d("startMotionWatchdog() enter");

		if (mMotionTimeout == 0) {
			Log.d(TAG, "startMotionWatchdog() early exit - timeout is 0");
			return;
		}

		if (mMotionWatchdog != null) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2)
				mMotionWatchdog.quitSafely();
			else
				mMotionWatchdog.quit();
			mMotionWatchdog = null;
		}
		mMotionWatchdog = new HandlerThread("MotionWatchdog");
		mMotionWatchdog.start();
		new MotionWatchdogHandler(this, mCoolReader, mMotionWatchdog, mMotionTimeout);
		Log.d(TAG, "startMotionWatchdog() exit");
	}

	/**
	 * Convert speech speed percentage to speech rate value.
	 * @param percent speech rate percentage
	 * @return speech rate value
	 *
	 * 0%  - 0.30
	 * 10% - 0.44
	 * 20% - 0.58
	 * 30% - 0.72
	 * 40% - 0.86
	 * 50% - 1.00
	 * 60% - 1.50
	 * 70% - 2.00
	 * 80% - 2.50
	 * 90% - 3.00
	 * 100%- 3.50
	 */
	private float speechRateFromPercent(int percent) {
		float rate;
		if ( percent < 50 )
			rate = 0.3f + 0.7f * percent / 50f;
		else
			rate = 1.0f + 2.5f * (percent - 50) / 50f;
		return rate;
	}

	public void setAppSettings(Properties newSettings, Properties oldSettings) {
		log.v("setAppSettings()");
		BackgroundThread.ensureGUI();
		boolean initialSetup;
		if (oldSettings == null){
			oldSettings = new Properties();
			initialSetup = true;
		}else{
			initialSetup = false;
		}
		int oldTTSSpeed = mTTSSpeedPercent;
		boolean oldAllowUseAudiobook = this.allowUseAudiobook;
		Properties changedSettings = newSettings.diff(oldSettings);
		for (Map.Entry<Object, Object> entry : changedSettings.entrySet()) {
			String key = (String) entry.getKey();
			String value = (String) entry.getValue();
			processAppSetting(key, value);
		}
		// Apply settings
		setupTTSVoice();
		if (oldTTSSpeed != mTTSSpeedPercent) {
			mTTSControl.bind(ttsbinder -> {
				ttsbinder.setSpeechRate(speechRateFromPercent(mTTSSpeedPercent), result -> {
					if (result)
						BackgroundThread.instance().postGUI(() -> mSbSpeed.setProgress(mTTSSpeedPercent));
				});
			});
		}
		boolean newAllowUseAudiobook = allowUseAudiobook;
		if (!initialSetup && oldAllowUseAudiobook && !newAllowUseAudiobook){
			mTTSControl.bind(ttsbinder -> {
				ttsbinder.stop(null);
				ttsbinder.setAudioFile(null, 0);
				initAudiobookWordTimings(new InitAudiobookWordTimingsCallback(){
					public void onComplete(){
						moveSelection(ReaderCommand.DCMD_SELECT_FIRST_SENTENCE, new ReaderView.MoveSelectionCallback() {
							@Override
							public void onNewSelection(Selection selection) {
								if (isSpeaking) {
									ttsbinder.say(preprocessUtterance(selection.text), null);
								} else {
									ttsbinder.setCurrentUtterance(preprocessUtterance(selection.text));
								}
							}

							@Override
							public void onFail() {
							}
						});
					}
				});
			});
		}else if(!initialSetup && !oldAllowUseAudiobook && newAllowUseAudiobook){
			mTTSControl.bind(ttsbinder -> {
				ttsbinder.stop(null);
				SentenceInfo sentenceInfo = fetchSelectedSentenceInfo();
				if(sentenceInfo != null){
					ttsbinder.setAudioFile(sentenceInfo.sentenceTiming.audioFile, sentenceInfo.sentenceTiming.startTime);
				}
				initAudiobookWordTimings(null);
				moveSelection(ReaderCommand.DCMD_SELECT_FIRST_SENTENCE, null);
			});
		}
	}

	private void processAppSetting(String key, String value) {
		boolean flg = "1".equals(value);
		switch (key) {
			case PROP_APP_MOTION_TIMEOUT:
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.ECLAIR) {
					mMotionTimeout = Utils.parseInt(value, 0, 0, 100);
					mMotionTimeout = mMotionTimeout * 60 * 1000; // Convert minutes to msecs
				}
				break;
			case PROP_APP_TTS_SPEED:
				mTTSSpeedPercent = Utils.parseInt(value, 50, 0, 100);
				break;
			case PROP_APP_TTS_ENGINE:
				// handled in CoolReader
				break;
			case PROP_APP_TTS_USE_DOC_LANG:
				mAutoSetDocLang = flg;
				break;
			case PROP_APP_TTS_FORCE_LANGUAGE:
				mForcedLanguage = value;
				break;
			case PROP_APP_TTS_VOICE:
				mForcedVoice = value;
				break;
			case PROP_APP_TTS_GOOGLE_END_OF_SENTENCE_ABBR:
				mGoogleTTSAbbreviationWorkaround = flg;
				break;
			case PROP_APP_TTS_USE_AUDIOBOOK:
				allowUseAudiobook = flg;
				break;
		}
	}

	private void setupTTSVoice() {
		if (mAutoSetDocLang) {
			// set language for TTS based on book's language
			if (null != mBookLanguage && mBookLanguage.length() > 0 && !mBookLanguage.equals(mCurrentLanguage)) {
				log.d("trying to set TTS language to \"" + mBookLanguage + "\"");
				mTTSControl.bind(ttsbinder -> {
					ttsbinder.setLanguage(mBookLanguage, result -> {
						mCurrentLanguage = mBookLanguage;
						if (result)
							log.d("setting TTS language to \"" + mBookLanguage + "\" successful.");
						else
							log.d("Failed to set TTS language to \"" + mBookLanguage + "\".");
					});
				});
			} else {
				log.e("Failed to detect book's language, will be used system default!");
			}
		} else {
			if (Build.VERSION.SDK_INT > Build.VERSION_CODES.LOLLIPOP) {
				if (null != mForcedVoice && mForcedVoice.length() > 0 && !mForcedVoice.equals(mCurrentVoiceName)) {
					mTTSControl.bind(ttsbinder -> {
						ttsbinder.setVoice(mForcedVoice, result -> {
							mCurrentVoiceName = mForcedVoice;
							if (result) {
								log.d("Set voice \"" + mForcedVoice + "\" successful");
							} else {
								log.e("Failed to set voice \"" + mForcedVoice + "\"!");
							}
						});
					});
				}
			}
		}
	}

	private void setupSpeechStatusHandler() {
		mTTSControl.bind(ttsbinder -> {
			ttsbinder.setStatusListener(new OnTTSStatusListener() {
				@Override
				public void onUtteranceStart() {
					isSpeaking = true;
				}

				@Override
				public void onUtteranceDone() {
				}

				@Override
				public void onError(int errorCode) {
					BackgroundThread.instance().postGUI(() -> mCoolReader.showToast(R.string.tts_failed));
				}

				@Override
				public void onStateChanged(TTSControlService.State state) {
					switch (state) {
						case PLAYING:
							isSpeaking = true;
							BackgroundThread.instance().postGUI(() -> mPlayPauseButton.setImageResource(Utils.resolveResourceIdByAttr(mCoolReader, R.attr.ic_media_pause_drawable, R.drawable.ic_media_pause)));
							if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.ECLAIR && mMotionTimeout > 0)
								startMotionWatchdog();
							break;
						case PAUSED:
						case STOPPED:
							isSpeaking = false;
							BackgroundThread.instance().postGUI(() -> mPlayPauseButton.setImageResource(Utils.resolveResourceIdByAttr(mCoolReader, R.attr.ic_media_play_drawable, R.drawable.ic_media_play)));
							if (mMotionWatchdog != null)
								mMotionWatchdog.interrupt();
							break;
					}
				}

				@Override
				public void onVolumeChanged(int currentVolume, int maxVolume) {
					BackgroundThread.instance().postGUI(() -> {
						mSbVolume.setMax(maxVolume);
						mSbVolume.setProgress(currentVolume);
					});
				}

				@Override
				public void onAudioFocusLost() {
				}

				@Override
				public void onAudioFocusRestored() {
				}

				@Override
				public void onCurrentSentenceRequested(TTSControlBinder ttsbinder) {
					if (null != mCurrentSelection) {
						applyLanguageFallbackIfNeeded(mCurrentSelection.text);
						mLastParagraphPath = extractParagraphPath(mCurrentSelection);
						mLastSentenceText = mCurrentSelection.text;
						String text = preprocessUtterance(mCurrentSelection.text);
						if (text.isEmpty()) {
							onNextSentenceRequested(ttsbinder);
						} else {
							ttsbinder.say(text, null);
						}
					}
				}

				@Override
				public void onNextSentenceRequested(TTSControlBinder ttsbinder) {
					moveSelection(ReaderCommand.DCMD_SELECT_NEXT_SENTENCE, new ReaderView.MoveSelectionCallback() {
						@Override
						public void onNewSelection(Selection selection) {
							applyLanguageFallbackIfNeeded(selection.text);
							long pauseMs = computePauseBeforeSelection(selection);
							String text = preprocessUtterance(selection.text);
							if (text.isEmpty()) {
								onNextSentenceRequested(ttsbinder);
								return;
							}
							if (isSpeaking) {
								ttsbinder.say(text, pauseMs, null);
							} else {
								ttsbinder.setCurrentUtterance(text);
							}
						}

						@Override
						public void onFail() {
						}
					});
				}

				@Override
				public void onPreviousSentenceRequested(TTSControlBinder ttsbinder) {
					moveSelection(ReaderCommand.DCMD_SELECT_PREV_SENTENCE, new ReaderView.MoveSelectionCallback() {
						@Override
						public void onNewSelection(Selection selection) {
							applyLanguageFallbackIfNeeded(selection.text);
							mLastParagraphPath = extractParagraphPath(selection);
							mLastSentenceText = selection.text;
							if (isSpeaking) {
								ttsbinder.say(preprocessUtterance(selection.text), null);
							} else {
								ttsbinder.setCurrentUtterance(preprocessUtterance(selection.text));
							}
						}

						@Override
						public void onFail() {
						}
					});
				}

				@Override
				public void onStopRequested(TTSControlBinder ttsbinder) {
					stopAndClose();
				}
			});
		});
	}

	@SuppressLint("ClickableViewAccessibility")
	public TTSToolbarDlg(CoolReader coolReader, ReaderView readerView, TTSControlServiceAccessor ttsacc) {
		mCoolReader = coolReader;
		mReaderView = readerView;
		mTTSControl = ttsacc;
		View anchor = readerView.getSurface();

		//Context context = mCoolReader.getApplicationContext();
		Context context = anchor.getContext();
		LayoutInflater inflater = LayoutInflater.from(context);
		View panel = inflater.inflate(R.layout.tts_toolbar, null);

		glassPanel = panel.findViewById(R.id.tts_glass_panel);
		toolbarBody = panel.findViewById(R.id.tts_toolbar_body);

                glassPanel.setOnClickListener(v -> {
                    isToolbarHidden = !isToolbarHidden;
                    toolbarBody.setVisibility(isToolbarHidden ? View.INVISIBLE: View.VISIBLE);
                });

		mPlayPauseButton = panel.findViewById(R.id.tts_play_pause);
		mPlayPauseButton.setImageResource(Utils.resolveResourceIdByAttr(mCoolReader, R.attr.ic_media_play_drawable, R.drawable.ic_media_play));
		backButton = panel.findViewById(R.id.tts_back);
		forwardButton = panel.findViewById(R.id.tts_forward);
		stopButton = panel.findViewById(R.id.tts_stop);
		optionsButton = panel.findViewById(R.id.tts_options);

		mWindow = new PopupWindow( context );
		mWindow.setBackgroundDrawable(new BitmapDrawable());
		mPlayPauseButton.setOnClickListener(
				v -> mCoolReader.sendBroadcast(new Intent(TTSControlService.TTS_CONTROL_ACTION_PLAY_PAUSE).setPackage(mCoolReader.getPackageName())));
		backButton.setOnClickListener(
				v -> mCoolReader.sendBroadcast(new Intent(TTSControlService.TTS_CONTROL_ACTION_PREV).setPackage(mCoolReader.getPackageName())));
		forwardButton.setOnClickListener(
				v -> mCoolReader.sendBroadcast(new Intent(TTSControlService.TTS_CONTROL_ACTION_NEXT).setPackage(mCoolReader.getPackageName())));
		optionsButton.setOnClickListener(v -> mTTSControl.bind(ttsbinder -> {
			OptionsDialog dlg = new OptionsDialog(mCoolReader, OptionsDialog.Mode.TTS, null, null, ttsbinder);
			dlg.show();
		}));
		stopButton.setOnClickListener(v -> stopAndClose());


		// setup audiobook speed && volume seek bars
		mAudioProgressTextView = panel.findViewById(R.id.tts_lbl_audio_progress);
		mAudioProgressTextView.setVisibility(View.GONE);

		// setup speed && volume seek bars
		mVolumeTextView = panel.findViewById(R.id.tts_lbl_volume);
		mSpeedTextView = panel.findViewById(R.id.tts_lbl_speed);
		mSpeedTextView.setText(String.format(Locale.getDefault(), "%s (x%.2f)", context.getString(R.string.tts_rate), speechRateFromPercent(50)));

		mSbSpeed = panel.findViewById(R.id.tts_sb_speed);
		mSbVolume = panel.findViewById(R.id.tts_sb_volume);

		mSbSpeed.setMax(100);
		mSbSpeed.setProgress(50);
		mSbVolume.setMax(100);
		mSbVolume.setProgress(0);
		mSbSpeed.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
			int mProgress;
			@Override
			public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
				mProgress = progress;
				float rate = speechRateFromPercent(progress);
				mSpeedTextView.setText(String.format(Locale.getDefault(), "%s (x%.2f)", context.getString(R.string.tts_rate), rate));
			}

			@Override
			public void onStartTrackingTouch(SeekBar seekBar) {
			}

			@Override
			public void onStopTrackingTouch(SeekBar seekBar) {
				mCoolReader.setSetting(PROP_APP_TTS_SPEED, String.valueOf(mProgress), true);
			}
		});
		btnDecVolume = panel.findViewById(R.id.btn_dec_volume);
		btnDecVolume.setOnTouchListener(new RepeatOnTouchListener(500, 150,
				view -> mSbVolume.setProgress(mSbVolume.getProgress() - 1)));
		btnIncVolume = panel.findViewById(R.id.btn_inc_volume);
		btnIncVolume.setOnTouchListener(new RepeatOnTouchListener(500, 150, view -> mSbVolume.setProgress(mSbVolume.getProgress() + 1)));

		btnDecSpeed = panel.findViewById(R.id.btn_dec_speed);
		btnDecSpeed.setOnTouchListener(new RepeatOnTouchListener(500, 150, view -> {
			mSbSpeed.setProgress(mSbSpeed.getProgress() - 1);
			mCoolReader.setSetting(PROP_APP_TTS_SPEED, String.valueOf(mSbSpeed.getProgress()), true);
		}));
		btnIncSpeed = panel.findViewById(R.id.btn_inc_speed);
		btnIncSpeed.setOnTouchListener(new RepeatOnTouchListener(500, 150, view -> {
			mSbSpeed.setProgress(mSbSpeed.getProgress() + 1);
			mCoolReader.setSetting(PROP_APP_TTS_SPEED, String.valueOf(mSbSpeed.getProgress()), true);
		}));

		panel.measure(ViewGroup.LayoutParams.FILL_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		panel.setFocusable(true);
		panel.setEnabled(true);
		panel.setOnKeyListener((v, keyCode, event) -> {
			if ( event.getAction()==KeyEvent.ACTION_UP ) {
				switch ( keyCode ) {
				case KeyEvent.KEYCODE_VOLUME_DOWN:
				case KeyEvent.KEYCODE_VOLUME_UP:
					return true;
				case KeyEvent.KEYCODE_BACK:
					stopAndClose();
					return true;
//					case KeyEvent.KEYCODE_DPAD_LEFT:
//					case KeyEvent.KEYCODE_DPAD_UP:
//						//mReaderView.findNext(pattern, true, caseInsensitive);
//						return true;
//					case KeyEvent.KEYCODE_DPAD_RIGHT:
//					case KeyEvent.KEYCODE_DPAD_DOWN:
//						//mReaderView.findNext(pattern, false, caseInsensitive);
//						return true;
				}
			} else if ( event.getAction()==KeyEvent.ACTION_DOWN ) {
				switch ( keyCode ) {
				case KeyEvent.KEYCODE_VOLUME_DOWN: {
					int p = mSbVolume.getProgress() - 1;
					if ( p<0 )
						p = 0;
					mSbVolume.setProgress(p);
					return true;
				}
				case KeyEvent.KEYCODE_VOLUME_UP:
					int p = mSbVolume.getProgress() + 1;
					if ( p > mSbVolume.getMax() )
						p = mSbVolume.getMax();
					mSbVolume.setProgress(p);
					return true;
				}
				if ( keyCode == KeyEvent.KEYCODE_BACK) {
					return true;
				}
			}
			return false;
		});

		mWindow.setOnDismissListener(() -> {
			if ( !mClosed)
				stopAndClose();
		});

		mWindow.setBackgroundDrawable(new BitmapDrawable());
		mWindow.setWidth(WindowManager.LayoutParams.FILL_PARENT);
		mWindow.setHeight(WindowManager.LayoutParams.FILL_PARENT);
		mWindow.setFocusable(true);
		mWindow.setTouchable(true);
		mWindow.setOutsideTouchable(true);
		mWindow.setContentView(panel);

		hideSystemNavBar(panel);

		int [] location = new int[2];
		anchor.getLocationOnScreen(location);

		mWindow.showAtLocation(anchor, Gravity.TOP | Gravity.CENTER_HORIZONTAL, location[0], location[1] + anchor.getHeight() - panel.getHeight());

		setReaderMode();

		if (null == mBookTitle)
			mBookTitle = "";
		if (null == mBookAuthors)
			mBookAuthors = "";
		if (null == mBookLanguage) {
			log.e("Failed to detect book's language!");
		}

		// Start the foreground service to make this app also foreground,
		// even if the main activity is in the background.
		// https://developer.android.com/about/versions/oreo/background#services
		Intent intent = new Intent(TTSControlService.TTS_CONTROL_ACTION_PREPARE, Uri.EMPTY, coolReader, TTSControlService.class);
		Bundle data = new Bundle();
		data.putString("bookAuthors", mBookAuthors);
		data.putString("bookTitle", mBookTitle);
		intent.putExtras(data);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
			coolReader.startForegroundService(intent);
		else
			coolReader.startService(intent);

		panel.requestFocus();

		// All tasks bellow after service start
		// Fetch book's metadata
		BookInfo bookInfo = mReaderView.getBookInfo();
		wordTimingFile = null;
		sentenceInfoFile = null;
		sentenceTimingCacheFile = null;
		if (null != bookInfo) {
			FileInfo fileInfo = bookInfo.getFileInfo();
			if (null != fileInfo) {
				mBookAuthors = fileInfo.authors;
				mBookTitle = fileInfo.title;
				mBookLanguage = fileInfo.language;
				mBookCover = Bitmap.createBitmap(MEDIA_COVER_WIDTH, MEDIA_COVER_HEIGHT, Bitmap.Config.RGB_565);
				Services.getCoverpageManager().drawCoverpageFor(mCoolReader.getDB(), fileInfo, mBookCover, true,
						(file, bitmap) -> mTTSControl.bind(ttsbinder -> ttsbinder.setMediaItemInfo(mBookAuthors, mBookTitle, bitmap)));
				String pathName = fileInfo.getPathName();
				String wordTimingPath = pathName.replaceAll("\\.\\w+$", ".wordtiming");
				String sentenceInfoPath = pathName.replaceAll("\\.\\w+$", ".sentenceinfo");
				String sentenceTimingCachePath = pathName.replaceAll("\\.\\w+$", ".sentencetimingcache");
				if(wordTimingPath.matches(".*\\.wordtiming$")){
					wordTimingFile = new File(wordTimingPath);
					sentenceInfoFile = new File(sentenceInfoPath);
					sentenceTimingCacheFile = new File(sentenceTimingCachePath);
				}
			}
		}
		// Show volume
		mTTSControl.bind(ttsbinder -> ttsbinder.retrieveVolume((current, max) -> {
			mSbVolume.setMax(max);
			mSbVolume.setProgress(current);
		}));
		mSbVolume.setOnSeekBarChangeListener(new OnSeekBarChangeListener() {
			@Override
			public void onProgressChanged(SeekBar seekBar, int progress,
										  boolean fromUser) {
				if (mSbVolume.getMax() < 1)
					return;
				mVolumeTextView.setText(String.format(Locale.getDefault(), "%s (%d%%)", context.getString(R.string.tts_volume), 100*progress/seekBar.getMax()));
				if (fromUser)
					mTTSControl.bind(ttsbinder -> ttsbinder.setVolume(progress));
			}

			@Override
			public void onStartTrackingTouch(SeekBar seekBar) {
			}

			@Override
			public void onStopTrackingTouch(SeekBar seekBar) {
			}
		});
		// And finally, setup status change handler
		setupSpeechStatusHandler();
	}

	public void initAudiobookWordTimings(InitAudiobookWordTimingsCallback callback){
		audioBookPosHandler.removeCallbacks(audioBookPosRunnable);

		if(allowUseAudiobook && wordTimingFile != null && wordTimingFile.exists()){
			if(wordTimingCalcHandler == null){
				if(wordTimingCalcHandlerThread == null){
					wordTimingCalcHandlerThread = new HandlerThread("word-timing-calc-handler");
					wordTimingCalcHandlerThread.start();
				}
				Looper wordTimingCalcLooper = wordTimingCalcHandlerThread.getLooper();
				wordTimingCalcHandler = new Handler(wordTimingCalcLooper);
			}

			mPlayPauseButton.setVisibility(View.GONE);
			backButton.setVisibility(View.GONE);
			forwardButton.setVisibility(View.GONE);
			stopButton.setVisibility(View.GONE);
			optionsButton.setVisibility(View.GONE);

			wordTimingCalcHandler.removeCallbacksAndMessages(null);
			mCoolReader.showToast("matching audiobook word timings");
			wordTimingCalcHandler.post(
				new Runnable() {
						public void run() {
							if (mClosed)
								return;
							List<SentenceInfo> allSentences = SentenceInfoCache.maybeReadCache(sentenceInfoFile);
							if(allSentences == null){
								allSentences = mReaderView.getAllSentences();
								SentenceInfoCache.maybeWriteCache(sentenceInfoFile, allSentences);
							}
							if (mClosed)
								return;
							wordTimingAudiobookMatcher = new WordTimingAudiobookMatcher(wordTimingFile, allSentences);

							wordTimingAudiobookMatcher.maybeReadSentenceTimingCache(sentenceTimingCacheFile);
							if(!wordTimingAudiobookMatcher.isSentenceTimingReady()){
								//can be very long
								wordTimingAudiobookMatcher.parseWordTimingsFile();
								wordTimingAudiobookMatcher.maybeWriteSentenceTimingCache(sentenceTimingCacheFile);
							}
							if (mClosed)
								return;

							moveSelection(ReaderCommand.DCMD_SELECT_FIRST_SENTENCE, null);
							audioBookPosHandler.postDelayed(audioBookPosRunnable, 500);

							BackgroundThread.instance().postGUI(() -> {
								if (mClosed)
									return;
								mPlayPauseButton.setVisibility(View.VISIBLE);
								backButton.setVisibility(View.VISIBLE);
								forwardButton.setVisibility(View.VISIBLE);
								stopButton.setVisibility(View.VISIBLE);
								optionsButton.setVisibility(View.VISIBLE);
							});

							if(callback != null && !mClosed){
								callback.onComplete();
							}
						}
				}
			);
		}else{
			wordTimingAudiobookMatcher = null;
			if(callback != null && !mClosed){
				callback.onComplete();
			}
		}
	}
}
