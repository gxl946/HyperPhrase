package com.doubao.xiaoai.inputcode;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.SharedPreferences;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.Locale;

public final class PhraseProvider extends ContentProvider {
    public static final String AUTHORITY = "io.github.gxl946.hyperphrase.phrases";
    private static final String PREFS = "phrases";
    private static final String KEY_LINES = "lines";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        Context context = getContext();
        if (uri != null && uri.getPath() != null && uri.getPath().contains("settings")) {
            boolean codes = true;
            boolean slide = true;
            if (context != null) {
                SharedPreferences sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
                codes = sp.getBoolean("codes_enabled", true);
                slide = sp.getBoolean("slide_select_enabled", true);
            }
            MatrixCursor settings = new MatrixCursor(new String[]{
                    "codes_enabled", "slide_select_enabled"});
            settings.addRow(new Object[]{codes ? 1 : 0, slide ? 1 : 0});
            return settings;
        }
        String lines = "";
        if (context != null) {
            lines = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_LINES, "");
        }
        MatrixCursor cursor = new MatrixCursor(new String[]{"lines"});
        cursor.addRow(new Object[]{lines});
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/vnd.xiaoai.inputcode.lines";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle result = new Bundle();
        Context context = getContext();
        String caller = getCallingPackage();
        if (context == null || caller == null
                || (!"com.miui.phrase".equals(caller)
                && !context.getPackageName().equals(caller))) {
            result.putBoolean("ok", false);
            return result;
        }
        if (extras == null) {
            result.putBoolean("ok", false);
            return result;
        }
        SharedPreferences sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String lines = sp.getString(KEY_LINES, "");
        if ("upsert_phrase".equals(method)) {
            String code = normalizeCode(extras.getString("code", ""));
            String phrase = extras.getString("phrase", "");
            if (code.length() == 0 || phrase == null || phrase.trim().length() == 0) {
                result.putBoolean("ok", false);
                return result;
            }
            String newLines = upsertLine(lines, code, phrase.trim());
            result.putBoolean("ok", sp.edit().putString(KEY_LINES, newLines).commit());
            return result;
        }
        if ("remove_code".equals(method)) {
            String code = normalizeCode(extras.getString("code", ""));
            String newLines = removeLine(lines, code);
            result.putBoolean("ok", sp.edit().putString(KEY_LINES, newLines).commit());
            return result;
        }
        result.putBoolean("ok", false);
        return result;
    }

    private static String normalizeCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT)
                .replace("'", "").replace("\u2019", "").replace(" ", "");
    }

    private static String upsertLine(String lines, String code, String phrase) {
        ArrayList<String> out = new ArrayList<>();
        boolean replaced = false;
        if (lines != null && lines.length() > 0) {
            String[] arr = lines.split("\r?\n", -1);
            for (String raw : arr) {
                String line = raw.trim();
                if (line.length() > 0 && !line.startsWith("#") && line.indexOf('=') > 0) {
                    String key = normalizeCode(line.substring(0, line.indexOf('=')));
                    if (key.equals(code)) {
                        out.add(code + "=" + phrase);
                        replaced = true;
                        continue;
                    }
                }
                if (raw.length() > 0) {
                    out.add(raw);
                }
            }
        }
        if (!replaced) {
            out.add(code + "=" + phrase);
        }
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
            String[] arr = lines.split("\r?\n", -1);
            for (String raw : arr) {
                String line = raw.trim();
                if (line.length() > 0 && !line.startsWith("#") && line.indexOf('=') > 0) {
                    String key = normalizeCode(line.substring(0, line.indexOf('=')));
                    if (key.equals(code)) {
                        continue;
                    }
                }
                if (raw.length() > 0) {
                    out.add(raw);
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(out.get(i));
        }
        return sb.toString();
    }
}
