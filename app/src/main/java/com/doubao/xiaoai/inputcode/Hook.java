package com.doubao.xiaoai.inputcode;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.res.Configuration;
import android.content.Context;
import android.content.DialogInterface;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.UnderlineSpan;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Window;
import android.inputmethodservice.InputMethodService;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.libxposed.api.XposedInterface.ExceptionMode;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam;

public final class Hook extends XposedModule {
    private static final String TAG = "XiaoAiInputCode";
    private static final String TARGET_PACKAGE = "com.xiaomi.type";
    private static final String PHRASE_PACKAGE = "com.miui.phrase";
    private static final String PROVIDER_URI = "content://io.github.gxl946.hyperphrase.phrases";
    private static final String PHRASE_BRIDGE_URI = "content://miui.phrase/xiaoai_codes";
    private static final String SETTINGS_URI = PROVIDER_URI + "/settings";
    private static final String PHRASE_PREFS = "xiaoai_phrases";
    private static final String PHRASE_KEY_LINES = "lines";
    private static final String MARKER = "__XIAOAI_INPUT_CODE__";
    private static final long CACHE_MS = 1500L;

    private static volatile Map<String, String> cachedPhrases = Collections.emptyMap();
    private static volatile long lastLoadAt = 0L;
    private static volatile long lastQueryErrorAt = 0L;
    private static volatile String lastLoggedCode = "";
    private static final Map<Object, PhraseCodeState> EDITOR_STATES = new WeakHashMap<>();
    private static volatile boolean clipboardPanelHooked = false;
    private static volatile String clipboardHookLastNote = "";
    private static volatile InputMethodService activeImeService = null;
    private static volatile PopupWindow activePhraseOverlay = null;
    private static volatile EditText overlayActiveField = null;
    private static volatile EditText overlayCodeEdit = null;
    private static volatile EditText overlayComposingField = null;
    private static volatile Object overlayComposingSpan = null;
    private static volatile int overlayCompStart = -1;
    private static volatile int overlayCompEnd = -1;
    private volatile boolean overlayInputHooked = false;
    private static volatile InputMethodService overlayImeService = null;
    private static final List<Object[]> overlaySavedConnFields = new ArrayList<>();

