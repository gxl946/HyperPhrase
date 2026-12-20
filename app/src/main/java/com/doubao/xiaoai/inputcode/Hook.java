package com.doubao.xiaoai.inputcode;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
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
import android.text.InputFilter;
import android.text.Selection;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.UnderlineSpan;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Base64;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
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
import android.view.inputmethod.SurroundingText;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
    private static final String PHRASE_KEY_IDS = "code_ids";
    private static final String MARKER = "__XIAOAI_INPUT_CODE__";
    private static final long CACHE_MS = 1500L;
    private static final long PENDING_BIND_TTL_MS = 30000L;

    private static volatile Map<String, String> cachedPhrases = Collections.emptyMap();
    private static volatile Map<String, Long> cachedCodeIds = Collections.emptyMap();
    private static volatile Map<Long, String> cachedIdCodes = Collections.emptyMap();
    private static volatile long lastLoadAt = 0L;
    private static volatile long lastQueryErrorAt = 0L;
    private static volatile String lastLoggedCode = "";
    private static volatile String lastDedupedLines = null;

    private static final class PendingBind {
        final String code;
        final long at;

        PendingBind(String code, long at) {
            this.code = code;
            this.at = at;
        }
    }

    private static final Map<String, PendingBind> PENDING_NEW_BINDS = new LinkedHashMap<>();
    private static final Map<Object, PhraseCodeState> EDITOR_STATES = new WeakHashMap<>();
    private static volatile boolean clipboardPanelHooked = false;
    private static volatile String clipboardHookLastNote = "";
    private static volatile InputMethodService activeImeService = null;
    private static volatile PopupWindow activePhraseOverlay = null;
    private static volatile Dialog activePhraseDialog = null;
    private static volatile EditText overlayActiveField = null;
    private static volatile EditText overlayCodeEdit = null;
    private static volatile EditText overlayComposingField = null;
    private static volatile Object overlayComposingSpan = null;
    private static volatile int overlayCompStart = -1;
    private static volatile int overlayCompEnd = -1;
    private volatile boolean overlayInputHooked = false;
    private static volatile InputMethodService overlayImeService = null;
    private static final List<Object[]> overlaySavedConnFields = new ArrayList<>();
    private static volatile float overlayLastDownX = 0f;
    private static volatile float overlayLastDownY = 0f;
    private static volatile long overlayLastDownAt = 0L;
    private static volatile float overlayBackspaceX = -1f;
    private static volatile float overlayBackspaceY = -1f;
    private static volatile long overlayBackspaceAt = 0L;
    private static volatile String overlayBackspaceSnapshot = null;
    private static volatile EditText overlayBackspaceField = null;
    private static volatile boolean overlayBackspaceDragged = false;
    private static volatile String overlayClearedBackup = null;
    private static volatile EditText overlayClearedField = null;

    private static final class PhraseCodeState {
        EditText phraseEdit;
        EditText codeEdit;
        String code = "";
        String originalCode = "";
        long phraseId = 0L;
        boolean initialLookupStarted = false;
    }

    private static final class PhraseRow {
        final long id;
        final String words;
        PhraseRow(long id, String words) {
            this.id = id;
            this.words = words == null ? "" : words;
        }
    }

    private static final Pattern PHRASE_WORDS_UNIQUE =
            Pattern.compile("(?is)(\\bwords\\s+[^,)]*?)\\bUNIQUE\\b");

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
                Method selectCandidate = findMethod(df3, "i", 4, true);
                hook(selectCandidate).setId("xiaoai-inputcode-df3-i").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        Object svc = chain.getArg(0);
                        Object idxArg = chain.getArg(1);
                        if (svc != null && idxArg instanceof Integer) {
                            int idx = (Integer) idxArg;
                            List<?> shown = getShownList(svc);
                            Object cand = atIndex(shown, idx);
                            if (isOurCandidate(cand)) {
                                commitPhrase(svc, candidateText(cand));
                                return immediateUnitResult(svc);
                            }
                        }
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "df3i hook failed", t);
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook df3.i failed", t);
            }

            try {
                Method candidateEngineSelect = findMethod(cb2, "k", 3);
                hook(candidateEngineSelect).setId("xiaoai-inputcode-cb2-k").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        Object self = chain.getThisObject();
                        Object engine = chain.getArg(0);
                        Object rawIdx = chain.getArg(1);
                        Object cont = chain.getArg(2);
                        int index = rawIdx instanceof Integer ? (Integer) rawIdx : -1;
                        Object in0Obj = getFieldValue(self, "a");
                        Object shownObj = in0Obj == null ? null : getStateValue(getFieldValue(in0Obj, "a"));
                        List<?> shown = shownObj instanceof List ? (List<?>) shownObj : null;
                        if (shown != null && index >= 0 && index < shown.size() && !isOurCandidate(shown.get(index))) {
                            int shift = 0;
                            int limit = Math.min(index, shown.size());
                            for (int j = 0; j < limit; j++) {
                                if (isOurCandidate(shown.get(j))) shift++;
                            }
                            if (shift > 0 && index >= shift) {
                                int nativeIdx = index - shift;
                                return chain.proceedWith(self, new Object[]{engine, nativeIdx, cont});
                            }
                        }
                    } catch (Throwable t) {
                        log(Log.ERROR, TAG, "cb2.k handle failed", t);
                    }
                    return chain.proceed();
                });
            } catch (Throwable t) {
                log(Log.ERROR, TAG, "hook cb2.k failed", t);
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
                        String codeIds = "";
                        try {
                            Context app = currentApplication();
                            if (app != null) {
                                reconcilePhraseCodes(app);
                                SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                                lines = sp.getString(PHRASE_KEY_LINES, "");
                                codeIds = sp.getString(PHRASE_KEY_IDS, "");
                            }
                        } catch (Throwable t) {
                            Log.e(TAG, "read phrase bridge failed", t);
                        }
                        MatrixCursor cursor = new MatrixCursor(new String[]{"lines", "code_ids"});
                        cursor.addRow(new Object[]{lines, codeIds});
                        return cursor;
                    }
                    return chain.proceed();
                });
        hook(findMethod(provider, "insert", 2)).setId("xiaoai-phrase-bridge-insert")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    try {
                        // 系统常用语表原本对 words 加了 UNIQUE 约束；先迁移成允许同内容多行，
                    // 否则系统新建相同内容时 INSERT OR REPLACE 会把已有条目替换掉。
                        ensureDuplicatePhraseSupport();
                    } catch (Throwable t) {
                        Log.e(TAG, "ensure duplicate phrase support failed", t);
                    }
                    Object result = chain.proceed();
                    try {
                        if (result instanceof Uri) {
                            String last = ((Uri) result).getLastPathSegment();
                            long id = last == null ? 0L : Long.parseLong(last);
                            Object cvArg = chain.getArg(1);
                            if (id > 0 && cvArg instanceof ContentValues) {
                                bindPendingCodeToId(((ContentValues) cvArg).getAsString("words"), id);
                            }
                        }
                    } catch (Throwable t) {
                        Log.e(TAG, "bind pending phrase code failed", t);
                    }
                    return result;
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
                    if ("xiaoai_debug_rows".equals(method)) {
                        return handleDebugRows();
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

        // 在系统常用语里修改/删除时，按行 id 同步维护输入码映射（同内容的不同行互不影响）
        hook(findMethod(provider, "update", 4)).setId("xiaoai-phrase-sync-update")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    List<PhraseRow> oldRows = new ArrayList<>();
                    try {
                        oldRows = queryDbRowsForSelection(chain.getArg(0), chain.getArg(2), chain.getArg(3));
                    } catch (Throwable ignored) {
                    }
                    if (isSyncAdapterUri(chain.getArg(0)) && isSyncSoftDelete(chain.getArg(1))) {
                        try {
                            Context app = currentApplication();
                            if (app != null && shouldProtectDuplicateFromSync(app, oldRows)) {
                                int protectedCount = localizeDuplicateRows(app, oldRows);
                                Log.i(TAG, "protect duplicate phrase from sync update rows=" + protectedCount);
                                return protectedCount > 0 ? protectedCount : 1;
                            }
                        } catch (Throwable t) {
                            Log.e(TAG, "protect duplicate update failed", t);
                        }
                    }
                    Object result = chain.proceed();
                    try {
                        int changed = result instanceof Integer ? (Integer) result : 0;
                        Object cvArg = chain.getArg(1);
                        int newStatus = -1;
                        String newWords = null;
                        if (cvArg instanceof ContentValues) {
                            ContentValues cv = (ContentValues) cvArg;
                            if (cv.containsKey("status")) newStatus = cv.getAsInteger("status");
                            newWords = cv.getAsString("words");
                        }
                        if (changed > 0) adjustCodesForRowsByIds(oldRows, newWords, newStatus == 1);
                    } catch (Throwable t) {
                        Log.e(TAG, "sync code update failed", t);
                    }
                    return result;
                });
        hook(findMethod(provider, "delete", 3)).setId("xiaoai-phrase-sync-delete")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                    List<PhraseRow> oldRows = new ArrayList<>();
                    try {
                        oldRows = queryDbRowsForSelection(chain.getArg(0), chain.getArg(1), chain.getArg(2));
                    } catch (Throwable ignored) {
                    }
                    if (isSyncAdapterUri(chain.getArg(0))) {
                        try {
                            Context app = currentApplication();
                            if (app != null && shouldProtectDuplicateFromSync(app, oldRows)) {
                                int protectedCount = localizeDuplicateRows(app, oldRows);
                                Log.i(TAG, "protect duplicate phrase from sync delete rows=" + protectedCount);
                                return protectedCount > 0 ? protectedCount : 1;
                            }
                        } catch (Throwable t) {
                            Log.e(TAG, "protect duplicate delete failed", t);
                        }
                    }
                    Object result = chain.proceed();
                    try {
                        int changed = result instanceof Integer ? (Integer) result : 0;
                        if (changed > 0) adjustCodesForRowsByIds(oldRows, null, true);
                    } catch (Throwable t) {
                        Log.e(TAG, "sync code delete failed", t);
                    }
                    return result;
                });
    }

    private static boolean isSyncAdapterUri(Object uriArg) {
        return uriArg != null && String.valueOf(uriArg).contains("caller_is_syncadapter=true");
    }

    private static boolean isSyncSoftDelete(Object cvArg) {
        if (!(cvArg instanceof ContentValues)) return false;
        ContentValues cv = (ContentValues) cvArg;
        if (!cv.containsKey("status")) return false;
        Integer status = cv.getAsInteger("status");
        return status != null && status.intValue() == 1;
    }

    // 云同步会把相同 words 的条目当成重复项删除或置 status=1；
    // 对本地仍有效且存在同内容兄弟行的行，改为本地保留（status=0、清空 sync_id），避免被误删。
    private static boolean shouldProtectDuplicateFromSync(Context app, List<PhraseRow> rows) {
        if (app == null || rows == null || rows.isEmpty()) return false;
        SQLiteDatabase db = openPhraseDb(app);
        if (db == null) return false;
        Cursor c = null;
        Cursor d = null;
        try {
            for (PhraseRow row : rows) {
                if (row == null || row.id <= 0) return false;
                c = db.rawQuery("SELECT status FROM phrase WHERE _id = ?", new String[]{String.valueOf(row.id)});
                if (c == null || !c.moveToFirst()) return false;
                if (c.getInt(0) == 1) return false;
                c.close();
                c = null;
                d = db.rawQuery("SELECT COUNT(*) FROM phrase WHERE words = ? AND status != 1 AND _id != ?",
                        new String[]{row.words, String.valueOf(row.id)});
                if (d == null || !d.moveToFirst() || d.getInt(0) <= 0) return false;
                d.close();
                d = null;
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "check duplicate sync row failed", t);
            return false;
        } finally {
            if (c != null) c.close();
            if (d != null) d.close();
            db.close();
        }
    }

    private static int localizeDuplicateRows(Context app, List<PhraseRow> rows) {
        if (app == null || rows == null || rows.isEmpty()) return 0;
        SQLiteDatabase db = openPhraseDb(app);
        if (db == null) return 0;
        int changed = 0;
        try {
            ContentValues cv = new ContentValues();
            cv.put("status", 0);
            cv.put("sync_id", "");
            cv.put("e_tag", 0);
            for (PhraseRow row : rows) {
                if (row == null || row.id <= 0) continue;
                changed += db.update("phrase", cv, "_id = ?", new String[]{String.valueOf(row.id)});
            }
        } catch (Throwable t) {
            Log.e(TAG, "localize duplicate row failed", t);
        } finally {
            db.close();
        }
        if (changed > 0) {
            try {
                app.getContentResolver().notifyChange(Uri.parse("content://miui.phrase/phrase"), null);
            } catch (Throwable ignored) {
            }
            lastLoadAt = 0L;
        }
        return changed;
    }

    private static Bundle handleXiaoAiSync(Bundle extras) {
        // 旧版同步接口已停用：不再把模块里的旧内容回写系统常用语或合并进输入码表，
        // 只按当前系统常用语表清理遗留映射，避免已删除的常用语被重新恢复。
        boolean ok = false;
        String lines = "";
        try {
            Context app = currentApplication();
            if (app != null) {
                reconcilePhraseCodes(app);
                SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                lines = sp.getString(PHRASE_KEY_LINES, "");
                ok = true;
            }
        } catch (Throwable t) {
            Log.e(TAG, "legacy xiaoai sync failed", t);
        }
        Log.i(TAG, "legacy module sync ignored ok=" + ok);
        Bundle res = new Bundle();
        res.putBoolean("ok", ok);
        res.putString("lines", lines);
        return res;
    }

    private static Bundle handleXiaoAiList() {
        Bundle res = new Bundle();
        ArrayList<String> words = new ArrayList<>();
        ArrayList<String> codes = new ArrayList<>();
        long[] ids = new long[0];
        Context app = null;
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            app = currentApplication();
            if (app != null) {
                reconcilePhraseCodes(app);
                db = openPhraseDb(app);
                if (db != null) {
                    ensurePhraseTableAllowsDuplicates(db);
                    c = db.rawQuery("SELECT _id, words FROM phrase WHERE status != 1 ORDER BY _id DESC", null);
                    LinkedHashMap<Long, String> rows = new LinkedHashMap<>();
                    while (c.moveToNext()) {
                        long id = c.getLong(0);
                        String w = c.getString(1);
                        if (w == null || w.length() == 0) continue;
                        rows.put(id, w);
                    }
                    ids = new long[rows.size()];
                    int i = 0;
                    for (Map.Entry<Long, String> entry : rows.entrySet()) {
                        long id = entry.getKey();
                        String w = entry.getValue();
                        ids[i] = id;
                        words.add(w);
                        String code = resolveCodeForPhrase(id, w);
                        codes.add(code == null ? "" : code);
                        i++;
                    }
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "xiaoai list failed", t);
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        res.putStringArrayList("words", words);
        res.putStringArrayList("codes", codes);
        res.putLongArray("ids", ids);
        res.putBoolean("ok", true);
        return res;
    }

    private static Bundle handleDebugRows() {
        Bundle res = new Bundle();
        StringBuilder sb = new StringBuilder();
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            Context app = currentApplication();
            db = app == null ? null : openPhraseDb(app);
            if (db == null) {
                res.putString("info", "db null app=" + app);
                return res;
            }
            c = db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='phrase'", null);
            if (c.moveToFirst()) sb.append("SQL=").append(c.getString(0)).append("\n");
            c.close();
            c = db.rawQuery("SELECT _id,status,length(words),substr(words,1,24) FROM phrase ORDER BY _id DESC", null);
            while (c.moveToNext()) {
                sb.append(c.getLong(0)).append('|').append(c.getInt(1)).append('|')
                        .append(c.getInt(2)).append('|').append(c.getString(3)).append("\n");
            }
        } catch (Throwable t) {
            sb.append("ERR=").append(t);
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        res.putString("info", sb.toString());
        return res;
    }

    private static Bundle handleXiaoAiUpsert(Bundle extras) {
        Bundle res = new Bundle();
        boolean ok = false;
        long newId = extras.getLong("id", 0L);
        String words = extras.getString("words", "");
        String rawCode = extras.getString("code", "");
        if (!isValidInputCode(rawCode)) {
            res.putBoolean("ok", false);
            res.putString("error", "invalid_code");
            res.putString("message", "输入码仅支持字母、数字、- 和 _");
            return res;
        }
        String code = normalizeCode(rawCode);
        String oldWords = extras.getString("old_words", "");
        String oldCode = normalizeCode(extras.getString("old_code", ""));
        Context app = null;
        SQLiteDatabase db = null;
        try {
            app = currentApplication();
            if (app != null && words != null && words.trim().length() > 0) {
                words = words.trim();
                String baseOldWords = oldWords == null ? "" : oldWords.trim();
                db = openPhraseDb(app);
                if (db != null) {
                    ensurePhraseTableAllowsDuplicates(db);
                    if (newId > 0) {
                        String existingWords = queryWordsById(db, newId);
                        if (existingWords != null && existingWords.length() > 0) {
                            baseOldWords = existingWords;
                        }
                        if (code.length() > 0 && isCodeTaken(code, newId, baseOldWords)) {
                            res.putBoolean("ok", false);
                            res.putString("error", "code_taken");
                            res.putString("message", "输入码已被占用");
                            Log.i(TAG, "xiaoai upsert code taken code=" + code + " id=" + newId);
                            return res;
                        }
                        ContentValues cv = new ContentValues();
                        cv.put("words", words);
                        cv.put("status", 0);
                        db.update("phrase", cv, "_id = ?", new String[]{String.valueOf(newId)});
                    } else {
                        if (code.length() > 0 && isCodeTaken(code, 0L, "")) {
                            res.putBoolean("ok", false);
                            res.putString("error", "code_taken");
                            res.putString("message", "输入码已被占用");
                            Log.i(TAG, "xiaoai upsert new code taken code=" + code);
                            return res;
                        }
                        ContentValues cv = new ContentValues();
                        cv.put("words", words);
                        cv.put("status", 0);
                        long inserted;
                        try {
                            inserted = db.insertOrThrow("phrase", null, cv);
                        } catch (Throwable insertError) {
                            Log.e(TAG, "xiaoai upsert insert failed", insertError);
                            res.putBoolean("ok", false);
                            res.putString("error", "insert_failed");
                            res.putString("message", "写入常用语失败，请重试");
                            return res;
                        }
                        if (inserted <= 0) {
                            res.putBoolean("ok", false);
                            res.putString("error", "insert_failed");
                            res.putString("message", "写入常用语失败，请重试");
                            return res;
                        }
                        newId = inserted;
                    }
                    SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                    String lines = sp.getString(PHRASE_KEY_LINES, "");
                    LinkedHashMap<String, Long> codeIds = readCodeIds(sp);
                    if (oldCode.length() > 0 && !oldCode.equals(code)) {
                        lines = removeCodeForRow(lines, codeIds, oldCode, newId, baseOldWords);
                    }
                    if (baseOldWords.length() > 0 && !baseOldWords.equals(words)) {
                        lines = replacePhraseValueForRow(lines, codeIds, baseOldWords, words, newId);
                    }
                    if (code.length() > 0) {
                        lines = setPhraseCodeForRow(lines, code, words, newId, codeIds);
                    } else if (oldCode.length() > 0 && baseOldWords.equals(words)) {
                        lines = removeCodeForRow(lines, codeIds, oldCode, newId, baseOldWords);
                    }
                    sp.edit().putString(PHRASE_KEY_LINES, lines).commit();
                    Map<String, String> currentCodes = parseLines(lines);
                    java.util.Iterator<Map.Entry<String, Long>> idIt = codeIds.entrySet().iterator();
                    while (idIt.hasNext()) {
                        if (!currentCodes.containsKey(idIt.next().getKey())) idIt.remove();
                    }
                    if (code.length() > 0 && newId > 0) {
                        codeIds.put(code, newId);
                    } else if (code.length() > 0) {
                        codeIds.remove(code);
                    }
                    writeCodeIds(sp, codeIds);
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
        res.putString("error", ok ? "" : "save_failed");
        res.putString("message", ok ? "已保存" : "保存失败，请重试");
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
                    LinkedHashMap<String, Long> ids = readCodeIds(sp);
                    if (code.length() > 0) {
                        lines = removeCodeForRow(lines, ids, code, id, words);
                    }
                    if (id > 0) {
                        lines = removeCodesForRowId(lines, ids, id);
                    }
                    sp.edit().putString(PHRASE_KEY_LINES, lines).commit();
                    Map<String, String> currentCodes = parseLines(lines);
                    java.util.Iterator<Map.Entry<String, Long>> idIt = ids.entrySet().iterator();
                    while (idIt.hasNext()) {
                        if (!currentCodes.containsKey(idIt.next().getKey())) idIt.remove();
                    }
                    writeCodeIds(sp, ids);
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

    private static void ensureDuplicatePhraseSupport() {
        try {
            Context app = currentApplication();
            if (app == null) return;
            SQLiteDatabase db = openPhraseDb(app);
            if (db == null) return;
            try {
                ensurePhraseTableAllowsDuplicates(db);
            } finally {
                db.close();
            }
        } catch (Throwable t) {
            Log.e(TAG, "ensure duplicate phrase support failed", t);
        }
    }

    private static synchronized void ensurePhraseTableAllowsDuplicates(SQLiteDatabase db) {
        if (db == null) return;
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT sql FROM sqlite_master WHERE type='table' AND name='phrase'", null);
            if (!c.moveToFirst()) return;
            String sql = c.getString(0);
            c.close();
            c = null;
            if (sql == null) return;
            Matcher m = PHRASE_WORDS_UNIQUE.matcher(sql);
            if (!m.find()) {
                return;
            }
            String newSql = PHRASE_WORDS_UNIQUE.matcher(sql).replaceFirst("$1");
            int open = newSql.indexOf('(');
            if (open < 0) return;
            String createNew = "CREATE TABLE phrase__xiaoai_dup " + newSql.substring(open);
            ArrayList<String> cols = new ArrayList<>();
            c = db.rawQuery("PRAGMA table_info(phrase)", null);
            int nameIdx = c.getColumnIndex("name");
            while (c.moveToNext()) {
                String name = c.getString(nameIdx);
                if (name != null && name.length() > 0) {
                    cols.add("\"" + name.replace("\"", "\"\"") + "\"");
                }
            }
            c.close();
            c = null;
            if (cols.isEmpty()) return;
            StringBuilder colList = new StringBuilder();
            for (String col : cols) {
                if (colList.length() > 0) colList.append(", ");
                colList.append(col);
            }
            Cursor busy = db.rawQuery("PRAGMA busy_timeout=3000", null);
            if (busy != null) busy.close();
            db.beginTransaction();
            try {
                db.execSQL("DROP TABLE IF EXISTS phrase__xiaoai_dup");
                db.execSQL(createNew);
                db.execSQL("INSERT INTO phrase__xiaoai_dup (" + colList + ") SELECT " + colList + " FROM phrase");
                db.execSQL("DROP TABLE phrase");
                db.execSQL("ALTER TABLE phrase__xiaoai_dup RENAME TO phrase");
                db.setTransactionSuccessful();
                Log.i(TAG, "migrated phrase table to allow duplicate words");
            } finally {
                db.endTransaction();
            }
        } catch (Throwable t) {
            Log.e(TAG, "migrate phrase table failed", t);
        } finally {
            if (c != null) c.close();
        }
    }

    private static String queryWordsById(SQLiteDatabase db, long id) {
        if (db == null || id <= 0) return "";
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT words FROM phrase WHERE _id = ? LIMIT 1", new String[]{String.valueOf(id)});
            if (c != null && c.moveToFirst()) {
                String w = c.getString(0);
                return w == null ? "" : w;
            }
        } catch (Throwable t) {
            Log.e(TAG, "query words by id failed", t);
        } finally {
            if (c != null) c.close();
        }
        return "";
    }

    private static String queryDbWordsById(Context ctx, long id) {
        if (ctx == null || id <= 0) return "";
        SQLiteDatabase db = openPhraseDb(ctx);
        if (db == null) return "";
        try {
            return queryWordsById(db, id);
        } finally {
            db.close();
        }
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

    private static List<PhraseRow> queryDbRowsForSelection(Object uriArg, Object selectionArg,
                                                         Object argsArg) {
        List<PhraseRow> out = new ArrayList<>();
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
            c = db.query("phrase", new String[]{"_id", "words"}, sel, args, null, null, "_id ASC");
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String w = c.getString(1);
                if (id > 0 && w != null && w.length() > 0) out.add(new PhraseRow(id, w));
            }
        } catch (Throwable t) {
            Log.e(TAG, "query old rows failed", t);
        } finally {
            if (c != null) c.close();
            db.close();
        }
        return out;
    }

    private static void adjustCodesForRowsByIds(List<PhraseRow> oldRows, String newWords, boolean deleted) {
        if (oldRows == null || oldRows.isEmpty()) return;
        Context app;
        try {
            app = currentApplication();
        } catch (Throwable t) {
            return;
        }
        if (app == null) return;
        SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
        String lines = sp.getString(PHRASE_KEY_LINES, "");
        LinkedHashMap<String, Long> ids = readCodeIds(sp);
        String beforeIds = serializeCodeIds(ids);
        String updated = lines;
        for (PhraseRow row : oldRows) {
            if (row == null || row.id <= 0) continue;
            if (deleted) {
                updated = removeCodesForRowId(updated, ids, row.id);
                try {
                    if (!hasRemainingPhraseWords(app, row.words)) {
                        updated = removeUnboundCodesForPhrase(updated, ids, row.words);
                    }
                } catch (Throwable ignored) {
                }
            } else if (newWords != null && newWords.length() > 0
                    && !normalizePhrase(newWords).equals(normalizePhrase(row.words))) {
                updated = replacePhraseValueForRow(updated, ids, row.words, newWords, row.id);
            }
        }
        boolean idsChanged = !beforeIds.equals(serializeCodeIds(ids));
        if (!updated.equals(lines)) {
            sp.edit().putString(PHRASE_KEY_LINES, updated).commit();
        }
        if (idsChanged) {
            pruneCodeIds(sp, updated);
            writeCodeIds(sp, ids);
            lastLoadAt = 0L;
        }
        if (!updated.equals(lines)) {
            lastLoadAt = 0L;
        }
    }

    private static String replacePhraseValueForRow(String lines, Map<String, Long> ids,
                                                   String oldPhrase, String newPhrase, long rowId) {
        String oldNorm = normalizePhrase(oldPhrase);
        String newNorm = normalizePhrase(newPhrase);
        if (lines == null || lines.length() == 0 || oldNorm.length() == 0 || newNorm.length() == 0) return lines;
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : parseLines(lines).entrySet()) {
            String value = normalizePhrase(e.getValue());
            if (oldNorm.equals(value)) {
                Long bound = ids == null ? null : ids.get(e.getKey());
                if (rowId > 0 ? (bound != null && bound.longValue() == rowId) : true) {
                    map.put(e.getKey(), newNorm);
                    continue;
                }
            }
            map.put(e.getKey(), value);
        }
        return serializeLines(map);
    }

    private static String removeCodeForRow(String lines, Map<String, Long> ids, String code,
                                           long rowId, String oldWords) {
        String key = normalizeCode(code);
        if (lines == null || lines.length() == 0 || key.length() == 0) return lines;
        Map<String, String> map = new LinkedHashMap<>(parseLines(lines));
        if (!map.containsKey(key)) {
            if (ids != null) ids.remove(key);
            return lines;
        }
        Long bound = ids == null ? null : ids.get(key);
        boolean own = rowId > 0 && bound != null && bound.longValue() == rowId;
        if (!own && (bound == null || bound <= 0) && oldWords != null) {
            String oldNorm = normalizePhrase(oldWords);
            if (oldNorm.length() > 0 && oldNorm.equals(normalizePhrase(map.get(key)))) own = true;
        }
        if (!own) return lines;
        map.remove(key);
        if (ids != null) ids.remove(key);
        return serializeLines(map);
    }

    private static boolean hasRemainingPhraseWords(Context app, String words) {
        String w = normalizePhrase(words);
        if (app == null || w.length() == 0) return false;
        SQLiteDatabase db = openPhraseDb(app);
        if (db == null) return false;
        Cursor c = null;
        try {
            c = db.rawQuery("SELECT 1 FROM phrase WHERE words = ? AND status != 1 LIMIT 1", new String[]{w});
            return c != null && c.moveToFirst();
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (c != null) c.close();
            db.close();
        }
    }

    private static String removeUnboundCodesForPhrase(String lines, Map<String, Long> ids, String words) {
        String target = normalizePhrase(words);
        if (lines == null || target.length() == 0) return lines;
        Map<String, String> map = new LinkedHashMap<>(parseLines(lines));
        boolean changed = false;
        java.util.Iterator<Map.Entry<String, String>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            Long bound = ids == null ? null : ids.get(e.getKey());
            if ((bound == null || bound <= 0) && target.equals(normalizePhrase(e.getValue()))) {
                it.remove();
                if (ids != null) ids.remove(e.getKey());
                changed = true;
            }
        }
        return changed ? serializeLines(map) : lines;
    }

    private static String removeCodesForRowId(String lines, Map<String, Long> ids, long rowId) {
        if (lines == null || rowId <= 0) return lines;
        Map<String, String> map = new LinkedHashMap<>(parseLines(lines));
        boolean changed = false;
        java.util.Iterator<Map.Entry<String, String>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            Long bound = ids == null ? null : ids.get(e.getKey());
            if (bound != null && bound.longValue() == rowId) {
                it.remove();
                if (ids != null) ids.remove(e.getKey());
                changed = true;
            }
        }
        if (ids != null) {
            java.util.Iterator<Map.Entry<String, Long>> idIt = ids.entrySet().iterator();
            while (idIt.hasNext()) {
                Long bound = idIt.next().getValue();
                if (bound != null && bound.longValue() == rowId) {
                    idIt.remove();
                    changed = true;
                }
            }
        }
        return changed ? serializeLines(map) : lines;
    }

    private static boolean isCodeTaken(String rawCode, long phraseId, String oldPhrase) {
        String key = normalizeCode(rawCode);
        if (key.length() == 0) return false;
        try {
            Context app = currentApplication();
            if (app == null) return false;
            SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
            Map<String, String> lines = parseLines(sp.getString(PHRASE_KEY_LINES, ""));
            Map<String, Long> ids = readCodeIds(sp);
            boolean hasLine = lines.containsKey(key);
            Long bound = ids.get(key);
            if (!hasLine && bound == null) return false;
            if (phraseId > 0 && bound != null && bound.longValue() == phraseId) return false;
            if (bound != null && bound > 0 && bound.longValue() != phraseId) return true;
            if (phraseId > 0 && bound == null && hasLine) {
                String mapped = normalizePhrase(lines.get(key));
                if (mapped.length() > 0 && mapped.equals(normalizePhrase(oldPhrase))) return false;
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "check code taken failed", t);
            return false;
        }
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
            if (which == -1 && state != null) {
                try {
                    String phrase = state.phraseEdit != null
                            ? state.phraseEdit.getText().toString().trim() : "";
                    String rawCode = (state.codeEdit != null
                            ? state.codeEdit.getText().toString() : state.code).trim();
                    if (phrase.length() > 0 && activity instanceof Context && !isValidInputCode(rawCode)) {
                        Toast.makeText((Context) activity, "输入码仅支持字母、数字、- 和 _", Toast.LENGTH_SHORT).show();
                        return null;
                    }
                    String code = normalizeCode(rawCode);
                    if (phrase.length() > 0 && activity instanceof Context) {
                        Context ctx = (Context) activity;
                        String oldWords = state.phraseId > 0 ? queryDbWordsById(ctx, state.phraseId) : "";
                        if (code.length() > 0 && isCodeTaken(code, state.phraseId, oldWords)) {
                            Toast.makeText(ctx, "输入码已被占用", Toast.LENGTH_SHORT).show();
                            Log.i(TAG, "phrase editor blocked taken code=" + code + " id=" + state.phraseId);
                            return null;
                        }
                        callPhraseProvider(ctx, "upsert_phrase", code, phrase, state.phraseId,
                                oldWords, state.originalCode);
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "save phrase code failed", t);
                }
            }
            return chain.proceed();
        });

        try {
            Class<?> adapterCls = Class.forName("com.miui.phrase.j", false, cl);
            Method bind = findMethod(adapterCls, "onBindViewHolder", 2);
            hook(bind).setId("xiaoai-phrase-list-bind").setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object holder = chain.getArg(0);
                    Object posArg = chain.getArg(1);
                    if (holder != null && posArg instanceof Integer) {
                        Object itemView = getFieldValue(holder, "itemView");
                        if (itemView instanceof ViewGroup) {
                            long phraseId = readAdapterEntityId(chain.getThisObject(),
                                    (Integer) posArg, "f");
                            decoratePhraseItem((ViewGroup) itemView, ((View) itemView).getContext(), phraseId);
                        }
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "decorate phrase list item failed", t);
                }
                return result;
            });
        } catch (Throwable t) {
            Log.e(TAG, "hook phrase list failed", t);
        }
    }

    private static long readAdapterEntityId(Object adapter, int position, String listField) {
        if (adapter == null || position < 0) return 0L;
        try {
            Field field = findField(adapter.getClass(), listField);
            if (field == null) return 0L;
            field.setAccessible(true);
            Object value = field.get(adapter);
            if (!(value instanceof List)) return 0L;
            List<?> list = (List<?>) value;
            if (position >= list.size()) return 0L;
            return readEntityLong(list.get(position), "getId", "mId");
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    private static void decoratePhraseItem(ViewGroup item, Context ctx, long phraseId) {
        boolean night = (ctx.getResources().getConfiguration().uiMode & 48) == 32;
        ViewGroup wrapper = (ViewGroup) item.findViewWithTag("xiaoai_phrase_code_wrapper");
            if (wrapper == null) {
                TextView src = findText1(item);
                if (src == null) {
                    return;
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
                return;
            }
            String words = normalizePhrase(text.getText() == null ? "" : text.getText().toString());
            String code = resolveCodeForPhrase(phraseId, words);
            View badge = wrapper.findViewWithTag("xiaoai_phrase_code_badge");
            if (code == null || code.length() == 0) {
                if (badge != null && badge.getVisibility() != View.GONE) {
                    badge.setVisibility(View.GONE);
                }
                return;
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
                return;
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
            codeView.setIncludeFontPadding(false);
            codeView.setGravity(Gravity.CENTER);
            codeView.setTextColor(night ? Color.rgb(150, 190, 255) : Color.rgb(59, 123, 246));
            codeView.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));
            codeView.setBackground(bg);
            row.addView(codeView, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            TextView label = new TextView(ctx);
            label.setText("输入码");
            label.setTextSize(12);
            label.setIncludeFontPadding(false);
            label.setGravity(Gravity.CENTER);
            label.setTextColor(night ? Color.rgb(160, 160, 160) : Color.rgb(130, 130, 130));
            label.setPadding(0, dp(ctx, 2), 0, dp(ctx, 2));
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.leftMargin = dp(ctx, 6);
            row.addView(label, labelLp);

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = dp(ctx, 6);
            wrapper.addView(row, rowLp);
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

    private static long readEditorPhraseId(Object activity) {
        if (activity instanceof Activity) {
            try {
                long id = ((Activity) activity).getIntent().getLongExtra("_id", 0L);
                if (id > 0) return id;
            } catch (Throwable ignored) {
            }
        }
        try {
            Object entity = getFieldValue(activity, "u");
            if (entity != null) {
                Method getId = findMethod(entity.getClass(), "getId", 0);
                getId.setAccessible(true);
                Object value = getId.invoke(entity);
                if (value instanceof Number && ((Number) value).longValue() > 0) {
                    return ((Number) value).longValue();
                }
            }
        } catch (Throwable ignored) {
        }
        return 0L;
    }

    private static void enforceMaxLength(final EditText edit, final int max) {
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            }
            @Override public void afterTextChanged(Editable s) {
                if (s != null && s.length() > max) {
                    s.delete(max, s.length());
                }
            }
        });
        Editable cur = edit.getText();
        if (cur != null && cur.length() > max) {
            cur.delete(max, cur.length());
        }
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
        // 系统布局给常用语内容框设置了 maxLength=256：去掉原限制，统一改成 1000 字上限。
        try {
            InputFilter[] filters = phraseEdit.getFilters();
            List<InputFilter> kept = new ArrayList<>();
            boolean removed = false;
            if (filters != null) {
                for (InputFilter f : filters) {
                    if (f instanceof InputFilter.LengthFilter) {
                        removed = true;
                    } else if (f != null) {
                        kept.add(f);
                    }
                }
            }
            kept.add(new InputFilter.LengthFilter(1000));
            phraseEdit.setFilters(kept.toArray(new InputFilter[0]));
            enforceMaxLength(phraseEdit, 1000);
            Log.i(TAG, "phrase maxLength set 1000 removedOld=" + removed);
        } catch (Throwable t) {
            Log.e(TAG, "set phrase maxLength failed", t);
        }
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
        state.phraseId = readEditorPhraseId(activity);
        EDITOR_STATES.put(activity, state);

        // 系统在 super.onCreate 里用原布局的 maxLength=256 先把内容截断了：
        // 换掉过滤器后按数据库原文补回，编辑长常用语时不再只显示前 256 字。
        if (state.phraseId > 0) {
            try {
                String dbWords = normalizePhrase(queryDbWordsById(ctx, state.phraseId));
                CharSequence currentCs = phraseEdit.getText();
                String shown = currentCs == null ? "" : currentCs.toString();
                if (dbWords.length() > shown.length() && dbWords.startsWith(shown)) {
                    phraseEdit.setText(dbWords);
                    phraseEdit.setSelection(dbWords.length());
                    Log.i(TAG, "phrase editor restored full words len=" + dbWords.length() + " shown=" + shown.length());
                }
            } catch (Throwable t) {
                Log.e(TAG, "restore phrase editor words failed", t);
            }
        }

        ViewGroup.LayoutParams oldLp = phraseEdit.getLayoutParams();
        int marginLeft = 0, marginTop = 0, marginRight = 0, marginBottom = 0;
        if (oldLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) oldLp;
            marginLeft = mlp.leftMargin;
            marginTop = mlp.topMargin;
            marginRight = mlp.rightMargin;
            marginBottom = mlp.bottomMargin;
        }

        // 常用语输入框：锁定 5 行高度，超出内容在框内滚动，不随内容撑高。
        int padLeft = phraseEdit.getPaddingLeft();
        int padRight = phraseEdit.getPaddingRight();
        phraseEdit.setGravity(Gravity.TOP | Gravity.START);
        phraseEdit.setPadding(padLeft, dp(ctx, 15), padRight, dp(ctx, 15));
        phraseEdit.setMinLines(5);
        phraseEdit.setMaxLines(5);
        phraseEdit.setVerticalScrollBarEnabled(false);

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

        final TextView countView = new TextView(ctx);
        countView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        countView.setTextColor(textGray);
        countView.setGravity(Gravity.END);
        final Runnable updateCount = () -> {
            CharSequence cs = phraseEdit.getText();
            int len = cs == null ? 0 : cs.length();
            countView.setText(len + "/1000");
        };
        updateCount.run();
        LinearLayout.LayoutParams countLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        countLp.topMargin = dp(ctx, 2);
        column.addView(countView, countLp);
        phraseEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            }
            @Override public void afterTextChanged(Editable s) {
                updateCount.run();
            }
        });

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

        loadInitialPhraseCode(state);
        phraseEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            }
            @Override public void afterTextChanged(Editable s) {
                loadInitialPhraseCode(state);
            }
        });
    }

    private static void loadInitialPhraseCode(final PhraseCodeState state) {
        if (state == null || state.initialLookupStarted || state.phraseEdit == null) return;
        CharSequence cs = state.phraseEdit.getText();
        if (cs == null || cs.toString().trim().length() == 0) return;
        final long phraseId = state.phraseId;
        if (phraseId <= 0) {
            // 新建常用语不继承同内容旧条目的短码
            state.initialLookupStarted = true;
            return;
        }
        state.initialLookupStarted = true;
        final String initialPhrase = cs.toString().trim();
        new Thread(() -> {
            String found = lookupCodeForPhraseId(phraseId);
            if (found == null) {
                String legacy = lookupCodeForPhrase(initialPhrase);
                if (legacy != null && legacy.length() > 0) {
                    long firstId = firstPhraseIdForText(initialPhrase);
                    if (firstId == phraseId && bindCodeIdIfUnbound(legacy, phraseId)) {
                        found = legacy;
                    }
                }
            }
            if (found != null && found.length() > 0) {
                final String result = found;
                state.originalCode = result;
                if (state.codeEdit != null) {
                    state.codeEdit.post(() -> {
                        if (state.codeEdit.getText().length() == 0) {
                            state.codeEdit.setText(result);
                            state.codeEdit.setSelection(result.length());
                        }
                    });
                }
            }
        }, "xiaoai-code-lookup").start();
    }

    private static long firstPhraseIdForText(String phrase) {
        if (phrase == null || phrase.trim().length() == 0) return 0L;
        Context app = null;
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            app = currentApplication();
            if (app == null) return 0L;
            db = openPhraseDb(app);
            if (db == null) return 0L;
            c = db.rawQuery("SELECT _id FROM phrase WHERE status != 1 AND words = ? ORDER BY _id ASC LIMIT 1",
                    new String[]{phrase.trim()});
            if (c != null && c.moveToFirst()) return c.getLong(0);
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        return 0L;
    }

    private static boolean bindCodeIdIfUnbound(String code, long phraseId) {
        if (phraseId <= 0) return false;
        try {
            Context app = currentApplication();
            if (app == null) return false;
            SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
            LinkedHashMap<String, Long> ids = readCodeIds(sp);
            String key = normalizeCode(code);
            if (key.length() == 0) return false;
            Long existing = ids.get(key);
            if (existing != null && existing > 0) return existing == phraseId;
            ids.put(key, phraseId);
            writeCodeIds(sp, ids);
            lastLoadAt = 0L;
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String lookupCodeForPhraseId(long phraseId) {
        if (phraseId <= 0) return null;
        try {
            loadPhrases();
            return cachedIdCodes.get(phraseId);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String resolveCodeForPhrase(long phraseId, String phrase) {
        loadPhrases();
        if (phraseId > 0) {
            String bound = cachedIdCodes.get(phraseId);
            if (bound != null && bound.length() > 0) return bound;
        }
        String code = lookupCodeForPhrase(phrase);
        if (code == null || code.length() == 0) return null;
        Long boundId = cachedCodeIds.get(normalizeCode(code));
        if (boundId != null && boundId > 0 && boundId != phraseId) return null;
        return code;
    }

    private static LinkedHashMap<String, Long> parseCodeIds(String text) {
        LinkedHashMap<String, Long> map = new LinkedHashMap<>();
        try {
            if (text == null || text.length() == 0) return map;
            for (String raw : text.split("\n")) {
                String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String code = normalizeCode(line.substring(0, eq));
                if (code.length() == 0) continue;
                try {
                    long id = Long.parseLong(line.substring(eq + 1).trim());
                    if (id > 0) map.put(code, id);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return map;
    }

    private static LinkedHashMap<String, Long> readCodeIds(SharedPreferences sp) {
        try {
            return parseCodeIds(sp.getString(PHRASE_KEY_IDS, ""));
        } catch (Throwable ignored) {
            return new LinkedHashMap<>();
        }
    }

    private static String serializeCodeIds(Map<String, Long> ids) {
        StringBuilder sb = new StringBuilder();
        if (ids != null) {
            for (Map.Entry<String, Long> e : ids.entrySet()) {
                String code = normalizeCode(e.getKey());
                Long id = e.getValue();
                if (code.length() == 0 || id == null || id <= 0) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(code).append('=').append(id);
            }
        }
        return sb.toString();
    }

    private static void writeCodeIds(SharedPreferences sp, Map<String, Long> ids) {
        sp.edit().putString(PHRASE_KEY_IDS, serializeCodeIds(ids)).commit();
    }

    private static synchronized void reconcilePhraseCodes(Context app) {
        if (app == null) return;
        Cursor c = null;
        SQLiteDatabase db = null;
        try {
            SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
            String rawLines = sp.getString(PHRASE_KEY_LINES, "");
            Map<String, String> codes = new LinkedHashMap<>(parseLines(rawLines));
            LinkedHashMap<String, Long> oldIds = readCodeIds(sp);

            LinkedHashMap<Long, String> activeRows = new LinkedHashMap<>();
            db = openPhraseDb(app);
            if (db == null) return;
            c = db.rawQuery("SELECT _id, words FROM phrase WHERE status != 1 ORDER BY _id ASC", null);
            if (c != null) {
                while (c.moveToNext()) {
                    long id = c.getLong(0);
                    String w = normalizePhrase(c.getString(1));
                    if (id > 0 && w.length() > 0) activeRows.put(id, w);
                }
            }

            LinkedHashMap<String, String> finalCodes = new LinkedHashMap<>();
            LinkedHashMap<String, Long> finalIds = new LinkedHashMap<>();
            Set<Long> usedRowIds = new HashSet<>();

            // 已绑定行 id 的输入码：以常用语表为准，行没了就删除，内容被改了就跟随更新。
            for (Map.Entry<String, String> e : codes.entrySet()) {
                String code = normalizeCode(e.getKey());
                String value = normalizePhrase(e.getValue());
                if (code.length() == 0 || value.length() == 0) continue;
                Long bound = oldIds.get(code);
                if (bound == null || bound <= 0) continue;
                if (activeRows.containsKey(bound) && !usedRowIds.contains(bound)) {
                    String rowWords = activeRows.get(bound);
                    finalCodes.put(code, rowWords);
                    finalIds.put(code, bound);
                    usedRowIds.add(bound);
                } else if (isPendingBindFor(code, value)) {
                    finalCodes.put(code, value);
                }
            }

            // 未绑定（旧版本遗留）的输入码：能对上现有常用语的补绑，对不上的作为残留清掉。
            for (Map.Entry<String, String> e : codes.entrySet()) {
                String code = normalizeCode(e.getKey());
                String value = normalizePhrase(e.getValue());
                if (code.length() == 0 || value.length() == 0 || finalCodes.containsKey(code)) continue;
                Long bound = oldIds.get(code);
                if (bound != null && bound > 0) continue;
                if (isPendingBindFor(code, value)) {
                    finalCodes.put(code, value);
                    continue;
                }
                long matched = 0L;
                for (Map.Entry<Long, String> row : activeRows.entrySet()) {
                    if (!usedRowIds.contains(row.getKey()) && value.equals(row.getValue())) {
                        matched = row.getKey();
                        break;
                    }
                }
                if (matched > 0) {
                    finalCodes.put(code, value);
                    finalIds.put(code, matched);
                    usedRowIds.add(matched);
                }
            }

            String cleanedLines = serializeLines(finalCodes);
            String oldIdsText = serializeCodeIds(oldIds);
            String newIdsText = serializeCodeIds(finalIds);
            boolean linesChanged = !cleanedLines.equals(rawLines);
            boolean idsChanged = !newIdsText.equals(oldIdsText);
            if (linesChanged || idsChanged) {
                SharedPreferences.Editor ed = sp.edit();
                if (linesChanged) ed.putString(PHRASE_KEY_LINES, cleanedLines);
                if (idsChanged) ed.putString(PHRASE_KEY_IDS, newIdsText);
                ed.commit();
                lastDedupedLines = cleanedLines;
                lastLoadAt = 0L;
                Log.i(TAG, "reconciled phrase codes before=" + codes.size() + " after=" + finalCodes.size()
                        + " linesChanged=" + linesChanged + " idsChanged=" + idsChanged);
            } else {
                lastDedupedLines = rawLines;
            }
        } catch (Throwable t) {
            Log.e(TAG, "reconcile phrase codes failed", t);
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
    }

    private static boolean isPendingBindFor(String code, String phrase) {
        String c = normalizeCode(code);
        String p = normalizePhrase(phrase);
        if (c.length() == 0 || p.length() == 0) return false;
        synchronized (PENDING_NEW_BINDS) {
            purgeExpiredPendingBinds(SystemClock.elapsedRealtime());
            PendingBind pending = PENDING_NEW_BINDS.get(p);
            return pending != null && c.equals(normalizeCode(pending.code));
        }
    }

    private static void pruneCodeIds(SharedPreferences sp, String lines) {
        Map<String, Long> ids = readCodeIds(sp);
        if (ids.isEmpty()) return;
        Map<String, String> codes = parseLines(lines);
        boolean changed = false;
        java.util.Iterator<Map.Entry<String, Long>> it = ids.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Long> e = it.next();
            if (!codes.containsKey(e.getKey())) {
                it.remove();
                changed = true;
            }
        }
        if (changed) writeCodeIds(sp, ids);
    }

    private static String lookupCodeForPhrase(String phrase) {
        String target = normalizePhrase(phrase);
        if (target.length() == 0) return null;
        try {
            Map<String, String> phrases = loadPhrases();
            for (Map.Entry<String, String> entry : phrases.entrySet()) {
                if (target.equals(normalizePhrase(entry.getValue()))) {
                    return entry.getKey();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void callPhraseProvider(Context ctx, String method, String code, String phrase,
                                           long phraseId, String oldWords, String oldCodeHint) {
        try {
            SharedPreferences sp = ctx.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
            String lines = sp.getString(PHRASE_KEY_LINES, "");
            String newLines;
            String normPhrase = normalizePhrase(phrase);
            String key = normalizeCode(code);
            LinkedHashMap<String, Long> ids = readCodeIds(sp);
            if ("upsert_phrase".equals(method)) {
                if (normPhrase.length() == 0) return;
                if (phraseId > 0) {
                    String previousCode = null;
                    for (Map.Entry<String, Long> e : ids.entrySet()) {
                        if (e.getValue() != null && e.getValue().longValue() == phraseId) {
                            previousCode = e.getKey();
                            break;
                        }
                    }
                    if (previousCode == null || previousCode.length() == 0) {
                        previousCode = normalizeCode(oldCodeHint);
                    }
                    if (previousCode.length() > 0 && !previousCode.equals(key)) {
                        lines = removeCodeForRow(lines, ids, previousCode, phraseId, oldWords);
                    }
                    String oldNorm = normalizePhrase(oldWords);
                    if (oldNorm.length() > 0 && !oldNorm.equals(normPhrase)) {
                        lines = replacePhraseValueForRow(lines, ids, oldNorm, normPhrase, phraseId);
                    }
                }
                newLines = setPhraseCodeForRow(lines, key, normPhrase, phraseId, ids);
                if (key.length() > 0 && phraseId <= 0) {
                    rememberPendingBind(normPhrase, key);
                }
            } else if ("remove_code".equals(method)) {
                newLines = removeLine(lines, key);
            } else {
                return;
            }
            boolean ok = sp.edit().putString(PHRASE_KEY_LINES, newLines).commit();
            Map<String, String> currentCodes = parseLines(newLines);
            java.util.Iterator<Map.Entry<String, Long>> idIt = ids.entrySet().iterator();
            while (idIt.hasNext()) {
                if (!currentCodes.containsKey(idIt.next().getKey())) idIt.remove();
            }
            if ("upsert_phrase".equals(method) && key.length() > 0 && phraseId > 0) {
                ids.put(key, phraseId);
            } else if (key.length() > 0) {
                ids.remove(key);
            }
            writeCodeIds(sp, ids);
            lastLoadAt = 0L;
            Log.i(TAG, "phrase local " + method + " code=" + key + " id=" + phraseId + " ok=" + ok);
        } catch (Throwable t) {
            Log.e(TAG, "phrase local save failed", t);
        }
    }

    private static void purgeExpiredPendingBinds(long now) {
        java.util.Iterator<Map.Entry<String, PendingBind>> it = PENDING_NEW_BINDS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, PendingBind> e = it.next();
            if (e.getValue() == null || now - e.getValue().at > PENDING_BIND_TTL_MS) {
                it.remove();
            }
        }
    }

    private static void rememberPendingBind(String phrase, String code) {
        String p = normalizePhrase(phrase);
        String c = normalizeCode(code);
        if (p.length() == 0 || c.length() == 0) return;
        synchronized (PENDING_NEW_BINDS) {
            long now = SystemClock.elapsedRealtime();
            purgeExpiredPendingBinds(now);
            PENDING_NEW_BINDS.put(p, new PendingBind(c, now));
        }
    }

    private static void bindPendingCodeToId(String words, long phraseId) {
        if (phraseId <= 0) return;
        String phrase = normalizePhrase(words);
        if (phrase.length() == 0) return;
        PendingBind pending;
        synchronized (PENDING_NEW_BINDS) {
            long now = SystemClock.elapsedRealtime();
            purgeExpiredPendingBinds(now);
            pending = PENDING_NEW_BINDS.remove(phrase);
        }
        if (pending == null) return;
        try {
            Context app = currentApplication();
            if (app == null) return;
            SharedPreferences sp = app.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
            String lines = sp.getString(PHRASE_KEY_LINES, "");
            String mapped = parseLines(lines).get(pending.code);
            if (mapped == null || !phrase.equals(normalizePhrase(mapped))) {
                Log.i(TAG, "pending bind skipped code=" + pending.code + " id=" + phraseId);
                return;
            }
            LinkedHashMap<String, Long> ids = readCodeIds(sp);
            ids.put(pending.code, phraseId);
            writeCodeIds(sp, ids);
            lastLoadAt = 0L;
            Log.i(TAG, "bound new phrase id=" + phraseId + " code=" + pending.code);
        } catch (Throwable t) {
            Log.e(TAG, "pending bind failed", t);
        }
    }

    private static String setPhraseCodeForRow(String lines, String code, String phrase,
                                              long phraseId, LinkedHashMap<String, Long> ids) {
        String key = normalizeCode(code);
        String value = normalizePhrase(phrase);
        if (value.length() == 0) return lines;
        if (key.length() > 0) {
            ids.remove(key);
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : parseLines(lines).entrySet()) {
            String k = e.getKey();
            if (key.length() > 0 && key.equals(k)) continue;
            String v = normalizePhrase(e.getValue());
            if (value.equals(v)) {
                Long bound = ids.get(k);
                if (phraseId > 0 && bound != null && bound.longValue() == phraseId) {
                    ids.remove(k);
                    continue;
                }
            }
            map.put(k, v);
        }
        if (key.length() > 0) {
            map.put(key, value);
            if (phraseId > 0) {
                ids.put(key, phraseId);
            }
        }
        return serializeLines(map);
    }

    private static String upsertLine(String lines, String code, String phrase) {
        String key = normalizeCode(code);
        String value = normalizePhrase(phrase);
        if (key.length() == 0 || value.length() == 0) return lines;
        Map<String, String> map = new LinkedHashMap<>(parseLines(lines));
        map.put(key, value);
        return serializeLines(map);
    }

    private static String removeLine(String lines, String code) {
        String key = normalizeCode(code);
        if (key.length() == 0) return lines;
        Map<String, String> map = new LinkedHashMap<>(parseLines(lines));
        map.remove(key);
        return serializeLines(map);
    }

    private static boolean isValidInputCode(String raw) {
        if (raw == null) return true;
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            if (Character.isWhitespace(c)) continue;
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') continue;
            return false;
        }
        return true;
    }

    private static String normalizeCode(String raw) {
        if (raw == null) return "";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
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

    private void hookClick(Class<?> clazz, String serviceField, String listField, String id) throws Exception {
        Method click = findMethod(clazz, "g", 1);
        hook(click).setId(id).setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            // m73.g 会同步调用内部的 o73.g，避免同一个点击被二次处理
            if (Boolean.TRUE.equals(CLICK_ADJUSTING.get())) {
                return chain.proceed();
            }
            CLICK_ADJUSTING.set(Boolean.TRUE);
            try {
                try {
                    Object arg = chain.getArg(0);
                    if (arg instanceof Integer) {
                        Object self = chain.getThisObject();
                        int index = (Integer) arg;
                        Object service = getFieldValue(self, serviceField);
                        Object listObj = getFieldValue(self, listField);
                        List<?> selfList = listObj instanceof List ? (List<?>) listObj : null;
                        List<?> shownList = getShownList(service);
                        List<?> displayList = (selfList != null && index >= 0 && index < selfList.size())
                                ? selfList : shownList;
                        Object displayCand = displayList != null && index >= 0 && index < displayList.size()
                                ? displayList.get(index) : null;
                        if (isOurCandidate(displayCand)) {
                            commitPhrase(service, candidateText(displayCand));
                            return null;
                        }
                    }
                } catch (Throwable t) {
                    log(Log.ERROR, TAG, "click handle failed", t);
                }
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
        if (normalized.length() == 0) {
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
                    cachedCodeIds = Collections.emptyMap();
                    cachedIdCodes = Collections.emptyMap();
                    lastLoadAt = now;
                    return cachedPhrases;
                }
                ContentResolver resolver = context.getContentResolver();
                Map<String, String> merged = new LinkedHashMap<>();
                LinkedHashMap<String, Long> ids = new LinkedHashMap<>();
                if (PHRASE_PACKAGE.equals(context.getPackageName())) {
                    reconcilePhraseCodes(context);
                    SharedPreferences sp = context.getSharedPreferences(PHRASE_PREFS, Context.MODE_PRIVATE);
                    merged.putAll(parseLines(sp.getString(PHRASE_KEY_LINES, "")));
                    ids.putAll(readCodeIds(sp));
                } else {
                    BridgeData data = queryBridgeData(resolver, PHRASE_BRIDGE_URI);
                    merged.putAll(parseLines(data.lines));
                    ids.putAll(parseCodeIds(data.codeIds));
                }
                cachedPhrases = Collections.unmodifiableMap(merged);
                LinkedHashMap<String, Long> cleanIds = new LinkedHashMap<>();
                LinkedHashMap<Long, String> idCodes = new LinkedHashMap<>();
                for (Map.Entry<String, Long> e : ids.entrySet()) {
                    if (!merged.containsKey(e.getKey()) || e.getValue() == null || e.getValue() <= 0) continue;
                    cleanIds.put(e.getKey(), e.getValue());
                    if (!idCodes.containsKey(e.getValue())) {
                        idCodes.put(e.getValue(), e.getKey());
                    }
                }
                cachedCodeIds = Collections.unmodifiableMap(cleanIds);
                cachedIdCodes = Collections.unmodifiableMap(idCodes);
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

    private static final class BridgeData {
        final String lines;
        final String codeIds;

        BridgeData(String lines, String codeIds) {
            this.lines = lines == null ? "" : lines;
            this.codeIds = codeIds == null ? "" : codeIds;
        }
    }

    private static BridgeData queryBridgeData(ContentResolver resolver, String uri) {
        Cursor cursor = null;
        try {
            cursor = resolver.query(Uri.parse(uri), null, null, null, null);
            if (cursor == null || !cursor.moveToFirst()) {
                Log.i(TAG, "queryBridge empty cursor " + uri);
                return new BridgeData("", "");
            }
            int linesIdx = cursor.getColumnIndex("lines");
            int idsIdx = cursor.getColumnIndex("code_ids");
            String lines = linesIdx < 0 ? "" : cursor.getString(linesIdx);
            String codeIds = idsIdx < 0 ? "" : cursor.getString(idsIdx);
            return new BridgeData(lines, codeIds);
        } catch (Throwable t) {
            Log.e(TAG, "query bridge failed " + uri, t);
            return new BridgeData("", "");
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    private static Map<String, String> parseLines(String text) {
        if (text == null || text.length() == 0) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new LinkedHashMap<>();
        String[] lines = text.split("\n", -1);
        String currentCode = null;
        StringBuilder currentValue = null;
        for (String raw : lines) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            int eq = line.indexOf('=');
            String keyPart = eq > 0 ? line.substring(0, eq) : "";
            if (eq > 0 && isCodeKey(keyPart)) {
                putParsedPhrase(map, currentCode, currentValue);
                String key = normalizeCode(keyPart);
                currentCode = key;
                currentValue = new StringBuilder(line.substring(eq + 1));
            } else if (currentValue != null) {
                currentValue.append('\n').append(line);
            }
        }
        putParsedPhrase(map, currentCode, currentValue);
        return Collections.unmodifiableMap(map);
    }

    private static void putParsedPhrase(Map<String, String> map, String code, StringBuilder rawValue) {
        if (code == null || code.length() == 0 || rawValue == null) return;
        String value = normalizePhrase(decodePhraseValue(rawValue.toString()));
        if (value.length() > 0) {
            map.put(code, value);
        }
    }

    private static boolean isCodeKey(String raw) {
        String key = raw == null ? "" : raw.trim();
        if (key.length() == 0) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = Character.toLowerCase(key.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '\'' || c == '_' || c == '-') continue;
            return false;
        }
        return true;
    }

    private static String normalizePhrase(String phrase) {
        if (phrase == null) return "";
        return phrase.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    private static String encodePhraseValue(String phrase) {
        try {
            return "b64:" + Base64.encodeToString(phrase.getBytes("UTF-8"), Base64.NO_WRAP);
        } catch (Throwable t) {
            return phrase.replace('\n', ' ');
        }
    }

    private static String decodePhraseValue(String raw) {
        if (raw == null) return "";
        String value = raw.trim();
        if (value.startsWith("b64:")) {
            try {
                return new String(Base64.decode(value.substring(4), Base64.DEFAULT), "UTF-8");
            } catch (Throwable t) {
                return value;
            }
        }
        return value;
    }

    private static String serializeLines(Map<String, String> map) {
        if (map == null || map.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            String code = normalizeCode(e.getKey());
            String phrase = normalizePhrase(e.getValue());
            if (code.length() == 0 || phrase.length() == 0) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(code).append('=').append(encodePhraseValue(phrase));
        }
        return sb.toString();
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

    private static Object immediateUnitResult(Object service) {
        try {
            ClassLoader cl = service.getClass().getClassLoader();
            Class<?> unit = Class.forName("iw5", false, cl);
            Field field = unit.getDeclaredField("a");
            field.setAccessible(true);
            return field.get(null);
        } catch (Throwable ignored) {
            return null;
        }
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
                        Object adapterObj = chain.getThisObject();
                        Object holder = chain.getArg(0);
                        Object posObj = chain.getArg(1);
                        int pos = posObj instanceof Integer ? (Integer) posObj : -1;
                        if (holder != null) {
                            decorateInputMethodPhraseItem(adapterObj, holder, pos);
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
        hook(startAdd).setId("xiaoai-inputmethod-phrase-add")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Log.i(TAG, "startAddPhraseActivity -> system editor");
            return chain.proceed();
        });
        Method startEdit = findMethod(popupCls, "startEditPhraseActivity", 1);
        hook(startEdit).setId("xiaoai-inputmethod-phrase-edit")
                .setExceptionMode(ExceptionMode.PROTECTIVE).intercept(chain -> {
            Log.i(TAG, "startEditPhraseActivity -> system editor");
            return chain.proceed();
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

    private static boolean isPhraseOverlayShowing() {
        return activePhraseDialog != null || activePhraseOverlay != null;
    }

    private static void closePhraseOverlay() {
        Dialog d = activePhraseDialog;
        activePhraseDialog = null;
        if (d != null) {
            try {
                d.dismiss();
            } catch (Throwable ignored) {
            }
        }
        PopupWindow p = activePhraseOverlay;
        activePhraseOverlay = null;
        if (p != null) {
            try {
                p.dismiss();
            } catch (Throwable ignored) {
            }
        }
    }

    static void observeOverlayImeTouch(MotionEvent ev) {
        try {
            if (ev == null) return;
            if (!isPhraseOverlayShowing() || overlayActiveField == null) return;
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                overlayLastDownX = ev.getX();
                overlayLastDownY = ev.getY();
                overlayLastDownAt = SystemClock.uptimeMillis();
                if (isOverlayBackspacePoint(ev.getX(), ev.getY())) {
                    EditText et = overlayActiveField;
                    overlayBackspaceField = et;
                    overlayBackspaceSnapshot = et.getText() == null ? "" : et.getText().toString();
                    Log.i(TAG, "overlay backspace down x=" + ev.getX() + " y=" + ev.getY()
                            + " len=" + overlayBackspaceSnapshot.length());
                } else {
                    overlayBackspaceField = null;
                    overlayBackspaceSnapshot = null;
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                EditText et = overlayBackspaceField;
                if (et != null) {
                    float dx = ev.getX() - overlayLastDownX;
                    float dy = ev.getY() - overlayLastDownY;
                    float density = et.getResources().getDisplayMetrics().density;
                    float threshold = 28f * density;
                    Log.i(TAG, "overlay backspace up dx=" + dx + " dy=" + dy
                            + " action=" + action + " dur=" + (SystemClock.uptimeMillis() - overlayLastDownAt));
                    if (action == MotionEvent.ACTION_UP && Math.abs(dx) < 70f * density) {
                        if (dy < -threshold) {
                            String backup = overlayBackspaceSnapshot;
                            overlayClearField(et);
                            if (backup != null && backup.length() > 0) {
                                overlayClearedBackup = backup;
                                overlayClearedField = et;
                            }
                            Log.i(TAG, "overlay swipe up clear len=" + (backup == null ? 0 : backup.length()));
                        } else if (dy > threshold) {
                            String backup = overlayClearedBackup != null ? overlayClearedBackup : overlayBackspaceSnapshot;
                            if (backup != null && backup.length() > 0) {
                                overlayRestoreField(et, backup);
                                Log.i(TAG, "overlay swipe down restore len=" + backup.length());
                            }
                            overlayClearedBackup = null;
                            overlayClearedField = null;
                        }
                    }
                    overlayBackspaceField = null;
                    overlayBackspaceSnapshot = null;
                }
            } else if (action == MotionEvent.ACTION_MOVE && overlayBackspaceField != null) {
                float dy = ev.getY() - overlayLastDownY;
                float density = overlayBackspaceField.getResources().getDisplayMetrics().density;
                if (Math.abs(dy) > 14f * density) overlayBackspaceDragged = true;
            }
        } catch (Throwable t) {
            Log.e(TAG, "overlay touch observe failed", t);
        }
    }

    private static boolean isOverlayBackspacePoint(float x, float y) {
        EditText et = overlayActiveField;
        if (et == null) return false;
        float density = et.getResources().getDisplayMetrics().density;
        long now = SystemClock.uptimeMillis();
        if (overlayBackspaceX >= 0f && now - overlayBackspaceAt < 10L * 60L * 1000L) {
            return Math.abs(x - overlayBackspaceX) < 55f * density
                    && Math.abs(y - overlayBackspaceY) < 55f * density;
        }
        int w = et.getResources().getDisplayMetrics().widthPixels;
        int h = et.getResources().getDisplayMetrics().heightPixels;
        return x > w * 0.78f && y > h * 0.68f && y < h * 0.90f;
    }

    private static void noteOverlayBackspaceTouch() {
        long now = SystemClock.uptimeMillis();
        if (overlayLastDownAt > 0L && now - overlayLastDownAt < 1500L) {
            overlayBackspaceX = overlayLastDownX;
            overlayBackspaceY = overlayLastDownY;
            overlayBackspaceAt = now;
        }
    }

    private static void overlayClearField(final EditText et) {
        if (et == null) return;
        if (!isOverlayMainThread()) {
            runOverlayOnMain(() -> overlayClearField(et));
            return;
        }
        try {
            clearOverlayComposing(et);
            Editable ed = et.getText();
            if (ed != null) ed.clear();
            et.setSelection(0);
        } catch (Throwable ignored) {
        }
    }

    private static void overlayRestoreField(final EditText et, final String text) {
        if (et == null || text == null) return;
        if (!isOverlayMainThread()) {
            runOverlayOnMain(() -> overlayRestoreField(et, text));
            return;
        }
        try {
            clearOverlayComposing(et);
            et.setText(text);
            Editable ed = et.getText();
            int len = ed == null ? 0 : ed.length();
            et.setSelection(len);
        } catch (Throwable ignored) {
        }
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
            closePhraseOverlay();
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
            root.getViewTreeObserver().addOnWindowFocusChangeListener(hasFocus ->
                    Log.i(TAG, "overlay window focus=" + hasFocus));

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
            wordsEdit.setHint("输入常用语内容（最多 1000 字）");
            wordsEdit.setGravity(Gravity.TOP | Gravity.START);
            wordsEdit.setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12));
            wordsEdit.setBackground(roundRectDrawable(fieldBg, dp(ctx, 12)));
            wordsEdit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            wordsEdit.setSingleLine(false);
            wordsEdit.setMinLines(5);
            wordsEdit.setMaxLines(5);
            wordsEdit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
            enforceMaxLength(wordsEdit, 1000);
            wordsEdit.setHorizontallyScrolling(false);
            wordsEdit.setFocusable(true);
            wordsEdit.setFocusableInTouchMode(true);
            wordsEdit.setClickable(true);
            wordsEdit.setLongClickable(true);
            wordsEdit.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_ENTER_ACTION
                    | android.view.inputmethod.EditorInfo.IME_ACTION_NONE);
            LinearLayout.LayoutParams wordsLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            card.addView(wordsEdit, wordsLp);
            String startWords = initialWords == null ? "" : initialWords;
            wordsEdit.setText(startWords);
            if (startWords.length() > 0) wordsEdit.setSelection(startWords.length());

            final TextView wordsCount = new TextView(ctx);
            wordsCount.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            wordsCount.setTextColor(hintColor);
            wordsCount.setGravity(Gravity.END);
            final Runnable updateWordsCount = () -> {
                CharSequence cs = wordsEdit.getText();
                int len = cs == null ? 0 : cs.length();
                wordsCount.setText(len + "/1000");
            };
            updateWordsCount.run();
            LinearLayout.LayoutParams wordsCountLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wordsCountLp.topMargin = dp(ctx, 2);
            card.addView(wordsCount, wordsCountLp);
            wordsEdit.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) { updateWordsCount.run(); }
            });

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
            final View.OnFocusChangeListener overlayFocus = (v, hasFocus) -> {
                Log.i(TAG, "overlay field focus=" + hasFocus + " field=" + (v == codeEdit ? "code" : "words"));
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
            final Dialog dlg = new Dialog(ctx);
            try {
                dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
            } catch (Throwable ignored) {
            }
            try {
                Window dw = dlg.getWindow();
                if (dw != null) {
                    dw.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                    dw.setType(WindowManager.LayoutParams.TYPE_INPUT_METHOD_DIALOG);
                    WindowManager.LayoutParams dlp = dw.getAttributes();
                    dlp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                    dlp.height = overlayH;
                    dlp.gravity = Gravity.TOP;
                    dlp.x = 0;
                    dlp.y = 0;
                    dlp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED
                            | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
                    try {
                        View imeDec = svc.getWindow().getWindow().getDecorView();
                        if (imeDec != null) dlp.token = imeDec.getWindowToken();
                    } catch (Throwable ignored) {
                    }
                    dw.setAttributes(dlp);
                }
                dlg.setContentView(root);
            } catch (Throwable ignored) {
            }
            dlg.setCanceledOnTouchOutside(false);
            final PopupWindow[] pwHolder = new PopupWindow[1];
            final Runnable closeOverlay = () -> {
                try {
                    if (dlg.isShowing()) dlg.dismiss();
                } catch (Throwable ignored) {
                }
                try {
                    if (pwHolder[0] != null) pwHolder[0].dismiss();
                } catch (Throwable ignored) {
                }
            };
            dlg.setOnDismissListener(d -> {
                if (activePhraseDialog == dlg) activePhraseDialog = null;
                restoreOverlayConnections();
                clearOverlayInputState();
                overlayCodeEdit = null;
                overlayImeService = null;
            });

            cancelBtn.setOnClickListener(v -> closeOverlay.run());
            confirmBtn.setOnClickListener(v -> {
                String w = wordsEdit.getText() == null ? "" : wordsEdit.getText().toString().trim();
                if (w.isEmpty()) {
                    Toast.makeText(ctx, "请输入常用语", Toast.LENGTH_SHORT).show();
                    return;
                }
                String rawCode = codeEdit.getText() == null ? "" : codeEdit.getText().toString().trim();
                if (!isValidInputCode(rawCode)) {
                    Toast.makeText(ctx, "输入码仅支持字母、数字、- 和 _", Toast.LENGTH_SHORT).show();
                    return;
                }
                String code = normalizeCode(rawCode);
                boolean ok = savePhraseFromOverlay(ctx, editId, w, code, originalWords, originalCodeIn);
                closeOverlay.run();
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
            activePhraseDialog = dlg;
            try {
                dlg.show();
                Log.i(TAG, "phrase overlay dialog shown");
            } catch (Throwable t) {
                Log.e(TAG, "phrase overlay dialog failed, fallback popup", t);
                activePhraseDialog = null;
                try {
                    dlg.dismiss();
                } catch (Throwable ignored) {
                }
                try {
                    android.view.ViewParent vp = root.getParent();
                    if (vp instanceof ViewGroup) ((ViewGroup) vp).removeView(root);
                } catch (Throwable ignored) {
                }
                final PopupWindow pw = new PopupWindow(root,
                        ViewGroup.LayoutParams.MATCH_PARENT, overlayH, true);
                pwHolder[0] = pw;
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
                pw.showAtLocation(showAnchor, Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0, 0);
            }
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
                    if (isPhraseOverlayShowing()) {
                        focusTarget.requestFocus();
                        focusTarget.requestFocusFromTouch();
                        InputMethodManager imm = (InputMethodManager) ctx.getSystemService(Context.INPUT_METHOD_SERVICE);
                        if (imm != null) imm.showSoftInput(focusTarget, InputMethodManager.SHOW_IMPLICIT);
                        Log.i(TAG, "overlay focus state focused=" + focusTarget.isFocused()
                                + " windowFocus=" + focusTarget.hasWindowFocus()
                                + " focusableTouch=" + focusTarget.isFocusableInTouchMode());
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
                if (overlayActiveField != null && isPhraseOverlayShowing()) {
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
                if (et != null && isPhraseOverlayShowing() && svc != null) {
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
                    if (overlayActiveField != null && isPhraseOverlayShowing()) {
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

    private static boolean isOverlayMainThread() {
        return Looper.myLooper() == Looper.getMainLooper();
    }

    private static void runOverlayOnMain(Runnable action) {
        if (action == null) return;
        if (isOverlayMainThread()) {
            action.run();
        } else {
            new Handler(Looper.getMainLooper()).post(action);
        }
    }

    private static void attachOverlayFieldMenu(final EditText et) {
        if (et == null) return;
        et.setOnLongClickListener(v -> {
            try {
                final PopupMenu menu = new PopupMenu(et.getContext(), et);
                menu.getMenu().add(0, android.R.id.paste, 0, "粘贴");
                menu.getMenu().add(0, android.R.id.copy, 1, "复制");
                menu.getMenu().add(0, android.R.id.cut, 2, "剪切");
                menu.getMenu().add(0, android.R.id.selectAll, 3, "全选");
                menu.setOnMenuItemClickListener(item -> {
                    final int id = item.getItemId();
                    runOverlayOnMain(() -> performOverlayFieldAction(et, id));
                    return true;
                });
                menu.show();
                return true;
            } catch (Throwable t) {
                Log.e(TAG, "overlay long press menu failed", t);
                return false;
            }
        });
    }

    private static void pasteIntoOverlayField(EditText et) {
        if (et == null) return;
        try {
            ClipboardManager cm = (ClipboardManager) et.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() <= 0) return;
            CharSequence text = clip.getItemAt(0).coerceToText(et.getContext());
            if (text == null || text.length() == 0) return;
            overlayCommitText(et, text.toString(), 1);
        } catch (Throwable t) {
            Log.e(TAG, "overlay paste failed", t);
        }
    }

    private static void performOverlayFieldAction(EditText et, int id) {
        if (et == null) return;
        try {
            setOverlayActiveField(et);
            if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
                pasteIntoOverlayField(et);
                return;
            }
            if (id == android.R.id.selectAll) {
                Editable ed = et.getText();
                if (ed != null) Selection.setSelection(ed, 0, ed.length());
                return;
            }
            if (id == android.R.id.copy || id == android.R.id.cut) {
                int selStart = et.getSelectionStart();
                int selEnd = et.getSelectionEnd();
                int s = Math.max(0, Math.min(selStart, selEnd));
                int e = Math.max(selStart, selEnd);
                Editable ed = et.getText();
                if (ed == null) return;
                e = Math.min(e, ed.length());
                if (e <= s) return;
                String selected = overlayTextRange(et, s, e);
                ClipboardManager cm = (ClipboardManager) et.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("phrase", selected));
                if (id == android.R.id.cut) {
                    clearOverlayComposing(et);
                    ed.delete(s, e);
                    et.setSelection(Math.min(s, ed.length()));
                }
                return;
            }
            et.onTextContextMenuItem(id);
        } catch (Throwable t) {
            Log.e(TAG, "overlay field action failed id=" + id, t);
        }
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

    private static boolean overlayCommitText(final EditText et, final CharSequence text, final int newCursorPosition) {
        if (et == null) return false;
        if (!isOverlayMainThread()) {
            final String copy = text == null ? null : text.toString();
            runOverlayOnMain(() -> overlayCommitText(et, copy, newCursorPosition));
            return true;
        }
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
            if (str.length() > 0 && overlayClearedField == et) {
                overlayClearedBackup = null;
                overlayClearedField = null;
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "overlay commitText failed", t);
            return false;
        }
    }

    private static boolean overlaySetComposingText(final EditText et, final CharSequence text, final int newCursorPosition) {
        if (et == null) return false;
        if (!isOverlayMainThread()) {
            final String copy = text == null ? null : text.toString();
            runOverlayOnMain(() -> overlaySetComposingText(et, copy, newCursorPosition));
            return true;
        }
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

    private static boolean overlayFinishComposing(final EditText et) {
        if (et == null) return false;
        if (!isOverlayMainThread()) {
            runOverlayOnMain(() -> overlayFinishComposing(et));
            return true;
        }
        clearOverlayComposing(et);
        return true;
    }

    private static boolean overlayDeleteSurrounding(final EditText et, final int beforeLength, final int afterLength) {
        if (et == null) return false;
        if (!isOverlayMainThread()) {
            runOverlayOnMain(() -> overlayDeleteSurrounding(et, beforeLength, afterLength));
            return true;
        }
        try {
            Editable ed = et.getText();
            if (ed == null) return false;
            int selStart = et.getSelectionStart();
            int selEnd = et.getSelectionEnd();
            int start = Math.max(0, Math.min(selStart, selEnd));
            int end = Math.max(selStart, selEnd);
            if (start > ed.length()) start = ed.length();
            if (end > ed.length()) end = ed.length();
            if (end > start) {
                clearOverlayComposing(et);
                ed.delete(start, end);
                et.setSelection(Math.min(start, ed.length()));
                return true;
            }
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
                CharSequence out = overlayTextRange(et, start, sel);
                if (n >= 100) Log.i(TAG, "overlay getTextBeforeCursor n=" + n + " len=" + out.length());
                return out;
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
        public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
            EditText et = field();
            if (et == null) return super.getSurroundingText(beforeLength, afterLength, flags);
            try {
                Editable ed = et.getText();
                if (ed == null) return null;
                int len = ed.length();
                int selStart = Math.max(0, Math.min(len, et.getSelectionStart()));
                int selEnd = Math.max(0, Math.min(len, et.getSelectionEnd()));
                int s = Math.min(selStart, selEnd);
                int e = Math.max(selStart, selEnd);
                int start = beforeLength <= 0 ? s : Math.max(0, s - beforeLength);
                int end = afterLength <= 0 ? e : Math.min(len, e + afterLength);
                String text = ed.subSequence(start, end).toString();
                return new SurroundingText(text, selStart - start, selEnd - start, start);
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
            Log.i(TAG, "overlay getExtractedText flags=" + flags);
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
            Log.i(TAG, "overlay setComposingText len=" + (text == null ? 0 : text.length())
                    + " field=" + (et == overlayCodeEdit ? "code" : "words"));
            return overlaySetComposingText(et, text, newCursorPosition);
        }

        @Override
        public boolean setComposingRegion(final int start, final int end) {
            final EditText et = field();
            if (et == null) return super.setComposingRegion(start, end);
            if (!isOverlayMainThread()) {
                runOverlayOnMain(() -> setComposingRegion(start, end));
                return true;
            }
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
            Log.i(TAG, "overlay deleteSurrounding before=" + beforeLength + " after=" + afterLength
                    + " field=" + (et == overlayCodeEdit ? "code" : "words"));
            return overlayDeleteSurrounding(et, beforeLength, afterLength);
        }

        @Override
        public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
            final EditText et = field();
            if (et == null) return super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
            Log.i(TAG, "overlay deleteCodePoints before=" + beforeLength + " after=" + afterLength
                    + " field=" + (et == overlayCodeEdit ? "code" : "words"));
            if (!isOverlayMainThread()) {
                runOverlayOnMain(() -> deleteSurroundingTextInCodePoints(beforeLength, afterLength));
                return true;
            }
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
        public boolean sendKeyEvent(final KeyEvent event) {
            final EditText et = field();
            if (et == null) return super.sendKeyEvent(event);
            Log.i(TAG, "overlay keyEvent action=" + (event == null ? -1 : event.getAction())
                    + " code=" + (event == null ? -1 : event.getKeyCode())
                    + " repeat=" + (event == null ? -1 : event.getRepeatCount()));
            if (!isOverlayMainThread()) {
                final KeyEvent copy = event == null ? null : new KeyEvent(event);
                runOverlayOnMain(() -> sendKeyEvent(copy));
                return true;
            }
            try {
                if (event == null) return false;
                int code = event.getKeyCode();
                if (event.getAction() == KeyEvent.ACTION_DOWN) {
                    if (code == KeyEvent.KEYCODE_DEL) {
                        noteOverlayBackspaceTouch();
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
            Log.i(TAG, "overlay editorAction=" + editorAction);
            return true;
        }

        @Override
        public boolean performContextMenuAction(int id) {
            EditText et = field();
            if (et == null) return super.performContextMenuAction(id);
            Log.i(TAG, "overlay contextMenuAction=" + id);
            final int actionId = id;
            runOverlayOnMain(() -> performOverlayFieldAction(et, actionId));
            return true;
        }

        @Override
        public boolean setSelection(final int start, final int end) {
            final EditText et = field();
            if (et == null) return super.setSelection(start, end);
            if (!isOverlayMainThread()) {
                runOverlayOnMain(() -> setSelection(start, end));
                return true;
            }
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

        public boolean replaceText(final int start, final int end, final CharSequence text) {
            final EditText et = field();
            if (et == null) return false;
            if (!isOverlayMainThread()) {
                final String copy = text == null ? null : text.toString();
                runOverlayOnMain(() -> replaceText(start, end, copy));
                return true;
            }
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

    private static void decorateInputMethodPhraseItem(Object adapterObj, Object holder, int position) throws Exception {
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
        String words = normalizePhrase(textItem.getText() == null ? "" : textItem.getText().toString());
        long phraseId = readAdapterEntityId(adapterObj, position, "mPhraseList");
        String code = resolveCodeForPhrase(phraseId, words);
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
        codeView.setIncludeFontPadding(false);
        codeView.setGravity(Gravity.CENTER);
        codeView.setTextColor(night ? Color.rgb(150, 190, 255) : Color.rgb(59, 123, 246));
        codeView.setPadding(dp(ctx, 6), dp(ctx, 2), dp(ctx, 6), dp(ctx, 2));
        codeView.setBackground(bg);
        row.addView(codeView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView label = new TextView(ctx);
        label.setText("输入码");
        label.setTextSize(12);
        label.setIncludeFontPadding(false);
        label.setGravity(Gravity.CENTER);
        label.setTextColor(night ? Color.rgb(160, 160, 160) : Color.rgb(130, 130, 130));
        label.setPadding(0, dp(ctx, 2), 0, dp(ctx, 2));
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