    private static final class PhraseCodeState {
        EditText phraseEdit;
        EditText codeEdit;
        String code = "";
        String originalCode = "";
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (PHRASE_PACKAGE.equals(param.getPackageName())) {
            try {
                hookSystemPhrase(param.getClassLoader());
                hookPhraseBridge(param.getClassLoader());
                hookPhraseEditor(param.getClassLoader());
                Log.i(TAG, "loaded for " + PHRASE_PACKAGE);
                log(Log.INFO, TAG, "loaded for " + PHRASE_PACKAGE);
            } catch (Throwable t) {
                Log.e(TAG, "phrase init failed", t);
                log(Log.ERROR, TAG, "phrase init failed", t);
            }
            return;
        }
        if (!TARGET_PACKAGE.equals(param.getPackageName())) {
            return;
        }
        try {
            ClassLoader cl = param.getClassLoader();
            Class<?> in0 = Class.forName("in0", false, cl);
            Class<?> cb2 = Class.forName("cb2", false, cl);
            Class<?> m73 = Class.forName("m73", false, cl);
            Class<?> o73 = Class.forName("o73", false, cl);
            Class<?> gk3 = Class.forName("gk3", false, cl);
            Class<?> df3 = Class.forName("df3", false, cl);
            Class<?> cg2 = Class.forName("cg2", false, cl);

            Method update1 = findMethod(in0, "e", 4);
            hook(update1).setId("xiaoai-inputcode-in0-e").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    injectInto(chain.getThisObject());
                } catch (Throwable t) {
                    log(Log.ERROR, TAG, "inject e failed", t);
                }
                return result;
            });

            Method update2 = findMethod(in0, "f", 1);
            hook(update2).setId("xiaoai-inputcode-in0-f").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    injectInto(chain.getThisObject());
                } catch (Throwable t) {
                    log(Log.ERROR, TAG, "inject f failed", t);
                }
                return result;
            });

            Method update3 = findMethod(cb2, "q", 5, true);
            hook(update3).setId("xiaoai-inputcode-cb2-q").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object cb2Obj = chain.getArg(0);
                    Object in0Obj = getFieldValue(cb2Obj, "a");
                    injectInto(in0Obj);
                    syncCandidateManagerWithIn0(cb2Obj, in0Obj);
                } catch (Throwable t) {
                    log(Log.ERROR, TAG, "inject q failed", t);
                }
                return result;
            });

            try {
                Method cmUpdate = findMethod(gk3, "x0", 3, true);
                hook(cmUpdate).setId("xiaoai-inputcode-gk3-x0").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object service = chain.getArg(0);
                        Object in0Obj = getFieldValue(service, "decodingInfo");
                        injectInto(in0Obj);
                        Object candidateManager = getFieldValue(service, "candidateManager");
                        syncCandidateManagerWithIn0(candidateManager, in0Obj);
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "inject x0 failed", t);
                    }
                    return result;
                });
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook gk3.x0 failed", t);
            }

            try {
                Method commitJob = findMethod(df3, "j", 4, true);
                hook(commitJob).setId("xiaoai-inputcode-df3-j").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        Object svc = chain.getArg(0);
                        Object idxArg = chain.getArg(1);
                        int idx = idxArg instanceof Integer ? (Integer) idxArg : -1;
                        List<?> in0List = getShownList(svc);
                        List<?> cb2List = null;
                        Object candidateManager = getFieldValue(svc, "candidateManager");
                        if (candidateManager != null) {
                            Object v = getStateValue(getFieldValue(candidateManager, "i"));
                            if (v instanceof List) cb2List = (List<?>) v;
                        }
                        log(Log.INFO, TAG, "df3j idx=" + idx
                                + " pending=" + safeCandidateText(PENDING_FIX_CAND)
                                + " in0@=" + safeCandidateText(atIndex(in0List, idx))
                                + " cb2@=" + safeCandidateText(atIndex(cb2List, idx))
                                + " in0=" + listHead(in0List, 4)
                                + " cb2=" + listHead(cb2List, 4));
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "df3j log failed", t);
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook df3.j failed", t);
            }

            try {
                Method commitText = findMethod(cg2, "d", 1);
                hook(commitText).setId("xiaoai-inputcode-cg2-d").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object self = chain.getThisObject();
                    Object arg = chain.getArg(0);
                    String incoming = arg instanceof String ? (String) arg : String.valueOf(arg);
                    try {
                        synchronized (PENDING_LOCK) {
                            long now = SystemClock.elapsedRealtime();
                            if (PENDING_FIX_TEXT != null && now - PENDING_FIX_AT < 800L) {
                                String expected = PENDING_FIX_TEXT;
                                PENDING_FIX_TEXT = null;
                                PENDING_FIX_CAND = null;
                                PENDING_FIX_AT = 0L;
                                if (!expected.equals(incoming)) {
                                    log(Log.INFO, TAG, "commit fix " + safeLogText(incoming) + " -> " + safeLogText(expected));
                                    return chain.proceedWith(self, new Object[]{expected});
                                }
                                log(Log.INFO, TAG, "commit ok " + safeLogText(incoming));
                                return chain.proceed();
                            }
                        }
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "commit fix failed", t);
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook cg2.d failed", t);
            }

            try {
                Method candidateTextOf = findMethod(cb2, "m", 1);
                hook(candidateTextOf).setId("xiaoai-inputcode-cb2-m").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        Object arg = chain.getArg(0);
                        if (arg instanceof Integer) {
                            Object self = chain.getThisObject();
                            int index = (Integer) arg;
                            Object in0Obj = getFieldValue(self, "a");
                            Object cb2List = index >= 0 ? getStateValue(getFieldValue(self, "i")) : null;
                            boolean oursInCb2 = cb2List instanceof List
                                    && index < ((List<?>) cb2List).size()
                                    && isOurCandidate(((List<?>) cb2List).get(index));
                            // 原生提交从这里取候选文本。如果它自己那份列表和展示列表不同步，
                            // 就会把相邻候选上屏。这里以展示列表为准取词。
                            List<?> shown = in0Obj == null ? null
                                    : (getStateValue(getFieldValue(in0Obj, "a")) instanceof List
                                            ? (List<?>) getStateValue(getFieldValue(in0Obj, "a")) : null);
                            Object cb2Cand = cb2List instanceof List && index >= 0 && index < ((List<?>) cb2List).size()
                                    ? ((List<?>) cb2List).get(index) : null;
                            Object shownCand = shown != null && index >= 0 && index < shown.size() ? shown.get(index) : null;
                            log(Log.INFO, TAG, "cb2.m idx=" + index
                                    + " cb2=" + safeCandidateText(cb2Cand) + (isOurCandidate(cb2Cand) ? "[OUR]" : "")
                                    + " shown=" + safeCandidateText(shownCand) + (isOurCandidate(shownCand) ? "[OUR]" : "")
                                    + " cb2N=" + (cb2List instanceof List ? ((List<?>) cb2List).size() : -1)
                                    + " shownN=" + (shown != null ? shown.size() : -1));
                            // 点击下标已经在 hookClick 里换算成原生列表下标，这里不再二次替换文本
                        }
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "candidate text handle failed", t);
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook cb2.m failed", t);
            }

            hookClick(m73, "a", "c", "xiaoai-inputcode-m73");
            hookClick(o73, "c", "b", "xiaoai-inputcode-o73");
            hookPhraseContentQuery();
            hookInputMethod(cl);

            Log.i(TAG, "loaded for " + TARGET_PACKAGE);
            log(Log.INFO, TAG, "loaded for " + TARGET_PACKAGE);
        } catch (Throwable t) {
            Log.e(TAG, "init failed", t);
            log(Log.ERROR, TAG, "init failed", t);
        }
    }

    private void hookPhraseContentQuery() throws Exception {
        // 模块短语已写入系统 phrase.db，不再向列表注入伪造行
        Log.i(TAG, "phrase content merge disabled");
    }

    private static Cursor mergePhraseCursor(Cursor original, String[] projection, List<String> phrases) {
        ArrayList<String> columns = new ArrayList<>();
        if (projection != null) {
            for (String column : projection) {
                if (column != null && !columns.contains(column)) columns.add(column);
            }
        }
        if (original != null) {
            String[] names = original.getColumnNames();
            if (names != null) {
                for (String column : names) {
                    if (column != null && !columns.contains(column)) columns.add(column);
                }
            }
        }
        for (String needed : new String[]{"_id", "sync_id", "e_tag", "words", "status"}) {
            if (!columns.contains(needed)) columns.add(needed);
        }
        int wordsIndex = columns.indexOf("words");
        ArrayList<Object[]> originalRows = new ArrayList<>();
        Set<String> existing = new HashSet<>();
        if (original != null) {
            try {
                if (original.moveToFirst()) {
                    do {
                        Object[] row = new Object[columns.size()];
                        for (int i = 0; i < columns.size(); i++) {
                            int idx = original.getColumnIndex(columns.get(i));
                            if (idx >= 0 && !original.isNull(idx)) {
                                switch (original.getType(idx)) {
                                    case Cursor.FIELD_TYPE_INTEGER:
                                        row[i] = original.getLong(idx);
                                        break;
                                    case Cursor.FIELD_TYPE_FLOAT:
                                        row[i] = original.getDouble(idx);
                                        break;
                                    case Cursor.FIELD_TYPE_BLOB:
                                        row[i] = original.getBlob(idx);
                                        break;
                                    default:
                                        row[i] = original.getString(idx);
                                        break;
                                }
                            }
                        }
                        Object words = row[wordsIndex];
                        if (words instanceof String) existing.add((String) words);
                        originalRows.add(row);
                    } while (original.moveToNext());
                }
            } finally {
                original.close();
            }
        }
        MatrixCursor out = new MatrixCursor(columns.toArray(new String[0]));
        int injected = 0;
        for (String phrase : phrases) {
            if (phrase == null || phrase.length() == 0 || existing.contains(phrase)) continue;
            Object[] row = new Object[columns.size()];
            for (int i = 0; i < columns.size(); i++) {
                String column = columns.get(i);
                if ("_id".equals(column)) row[i] = -1000000L - injected;
                else if ("sync_id".equals(column)) row[i] = "xiaoai_inputcode_" + injected;
                else if ("e_tag".equals(column)) row[i] = 0L;
                else if ("words".equals(column)) row[i] = phrase;
                else if ("status".equals(column)) row[i] = 0;
            }
            out.addRow(row);
            existing.add(phrase);
            injected++;
        }
        for (Object[] row : originalRows) out.addRow(row);
        if (injected > 0) Log.i(TAG, "injectedPhraseRows=" + injected);
        return out;
    }

    private void hookPhraseBridge(ClassLoader cl) throws Exception {
        final Class<?> provider = Class.forName("com.miui.provider.PhraseProvider", false, cl);
        hook(findMethod(provider, "query", 5)).setId("xiaoai-phrase-bridge-query")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object uriArg = chain.getArg(0);
                    String uriText = String.valueOf(uriArg);
                    if (uriArg instanceof Uri && uriText.contains("xiaoai_codes")) {
                        String lines = "";
                        try {
                            Context app = currentApplication();
                            if (app != null) {
                                lines = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE)
                                        .getString(PHRASE_KEY_LINES, "");
                            }
                        } catch (Throwable t) {
                            Log.e(TAG, "read phrase bridge failed", t);
                        }
                        MatrixCursor cursor = new MatrixCursor(new String[]{"lines"});
                        cursor.addRow(new Object[]{lines});
                        return cursor;
                    }
                    return chain.proceed();
                });

        hook(findMethod(provider, "call", 3)).setId("xiaoai-phrase-bridge-call")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    String method = String.valueOf(chain.getArg(0));
                    Object extrasArg = chain.getArg(2);
                    Bundle extras = extrasArg instanceof Bundle ? (Bundle) extrasArg : new Bundle();
                    if ("xiaoai_sync".equals(method)) {
                        return handleXiaoAiSync(extras);
                    }
                    if ("xiaoai_list".equals(method)) {
                        return handleXiaoAiList();
                    }
                    if ("xiaoai_upsert_phrase".equals(method)) {
                        return handleXiaoAiUpsert(extras);
                    }
                    if ("xiaoai_delete_phrase".equals(method)) {
                        return handleXiaoAiDelete(extras);
                    }
                    if ("xiaoai_settings".equals(method)) {
                        boolean ok = false;
                        try {
                            Context app = currentApplication();
                            if (app != null) {
                                SharedPreferences.Editor ed = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE).edit();
                                if (extras.containsKey("codes_enabled")) ed.putBoolean("codes_enabled", extras.getBoolean("codes_enabled", true));
                                if (extras.containsKey("slide_enabled")) ed.putBoolean("slide_enabled", extras.getBoolean("slide_enabled", true));
                                ok = ed.commit();
                                lastLoadAt = 0L;
                            }
                        } catch (Throwable t) {
                            Log.e(TAG, "save phrase settings failed", t);
                        }
                        Bundle sr = new Bundle();
                        sr.putBoolean("ok", ok);
                        return sr;
                    }
                    return chain.proceed();
                });

        // 在系统常用语里修改/删除时，同步维护输入码映射
        hook(findMethod(provider, "update", 4)).setId("xiaoai-phrase-sync-update")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    java.util.List<String> oldWords = new ArrayList<>();
                    try {
                        oldWords = queryDbWordsForSelection(chain.getArg(0), chain.getArg(2), chain.getArg(3));
                    } catch (Throwable ignored) {
                    }
                    Object result = chain.proceed();
                    try {
                        Object cvArg = chain.getArg(1);
                        int newStatus = -1;
                        String newWords = null;
                        if (cvArg instanceof ContentValues) {
                            ContentValues cv = (ContentValues) cvArg;
                            if (cv.containsKey("status")) newStatus = cv.getAsInteger("status");
                            newWords = cv.getAsString("words");
                        }
                        adjustCodesForRows(oldWords, newWords, newStatus == 1);
                    } catch (Throwable t) {
                        Log.e(TAG, "sync code update failed", t);
                    }
                    return result;
                });
        hook(findMethod(provider, "delete", 3)).setId("xiaoai-phrase-sync-delete")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    java.util.List<String> oldWords = new ArrayList<>();
                    try {
                        oldWords = queryDbWordsForSelection(chain.getArg(0), chain.getArg(1), chain.getArg(2));
                    } catch (Throwable ignored) {
                    }
                    Object result = chain.proceed();
                    try {
                        adjustCodesForRows(oldWords, null, true);
                    } catch (Throwable t) {
                        Log.e(TAG, "sync code delete failed", t);
                    }
                    return result;
                });
    }

    private static Bundle handleXiaoAiSync(Bundle extras) {
        String lines = extras.getString("lines", "");
        boolean ok = false;
        Context app = null;
        try {
            app = currentApplication();
            if (app != null) {
                SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                String existing = sp.getString(PHRASE_KEY_LINES, "");
                String merged = existing;
                for (Map.Entry<String, String> e : parseLines(lines).entrySet()) {
                    merged = upsertLine(merged, e.getKey(), e.getValue());
                }
                sp.edit().putString(PHRASE_KEY_LINES, merged).commit();
                SQLiteDatabase db = openPhraseDb(app);
                if (db != null) {
                    try {
                        for (Map.Entry<String, String> e : parseLines(lines).entrySet()) {
                            upsertDbPhrase(db, e.getValue());
                        }
                        ok = true;
                    } finally {
                        db.close();
                    }
                }
                lastLoadAt = 0L;
                try {
                    app.getContentResolver().notifyChange(Uri.parse("content://miui.phrase/phrase"), null);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "xiaoai sync failed", t);
        }
        Log.i(TAG, "module sync saved ok=" + ok + " len=" + lines.length());
        Bundle res = new Bundle();
        res.putBoolean("ok", ok);
        res.putString("lines", lines);
        return res;
    }

    private static Bundle handleXiaoAiList() {
        Bundle res = new Bundle();
        ArrayList<String> words = new ArrayList<>();
        long[] ids = new long[0];
        Context app = null;
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            app = currentApplication();
            if (app != null) {
                db = openPhraseDb(app);
                if (db != null) {
                    c = db.rawQuery("SELECT _id, words FROM phrase WHERE status != 1 ORDER BY _id ASC", null);
                    ArrayList<Long> idList = new ArrayList<>();
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        String w = c.getString(1);
                        if (w == null || w.length() == 0) continue;
                        idList.add(id);
                        words.add(w);
                    }
                    ids = new long[idList.size()];
                    for (int i = 0; i < idList.size(); i++) ids[i] = idList.get(i);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "xiaoai list failed", t);
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        res.putStringArrayList("words", words);
        res.putLongArray("ids", ids);
        res.putBoolean("ok", true);
        return res;
    }

    private static Bundle handleXiaoAiUpsert(Bundle extras) {
        Bundle res = new Bundle();
        boolean ok = false;
        long newId = extras.getLong("id", 0L);
        String words = extras.getString("words", "");
        String code = normalizeCode(extras.getString("code", ""));
        String oldWords = extras.getString("old_words", "");
        String oldCode = normalizeCode(extras.getString("old_code", ""));
        Context app = null;
        SQLiteDatabase db = null;
        try {
            app = currentApplication();
            if (app != null && words != null && words.trim().length() > 0) {
                words = words.trim();
                db = openPhraseDb(app);
                if (db != null) {
                    if (newId > 0) {
                        ContentValues cv = new ContentValues();
                        cv.put("words", words);
                        cv.put("status", 0);
                        db.update("phrase", cv, "_id = ?", new String[]{String.valueOf(newId)});
                    } else {
                        ContentValues cv = new ContentValues();
                        cv.put("words", words);
                        cv.put("status", 0);
                        long inserted = db.insertWithOnConflict("phrase", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                        if (inserted > 0) {
                            newId = inserted;
                        } else {
                            Cursor c = db.rawQuery("SELECT _id FROM phrase WHERE words = ? LIMIT 1", new String[]{words});
                            if (c != null) {
                                if (c.moveToFirst()) newId = c.getLong(0);
                                c.close();
                            }
                        }
                    }
                    SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                    String lines = sp.getString(PHRASE_KEY_LINES, "");
                    if (oldCode.length() > 0 && !oldCode.equals(code)) {
                        lines = removeLine(lines, oldCode);
                    }
                    if (oldWords.length() > 0 && !oldWords.equals(words)) {
                        lines = replacePhraseValue(lines, oldWords, words);
                    }
                    if (code.length() > 0) {
                        lines = upsertLine(lines, code, words);
                    } else if (oldCode.length() > 0 && oldWords.equals(words)) {
                        lines = removeLine(lines, oldCode);
                    }
                    sp.edit().putString(PHRASE_KEY_LINES, lines).commit();
                    ok = true;
                    lastLoadAt = 0L;
                    try {
                        app.getContentResolver().notifyChange(Uri.parse("content://miui.phrase/phrase"), null);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "xiaoai upsert failed", t);
        } finally {
            if (db != null) db.close();
        }
        res.putBoolean("ok", ok);
        res.putLong("id", newId);
        Log.i(TAG, "xiaoai upsert ok=" + ok + " id=" + newId + " code=" + code);
        return res;
    }

    private static Bundle handleXiaoAiDelete(Bundle extras) {
        Bundle res = new Bundle();
        boolean ok = false;
        long id = extras.getLong("id", 0L);
        String words = extras.getString("words", "");
        String code = normalizeCode(extras.getString("code", ""));
        Context app = null;
        SQLiteDatabase db = null;
        try {
            app = currentApplication();
            if (app != null) {
                db = openPhraseDb(app);
                if (db != null) {
                    if (id > 0) db.delete("phrase", "_id = ?", new String[]{String.valueOf(id)});
                    SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                    String lines = sp.getString(PHRASE_KEY_LINES, "");
                    if (code.length() > 0) lines = removeLine(lines, code);
                    if (words.length() > 0) lines = removePhraseValue(lines, words);
                    sp.edit().putString(PHRASE_KEY_LINES, lines).commit();
                    ok = true;
                    lastLoadAt = 0L;
                    try {
                        app.getContentResolver().notifyChange(Uri.parse("content://miui.phrase/phrase"), null);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "xiaoai delete failed", t);
        } finally {
            if (db != null) db.close();
        }
        res.putBoolean("ok", ok);
        Log.i(TAG, "xiaoai delete ok=" + ok + " id=" + id);
        return res;
    }

    private static SQLiteDatabase openPhraseDb(Context app) {
        try {
            File f = app.getDatabasePath("phrase.db");
            if (f != null && f.exists()) {
                return SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READWRITE);
            }
        } catch (Throwable t) {
            Log.e(TAG, "open phrase db failed", t);
        }
        return null;
    }

    private static void upsertDbPhrase(SQLiteDatabase db, String words) {
        if (db == null || words == null || words.trim().length() == 0) return;
        String w = words.trim();
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT _id, status FROM phrase WHERE words = ? LIMIT 1", new String[]{w});
            if (c != null && c.moveToFirst()) {
                if (c.getInt(1) == 1) {
                    ContentValues cv = new ContentValues();
                    cv.put("status", 0);
                    db.update("phrase", cv, "_id = ?", new String[]{String.valueOf(c.getLong(0))});
                }
                return;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        ContentValues cv = new ContentValues();
        cv.put("words", w);
        cv.put("status", 0);
        db.insertWithOnConflict("phrase", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    private static java.util.List<String> queryDbWordsForSelection(Object uriArg, Object selectionArg,
                                                                  Object argsArg) {
        java.util.List<String> out = new ArrayList<>();
        String uriText = String.valueOf(uriArg);
        if (!uriText.contains("content://miui.phrase/phrase")) return out;
        Context app;
        try {
            app = currentApplication();
        } catch (Throwable t) {
            return out;
        }
        if (app == null) return out;
        SQLiteDatabase db = openPhraseDb(app);
        if (db == null) return out;
        Cursor c = null;
        try {
            String sel = selectionArg == null ? null : String.valueOf(selectionArg);
            String[] args = argsArg instanceof String[] ? (String[]) argsArg : null;
            c = db.query("phrase", new String[]{"words"}, sel, args, null, null, null);
            while (c.moveToNext()) {
                String w = c.getString(0);
                if (w != null && w.length() > 0) out.add(w);
            }
        } catch (Throwable t) {
            Log.e(TAG, "query old words failed", t);
        } finally {
            if (c != null) c.close();
            db.close();
        }
        return out;
    }

    private static void adjustCodesForRows(java.util.List<String> oldWords, String newWords, boolean deleted) {
        if (oldWords == null || oldWords.isEmpty()) return;
        Context app;
        try {
            app = currentApplication();
        } catch (Throwable t) {
            return;
        }
        if (app == null) return;
        SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
        String lines = sp.getString(PHRASE_KEY_LINES, "");
        String updated = lines;
        for (String old : oldWords) {
            if (old == null || old.length() == 0) continue;
            if (deleted) {
                updated = removePhraseValue(updated, old);
            } else if (newWords != null && newWords.length() > 0 && !old.equals(newWords)) {
                updated = replacePhraseValue(updated, old, newWords);
            }
        }
        if (!updated.equals(lines)) {
            sp.edit().putString(PHRASE_KEY_LINES, updated).commit();
            lastLoadAt = 0L;
        }
    }

    private static String replacePhraseValue(String lines, String oldPhrase, String newPhrase) {
        if (lines == null || lines.length() == 0 || oldPhrase == null || newPhrase == null) return lines;
        StringBuilder sb = new StringBuilder();
        String[] arr = lines.split("\r?\n", -1);
        boolean first = true;
        for (String raw : arr) {
            String out = raw;
            int eq = raw.indexOf('=');
            if (!raw.trim().startsWith("#") && eq > 0) {
                String val = raw.substring(eq + 1).trim();
                if (oldPhrase.equals(val)) {
                    out = raw.substring(0, eq) + "=" + newPhrase;
                }
            }
            if (!first) sb.append('\n');
            first = false;
            sb.append(out);
        }
        return sb.toString();
    }

    private static String removePhraseValue(String lines, String phrase) {
        if (lines == null || lines.length() == 0 || phrase == null) return lines;
        StringBuilder sb = new StringBuilder();
        for (String raw : lines.split("\r?\n", -1)) {
            int eq = raw.indexOf('=');
            boolean drop = false;
            if (!raw.trim().startsWith("#") && eq > 0) {
                String val = raw.substring(eq + 1).trim();
                if (phrase.equals(val)) drop = true;
            }
            if (drop) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(raw);
        }
        return sb.toString();
    }

    private void hookPhraseEditor(ClassLoader cl) throws Exception {
        Class<?> addCls = Class.forName("com.miui.phrase.AddPhraseActivity", false, cl);
        Method onCreate = findMethod(addCls, "onCreate", 1);
        hook(onCreate).setId("xiaoai-phrase-editor-create").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            try {
                redirectPhraseEditor(chain.getThisObject());
            } catch (Throwable t) {
                Log.e(TAG, "install phrase editor failed", t);
            }
            return result;
        });
        Method onClick = findMethod(addCls, "onClick", 2);
        hook(onClick).setId("xiaoai-phrase-editor-click").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object activity = chain.getThisObject();
            Object whichArg = chain.getArg(1);
            int which = whichArg instanceof Integer ? (Integer) whichArg : -99;
            PhraseCodeState state = EDITOR_STATES.get(activity);
            Object result = chain.proceed();
            if (which == -1 && state != null) {
                try {
                    String phrase = state.phraseEdit != null
                            ? state.phraseEdit.getText().toString().trim() : "";
                    String code = normalizeCode(state.codeEdit != null
                            ? state.codeEdit.getText().toString() : state.code);
                    if (phrase.length() > 0 && activity instanceof Context) {
                        Context ctx = (Context) activity;
                        if (state.originalCode.length() > 0 && !state.originalCode.equals(code)) {
                            callPhraseProvider(ctx, "remove_code", state.originalCode, "");
                        }
                        if (code.length() > 0) {
                            callPhraseProvider(ctx, "upsert_phrase", code, phrase);
                        }
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "save phrase code failed", t);
                }
            }
            return result;
        });

        try {
            Class<?> listCls = Class.forName("com.miui.phrase.PhraseEditActivity", false, cl);
            Method listCreate = findMethod(listCls, "onCreate", 1);
            hook(listCreate).setId("xiaoai-phrase-list-create").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    installPhraseListBadges(chain.getThisObject());
                } catch (Throwable t) {
                    Log.e(TAG, "install phrase list badges failed", t);
                }
                return result;
            });
        } catch (Throwable t) {
            Log.e(TAG, "hook phrase list failed", t);
        }
    }

    private void installPhraseListBadges(Object activity) {
        if (!(activity instanceof Context)) {
            return;
        }
        final Context ctx = (Context) activity;
        int listId = ctx.getResources().getIdentifier("rv_list", "id", "com.miui.phrase");
        if (listId == 0) {
            return;
        }
        View listView = null;
        try {
            Method findViewById = activity.getClass().getMethod("findViewById", int.class);
            Object found = findViewById.invoke(activity, listId);
            if (found instanceof View) {
                listView = (View) found;
            }
        } catch (Throwable ignored) {
        }
        if (!(listView instanceof ViewGroup)) {
            return;
        }
        final ViewGroup list = (ViewGroup) listView;
        if ("xiaoai_phrase_list_hooked".equals(list.getTag())) {
            return;
        }
        list.setTag("xiaoai_phrase_list_hooked");
        list.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                try {
                    decoratePhraseList(list, ctx);
                } catch (Throwable ignored) {
                }
                return true;
            }
        });
    }

    private static void decoratePhraseList(ViewGroup list, Context ctx) {
        Map<String, String> codeToPhrase = loadPhrases();
        Map<String, String> phraseToCode = new HashMap<>();
        for (Map.Entry<String, String> e : codeToPhrase.entrySet()) {
            if (e.getValue() != null) {
                phraseToCode.put(e.getValue(), e.getKey());
            }
        }
        boolean night = (ctx.getResources().getConfiguration().uiMode & 48) == 32;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (!(child instanceof ViewGroup)) {
                continue;
            }
            ViewGroup item = (ViewGroup) child;
            ViewGroup wrapper = (ViewGroup) item.findViewWithTag("xiaoai_phrase_code_wrapper");
            if (wrapper == null) {
                TextView src = findText1(item);
                if (src == null) {
                    continue;
                }
                int idx = item.indexOfChild(src);
                LinearLayout.LayoutParams oldLp = src.getLayoutParams() instanceof LinearLayout.LayoutParams
                        ? (LinearLayout.LayoutParams) src.getLayoutParams() : null;
                item.removeView(src);
                LinearLayout vertical = new LinearLayout(ctx);
                vertical.setOrientation(LinearLayout.VERTICAL);
                vertical.setTag("xiaoai_phrase_code_wrapper");
                LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (oldLp != null) {
                    textLp.gravity = oldLp.gravity;
                    textLp.leftMargin = oldLp.leftMargin;
                    textLp.rightMargin = oldLp.rightMargin;
                    textLp.topMargin = oldLp.topMargin;
                    textLp.bottomMargin = oldLp.bottomMargin;
                }
                vertical.addView(src, textLp);
                LinearLayout.LayoutParams wrapLp;
                if (item instanceof LinearLayout && ((LinearLayout) item).getOrientation() == LinearLayout.HORIZONTAL) {
                    wrapLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                } else {
                    wrapLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                }
                item.addView(vertical, idx >= 0 ? idx : 0, wrapLp);
                wrapper = vertical;
            }
            TextView text = findText1(wrapper);
            if (text == null) {
                continue;
            }
            String words = text.getText() == null ? "" : text.getText().toString();
            String code = phraseToCode.get(words);
            View badge = wrapper.findViewWithTag("xiaoai_phrase_code_badge");
            if (code == null || code.length() == 0) {
                if (badge != null && badge.getVisibility() != View.GONE) {
                    badge.setVisibility(View.GONE);
                }
                continue;
            }
            if (badge instanceof ViewGroup) {
                View first = ((ViewGroup) badge).getChildAt(0);
                if (first instanceof TextView) {
                    TextView codeView = (TextView) first;
                    String current = codeView.getText() == null ? "" : codeView.getText().toString();
                    if (!code.equals(current)) {
                        codeView.setText(code);
                    }
                }
                if (badge.getVisibility() != View.VISIBLE) {
                    badge.setVisibility(View.VISIBLE);
                }
                continue;
            }
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setTag("xiaoai_phrase_code_badge");

            GradientDrawable bg = new GradientDrawable();
            bg.setColor(night ? Color.rgb(42, 60, 88) : Color.rgb(232, 240, 255));
            bg.setCornerRadius(dp(ctx, 6));

            TextView codeView = new TextView(ctx);
            codeView.setText(code);
            codeView.setTextSize(12);
            codeView.setTextColor(night ? Color.rgb(150, 190, 255) : Color.rgb(59, 123, 246));
            codeView.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));
            codeView.setBackground(bg);
            row.addView(codeView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView label = new TextView(ctx);
            label.setText("输入码");
            label.setTextSize(12);
            label.setTextColor(night ? Color.rgb(160, 160, 160) : Color.rgb(130, 130, 130));
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.leftMargin = dp(ctx, 6);
            row.addView(label, labelLp);

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(ctx, 6);
            wrapper.addView(row, rowLp);
        }
    }

    private static TextView findText1(ViewGroup item) {
        for (int i = 0; i < item.getChildCount(); i++) {
            View v = item.getChildAt(i);
            if (v instanceof TextView && v.getId() == android.R.id.text1) {
                return (TextView) v;
            }
            if (v instanceof ViewGroup) {
                TextView nested = findText1((ViewGroup) v);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    private void redirectPhraseEditor(Object activity) throws Exception {
        // 直接原地改造系统原版弹窗，不跳转 Activity，避免输入法收起再弹出的闪烁。
        installPhraseEditor(activity);
    }

    private static EditText findPhraseEdit(Object activity) {
        if (!(activity instanceof Context)) {
            return null;
        }
        Context ctx = (Context) activity;
        int editId = ctx.getResources().getIdentifier("phrase_edit", "id", "com.miui.phrase");
        if (editId == 0) {
            editId = 0x7f0a0233;
        }
        Class<?> cls = activity.getClass();
        while (cls != null && cls != Object.class) {
            for (Field field : cls.getDeclaredFields()) {
                try {
                    field.setAccessible(true);
                    Object value = field.get(activity);
                    if (value == null || value == activity) continue;
                    try {
                        Method findView = value.getClass().getMethod("findViewById", int.class);
                        Object candidate = findView.invoke(value, editId);
                        if (candidate instanceof EditText) {
                            return (EditText) candidate;
                        }
                    } catch (Throwable ignored) {
                    }
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }
        return null;
    }

    private void installPhraseEditor(Object activity) throws Exception {
        if (!(activity instanceof Context)) {
            return;
        }
        Context ctx = (Context) activity;
        Object viewObj = findPhraseEdit(activity);
        if (!(viewObj instanceof EditText)) {
            return;
        }
        final EditText phraseEdit = (EditText) viewObj;
        if (!(phraseEdit.getParent() instanceof ViewGroup)) {
            return;
        }
        ViewGroup parent = (ViewGroup) phraseEdit.getParent();
        if (parent.getTag() != null && "xiaoai_phrase_editor".equals(parent.getTag())) {
            return;
        }
        parent.setTag("xiaoai_phrase_editor");

        final PhraseCodeState state = new PhraseCodeState();
        state.phraseEdit = phraseEdit;
        EDITOR_STATES.put(activity, state);

        ViewGroup.LayoutParams oldLp = phraseEdit.getLayoutParams();
        int marginLeft = 0, marginTop = 0, marginRight = 0, marginBottom = 0;
        if (oldLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) oldLp;
            marginLeft = mlp.leftMargin;
            marginTop = mlp.topMargin;
            marginRight = mlp.rightMargin;
            marginBottom = mlp.bottomMargin;
        }

        // 常用语输入框：顶部对齐、4~5 行自适应高度，圆角底和聚焦描边沿用系统原版样式。
        int padLeft = phraseEdit.getPaddingLeft();
        int padRight = phraseEdit.getPaddingRight();
        phraseEdit.setGravity(Gravity.TOP | Gravity.START);
        phraseEdit.setPadding(padLeft, dp(ctx, 15), padRight, dp(ctx, 15));
        phraseEdit.setMinLines(4);
        phraseEdit.setMaxLines(5);
        phraseEdit.setVerticalScrollBarEnabled(true);

        LinearLayout column = new LinearLayout(ctx);
        column.setOrientation(LinearLayout.VERTICAL);
        parent.removeView(phraseEdit);
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        editLp.setMargins(marginLeft, marginTop, marginRight, marginBottom);
        phraseEdit.setLayoutParams(editLp);
        column.addView(phraseEdit);

        boolean night = (ctx.getResources().getConfiguration().uiMode & 48) == 32;
        int textGray = night ? Color.rgb(160, 160, 160) : Color.rgb(130, 130, 130);
        int dividerColor = night ? Color.rgb(55, 55, 55) : Color.rgb(235, 235, 235);

        View divider = new View(ctx);
        divider.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams dividerLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 1)));
        column.addView(divider, dividerLp);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(ctx, 2), dp(ctx, 4), dp(ctx, 2), dp(ctx, 4));

        EditText codeEdit = new EditText(ctx);
        codeEdit.setSingleLine(true);
        codeEdit.setInputType(InputType.TYPE_CLASS_TEXT);
        codeEdit.setTextSize(15);
        codeEdit.setTextColor(night ? Color.rgb(235, 235, 235) : Color.rgb(25, 25, 25));
        codeEdit.setHintTextColor(textGray);
        codeEdit.setHint("输入输入码，例如 cz（可留空）");
        codeEdit.setBackground(null);
        codeEdit.setPadding(0, dp(ctx, 12), 0, dp(ctx, 12));
        codeEdit.setText(state.code);
        codeEdit.addTextChangedListener(new TextWatcher() {
            private boolean self;
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            }
            @Override public void afterTextChanged(Editable s) {
                if (self) return;
                String raw = s.toString();
                String norm = raw.replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
                if (!norm.equals(raw)) {
                    self = true;
                    codeEdit.setText(norm);
                    codeEdit.setSelection(norm.length());
                    self = false;
                }
            }
        });
        LinearLayout.LayoutParams codeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row.addView(codeEdit, codeLp);
        column.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        state.codeEdit = codeEdit;
        parent.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 修复编辑已有常用语时「确定」按钮初始为禁用（仅改输入码点不了保存）。
        Object dialogObj = null;
        for (Field f : activity.getClass().getDeclaredFields()) {
            try {
                if (!Dialog.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                Object v = f.get(activity);
                if (v instanceof Dialog) {
                    dialogObj = v;
                    break;
                }
            } catch (Throwable ignored) {
            }
        }
        if (dialogObj instanceof Dialog) {
            final View positiveBtn = ((Dialog) dialogObj).findViewById(0x01020019);
            if (positiveBtn != null) {
                final Runnable syncEnabled = () -> {
                    CharSequence t = phraseEdit.getText();
                    positiveBtn.setEnabled(t != null && t.toString().trim().length() > 0);
                };
                syncEnabled.run();
                phraseEdit.addTextChangedListener(new TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                    }
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                    }
                    @Override public void afterTextChanged(Editable s) {
                        syncEnabled.run();
                    }
                });
                positiveBtn.post(syncEnabled);
            }
        }

        if (phraseEdit.getText() != null && phraseEdit.getText().length() > 0) {
            final String initialPhrase = phraseEdit.getText().toString().trim();
            new Thread(() -> {
                String found = lookupCodeForPhrase(initialPhrase);
                if (found != null && found.length() > 0) {
                    if (state.phraseEdit != null) {
                        state.originalCode = found;
                        if (state.codeEdit != null) {
                            state.codeEdit.post(() -> {
                                if (state.codeEdit.getText().length() == 0) {
                                    state.codeEdit.setText(found);
                                }
                            });
                        }
                    }
                }
            }, "xiaoai-code-lookup").start();
        }
    }

    private static String lookupCodeForPhrase(String phrase) {
        if (phrase == null || phrase.length() == 0) return null;
        try {
            Map<String, String> phrases = loadPhrases();
            for (Map.Entry<String, String> entry : phrases.entrySet()) {
                if (phrase.equals(entry.getValue())) {
                    return entry.getKey();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void callPhraseProvider(Context ctx, String method, String code, String phrase) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
            String lines = sp.getString(PHRASE_KEY_LINES, "");
            String newLines;
            if ("upsert_phrase".equals(method)) {
                if (code.length() == 0 || phrase == null || phrase.trim().length() == 0) return;
                newLines = upsertLine(lines, code, phrase.trim());
            } else if ("remove_code".equals(method)) {
                newLines = removeLine(lines, code);
            } else {
                return;
            }
            boolean ok = sp.edit().putString(PHRASE_KEY_LINES, newLines).commit();
            lastLoadAt = 0L;
            Log.i(TAG, "phrase local " + method + " code=" + code + " ok=" + ok);
        } catch (Throwable t) {
            Log.e(TAG, "phrase local save failed", t);
        }
    }

    private static String upsertLine(String lines, String code, String phrase) {
        ArrayList<String> out = new ArrayList<>();
        boolean replaced = false;
        if (lines != null && lines.length() > 0) {
            for (String raw : lines.split("\r?\n", -1)) {
                String line = raw.trim();
                if (line.length() > 0 && !line.startsWith("#") && line.indexOf('=') > 0) {
                    String key = normalizeCode(line.substring(0, line.indexOf('=')));
                    if (key.equals(code)) {
                        out.add(code + "=" + phrase);
                        replaced = true;
                        continue;
                    }
                }
                if (raw.length() > 0) out.add(raw);
            }
        }
        if (!replaced) out.add(code + "=" + phrase);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    private static String removeLine(String lines, String code) {
        ArrayList<String> out = new ArrayList<>();
        if (lines != null && lines.length() > 0) {
            for (String raw : lines.split("\r?\n", -1)) {
                String line = raw.trim();
                if (line.length() > 0 && !line.startsWith("#") && line.indexOf('=') > 0) {
                    String key = normalizeCode(line.substring(0, line.indexOf('=')));
                    if (key.equals(code)) continue;
                }
                if (raw.length() > 0) out.add(raw);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(out.get(i));
        }
        return sb.toString();
    }

    private static String normalizeCode(String raw) {
        if (raw == null) return "";
        String code = raw.trim().toLowerCase(Locale.ROOT)
                .replace("'", "").replace("\u2019", "").replace(" ", "");
        return code.length() > 24 ? code.substring(0, 24) : code;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    private void hookSystemPhrase(ClassLoader cl) throws Exception {
        final Class<?> util = Class.forName("com.miui.inputmethod.InputMethodUtil", false, cl);
        Method queryPhrase = findMethod(util, "queryPhrase", 1, true);
        hook(queryPhrase).setId("xiaoai-phrase-query").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            try {
                @SuppressWarnings("unchecked")
                ArrayList<String> list = result instanceof ArrayList
                        ? (ArrayList<String>) result : new ArrayList<>();
                Map<String, String> phrases = loadPhrases();
                for (String phrase : phrases.values()) {
                    if (phrase != null && phrase.length() > 0 && !list.contains(phrase)) {
                        list.add(phrase);
                    }
                }
                setPhraseListSize(util, list.size());
                return list;
            } catch (Throwable t) {
                Log.e(TAG, "queryPhrase hook failed", t);
                return result;
            }
        });

        final Class<?> entityClass = Class.forName("com.miui.provider.PhraseEntityImpl", false, cl);
        Method queryEntity = findMethod(util, "queryPhraseEntity", 1, true);
        hook(queryEntity).setId("xiaoai-phrase-entity").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            try {
                @SuppressWarnings("unchecked")
                ArrayList<Object> list = result instanceof ArrayList
                        ? (ArrayList<Object>) result : new ArrayList<>();
                Set<String> existing = new HashSet<>();
                for (Object entity : list) {
                    String words = readWords(entity);
                    if (words != null) {
                        existing.add(words);
                    }
                }
                Map<String, String> phrases = loadPhrases();
                ArrayList<Object> injected = new ArrayList<>();
                int index = 0;
                for (String phrase : phrases.values()) {
                    if (phrase == null || phrase.length() == 0 || existing.contains(phrase)) {
                        continue;
                    }
                    Object entity = entityClass.getDeclaredConstructor().newInstance();
                    findMethod(entityClass, "setWords", 1).invoke(entity, phrase);
                    findMethod(entityClass, "setId", 1).invoke(entity, -1000000L - index);
                    findMethod(entityClass, "setStatus", 1).invoke(entity, 0);
                    findMethod(entityClass, "setSyncId", 1).invoke(entity, "xiaoai_inputcode_" + index);
                    injected.add(entity);
                    existing.add(phrase);
                    index++;
                }
                if (!injected.isEmpty()) {
                    list.addAll(0, injected);
                    Log.i(TAG, "injectedPhrases=" + injected.size());
                }
                setPhraseListSize(util, list.size());
                return list;
            } catch (Throwable t) {
                Log.e(TAG, "queryPhraseEntity hook failed", t);
                return result;
            }
        });
    }

    private static String readWords(Object entity) {
        if (entity == null) {
            return null;
        }
        try {
            Method getWords = findMethod(entity.getClass(), "getWords", 0);
            getWords.setAccessible(true);
            Object value = getWords.invoke(entity);
            return value instanceof String ? (String) value : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void setPhraseListSize(Class<?> util, int size) {
        try {
            Field field = util.getDeclaredField("sPhraseListSize");
            field.setAccessible(true);
            field.setInt(null, size);
        } catch (Throwable ignored) {
        }
    }

    private static final ThreadLocal<Boolean> CLICK_ADJUSTING = new ThreadLocal<>();
    private static final Object PENDING_LOCK = new Object();
    private static volatile String PENDING_FIX_TEXT = null;
    private static volatile Object PENDING_FIX_CAND = null;
    private static volatile long PENDING_FIX_AT = 0L;

    private void hookClick(Class<?> clazz, String serviceField, String listField, String id) throws Exception {
        Method click = findMethod(clazz, "g", 1);
        hook(click).setId(id).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            // m73.g 会同步调用内部的 o73.g，避免同一个点击被二次处理
            if (Boolean.TRUE.equals(CLICK_ADJUSTING.get())) {
                return chain.proceed();
            }
            CLICK_ADJUSTING.set(Boolean.TRUE);
            try {
                Object arg = chain.getArg(0);
                if (arg instanceof Integer) {
                    Object self = chain.getThisObject();
                    Object service = getFieldValue(self, serviceField);
                    int index = (Integer) arg;
                    Object listObj = getFieldValue(self, listField);
                    List<?> selfList = listObj instanceof List ? (List<?>) listObj : null;
                    List<?> shownList = getShownList(service);
                    // 点击 lambda 里捕获的 selfList 就是界面上实际显示的那一份列表，优先用它定位
                    List<?> displayList = (selfList != null && index >= 0 && index < selfList.size()) ? selfList : shownList;
                    Object displayCand = displayList != null && index >= 0 && index < displayList.size() ? displayList.get(index) : null;

                    Object candidateManager = service == null ? null : getFieldValue(service, "candidateManager");
                    List<?> nativeList = null;
                    if (candidateManager != null) {
                        Object nativeValue = getStateValue(getFieldValue(candidateManager, "i"));
                        if (nativeValue instanceof List) {
                            nativeList = (List<?>) nativeValue;
                        }
                    }
                    log(Log.INFO, TAG, "click " + id + " idx=" + index
                            + " shown=" + safeCandidateText(displayCand) + (isOurCandidate(displayCand) ? "[OUR]" : "")
                            + " shownN=" + (displayList != null ? displayList.size() : -1)
                            + " selfN=" + (selfList != null ? selfList.size() : -1)
                            + " in0=" + listHead(shownList, 4)
                            + " cb2=" + listHead(nativeList, 4));
                    if (isOurCandidate(displayCand)) {
                        synchronized (PENDING_LOCK) {
                            PENDING_FIX_TEXT = null;
                            PENDING_FIX_CAND = null;
                            PENDING_FIX_AT = 0L;
                        }
                        commitPhrase(service, candidateText(displayCand));
                        return null;
                    }

                    // 不改点击下标：直接把原生提交要读的那份候选列表对齐成界面点击的这份列表，
                    // 这样 index 读出来的就一定是手指点中的候选，不会落到相邻的下一位。
                    if (displayCand != null && service != null && displayList != null) {
                        if (candidateManager != null) {
                            Object listState = getFieldValue(candidateManager, "i");
                            setStateValue(listState, new ArrayList<Object>(displayList));
                        }
                        if (shownList != null) {
                            Object in0Obj = getFieldValue(service, "decodingInfo");
                            if (in0Obj != null) {
                                try {
                                    setStateValue(getFieldValue(in0Obj, "a"), new ArrayList<Object>(displayList));
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                        String expect = null;
                        try {
                            expect = candidateText(displayCand);
                        } catch (Throwable ignored) {
                        }
                        if (expect != null && expect.length() > 0 && displayList.size() > 0) {
                            synchronized (PENDING_LOCK) {
                                PENDING_FIX_TEXT = expect;
                                PENDING_FIX_CAND = displayCand;
                                PENDING_FIX_AT = SystemClock.elapsedRealtime();
                            }
                        }
                    }
                }
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "click handle failed", t);
            }
            try {
                return chain.proceed();
            } finally {
                CLICK_ADJUSTING.remove();
            }
        });
    }

    private static Object atIndex(List<?> list, int index) {
        if (list == null || index < 0 || index >= list.size()) return null;
        return list.get(index);
    }

    private static String listHead(List<?> list, int count) {
        if (list == null) return "null";
        StringBuilder sb = new StringBuilder("[");
        int max = Math.min(count, list.size());
        for (int i = 0; i < max; i++) {
            if (i > 0) sb.append(",");
            sb.append(safeCandidateText(list.get(i)));
        }
        if (list.size() > max) sb.append("...");
        sb.append("]");
        return sb.toString();
    }

    private static String safeLogText(String text) {
        if (text == null) return "null";
        return text.length() > 16 ? text.substring(0, 16) + "..." : text;
    }

    private static int identityIndexOf(List<?> list, Object target) {
        if (list == null || target == null) return -1;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == target) return i;
        }
        return -1;
    }

    private static int textIndexOf(List<?> list, Object target) {
        if (list == null || target == null) return -1;
        String text;
        try {
            text = candidateText(target);
        } catch (Throwable t) {
            return -1;
        }
        if (text == null) return -1;
        boolean ours = isOurCandidate(target);
        for (int i = 0; i < list.size(); i++) {
            Object item = list.get(i);
            if (isOurCandidate(item) != ours) continue;
            try {
                if (text.equals(candidateText(item))) return i;
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    private static boolean hasOurCandidate(List<?> list) {
        if (list == null) return false;
        for (Object item : list) {
            if (isOurCandidate(item)) return true;
        }
        return false;
    }

    private static String safeCandidateText(Object candidate) {
        if (candidate == null) return "null";
        try {
            String text = candidateText(candidate);
            if (text == null) return "null";
            return text.length() > 12 ? text.substring(0, 12) + "..." : text;
        } catch (Throwable t) {
            return "err";
        }
    }

    private static List<?> getShownList(Object service) throws Exception {
        if (service == null) {
            return null;
        }
        Object in0Obj = getFieldValue(service, "decodingInfo");
        if (in0Obj == null) {
            return null;
        }
        Object listState = getFieldValue(in0Obj, "a");
        Object value = getStateValue(listState);
        return value instanceof List ? (List<?>) value : null;
    }

    private static void syncCandidateManagerList(Object service, List<?> list) {
        if (service == null || list == null) {
            return;
        }
        try {
            Object candidateManager = getFieldValue(service, "candidateManager");
            if (candidateManager == null) {
                return;
            }
            Object listState = getFieldValue(candidateManager, "i");
            setStateValue(listState, new ArrayList<Object>(list));
        } catch (Throwable t) {
            Log.e(TAG, "sync candidate manager list failed", t);
        }
    }

    private static void syncCandidateManagerWithIn0(Object candidateManager, Object in0Obj) {
        if (candidateManager == null || in0Obj == null) {
            return;
        }
        try {
            Object in0List = getStateValue(getFieldValue(in0Obj, "a"));
            if (!(in0List instanceof List)) {
                return;
            }
            Object listState = getFieldValue(candidateManager, "i");
            setStateValue(listState, new ArrayList<Object>((List<?>) in0List));
        } catch (Throwable t) {
            Log.e(TAG, "sync candidate manager with in0 failed", t);
        }
    }

    private static void injectInto(Object in0Obj) throws Exception {
        if (in0Obj == null) {
            return;
        }
        Map<String, String> phrases = loadPhrases();
        if (phrases.isEmpty()) {
            return;
        }

        Object codeValue = getStateValue(getFieldValue(in0Obj, "k"));
        String rawCode = codeValue instanceof String ? (String) codeValue : "";
        if (rawCode.length() == 0) {
            try {
                Object fallback = getStateValue(getFieldValue(in0Obj, "l"));
                if (fallback instanceof String) {
                    rawCode = (String) fallback;
                }
            } catch (Throwable ignored) {
            }
        }
        String normalized = rawCode.trim().toLowerCase(Locale.ROOT)
                .replace("'", "").replace("\u2019", "").replace(" ", "");
        if (!rawCode.equals(lastLoggedCode) && rawCode.length() > 0 && rawCode.length() <= 16) {
            lastLoggedCode = rawCode;
            Log.d(TAG, "composing=" + rawCode + " normalized=" + normalized + " known=" + phrases.containsKey(normalized));
        }
        if (normalized.length() == 0 || normalized.length() > 24) {
            return;
        }
        String phrase = phrases.get(normalized);
        if (phrase == null || phrase.length() == 0) {
            return;
        }

        Object listState = getFieldValue(in0Obj, "a");
        Object listValue = getStateValue(listState);
        if (!(listValue instanceof List)) {
            return;
        }
        List<?> oldList = (List<?>) listValue;
        if (!oldList.isEmpty() && isOurCandidate(oldList.get(0))) {
            return;
        }

        Object candidate = createCandidate(in0Obj.getClass().getClassLoader(), phrase);
        if (candidate == null) {
            return;
        }
        // 保留原有全部候选并依次往后排，我们的短语插在最前面，不能顶掉原来的第一个候选
        List<Object> newList = new ArrayList<>(oldList.size() + 1);
        newList.add(candidate);
        newList.addAll(oldList);
        setStateValue(listState, newList);
        Log.i(TAG, "injectedPhrase=" + phrase + " code=" + normalized);
    }

    private static Map<String, String> loadPhrases() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastLoadAt < CACHE_MS) {
            return cachedPhrases;
        }
        synchronized (Hook.class) {
            now = SystemClock.elapsedRealtime();
            if (now - lastLoadAt < CACHE_MS) {
                return cachedPhrases;
            }
            try {
                Context context = currentApplication();
                if (context == null) {
                    Log.e(TAG, "loadPhrases currentApplication null");
                    return cachedPhrases;
                }
                if (!isCodesEnabled(context)) {
                    cachedPhrases = Collections.emptyMap();
                    lastLoadAt = now;
                    return cachedPhrases;
                }
                ContentResolver resolver = context.getContentResolver();
                Map<String, String> merged = new LinkedHashMap<>();
                if (PHRASE_PACKAGE.equals(context.getPackageName())) {
                    String localText = context.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE)
                            .getString(PHRASE_KEY_LINES, "");
                    merged.putAll(parseLines(localText));
                } else {
                    String bridgeText = queryLines(resolver, PHRASE_BRIDGE_URI);
                    if (bridgeText == null) bridgeText = "";
                    merged.putAll(parseLines(bridgeText));
                }
                cachedPhrases = Collections.unmodifiableMap(merged);
                lastLoadAt = now;
                return cachedPhrases;
            } catch (Throwable t) {
                if (now - lastQueryErrorAt > 10000L) {
                    lastQueryErrorAt = now;
                    Log.e(TAG, "query phrase provider failed", t);
                }
                return cachedPhrases;
            }
        }
    }

    private static boolean isCodesEnabled(Context context) {
        if (context == null) return true;
        try {
            if (PHRASE_PACKAGE.equals(context.getPackageName())) {
                return context.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE)
                        .getBoolean("codes_enabled", true);
            }
            Cursor c = context.getContentResolver().query(Uri.parse(SETTINGS_URI), null, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        int idx = c.getColumnIndex("codes_enabled");
                        if (idx >= 0) return c.getInt(idx) != 0;
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "read codes setting failed", t);
        }
        return true;
    }

    private static String queryLines(ContentResolver resolver, String uri) {
        Cursor cursor = null;
        try {
            cursor = resolver.query(Uri.parse(uri), null, null, null, null);
            if (cursor == null || !cursor.moveToFirst()) {
                Log.i(TAG, "queryLines empty cursor " + uri);
                return "";
            }
            int index = cursor.getColumnIndex("lines");
            String value = index < 0 ? "" : cursor.getString(index);
            Log.i(TAG, "queryLines " + uri + " len=" + (value == null ? -1 : value.length()));
            return value == null ? "" : value;
        } catch (Throwable t) {
            Log.e(TAG, "query lines failed " + uri, t);
            return "";
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    private static Map<String, String> parseLines(String text) {
        if (text == null || text.length() == 0) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new LinkedHashMap<>();
        String[] lines = text.split("\\r?\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.length() == 0 || line.startsWith("#")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String code = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String phrase = line.substring(eq + 1).trim();
            if (code.length() > 0 && phrase.length() > 0) {
                map.put(code, phrase);
            }
        }
        return Collections.unmodifiableMap(map);
    }

    private static Context currentApplication() throws Exception {
        Class<?> activityThread = Class.forName("android.app.ActivityThread");
        Method current = activityThread.getDeclaredMethod("currentApplication");
        current.setAccessible(true);
        Object app = current.invoke(null);
        if (app instanceof Context) {
            return (Context) app;
        }
        return null;
    }

    private static Object createCandidate(ClassLoader cl, String phrase) throws Exception {
        Class<?> r30 = Class.forName("r30", false, cl);
        Class<?> p60 = Class.forName("p60", false, cl);
        Field systemField = p60.getDeclaredField("a");
        systemField.setAccessible(true);
        Object systemSource = systemField.get(null);
        Constructor<?> ctor = r30.getDeclaredConstructor(String.class, String.class, int.class, p60, String.class);
        ctor.setAccessible(true);
        return ctor.newInstance(phrase, MARKER, 1000000, systemSource, null);
    }

    private static boolean isOurCandidate(Object candidate) {
        if (candidate == null) {
            return false;
        }
        try {
            Object marker = getFieldValue(candidate, "b");
            return MARKER.equals(marker);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String candidateText(Object candidate) throws Exception {
        Object text = getFieldValue(candidate, "a");
        return text instanceof String ? (String) text : "";
    }

    private static void commitPhrase(Object service, String phrase) throws Exception {
        if (service == null || phrase == null || phrase.length() == 0) {
            return;
        }
        Object textOperator = getFieldValue(service, "textOperator");
        if (textOperator != null) {
            Method commit = findMethod(textOperator.getClass(), "c", 1);
            commit.setAccessible(true);
            commit.invoke(textOperator, phrase);
        }
        Object candidateManager = getFieldValue(service, "candidateManager");
        if (candidateManager != null) {
            Method reset = findMethod(candidateManager.getClass(), "o", 0);
            reset.setAccessible(true);
            reset.invoke(candidateManager);
        }
        Object engineManager = getFieldValue(service, "engineManager");
        if (engineManager != null) {
            Class<?> nd2 = Class.forName("nd2", false, engineManager.getClass().getClassLoader());
            Method resetEngine = findMethod(nd2, "h", 1, true);
            resetEngine.setAccessible(true);
            resetEngine.invoke(null, engineManager);
        }
    }

    private static Object getFieldValue(Object target, String name) throws Exception {
        if (target == null) {
            return null;
        }
        Class<?> clazz = target.getClass();
        while (clazz != null) {
            try {
                Field field = clazz.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                clazz = clazz.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name + " on " + target.getClass().getName());
    }

    private static Object getStateValue(Object holder) throws Exception {
        if (holder == null) {
            return null;
        }
        Method getValue = findMethod(holder.getClass(), "getValue", 0);
        getValue.setAccessible(true);
        return getValue.invoke(holder);
    }

    private static void setStateValue(Object holder, Object value) throws Exception {
        if (holder == null) {
            return;
        }
        try {
            Method setValue = findMethod(holder.getClass(), "j", 1);
            setValue.setAccessible(true);
            setValue.invoke(holder, value);
            return;
        } catch (Throwable ignored) {
            Method setValue = holder.getClass().getMethod("setValue", Object.class);
            setValue.setAccessible(true);
            setValue.invoke(holder, value);
        }
    }

    private static Method findMethod(Class<?> clazz, String name, int paramCount) throws NoSuchMethodException {
        return findMethod(clazz, name, paramCount, false);
    }

    private static Method findMethod(Class<?> clazz, String name, int paramCount, boolean mustBeStatic) throws NoSuchMethodException {
        Class<?> current = clazz;
        while (current != null) {
            for (Method method : current.getDeclaredMethods()) {
                if (!method.getName().equals(name) || method.getParameterTypes().length != paramCount) {
                    continue;
                }
                if (mustBeStatic && !Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                return method;
            }
            current = current.getSuperclass();
        }
        throw new NoSuchMethodException(clazz.getName() + "#" + name + "/" + paramCount);
    }

    private void hookInputMethod(ClassLoader cl) throws Exception {
        Class<?> imeCls = Class.forName("com.mi.ime.MiInputMethodService", false, cl);
        try {
            Method onCreate = findMethod(imeCls, "onCreate", 0);
            hook(onCreate).setId("xiaoai-slide-create").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Log.i(TAG, "slide hook onCreate enter");
                return chain.proceed();
            });
        } catch (Throwable t) {
            Log.e(TAG, "hook ime onCreate failed", t);
        }
        Method onStart = findMethod(imeCls, "onStartInputView", 2);
        hook(onStart).setId("xiaoai-slide-start").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Log.i(TAG, "slide hook onStartInputView enter");
            Object result = chain.proceed();
            Log.i(TAG, "slide hook onStartInputView fired");
            try {
                Object self = chain.getThisObject();
                Log.i(TAG, "slide self=" + self + " cls=" + (self == null ? "null" : self.getClass().getName()));
                if (self instanceof InputMethodService) {
                    SlideSelect.onStartInputView((InputMethodService) self);
                    tryHookClipboardPanel((InputMethodService) self);
                } else {
                    Log.i(TAG, "slide self not InputMethodService");
                }
            } catch (Throwable t) {
                Log.e(TAG, "slide onStart hook failed", t);
            }
            return result;
        });
        Method onStartInput = findMethod(imeCls, "onStartInput", 2);
        hook(onStartInput).setId("xiaoai-slide-start-input").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            try {
                Object self = chain.getThisObject();
                if (self instanceof InputMethodService) {
                    final InputMethodService svc = (InputMethodService) self;
                    svc.getWindow().getWindow().getDecorView().postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            SlideSelect.onStartInputView(svc);
                            tryHookClipboardPanel(svc);
                        }
                    }, 150L);
                }
            } catch (Throwable t) {
                Log.e(TAG, "slide onStartInput hook failed", t);
            }
            return result;
        });
        Method onFinish = findMethod(imeCls, "onFinishInputView", 1);
        hook(onFinish).setId("xiaoai-slide-finish").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Object result = chain.proceed();
            try {
                Object self = chain.getThisObject();
                if (self instanceof InputMethodService) {
                    SlideSelect.onFinishInputView((InputMethodService) self);
                }
            } catch (Throwable t) {
                Log.e(TAG, "slide onFinish hook failed", t);
            }
            return result;
        });
        Log.i(TAG, "hooked MiInputMethodService slide select");
    }

    /**
     * 小爱输入法的剪贴板面板来自 MIUI 插件 com.miui.phrase 的
     * com.miui.inputmethod.InputMethodClipboardAdapter（由 InputMethodServiceInjector 把 dex 加载进输入法进程）。
     * 这里 Hook 它的 onBindViewHolder，在每个剪贴板条目上挂长按监听：
     * 长按文本条目 -> 关闭剪贴板弹窗 -> 打开「滑动选词」面板。
     */
    private void tryHookClipboardPanel(InputMethodService svc) {
        Log.i(TAG, "tryHookClipboardPanel enter hooked=" + clipboardPanelHooked + " svc=" + (svc != null));
        if (svc == null) return;
        activeImeService = svc;
        if (clipboardPanelHooked) return;
        try {
            Class<?> adapterCls = null;
            ClassLoader usedCl = null;
            String[] loaders = new String[6];
            ClassLoader[] candidates = new ClassLoader[6];
            try {
                Context pc = svc.createPackageContext(PHRASE_PACKAGE, 0);
                candidates[0] = pc.getClassLoader();
                loaders[0] = "phraseContext";
            } catch (Throwable ignored) {
            }
            try {
                Class<?> inj = Class.forName("android.inputmethodservice.InputMethodServiceInjector");
                Field f = inj.getDeclaredField("sClassLoader");
                f.setAccessible(true);
                candidates[1] = (ClassLoader) f.get(null);
                loaders[1] = "injector.sClassLoader";
            } catch (Throwable ignored) {
            }
            candidates[2] = svc.getClassLoader();
            loaders[2] = "service";
            try {
                candidates[3] = svc.getApplicationContext().getClassLoader();
                loaders[3] = "appContext";
            } catch (Throwable ignored) {
            }
            candidates[4] = Thread.currentThread().getContextClassLoader();
            loaders[4] = "threadContext";
            candidates[5] = ClassLoader.getSystemClassLoader();
            loaders[5] = "system";
            for (int i = 0; i < candidates.length; i++) {
                ClassLoader cl = candidates[i];
                if (cl == null) continue;
                try {
                    Class<?> c = Class.forName("com.miui.inputmethod.InputMethodClipboardAdapter", false, cl);
                    adapterCls = c;
                    usedCl = cl;
                    Log.i(TAG, "clipboard panel adapter found via " + loaders[i] + " loader=" + cl);
                    break;
                } catch (Throwable ignored) {
                }
            }
            if (adapterCls == null) {
                noteClipboardHook("adapter class not found yet");
                return;
            }
            Method bind = findMethod(adapterCls, "onBindViewHolder", 2);
            hook(bind).setId("xiaoai-clipboard-panel-longpress")
                    .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object holder = chain.getArg(0);
                    Object adapterObj = chain.getThisObject();
                    Object posObj = chain.getArg(1);
                    if (holder != null && adapterObj != null && posObj instanceof Integer) {
                        attachClipboardPanelLongClick(holder, adapterObj, ((Integer) posObj).intValue());
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "clipboard panel bind attach failed", t);
                }
                return result;
            });
            try {
                Class<?> phraseAdapterCls = Class.forName("com.miui.inputmethod.InputMethodPhraseAdapter", false, usedCl);
                Method phraseBind = findMethod(phraseAdapterCls, "onBindViewHolder", 2);
                hook(phraseBind).setId("xiaoai-inputmethod-phrase-code")
                        .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object holder = chain.getArg(0);
                        if (holder != null) {
                            decorateInputMethodPhraseItem(holder);
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "inputmethod phrase code decorate failed", t);
                    }
                    return result;
                });
                Log.i(TAG, "inputmethod phrase adapter hooked via " + usedCl);
            } catch (Throwable t) {
                Log.e(TAG, "hook inputmethod phrase adapter failed", t);
            }
            try {
                hookInputMethodPhrasePopup(usedCl);
            } catch (Throwable t) {
                Log.e(TAG, "hook inputmethod phrase popup failed", t);
            }
            clipboardPanelHooked = true;
            Log.i(TAG, "clipboard panel long-press hook installed via " + usedCl);
        } catch (Throwable t) {
            noteClipboardHook("hook install failed: " + t);
        }
    }

    private void hookInputMethodPhrasePopup(ClassLoader cl) throws Exception {
        Class<?> popupCls = Class.forName("com.miui.inputmethod.InputMethodClipboardPhrasePopupView", false, cl);
        Method startAdd = findMethod(popupCls, "startAddPhraseActivity", 0);
        hook(startAdd).setId("xiaoai-inputmethod-phrase-add-overlay")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            try {
                Object popup = chain.getThisObject();
                InputMethodService svc = resolveImeService(popup);
                View anchor = resolvePopupAnchor(popup, svc);
                Log.i(TAG, "intercept startAddPhraseActivity -> overlay");
                showPhraseEditorOverlay(svc, anchor, "", "", 0L, "", "");
            } catch (Throwable t) {
                Log.e(TAG, "show add phrase overlay failed", t);
            }
            return null;
        });
        Method startEdit = findMethod(popupCls, "startEditPhraseActivity", 1);
        hook(startEdit).setId("xiaoai-inputmethod-phrase-edit-overlay")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            try {
                Object popup = chain.getThisObject();
                Object entity = chain.getArg(0);
                InputMethodService svc = resolveImeService(popup);
                View anchor = resolvePopupAnchor(popup, svc);
                String words = readEntityString(entity, "getWords", "words");
                long id = readEntityLong(entity, "getId", "_id");
                String originalCode = lookupCodeForPhrase(words);
                if (originalCode == null) originalCode = "";
                Log.i(TAG, "intercept startEditPhraseActivity -> overlay words=" + words + " id=" + id);
                showPhraseEditorOverlay(svc, anchor, words, originalCode, id, words, originalCode);
            } catch (Throwable t) {
                Log.e(TAG, "show edit phrase overlay failed", t);
            }
            return null;
        });
        Log.i(TAG, "inputmethod phrase popup hooked via " + cl);
    }

    private static InputMethodService resolveImeService(Object popup) {
        try {
            Object svc = getFieldValue(popup, "mInputMethodService");
            if (svc instanceof InputMethodService) return (InputMethodService) svc;
        } catch (Throwable ignored) {
        }
        return activeImeService;
    }

    private static View resolvePopupAnchor(Object popup, Context ctx) {
        try {
            Object parent = getFieldValue(popup, "mParentView");
            if (parent instanceof View && ((View) parent).getWindowToken() != null) {
                return (View) parent;
            }
        } catch (Throwable ignored) {
        }
        if (ctx instanceof InputMethodService) {
            try {
                Window w = ((InputMethodService) ctx).getWindow().getWindow();
                if (w != null) return w.getDecorView();
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static String readEntityString(Object entity, String methodName, String fieldName) {
        if (entity == null) return "";
        try {
            Method m = findMethod(entity.getClass(), methodName, 0);
            m.setAccessible(true);
            Object v = m.invoke(entity);
            if (v instanceof String) return (String) v;
        } catch (Throwable ignored) {
        }
        try {
            Object v = getFieldValue(entity, fieldName);
            if (v instanceof String) return (String) v;
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static long readEntityLong(Object entity, String methodName, String fieldName) {
        if (entity == null) return 0L;
        try {
            Method m = findMethod(entity.getClass(), methodName, 0);
            m.setAccessible(true);
            Object v = m.invoke(entity);
            if (v instanceof Number) return ((Number) v).longValue();
        } catch (Throwable ignored) {
        }
        try {
            Object v = getFieldValue(entity, fieldName);
            if (v instanceof Number) return ((Number) v).longValue();
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    private void showPhraseEditorOverlay(final InputMethodService svc, final View anchor,
                                                final String initialWords, final String initialCode,
                                                final long editId, final String originalWords,
                                                final String originalCodeIn) {
        if (svc == null) {
            Log.e(TAG, "show overlay: svc null");
            return;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> showPhraseEditorOverlay(
                    svc, anchor, initialWords, initialCode, editId, originalWords, originalCodeIn));
            return;
        }
        try {
            ensureOverlayInputHook(svc);
            if (activePhraseOverlay != null) {
                try {
                    activePhraseOverlay.dismiss();
                } catch (Throwable ignored) {
                }
                activePhraseOverlay = null;
            }
            final Context ctx = svc;
            boolean night = (ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            final int cardBg = night ? Color.rgb(32, 32, 32) : Color.WHITE;
            final int fieldBg = night ? Color.rgb(46, 46, 46) : Color.rgb(245, 245, 245);
            final int textColor = night ? Color.rgb(238, 238, 238) : Color.rgb(20, 20, 20);
            final int hintColor = night ? Color.rgb(150, 150, 150) : Color.rgb(160, 160, 160);
            final int dividerColor = night ? Color.rgb(60, 60, 60) : Color.rgb(232, 232, 232);
            final int accent = night ? Color.rgb(110, 168, 255) : Color.rgb(52, 120, 246);
            final int titleColor = textColor;

            FrameLayout root = new FrameLayout(ctx);
            root.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            root.setBackgroundColor(Color.argb(110, 0, 0, 0));
            root.setClickable(true);

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable cardDrawable = new GradientDrawable();
            cardDrawable.setColor(cardBg);
            cardDrawable.setCornerRadius(dp(ctx, 24));
            card.setBackground(cardDrawable);
            card.setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 16));
            card.setElevation(dp(ctx, 8));
            FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardLp.leftMargin = dp(ctx, 20);
            cardLp.rightMargin = dp(ctx, 20);
            cardLp.topMargin = dp(ctx, 64);
            root.addView(card, cardLp);

            TextView title = new TextView(ctx);
            title.setText(editId > 0 ? "编辑常用语" : "新建常用语");
            title.setTextColor(titleColor);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleLp.bottomMargin = dp(ctx, 16);
            card.addView(title, titleLp);

            final EditText wordsEdit = new EditText(ctx);
            wordsEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            wordsEdit.setTextColor(textColor);
            wordsEdit.setHintTextColor(hintColor);
            wordsEdit.setHint("输入常用语内容");
            wordsEdit.setGravity(Gravity.TOP | Gravity.START);
            wordsEdit.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
            wordsEdit.setBackground(roundRectDrawable(fieldBg, dp(ctx, 12)));
            wordsEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            wordsEdit.setSingleLine(false);
            wordsEdit.setMinLines(4);
            wordsEdit.setMaxLines(5);
            wordsEdit.setHorizontallyScrolling(false);
            wordsEdit.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION
                    | android.view.inputmethod.EditorInfo.IME_ACTION_NONE);
            LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            card.addView(wordsEdit, wordsLp);
            String startWords = initialWords == null ? "" : initialWords;
            wordsEdit.setText(startWords);
            if (startWords.length() > 0) wordsEdit.setSelection(startWords.length());

            View divider = new View(ctx);
            divider.setBackgroundColor(dividerColor);
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1));
            divLp.topMargin = dp(ctx, 12);
            card.addView(divider, divLp);

            final EditText codeEdit = new EditText(ctx);
            overlayCodeEdit = codeEdit;
            codeEdit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            codeEdit.setTextColor(textColor);
            codeEdit.setHintTextColor(hintColor);
            codeEdit.setHint("输入输入码，例如 cz（可留空）");
            codeEdit.setSingleLine(true);
            codeEdit.setPadding(0, dp(ctx, 12), 0, dp(ctx, 12));
            codeEdit.setBackground(null);
            codeEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            codeEdit.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
            LinearLayout.LayoutParams codeLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            card.addView(codeEdit, codeLp);
            String startCode = normalizeCode(initialCode);
            codeEdit.setText(startCode);
            if (startCode.length() > 0) codeEdit.setSelection(startCode.length());
            final boolean[] codeGuard = new boolean[]{false};
            codeEdit.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    if (codeGuard[0]) return;
                    String raw = s == null ? "" : s.toString();
                    String clean = normalizeCode(raw);
                    if (!clean.equals(raw)) {
                        codeGuard[0] = true;
                        codeEdit.setText(clean);
                        codeEdit.setSelection(clean.length());
                        codeGuard[0] = false;
                    }
                }
            });

            final View.OnFocusChangeListener overlayFocus = (v, hasFocus) -> {
                if (hasFocus && v instanceof EditText) {
                    setOverlayActiveField((EditText) v);
                    try {
                        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) imm.restartInput(v);
                    } catch (Throwable ignored) {
                    }
                }
            };
            wordsEdit.setOnFocusChangeListener(overlayFocus);
            codeEdit.setOnFocusChangeListener(overlayFocus);
            wordsEdit.setOnClickListener(v -> setOverlayActiveField(wordsEdit));
            codeEdit.setOnClickListener(v -> setOverlayActiveField(codeEdit));
            setOverlayActiveField(wordsEdit);

            LinearLayout buttons = new LinearLayout(ctx);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams buttonsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            buttonsLp.topMargin = dp(ctx, 10);
            card.addView(buttons, buttonsLp);

            final TextView cancelBtn = new TextView(ctx);
            cancelBtn.setText("取消");
            cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            cancelBtn.setTextColor(night ? Color.rgb(190, 190, 190) : Color.rgb(90, 90, 90));
            cancelBtn.setGravity(Gravity.CENTER);
            cancelBtn.setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 18), dp(ctx, 10));
            buttons.addView(cancelBtn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            final TextView confirmBtn = new TextView(ctx);
            confirmBtn.setText("确定");
            confirmBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            confirmBtn.setTypeface(null, android.graphics.Typeface.BOLD);
            confirmBtn.setTextColor(accent);
            confirmBtn.setGravity(Gravity.CENTER);
            confirmBtn.setPadding(dp(ctx, 18), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10));
            LinearLayout.LayoutParams confirmLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            confirmLp.leftMargin = dp(ctx, 10);
            buttons.addView(confirmBtn, confirmLp);

            final Runnable updateConfirm = () -> {
                boolean enabled = wordsEdit.getText() != null
                        && wordsEdit.getText().toString().trim().length() > 0;
                confirmBtn.setEnabled(enabled);
                confirmBtn.setAlpha(enabled ? 1.0f : 0.35f);
            };
            wordsEdit.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) { updateConfirm.run(); }
            });
            updateConfirm.run();

            int decorH = 0;
            try {
                View dec = svc.getWindow().getWindow().getDecorView();
                decorH = dec == null ? 0 : dec.getHeight();
            } catch (Throwable ignored) {
            }
            int screenMetricsH = ctx.getResources().getDisplayMetrics().heightPixels;
            if (decorH <= 0) decorH = screenMetricsH;
            int kbH = currentImeInputHeight(svc);
            if (kbH <= dp(ctx, 160)) kbH = Math.round(decorH * 0.42f);
            int overlayH = Math.max(dp(ctx, 320), decorH - kbH);
            Log.i(TAG, "overlay size decorH=" + decorH + " kbH=" + kbH + " overlayH=" + overlayH);
            final PopupWindow pw = new PopupWindow(root,
                    ViewGroup.LayoutParams.MATCH_PARENT, overlayH, true);
            activePhraseOverlay = pw;
            pw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            pw.setOutsideTouchable(false);
            pw.setTouchModal(false);
            pw.setTouchable(true);
            pw.setInputMethodMode(PopupWindow.INPUT_METHOD_NEEDED);
            pw.setOnDismissListener(() -> {
                restoreOverlayConnections();
                clearOverlayInputState();
                overlayCodeEdit = null;
                overlayImeService = null;
                if (activePhraseOverlay == pw) activePhraseOverlay = null;
            });

            cancelBtn.setOnClickListener(v -> {
                try {
                    pw.dismiss();
                } catch (Throwable ignored) {
                }
            });
            confirmBtn.setOnClickListener(v -> {
                String w = wordsEdit.getText() == null ? "" : wordsEdit.getText().toString().trim();
                if (w.isEmpty()) {
                    Toast.makeText(ctx, "请输入常用语", Toast.LENGTH_SHORT).show();
                    return;
                }
                String code = normalizeCode(codeEdit.getText() == null ? "" : codeEdit.getText().toString());
                boolean ok = savePhraseFromOverlay(ctx, editId, w, code, originalWords, originalCodeIn);
                try {
                    pw.dismiss();
                } catch (Throwable ignored) {
                }
                Toast.makeText(ctx, ok ? "已保存" : "保存失败", Toast.LENGTH_SHORT).show();
            });

            View showAnchor = anchor;
            if (showAnchor == null || showAnchor.getWindowToken() == null) {
                try {
                    Window w = svc.getWindow().getWindow();
                    if (w != null) showAnchor = w.getDecorView();
                } catch (Throwable ignored) {
                }
            }
            if (showAnchor == null || showAnchor.getWindowToken() == null) {
                Log.e(TAG, "show overlay: anchor not attached");
                activePhraseOverlay = null;
                return;
            }
            Log.i(TAG, "show phrase overlay overlayH=" + overlayH + " editId=" + editId);
            overlayImeService = svc;
            pw.showAtLocation(showAnchor, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 0);
            setOverlayActiveField(wordsEdit);
            wrapOverlayConnections(svc);
            wordsEdit.requestFocus();
            try {
                InputMethodManager immNow = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                if (immNow != null) immNow.restartInput(wordsEdit);
            } catch (Throwable ignored) {
            }
            final EditText focusTarget = wordsEdit;
            new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    if (pw.isShowing()) {
                        focusTarget.requestFocus();
                        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(focusTarget, InputMethodManager.SHOW_IMPLICIT);
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "overlay focus request failed", t);
                }
            }, 120L);
        } catch (Throwable t) {
            Log.e(TAG, "show phrase overlay failed", t);
        }
    }

    private void ensureOverlayInputHook(InputMethodService svc) {
        if (overlayInputHooked) return;
        try {
            Method m = findMethod(InputMethodService.class, "getCurrentInputConnection", 0);
            hook(m).setId("xiaoai-overlay-input-connection").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                if (overlayActiveField != null && activePhraseOverlay != null) {
                    try {
                        if (result instanceof OverlayInputConnection) return result;
                        return new OverlayInputConnection((InputConnection) result, svc);
                    } catch (Throwable t) {
                        Log.e(TAG, "wrap overlay input connection failed", t);
                    }
                }
                return result;
            });
            overlayInputHooked = true;
            Log.i(TAG, "overlay input connection hook installed");
        } catch (Throwable t) {
            Log.e(TAG, "overlay input connection hook failed", t);
        }
        try {
            Method infoM = findMethod(InputMethodService.class, "getCurrentInputEditorInfo", 0);
            hook(infoM).setId("xiaoai-overlay-editor-info").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                EditText et = overlayActiveField;
                if (et != null && activePhraseOverlay != null && svc != null) {
                    try {
                        EditorInfo ei = new EditorInfo();
                        ei.inputType = et.getInputType();
                        ei.imeOptions = et.getImeOptions();
                        ei.packageName = svc.getPackageName();
                        ei.fieldId = et == overlayCodeEdit ? 2 : 1;
                        ei.hintText = et.getHint();
                        ei.initialSelStart = Math.max(0, et.getSelectionStart());
                        ei.initialSelEnd = Math.max(0, et.getSelectionEnd());
                        return ei;
                    } catch (Throwable t) {
                        Log.e(TAG, "build overlay editor info failed", t);
                    }
                }
                return result;
            });
            Log.i(TAG, "overlay editor info hook installed");
        } catch (Throwable t) {
            Log.e(TAG, "overlay editor info hook failed", t);
        }
        try {
            Method declared = svc.getClass().getDeclaredMethod("getCurrentInputConnection");
            if (declared != null && declared.getDeclaringClass() != InputMethodService.class) {
                hook(declared).setId("xiaoai-overlay-input-connection-svc").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    Object result = chain.proceed();
                    if (overlayActiveField != null && activePhraseOverlay != null) {
                        try {
                            if (result instanceof OverlayInputConnection) return result;
                            return new OverlayInputConnection((InputConnection) result, svc);
                        } catch (Throwable t) {
                            Log.e(TAG, "wrap overlay input connection svc failed", t);
                        }
                    }
                    return result;
                });
                Log.i(TAG, "overlay svc input connection hook installed: " + svc.getClass().getName());
            }
        } catch (Throwable ignored) {
        }
    }

    private static void wrapOverlayConnections(InputMethodService svc) {
        restoreOverlayConnections();
        try {
            Class<?> c = svc.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    try {
                        if (Modifier.isStatic(f.getModifiers())) continue;
                        if (!InputConnection.class.isAssignableFrom(f.getType())) continue;
                        f.setAccessible(true);
                        Object cur = f.get(svc);
                        if (cur instanceof InputConnection) {
                            overlaySavedConnFields.add(new Object[]{f, svc, cur});
                            f.set(svc, new OverlayInputConnection((InputConnection) cur, svc));
                            Log.i(TAG, "overlay wrapped conn field " + c.getSimpleName() + "." + f.getName());
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "wrap conn field failed " + f.getName(), t);
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable t) {
            Log.e(TAG, "wrapOverlayConnections failed", t);
        }
    }

    private static void restoreOverlayConnections() {
        for (Object[] item : overlaySavedConnFields) {
            try {
                Field f = (Field) item[0];
                Object svc = item[1];
                Object cur = f.get(svc);
                if (cur instanceof OverlayInputConnection) {
                    f.set(svc, item[2]);
                }
            } catch (Throwable ignored) {
            }
        }
        overlaySavedConnFields.clear();
    }

    private static void clearOverlayComposing(EditText et) {
        try {
            if (et != null && overlayComposingSpan != null && overlayComposingField == et) {
                Editable ed = et.getText();
                if (ed != null) ed.removeSpan(overlayComposingSpan);
            }
        } catch (Throwable ignored) {
        }
        overlayComposingSpan = null;
        overlayComposingField = null;
        overlayCompStart = -1;
        overlayCompEnd = -1;
    }

    private static void setOverlayActiveField(EditText et) {
        if (et == null) return;
        if (overlayActiveField != et) {
            clearOverlayComposing(overlayActiveField);
            overlayActiveField = et;
        }
    }

    private static void clearOverlayInputState() {
        clearOverlayComposing(overlayActiveField);
        overlayActiveField = null;
    }

    private static void overlaySetCursor(EditText et, int start, int len, int newCursorPosition) {
        int cursor;
        if (newCursorPosition > 0) {
            cursor = start + len + newCursorPosition - 1;
        } else {
            cursor = start + newCursorPosition;
        }
        Editable ed = et.getText();
        int max = ed == null ? 0 : ed.length();
        if (cursor < 0) cursor = 0;
        if (cursor > max) cursor = max;
        try {
            et.setSelection(cursor);
        } catch (Throwable ignored) {
        }
    }

    private static boolean overlayCommitText(EditText et, CharSequence text, int newCursorPosition) {
        if (et == null) return false;
        try {
            Editable ed = et.getText();
            if (ed == null) return false;
            String str = text == null ? "" : text.toString();
            int start, end;
            boolean hasComposing = overlayComposingSpan != null && overlayComposingField == et
                    && overlayCompStart >= 0 && overlayCompEnd >= overlayCompStart
                    && overlayCompEnd <= ed.length();
            if (hasComposing) {
                start = overlayCompStart;
                end = overlayCompEnd;
            } else {
                int selStart = Math.max(0, et.getSelectionStart());
                int selEnd = Math.max(0, et.getSelectionEnd());
                start = Math.min(selStart, selEnd);
                end = Math.max(selStart, selEnd);
                if (start > ed.length()) start = ed.length();
                if (end > ed.length()) end = ed.length();
            }
            clearOverlayComposing(et);
            ed.replace(start, end, str);
            overlaySetCursor(et, start, str.length(), newCursorPosition);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "overlay commitText failed", t);
            return false;
        }
    }

    private static boolean overlaySetComposingText(EditText et, CharSequence text, int newCursorPosition) {
        if (et == null) return false;
        try {
            Editable ed = et.getText();
            if (ed == null) return false;
            String str = text == null ? "" : text.toString();
            int start, end;
            boolean hasComposing = overlayComposingSpan != null && overlayComposingField == et
                    && overlayCompStart >= 0 && overlayCompEnd >= overlayCompStart
                    && overlayCompEnd <= ed.length();
            if (hasComposing) {
                start = overlayCompStart;
                end = overlayCompEnd;
                ed.removeSpan(overlayComposingSpan);
                overlayComposingSpan = null;
            } else {
                int selStart = Math.max(0, et.getSelectionStart());
                int selEnd = Math.max(0, et.getSelectionEnd());
                start = Math.min(selStart, selEnd);
                end = Math.max(selStart, selEnd);
                if (start > ed.length()) start = ed.length();
                if (end > ed.length()) end = ed.length();
            }
            ed.replace(start, end, str);
            int compEnd = start + str.length();
            if (str.length() > 0) {
                UnderlineSpan span = new UnderlineSpan();
                ed.setSpan(span, start, compEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                overlayComposingSpan = span;
                overlayComposingField = et;
                overlayCompStart = start;
                overlayCompEnd = compEnd;
            } else {
                overlayComposingSpan = null;
                overlayComposingField = et;
                overlayCompStart = start;
                overlayCompEnd = start;
            }
            overlaySetCursor(et, start, str.length(), newCursorPosition);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "overlay setComposingText failed", t);
            return false;
        }
    }

    private static boolean overlayFinishComposing(EditText et) {
        if (et == null) return false;
        clearOverlayComposing(et);
        return true;
    }

    private static boolean overlayDeleteSurrounding(EditText et, int beforeLength, int afterLength) {
        if (et == null) return false;
        try {
            Editable ed = et.getText();
            if (ed == null) return false;
            int selStart = et.getSelectionStart();
            int selEnd = et.getSelectionEnd();
            int start = Math.max(0, Math.min(selStart, selEnd));
            int end = Math.max(selStart, selEnd);
            if (start > ed.length()) start = ed.length();
            if (end > ed.length()) end = ed.length();
            int removed = 0;
            if (beforeLength > 0 && start > 0) {
                int delStart = Math.max(0, start - beforeLength);
                removed += start - delStart;
                ed.delete(delStart, start);
                end = Math.max(delStart, end - (start - delStart));
                start = delStart;
            }
            if (afterLength > 0 && end < ed.length()) {
                int delEnd = Math.min(ed.length(), end + afterLength);
                removed += delEnd - end;
                ed.delete(end, delEnd);
            }
            if (overlayComposingSpan != null && overlayComposingField == et && overlayCompStart >= 0) {
                ed.removeSpan(overlayComposingSpan);
                int newStart = Math.min(overlayCompStart, ed.length());
                int newEnd = Math.max(newStart, Math.min(overlayCompEnd - removed, ed.length()));
                if (newEnd > newStart) {
                    UnderlineSpan span = new UnderlineSpan();
                    ed.setSpan(span, newStart, newEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    overlayComposingSpan = span;
                    overlayCompStart = newStart;
                    overlayCompEnd = newEnd;
                } else {
                    overlayComposingSpan = null;
                    overlayComposingField = null;
                    overlayCompStart = -1;
                    overlayCompEnd = -1;
                }
            }
            et.setSelection(Math.max(0, Math.min(start, ed.length())));
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "overlay deleteSurrounding failed", t);
            return false;
        }
    }

    private static String overlayTextRange(EditText et, int start, int end) {
        if (et == null) return "";
        try {
            Editable ed = et.getText();
            if (ed == null) return "";
            int len = ed.length();
            if (start < 0) start = 0;
            if (end > len) end = len;
            if (start > end) return "";
            return ed.subSequence(start, end).toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static final class OverlayInputConnection extends InputConnectionWrapper {
        private final InputMethodService service;

        OverlayInputConnection(InputConnection target, InputMethodService service) {
            super(target, false);
            this.service = service;
        }

        private EditText field() {
            return overlayActiveField;
        }

        @Override
        public CharSequence getTextBeforeCursor(int n, int flags) {
            EditText et = field();
            if (et == null) return super.getTextBeforeCursor(n, flags);
            try {
                int sel = Math.max(0, et.getSelectionStart());
                int start = n <= 0 ? 0 : Math.max(0, sel - n);
                return overlayTextRange(et, start, sel);
            } catch (Throwable ignored) {
                return "";
            }
        }

        @Override
        public CharSequence getTextAfterCursor(int n, int flags) {
            EditText et = field();
            if (et == null) return super.getTextAfterCursor(n, flags);
            try {
                Editable ed = et.getText();
                int len = ed == null ? 0 : ed.length();
                int sel = Math.min(len, Math.max(0, et.getSelectionEnd()));
                int end = n <= 0 ? len : Math.min(len, sel + n);
                return overlayTextRange(et, sel, end);
            } catch (Throwable ignored) {
                return "";
            }
        }

        @Override
        public CharSequence getSelectedText(int flags) {
            EditText et = field();
            if (et == null) return super.getSelectedText(flags);
            try {
                int s = et.getSelectionStart();
                int e = et.getSelectionEnd();
                if (s < 0 || e < 0 || s == e) return null;
                return overlayTextRange(et, Math.min(s, e), Math.max(s, e));
            } catch (Throwable ignored) {
                return null;
            }
        }

        @Override
        public int getCursorCapsMode(int reqModes) {
            EditText et = field();
            if (et == null) return super.getCursorCapsMode(reqModes);
            try {
                int sel = Math.max(0, et.getSelectionStart());
                int start = Math.max(0, sel - 1);
                CharSequence before = overlayTextRange(et, start, sel);
                return TextUtils.getCapsMode(before, 0, reqModes);
            } catch (Throwable ignored) {
                return 0;
            }
        }

        @Override
        public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
            EditText et = field();
            if (et == null) return super.getExtractedText(request, flags);
            try {
                Editable ed = et.getText();
                ExtractedText out = new ExtractedText();
                out.text = ed == null ? "" : ed.toString();
                out.startOffset = 0;
                out.partialStartOffset = -1;
                out.partialEndOffset = -1;
                out.selectionStart = Math.max(0, et.getSelectionStart());
                out.selectionEnd = Math.max(0, et.getSelectionEnd());
                return out;
            } catch (Throwable ignored) {
                return null;
            }
        }

        @Override
        public boolean commitText(CharSequence text, int newCursorPosition) {
            EditText et = field();
            if (et == null) return super.commitText(text, newCursorPosition);
            Log.i(TAG, "overlay commitText len=" + (text == null ? 0 : text.length()) + " field=" + (et == overlayCodeEdit ? "code" : "words"));
            return overlayCommitText(et, text, newCursorPosition);
        }

        @Override
        public boolean setComposingText(CharSequence text, int newCursorPosition) {
            EditText et = field();
            if (et == null) return super.setComposingText(text, newCursorPosition);
            return overlaySetComposingText(et, text, newCursorPosition);
        }

        @Override
        public boolean setComposingRegion(int start, int end) {
            EditText et = field();
            if (et == null) return super.setComposingRegion(start, end);
            try {
                Editable ed = et.getText();
                if (ed == null) return true;
                clearOverlayComposing(et);
                int len = ed.length();
                int s = Math.max(0, Math.min(len, Math.min(start, end)));
                int e = Math.max(0, Math.min(len, Math.max(start, end)));
                if (e > s) {
                    UnderlineSpan span = new UnderlineSpan();
                    ed.setSpan(span, s, e, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    overlayComposingSpan = span;
                    overlayComposingField = et;
                    overlayCompStart = s;
                    overlayCompEnd = e;
                }
                return true;
            } catch (Throwable ignored) {
                return true;
            }
        }

        @Override
        public boolean finishComposingText() {
            EditText et = field();
            if (et == null) return super.finishComposingText();
            return overlayFinishComposing(et);
        }

        @Override
        public boolean deleteSurroundingText(int beforeLength, int afterLength) {
            EditText et = field();
            if (et == null) return super.deleteSurroundingText(beforeLength, afterLength);
            return overlayDeleteSurrounding(et, beforeLength, afterLength);
        }

        @Override
        public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
            EditText et = field();
            if (et == null) return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
            try {
                Editable ed = et.getText();
                if (ed == null) return true;
                int cur = Math.max(0, Math.min(ed.length(), et.getSelectionStart()));
                int beforeChars = 0;
                int idx = cur;
                for (int i = 0; i < beforeLength && idx > 0; i++) {
                    idx = Character.offsetByCodePoints(ed, idx, -1);
                    beforeChars += cur - idx;
                    cur = idx;
                }
                int afterChars = 0;
                int idx2 = cur;
                for (int i = 0; i < afterLength && idx2 < ed.length(); i++) {
                    int next = Character.offsetByCodePoints(ed, idx2, 1);
                    afterChars += next - idx2;
                    idx2 = next;
                }
                return overlayDeleteSurrounding(et, beforeChars, afterChars);
            } catch (Throwable ignored) {
                return true;
            }
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            EditText et = field();
            if (et == null) return super.sendKeyEvent(event);
            try {
                if (event == null) return false;
                int code = event.getKeyCode();
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (code == KeyEvent.KEYCODE_DEL) {
                        return overlayDeleteSurrounding(et, 1, 0);
                    }
                    if (code == KeyEvent.KEYCODE_FORWARD_DEL) {
                        return overlayDeleteSurrounding(et, 0, 1);
                    }
                    if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                        if (et != null && et.getInputType() != 0
                                && (et.getInputType() & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) {
                            return overlayCommitText(et, "\n", 1);
                        }
                        return true;
                    }
                    return et.dispatchKeyEvent(event);
                }
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean performEditorAction(int editorAction) {
            EditText et = field();
            if (et == null) return super.performEditorAction(editorAction);
            return true;
        }

        @Override
        public boolean setSelection(int start, int end) {
            EditText et = field();
            if (et == null) return super.setSelection(start, end);
            try {
                Editable ed = et.getText();
                int len = ed == null ? 0 : ed.length();
                int s = Math.max(0, Math.min(len, start));
                int e = Math.max(0, Math.min(len, end));
                Selection.setSelection(ed, s, e);
                return true;
            } catch (Throwable ignored) {
                return true;
            }
        }

        public boolean replaceText(int start, int end, CharSequence text) {
            EditText et = field();
            if (et == null) return false;
            try {
                Editable ed = et.getText();
                if (ed == null) return true;
                int len = ed.length();
                int s = Math.max(0, Math.min(len, start));
                int e = Math.max(s, Math.min(len, end));
                clearOverlayComposing(et);
                String str = text == null ? "" : text.toString();
                ed.replace(s, e, str);
                et.setSelection(Math.min(ed.length(), s + str.length()));
                return true;
            } catch (Throwable ignored) {
                return true;
            }
        }

        @Override
        public boolean beginBatchEdit() {
            return field() != null || super.beginBatchEdit();
        }

        @Override
        public boolean endBatchEdit() {
            return field() != null || super.endBatchEdit();
        }

        @Override
        public boolean requestCursorUpdates(int cursorUpdateMode) {
            if (field() != null) return false;
            return super.requestCursorUpdates(cursorUpdateMode);
        }

        @Override
        public void closeConnection() {
            if (overlayActiveField != null) return;
            super.closeConnection();
        }
    }

    private static boolean savePhraseFromOverlay(Context ctx, long editId, String words, String code,
                                                 String originalWords, String originalCode) {
        boolean ok = false;
        try {
            Bundle extras = new Bundle();
            extras.putLong("id", editId);
            extras.putString("words", words);
            extras.putString("code", code);
            extras.putString("old_words", originalWords == null ? "" : originalWords);
            extras.putString("old_code", originalCode == null ? "" : originalCode);
            Bundle res = ctx.getContentResolver().call(
                    Uri.parse("content://miui.phrase"), "xiaoai_upsert_phrase", null, extras);
            ok = res != null && res.getBoolean("ok", false);
            lastLoadAt = 0L;
            cachedPhrases = Collections.emptyMap();
            Log.i(TAG, "overlay save id=" + editId + " ok=" + ok);
        } catch (Throwable t) {
            Log.e(TAG, "overlay save failed", t);
        }
        return ok;
    }

    private static int currentImeInputHeight(InputMethodService svc) {
        if (svc == null) return 0;
        try {
            View decor = svc.getWindow().getWindow().getDecorView();
            if (decor != null && decor.getHeight() > 0 && decor.getWidth() > 0) {
                int[] best = new int[]{0};
                findKeyboardCandidate(decor, decor.getWidth(), decor.getHeight(), 0, best, svc);
                if (best[0] > 0) return best[0];
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static void findKeyboardCandidate(View v, int decorW, int decorH, int depth, int[] best, Context ctx) {
        if (v == null || depth > 18 || !(v instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) v;
        int tolerance = dp(ctx, 20);
        int margin = dp(ctx, 8);
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            Object tag = c.getTag();
            if (tag instanceof String && ((String) tag).startsWith("xiaoai_")) continue;
            int ch = c.getHeight();
            int cw = c.getWidth();
            if (ch <= 0 || cw <= 0) continue;
            int[] loc = new int[2];
            c.getLocationInWindow(loc);
            int top = loc[1];
            int bottom = top + ch;
            if (ch > decorH * 0.15f && ch < decorH * 0.9f
                    && cw >= decorW * 0.8f && cw <= decorW + margin * 2
                    && loc[0] >= -margin && loc[0] + cw <= decorW + margin
                    && top > tolerance && bottom <= decorH + margin
                    && bottom >= decorH - dp(ctx, 16)) {
                if (ch > best[0]) best[0] = ch;
            }
            findKeyboardCandidate(c, decorW, decorH, depth + 1, best, ctx);
        }
    }

    private static GradientDrawable roundRectDrawable(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private static void decorateInputMethodPhraseItem(Object holder) throws Exception {
        Field textField = findField(holder.getClass(), "textItem");
        Field itemField = findField(holder.getClass(), "itemLayout");
        if (textField == null || itemField == null) return;
        textField.setAccessible(true);
        itemField.setAccessible(true);
        Object textObj = textField.get(holder);
        Object itemObj = itemField.get(holder);
        if (!(textObj instanceof TextView) || !(itemObj instanceof LinearLayout)) return;
        TextView textItem = (TextView) textObj;
        LinearLayout itemLayout = (LinearLayout) itemObj;
        Context ctx = itemLayout.getContext();
        String words = textItem.getText() == null ? "" : textItem.getText().toString();
        Map<String, String> codeToPhrase = loadPhrases();
        String code = null;
        for (Map.Entry<String, String> e : codeToPhrase.entrySet()) {
            if (words.equals(e.getValue())) {
                code = e.getKey();
                break;
            }
        }
        View existing = itemLayout.findViewWithTag("xiaoai_phrase_code_badge");
        if (textItem.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) textItem.getLayoutParams();
            if (tlp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                tlp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                textItem.setLayoutParams(tlp);
            }
        }
        int marginStep = dp(ctx, 4);
        int origBottom = dp(ctx, 16);
        if (code == null || code.length() == 0) {
            if (existing != null) {
                if (existing.getVisibility() != View.GONE) existing.setVisibility(View.GONE);
                if (textItem.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) textItem.getLayoutParams();
                    if (tlp.bottomMargin != origBottom) {
                        tlp.bottomMargin = origBottom;
                        textItem.setLayoutParams(tlp);
                    }
                }
            }
            return;
        }
        if (existing instanceof ViewGroup) {
            if (textItem.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) textItem.getLayoutParams();
                if (tlp.bottomMargin != marginStep) {
                    tlp.bottomMargin = marginStep;
                    textItem.setLayoutParams(tlp);
                }
            }
            TextView codeView = (TextView) ((ViewGroup) existing).getChildAt(0);
            if (codeView != null && !code.equals(String.valueOf(codeView.getText()))) {
                codeView.setText(code);
            }
            if (existing.getVisibility() != View.VISIBLE) existing.setVisibility(View.VISIBLE);
            return;
        }
        boolean night = (ctx.getResources().getConfiguration().uiMode & 48) == 32;
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag("xiaoai_phrase_code_badge");

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(night ? Color.rgb(42, 60, 88) : Color.rgb(232, 240, 255));
        bg.setCornerRadius(dp(ctx, 6));

        TextView codeView = new TextView(ctx);
        codeView.setText(code);
        codeView.setTextSize(12);
        codeView.setTextColor(night ? Color.rgb(150, 190, 255) : Color.rgb(59, 123, 246));
        codeView.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));
        codeView.setBackground(bg);
        row.addView(codeView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView label = new TextView(ctx);
        label.setText("输入码");
        label.setTextSize(12);
        label.setTextColor(night ? Color.rgb(160, 160, 160) : Color.rgb(130, 130, 130));
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.leftMargin = dp(ctx, 6);
        row.addView(label, labelLp);

        int leftMargin = textItem.getLayoutParams() instanceof LinearLayout.LayoutParams
                ? ((LinearLayout.LayoutParams) textItem.getLayoutParams()).leftMargin : dp(ctx, 12);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.leftMargin = leftMargin;
        rowLp.topMargin = dp(ctx, 2);
        rowLp.bottomMargin = origBottom;
        itemLayout.addView(row, rowLp);
        if (textItem.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams tlp = (LinearLayout.LayoutParams) textItem.getLayoutParams();
            tlp.bottomMargin = marginStep;
            textItem.setLayoutParams(tlp);
        }
    }

    private static void noteClipboardHook(String msg) {
        if (msg == null || msg.equals(clipboardHookLastNote)) return;
        clipboardHookLastNote = msg;
        Log.i(TAG, "clipboard panel hook: " + msg);
    }

    @SuppressWarnings("unchecked")
    private static void attachClipboardPanelLongClick(Object holder, Object adapterObj, int pos) throws Exception {
        Method getList = adapterObj.getClass().getMethod("getAdapterList");
        Object listObj = getList.invoke(adapterObj);
        if (!(listObj instanceof List)) return;
        List<Object> list = (List<Object>) listObj;
        if (pos < 0 || pos >= list.size()) return;
        Object model = list.get(pos);
        if (model == null) return;
        Object contentObj = model.getClass().getMethod("getContent").invoke(model);
        String content = contentObj instanceof String ? (String) contentObj : null;
        final String text = extractClipboardRawText(content);
        if (text == null || text.length() < 2) {
            noteClipboardHook("skip non-text/nop item at " + pos);
            return;
        }
        Field layoutField = findField(holder.getClass(), "itemLayout");
        if (layoutField == null) return;
        layoutField.setAccessible(true);
        Object lv = layoutField.get(holder);
        if (!(lv instanceof View)) return;
        final View itemLayout = (View) lv;
        itemLayout.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                try {
                    Log.i(TAG, "clipboard panel item long press len=" + text.length());
                    dismissClipboardPopup(holder);
                    SlideSelect.showPanelFromClipboardPanel(text);
                    return true;
                } catch (Throwable t) {
                    Log.e(TAG, "clipboard panel long click failed", t);
                    return false;
                }
            }
        });
    }

    private static void dismissClipboardPopup(Object holder) {
        try {
            Field f = findField(holder.getClass(), "mItemClickListener");
            if (f == null) return;
            f.setAccessible(true);
            Object listener = f.get(holder);
            if (listener == null) return;
            Method dismiss = listener.getClass().getMethod("dismiss");
            dismiss.setAccessible(true);
            dismiss.invoke(listener);
            Log.i(TAG, "clipboard panel popup dismissed: " + listener.getClass().getName());
        } catch (Throwable t) {
            Log.e(TAG, "dismiss clipboard popup failed", t);
        }
    }

    private static Field findField(Class<?> cls, String name) {
        Class<?> cur = cls;
        while (cur != null) {
            try {
                return cur.getDeclaredField(name);
            } catch (Throwable ignored) {
            }
            cur = cur.getSuperclass();
        }
        return null;
    }

    private static String extractClipboardRawText(String content) {
        if (content == null) return null;
        String trimmed = content.trim();
        if (trimmed.length() == 0) return null;
        if (!trimmed.startsWith("[")) {
            String t = trimmed.replace("\r\n", "\n").replace('\r', '\n');
            return t.length() >= 2 ? t : null;
        }
        try {
            JSONArray arr = new JSONArray(trimmed);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String t = o.optString("text", "");
                if (t.length() > 0) sb.append(t);
            }
            String out = sb.toString().replace("\r\n", "\n").replace('\r', '\n').trim();
            return out.length() >= 2 ? out : null;
        } catch (Throwable t) {
            Log.e(TAG, "extract clipboard text failed", t);
            return null;
        }
    }
}
