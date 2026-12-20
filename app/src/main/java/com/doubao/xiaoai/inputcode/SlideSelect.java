package com.doubao.xiaoai.inputcode;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.SearchEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputConnection;
import android.inputmethodservice.InputMethodService;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 滑动选词：复制文字后，在小爱输入法上覆盖一个类似微信输入法的分词面板，
 * 手指在词块上滑动圈选，松手即把选中的文字上屏。
 */
final class SlideSelect {
    private static final String TAG = "XiaoAiInputCode";
    private static final String SETTINGS_AUTHORITY = "io.github.gxl946.hyperphrase.phrases";
    private static final int MAX_TOKENS = 20000;
    private static final long LONG_PRESS_MS = 480L;

    private static View panel;
    private static FrameLayout panelHost;
    private static SlideWordLayout wordLayout;
    private static TextView titleView;
    private static TextView subtitleView;
    private static InputMethodService currentService;
    private static ClipboardManager clipboardManager;
    private static ClipboardManager.OnPrimaryClipChangedListener clipListener;
    private static String currentClipText = "";
    private static long currentClipTs = 0L;
    private static boolean installedListener = false;
    private static boolean slideEnabled = true;
    private static TouchCallback callbackWrapper;
    private static Handler mainHandler;
    private static boolean pressPending = false;
    private static boolean pressTriggered = false;
    private static long pressDownTime = 0L;
    private static float pressDownX = 0f;
    private static float pressDownY = 0f;
    private static String pressText = "";
    private static Runnable pressRunnable;
    /** 上一次实时写入输入框的预览文字，用于下一次选区变化时先删后插。 */
    private static String liveCommittedText = "";

    private SlideSelect() {
    }

    static void onStartInputView(InputMethodService service) {
        if (service == null) return;
        currentService = service;
        Log.i(TAG, "SlideSelect.onStartInputView v3 called panel=" + (panel != null)
                + " hostAttached=" + (panelHost != null && panelHost.isAttachedToWindow()));
        try {
            slideEnabled = isSlideEnabled(service);
            if (!slideEnabled) {
                cancelPress();
                if (panel != null) panel.setVisibility(View.GONE);
                return;
            }
            ensureInstalled(service);
            ensureWindowCallback(service);
            updatePanelLayout(service);
            logKeyboardGeometry(service);
            if (panelHost != null) {
                panelHost.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        logKeyboardGeometry(currentService);
                    }
                }, 300L);
            }
        } catch (Throwable t) {
            Log.e(TAG, "slide start failed", t);
        }
    }

    static void onFinishInputView(InputMethodService service) {
        cancelPress();
        // 收起键盘视为完成：已同步上屏的文字保留为最终内容，清空预览跟踪状态。
        liveCommittedText = "";
        try {
            if (panel != null) panel.setVisibility(View.GONE);
        } catch (Throwable ignored) {
        }
    }

    /** 收起面板并保留当前已同步上屏的文字。 */
    static void hidePanel() {
        cancelPress();
        liveCommittedText = "";
        if (panel != null) panel.setVisibility(View.GONE);
    }

    /** 清空选词：把已经实时写入输入框的预览文字同步删除，面板保持打开继续选。 */
    static void clearSelectionOnly() {
        cancelPress();
        if (wordLayout != null) wordLayout.clearSelection();
        syncLivePreview("");
        if (panel != null) panel.setVisibility(View.VISIBLE);
        bringPanelToFront();
        Log.i(TAG, "slide selection cleared and preview removed");
    }

    private static boolean isSlideEnabled(Context ctx) {
        android.database.Cursor c = null;
        try {
            c = ctx.getContentResolver().query(
                    android.net.Uri.parse("content://" + SETTINGS_AUTHORITY + "/settings"),
                    null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex("slide_select_enabled");
                if (idx >= 0) return c.getInt(idx) != 0;
            }
        } catch (Throwable t) {
            Log.e(TAG, "read slide setting failed", t);
        } finally {
            if (c != null) c.close();
        }
        return true;
    }

    private static void ensureInstalled(final InputMethodService service) {
        if (!(service instanceof Context)) return;
        final Context ctx = service;
        Dialog dialog = service.getWindow();
        if (dialog == null) return;
        Window win = dialog.getWindow();
        if (win == null) return;
        View decor = win.getDecorView();
        if (!(decor instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) decor;

        if (panel != null && panelHost != null) {
            if (panelHost.getParent() == root) return;
            // 输入法窗口 DecorView 被重建后，旧宿主仍挂在已废弃的根视图上；
            // 这里把宿主重新挂到当前 DecorView，避免面板“已显示但实际不可见/不可触摸”。
            Log.i(TAG, "slide panel host reattach oldParent="
                    + (panelHost.getParent() == null ? "null"
                    : panelHost.getParent().getClass().getSimpleName()));
            if (panelHost.getParent() instanceof ViewGroup) {
                ((ViewGroup) panelHost.getParent()).removeView(panelHost);
            }
            try {
                root.addView(panelHost, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                bringPanelToFront();
            } catch (Throwable t) {
                Log.e(TAG, "reattach slide panel failed", t);
            }
            return;
        }
        if (panel != null || panelHost != null) {
            // 宿主与面板状态不完整，清掉残留引用后重建
            if (panelHost != null && panelHost.getParent() instanceof ViewGroup) {
                ((ViewGroup) panelHost.getParent()).removeView(panelHost);
            }
            panel = null;
            panelHost = null;
            wordLayout = null;
            titleView = null;
            subtitleView = null;
        }

        final boolean night = (ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        // Miuix 风格配色：浅灰页底 + 白卡片 + 蓝色主色
        final int bgColor = night ? Color.rgb(18, 18, 20) : Color.rgb(245, 245, 247);
        final int chipColor = night ? Color.rgb(44, 44, 46) : Color.rgb(255, 255, 255);
        final int textColor = night ? Color.rgb(242, 242, 244) : Color.rgb(26, 26, 28);
        final int subColor = night ? Color.rgb(154, 154, 160) : Color.rgb(138, 138, 142);
        final int selectedColor = night ? Color.rgb(29, 62, 102) : Color.rgb(227, 238, 255);
        final int selectedText = night ? Color.rgb(156, 198, 255) : Color.rgb(10, 108, 255);
        final int primaryColor = night ? Color.rgb(130, 180, 255) : Color.rgb(10, 108, 255);
        final int primaryContainer = night ? Color.rgb(29, 52, 84) : Color.rgb(227, 238, 255);
        final int secondaryContainer = night ? Color.rgb(44, 44, 48) : Color.rgb(237, 238, 242);
        final int secondaryText = night ? Color.rgb(213, 215, 221) : Color.rgb(61, 65, 73);

        FrameLayout overlay = new FrameLayout(ctx);
        overlay.setTag("xiaoai_slide_panel");
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        float r = dp(ctx, 28);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        overlay.setBackground(bg);
        overlay.setClickable(true);
        overlay.setFocusable(false);

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(ctx, 16), dp(ctx, 12), dp(ctx, 16), dp(ctx, 8));

        FrameLayout header = new FrameLayout(ctx);
        header.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 52)));

        final android.graphics.Typeface btnType = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);

        TextView close = new TextView(ctx);
        close.setText("收起");
        close.setTextSize(14);
        close.setTypeface(btnType);
        close.setGravity(Gravity.CENTER);
        close.setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0);
        close.setTextColor(secondaryText);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setColor(secondaryContainer);
        closeBg.setCornerRadius(dp(ctx, 19));
        close.setBackground(closeBg);
        FrameLayout.LayoutParams closeLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 38));
        closeLp.gravity = Gravity.START | Gravity.CENTER_VERTICAL;
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hidePanel();
            }
        });
        header.addView(close, closeLp);

        LinearLayout titleBox = new LinearLayout(ctx);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        titleLp.gravity = Gravity.CENTER;
        titleView = new TextView(ctx);
        titleView.setText("滑动选词");
        titleView.setTextSize(17);
        titleView.setTextColor(textColor);
        titleView.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        titleView.setGravity(Gravity.CENTER);
        titleBox.addView(titleView);
        subtitleView = new TextView(ctx);
        subtitleView.setText("按住文字划词，直接滑动滚动");
        subtitleView.setTextSize(11.5f);
        subtitleView.setTextColor(subColor);
        subtitleView.setGravity(Gravity.CENTER);
        titleBox.addView(subtitleView);
        header.addView(titleBox, titleLp);

        TextView cancel = new TextView(ctx);
        cancel.setText("清空");
        cancel.setTextSize(14);
        cancel.setTypeface(btnType);
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0);
        cancel.setTextColor(primaryColor);
        GradientDrawable cancelBg = new GradientDrawable();
        cancelBg.setColor(primaryContainer);
        cancelBg.setCornerRadius(dp(ctx, 19));
        cancel.setBackground(cancelBg);
        FrameLayout.LayoutParams cancelLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 38));
        cancelLp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearSelectionOnly();
            }
        });
        header.addView(cancel, cancelLp);

        content.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView scroll = new SlideScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setFillViewport(true);

        final SlideWordLayout layout = new SlideWordLayout(ctx);
        layout.setChipColors(chipColor, textColor, selectedColor, selectedText);
        layout.setPadding(dp(ctx, 2), dp(ctx, 8), dp(ctx, 2), dp(ctx, 16));
        layout.setOnSelectionListener(new SlideWordLayout.SelectionListener() {
            @Override
            public void onSelectionChanged(String text, int chars) {
                // 选词面板和输入框实时同步：每多选/少选一个字，立即替换已写入的预览文字
                syncLivePreview(text);
                if (titleView != null) {
                    titleView.setText(chars > 0 ? "已选 " + chars + " 字" : "滑动选词");
                }
                if (subtitleView != null) {
                    subtitleView.setText(chars > 0
                            ? "已同步上屏 " + chars + " 字 · 另一指可滚动"
                            : "按住文字划词，直接滑动滚动");
                }
            }
        });
        wordLayout = layout;
        scroll.addView(layout, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        overlay.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.setVisibility(View.GONE);
        try {
            FrameLayout host = new FrameLayout(ctx);
            host.setTag("xiaoai_slide_host");
            host.setClickable(false);
            host.setFocusable(false);
            root.addView(host, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            FrameLayout.LayoutParams lp = buildPanelLayoutParams(ctx, service, decor.getHeight());
            host.addView(overlay, lp);
            panelHost = host;
        } catch (Throwable t) {
            Log.e(TAG, "attach slide panel failed", t);
            return;
        }
        panel = overlay;
        bringPanelToFront();

        clipboardManager = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    private static void bringPanelToFront() {
        try {
            if (panelHost != null && panelHost.getParent() instanceof ViewGroup) {
                ((ViewGroup) panelHost.getParent()).bringChildToFront(panelHost);
            }
            if (panel != null && panel.getParent() instanceof ViewGroup) {
                ((ViewGroup) panel.getParent()).bringChildToFront(panel);
            }
        } catch (Throwable t) {
            Log.e(TAG, "bring slide panel front failed", t);
        }
    }

    private static FrameLayout.LayoutParams buildPanelLayoutParams(Context ctx, InputMethodService service, int decorHeight) {
        int screenH = ctx.getResources().getDisplayMetrics().heightPixels;
        if (decorHeight > 0 && decorHeight < screenH) screenH = decorHeight;
        int kbHeight = inputViewHeight(service);
        if (kbHeight <= dp(ctx, 220)) {
            kbHeight = Math.round(screenH * 0.43f);
        }
        if (kbHeight > Math.round(screenH * 0.62f)) {
            kbHeight = Math.round(screenH * 0.52f);
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, kbHeight);
        lp.gravity = Gravity.BOTTOM;
        return lp;
    }

    private static View getInputViewObj(InputMethodService service) {
        if (service == null) return null;
        try {
            Dialog d = service.getWindow();
            Window w = d == null ? null : d.getWindow();
            View decor = w == null ? null : w.getDecorView();
            if (decor != null) {
                int decorH = decor.getHeight();
                if (decorH <= 0) decorH = decor.getResources().getDisplayMetrics().heightPixels;
                int decorW = decor.getWidth();
                if (decorW <= 0) decorW = decor.getResources().getDisplayMetrics().widthPixels;
                View[] best = new View[1];
                int[] bestH = new int[1];
                collectInputCandidate(decor, decorW, decorH, 0, best, bestH);
                if (best[0] != null) return best[0];
            }
        } catch (Throwable ignored) {
        }
        try {
            java.lang.reflect.Method m = InputMethodService.class.getMethod("getInputView");
            Object v = m.invoke(service);
            if (v instanceof View) return (View) v;
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void collectInputCandidate(View v, int decorW, int decorH, int depth, View[] best, int[] bestH) {
        if (depth > 18 || !(v instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) v;
        int margin = 20;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View c = vg.getChildAt(i);
            if (c == null || c.getVisibility() != View.VISIBLE) continue;
            Object tag = c.getTag();
            if (tag instanceof String && ((String) tag).startsWith("xiaoai_slide")) continue;
            int ch = c.getHeight();
            int cw = c.getWidth();
            int[] loc = new int[2];
            c.getLocationInWindow(loc);
            Context cc = c.getContext();
            int top = loc[1];
            int bottom = top + ch;
            if (ch > decorH * 0.15f && ch < decorH * 0.9f && cw >= decorW * 0.8f
                    && cw <= decorW + dp(cc, 8)
                    && loc[0] >= -dp(cc, 8) && loc[0] + cw <= decorW + dp(cc, 8)
                    && top > dp(cc, margin) && bottom <= decorH + dp(cc, 8)
                    && bottom >= decorH - dp(cc, 16)) {
                if (ch > bestH[0]) {
                    bestH[0] = ch;
                    best[0] = c;
                }
            }
            collectInputCandidate(c, decorW, decorH, depth + 1, best, bestH);
        }
    }

    private static int inputViewHeight(InputMethodService service) {
        View v = getInputViewObj(service);
        return v == null ? 0 : v.getHeight();
    }

    private static void updatePanelLayout(InputMethodService service) {
        try {
            if (!(panel instanceof FrameLayout) || service == null) return;
            FrameLayout p = (FrameLayout) panel;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) p.getLayoutParams();
            if (lp == null) return;
            int containerH = panelHost != null ? panelHost.getHeight() : 0;
            if (containerH <= 0) containerH = service.getResources().getDisplayMetrics().heightPixels;
            int kbHeight = inputViewHeight(service);
            if (kbHeight <= dp(service, 220)) kbHeight = Math.round(containerH * 0.43f);
            if (kbHeight > Math.round(containerH * 0.62f)) kbHeight = Math.round(containerH * 0.52f);
            if (lp.height != kbHeight || lp.gravity != Gravity.BOTTOM) {
                lp.height = kbHeight;
                lp.gravity = Gravity.BOTTOM;
                p.setLayoutParams(lp);
            }
        } catch (Throwable t) {
            Log.e(TAG, "update slide layout failed", t);
        }
    }

    private static void ensureWindowCallback(InputMethodService service) {
        try {
            Dialog dialog = service.getWindow();
            Window win = dialog == null ? null : dialog.getWindow();
            if (win == null) return;
            Window.Callback cur = win.getCallback();
            if (cur instanceof TouchCallback) {
                callbackWrapper = (TouchCallback) cur;
                return;
            }
            if (cur == null) return;
            TouchCallback wrapper = new TouchCallback(cur);
            win.setCallback(wrapper);
            callbackWrapper = wrapper;
        } catch (Throwable t) {
            Log.e(TAG, "wrap window callback failed", t);
        }
    }

    private static void logKeyboardGeometry(InputMethodService service) {
        try {
            if (service == null) {
                Log.i(TAG, "keyboard geometry service=null");
                return;
            }
            View iv = getInputViewObj(service);
            int decorH = panelHost == null ? -1 : panelHost.getHeight();
            if (iv == null) {
                Log.i(TAG, "keyboard geometry iv=null decorH=" + decorH);
                return;
            }
            int[] loc = new int[2];
            iv.getLocationInWindow(loc);
            Log.i(TAG, "keyboard geometry top=" + loc[1] + " h=" + iv.getHeight()
                    + " w=" + iv.getWidth() + " decorH=" + decorH
                    + " cls=" + iv.getClass().getSimpleName());
        } catch (Throwable t) {
            Log.e(TAG, "log geometry failed", t);
        }
    }

    private static boolean isOnClipboardStrip(InputMethodService svc, float x, float y) {
        View iv = getInputViewObj(svc);
        if (iv == null) return false;
        int[] loc = new int[2];
        iv.getLocationInWindow(loc);
        int top = loc[1];
        int bottom = top + dp(svc, 66);
        int left = loc[0];
        int right = loc[0] + iv.getWidth();
        boolean hit = x >= left && x <= right && y >= top && y <= bottom;
        Log.i(TAG, "clip strip check x=" + x + " y=" + y + " top=" + top
                + " bottom=" + bottom + " hit=" + hit);
        return hit;
    }

    private static String readClipboardText(Context ctx) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return null;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            ClipDescription desc = clip.getDescription();
            if (desc != null) {
                long ts = desc.getTimestamp();
                if (ts > 0) {
                    long wallAge = Math.abs(System.currentTimeMillis() - ts);
                    long upAge = Math.abs(SystemClock.uptimeMillis() - ts);
                    if (wallAge > 120000L && upAge > 120000L) return null;
                }
            }
            CharSequence cs = clip.getItemAt(0).getText();
            if (cs == null) cs = clip.getItemAt(0).coerceToText(ctx);
            if (cs == null) return null;
            String text = cs.toString().replace("\r\n", "\n").replace('\r', '\n').trim();
            if (text.length() < 2) return null;
            return text;
        } catch (Throwable t) {
            Log.e(TAG, "read clipboard failed", t);
            return null;
        }
    }

    private static boolean maybeStartPress(MotionEvent ev) {
        if (!slideEnabled || currentService == null || panel == null) return false;
        if (panel.getVisibility() == View.VISIBLE) return false;
        if (!isOnClipboardStrip(currentService, ev.getX(), ev.getY())) return false;
        String text = readClipboardText(currentService);
        if (text == null || text.length() < 2) return false;
        cancelPress();
        pressPending = true;
        pressTriggered = false;
        pressDownTime = ev.getDownTime();
        pressDownX = ev.getX();
        pressDownY = ev.getY();
        pressText = text;
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        pressRunnable = new Runnable() {
            @Override
            public void run() {
                if (!pressPending) return;
                pressPending = false;
                pressTriggered = true;
                if (callbackWrapper != null) callbackWrapper.dispatchCancel();
                showPanelFromLongPress();
            }
        };
        mainHandler.postDelayed(pressRunnable, LONG_PRESS_MS);
        Log.i(TAG, "clip strip press start len=" + text.length());
        return true;
    }

    private static boolean handleTrackedTouch(MotionEvent ev, Window.Callback orig) {
        int action = ev.getActionMasked();
        if (pressPending) {
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = ev.getX() - pressDownX;
                float dy = ev.getY() - pressDownY;
                float slop = dp(currentService, 12);
                if (dx * dx + dy * dy > slop * slop) {
                    cancelPress();
                    return orig.dispatchTouchEvent(ev);
                }
                return orig.dispatchTouchEvent(ev);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                cancelPress();
                return orig.dispatchTouchEvent(ev);
            }
            return orig.dispatchTouchEvent(ev);
        }
        if (pressTriggered) {
            if (action == MotionEvent.ACTION_DOWN) {
                pressTriggered = false;
                return orig.dispatchTouchEvent(ev);
            }
            feedPanelTouch(ev);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                pressTriggered = false;
            }
            return true;
        }
        return orig.dispatchTouchEvent(ev);
    }

    private static void cancelPress() {
        pressPending = false;
        pressTriggered = false;
        if (mainHandler != null && pressRunnable != null) {
            mainHandler.removeCallbacks(pressRunnable);
        }
        pressRunnable = null;
    }

    private static void showPanelFromLongPress() {
        showPanelWithText(pressText, "keyboard strip");
    }

    /**
     * 从剪贴板面板（com.miui.phrase 剪贴板列表）长按条目进入滑动选词：
     * 先等剪贴板 PopupWindow 关闭，再把面板显示在输入法窗口上。
     */
    static void showPanelFromClipboardPanel(final String text) {
        if (text == null || text.length() < 2) return;
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                showPanelWithText(text, "clipboard panel");
            }
        }, 180L);
        Log.i(TAG, "clipboard panel long press queued len=" + text.length());
    }

    private static void showPanelWithText(String text, String source) {
        try {
            InputMethodService svc = currentService;
            if (svc == null) return;
            if (!slideEnabled) return;
            if (text == null) return;
            ensureInstalled(svc);
            if (panel == null) return;
            if (panelHost == null || panelHost.getParent() == null) {
                Log.i(TAG, "slide panel not attached, skip show from " + source);
                return;
            }
            pressText = text;
            populate(text);
            updatePanelLayout(svc);
            panel.setVisibility(View.VISIBLE);
            bringPanelToFront();
            Log.i(TAG, "slide panel shown from " + source + " len=" + text.length());
        } catch (Throwable t) {
            Log.e(TAG, "show panel failed source=" + source, t);
        }
    }

    private static void feedPanelTouch(MotionEvent ev) {
        try {
            if (wordLayout == null || panel == null || panel.getVisibility() != View.VISIBLE) return;
            int[] loc = new int[2];
            wordLayout.getLocationInWindow(loc);
            float lx = ev.getX() - loc[0];
            float ly = ev.getY() - loc[1];
            MotionEvent copy = MotionEvent.obtain(ev.getDownTime(), ev.getEventTime(),
                    ev.getAction(), lx, ly, ev.getMetaState());
            try {
                wordLayout.dispatchTouchEvent(copy);
            } finally {
                copy.recycle();
            }
        } catch (Throwable t) {
            Log.e(TAG, "feed panel touch failed", t);
        }
    }

    private static final class TouchCallback implements Window.Callback {
        final Window.Callback orig;

        TouchCallback(Window.Callback orig) {
            this.orig = orig;
        }

        void dispatchCancel() {
            try {
                MotionEvent cancel = MotionEvent.obtain(pressDownTime, SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_CANCEL, pressDownX, pressDownY, 0);
                try {
                    orig.dispatchTouchEvent(cancel);
                } finally {
                    cancel.recycle();
                }
            } catch (Throwable ignored) {
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            try {
                Hook.observeOverlayImeTouch(ev);
            } catch (Throwable ignored) {
            }
            if (pressPending || pressTriggered) {
                return handleTrackedTouch(ev, orig);
            }
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                maybeStartPress(ev);
            }
            return orig.dispatchTouchEvent(ev);
        }

        @Override public boolean dispatchKeyEvent(KeyEvent event) { return orig.dispatchKeyEvent(event); }
        @Override public boolean dispatchKeyShortcutEvent(KeyEvent event) { return orig.dispatchKeyShortcutEvent(event); }
        @Override public boolean dispatchTrackballEvent(MotionEvent event) { return orig.dispatchTrackballEvent(event); }
        @Override public boolean dispatchGenericMotionEvent(MotionEvent event) { return orig.dispatchGenericMotionEvent(event); }
        @Override public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent event) { return orig.dispatchPopulateAccessibilityEvent(event); }
        @Override public View onCreatePanelView(int featureId) { return orig.onCreatePanelView(featureId); }
        @Override public boolean onCreatePanelMenu(int featureId, Menu menu) { return orig.onCreatePanelMenu(featureId, menu); }
        @Override public boolean onPreparePanel(int featureId, View view, Menu menu) { return orig.onPreparePanel(featureId, view, menu); }
        @Override public boolean onMenuOpened(int featureId, Menu menu) { return orig.onMenuOpened(featureId, menu); }
        @Override public boolean onMenuItemSelected(int featureId, MenuItem item) { return orig.onMenuItemSelected(featureId, item); }
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams attrs) { orig.onWindowAttributesChanged(attrs); }
        @Override public void onContentChanged() { orig.onContentChanged(); }
        @Override public void onWindowFocusChanged(boolean hasFocus) { orig.onWindowFocusChanged(hasFocus); }
        @Override public void onAttachedToWindow() { orig.onAttachedToWindow(); }
        @Override public void onDetachedFromWindow() { orig.onDetachedFromWindow(); }
        @Override public void onPanelClosed(int featureId, Menu menu) { orig.onPanelClosed(featureId, menu); }
        @Override public boolean onSearchRequested() { return orig.onSearchRequested(); }
        @Override public boolean onSearchRequested(SearchEvent searchEvent) { return orig.onSearchRequested(searchEvent); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback) { return orig.onWindowStartingActionMode(callback); }
        @Override public ActionMode onWindowStartingActionMode(ActionMode.Callback callback, int type) { return orig.onWindowStartingActionMode(callback, type); }
        @Override public void onActionModeStarted(ActionMode mode) { orig.onActionModeStarted(mode); }
        @Override public void onActionModeFinished(ActionMode mode) { orig.onActionModeFinished(mode); }
    }

    private static void populate(String text) {
        if (wordLayout == null) return;
        // 新开一轮选词：上一轮已上屏的文字视为最终结果，新一轮预览从头跟踪
        liveCommittedText = "";
        List<String> tokens = splitTokens(text);
        wordLayout.setTokens(tokens);
        // 每次重新打开面板都回到顶部，不沿用上一次滚动到的位置
        wordLayout.scrollToTop();
        if (titleView != null) titleView.setText("滑动选词");
        if (subtitleView != null) {
            subtitleView.setText(tokens.isEmpty()
                    ? "没有可选的文字"
                    : "按住文字划词，直接滑动滚动");
        }
    }

    private static List<String> splitTokens(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.length() == 0) return out;
        int i = 0;
        while (i < text.length() && out.size() < MAX_TOKENS) {
            int cp = text.codePointAt(i);
            int cc = Character.charCount(cp);
            out.add(text.substring(i, i + cc));
            i += cc;
        }
        return out;
    }

    /**
     * 把选词面板的当前选区实时同步到输入框：
     * 先删掉上一次写入的预览文字，再写入这一次选中的文字；新选区为空时等于把预览删掉。
     * 思路和微信输入法 S34ClipboardBombKeyboard 的 currentCommitText 替换一致。
     */
    private static void syncLivePreview(String newText) {
        if (newText == null) newText = "";
        String old = liveCommittedText == null ? "" : liveCommittedText;
        if (old.equals(newText)) return;
        try {
            InputMethodService svc = currentService;
            if (svc == null) return;
            InputConnection ic = svc.getCurrentInputConnection();
            if (ic == null) return;
            ic.beginBatchEdit();
            if (old.length() > 0) {
                ic.deleteSurroundingText(old.length(), 0);
            }
            if (newText.length() > 0) {
                ic.commitText(newText, 1);
            }
            ic.endBatchEdit();
            liveCommittedText = newText;
            Log.i(TAG, "slide live sync oldLen=" + old.length() + " newLen=" + newText.length()
                    + " text=" + (newText.length() > 24 ? newText.substring(0, 24) + "…" : newText));
        } catch (Throwable t) {
            Log.e(TAG, "slide live sync failed", t);
        }
    }

    private static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    /** 禁止 ScrollView 自己抢触摸，滚动全部由词块布局按手势手动控制。 */
    static final class SlideScrollView extends ScrollView {
        SlideScrollView(Context context) {
            super(context);
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            return false;
        }
    }

    /**
     * 自动换行的单字词块容器，自绘实现（大文本比每个字一个 TextView 轻很多）：
     * - 点击单字切换选中；按住拖动按起点状态整段选中/取消，往回划退回的字恢复原状态；
     * - 双指：第一指按住起点字不动，第二指上下滑动扩展/收缩选区，靠近面板上下边缘自动滚动；
     * - 每次选区变化都通过 onSelectionChanged 实时同步到输入框。
     */
    static final class SlideWordLayout extends ViewGroup {
        interface SelectionListener {
            void onSelectionChanged(String text, int chars);
        }

        private final Context ctx;
        private List<String> tokens = new ArrayList<>();
        private final List<String> shownTokens = new ArrayList<>();
        private final List<Boolean> selected = new ArrayList<>();
        private final List<RectF> chipRects = new ArrayList<>();
        private final Paint chipPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int chipColor = Color.WHITE;
        private int textColor = Color.BLACK;
        private int selectedColor = Color.rgb(209, 241, 226);
        private int selectedText = Color.rgb(14, 112, 72);
        private SelectionListener listener;

        private final int padH;
        private final int padV;
        private final int margin;
        private final int chipCorner;
        private float chipHeight = 0f;
        private int laidOutWidth = -1;
        private int contentHeight = 0;
        private int gridColumns = 1;
        private int gridRows = 0;
        private float gridCellW = 1f;
        private float gridRowH = 1f;

        private static final long WORD_LONG_PRESS_MS = 110L;
        private static final int AUTO_SCROLL_EDGE_DP = 72;
        private static final int MODE_NONE = 0;
        private static final int MODE_PENDING = 1;
        private static final int MODE_SCROLL = 2;
        private static final int MODE_SELECT = 3;
        private int touchMode = MODE_NONE;
        private boolean dragging = false;
        private int dragStart = -1;
        private int dragLast = -1;
        private boolean dragSelect = true;
        private List<Boolean> dragSnapshot = null;

        private int pendingIdx = -1;
        private int pendingPointerId = -1;
        private int selectPointerId = -1;
        private int scrollPointerId = -1;
        private float downWinX = 0f;
        private float downWinY = 0f;
        private float lastWinX = 0f;
        private float lastWinY = 0f;
        private float selectWinX = 0f;
        private float selectWinY = 0f;
        private float scrollLastWinY = 0f;
        private float scrollRemainder = 0f;
        private float scrollVelY = 0f;
        private float scrollLastMoveY = 0f;
        private long scrollLastMoveT = 0L;
        private final int touchSlop;
        private ScrollView scrollParent;
        private final OverScroller scroller;
        private final Runnable longPressRunnable;
        private final int[] tmpLoc = new int[2];
        private int autoScrollDir = 0;
        private boolean autoScrollRunning = false;
        private long autoScrollLastTime = 0L;
        private float autoScrollRemainder = 0f;
        private boolean flinging = false;
        private final Runnable autoScrollRunnable = new Runnable() {
            @Override
            public void run() {
                if (touchMode != MODE_SELECT || autoScrollDir == 0 || scrollParent == null || scrollPointerId >= 0) {
                    stopAutoScroll();
                    return;
                }
                long now = SystemClock.uptimeMillis();
                long dt = now - autoScrollLastTime;
                autoScrollLastTime = now;
                if (dt < 4L) dt = 4L;
                if (dt > 32L) dt = 32L;
                // 匀速自动滚动：按时间换算位移，跟屏幕刷新率同步，避免固定步长一跳一跳
                float speedPxPerSec = dp(ctx, 420);
                autoScrollRemainder += speedPxPerSec * (dt / 1000f) * autoScrollDir;
                int step = (int) autoScrollRemainder;
                autoScrollRemainder -= step;
                int before = scrollParent.getScrollY();
                if (step != 0) scrollParent.scrollBy(0, step);
                int after = scrollParent.getScrollY();
                updateSelectionFromPointer();
                if (touchMode == MODE_SELECT && after != before) {
                    postOnAnimation(this);
                } else {
                    // 已经滑到顶/底，停住循环，等手指挪动后再重新判断
                    stopAutoScroll();
                }
            }
        };
        private final Runnable flingRunnable = new Runnable() {
            @Override
            public void run() {
                if (!flinging || scrollParent == null) {
                    flinging = false;
                    return;
                }
                if (scroller.computeScrollOffset()) {
                    scrollParent.scrollTo(0, scroller.getCurrY());
                    postOnAnimation(this);
                } else {
                    flinging = false;
                }
            }
        };

        SlideWordLayout(Context context) {
            super(context);
            ctx = context;
            setWillNotDraw(false);
            padH = dp(ctx, 7);
            padV = dp(ctx, 8);
            margin = dp(ctx, 2);
            chipCorner = dp(ctx, 8);
            textPaint.setTextAlign(Paint.Align.CENTER);
            touchSlop = Math.max(ViewConfiguration.get(ctx).getScaledTouchSlop(), dp(ctx, 10));
            scroller = new OverScroller(ctx);
            refreshMetrics();
            longPressRunnable = new Runnable() {
                @Override
                public void run() {
                    onWordLongPress();
                }
            };
        }

        private void refreshMetrics() {
            textPaint.setTextSize(17f * ctx.getResources().getDisplayMetrics().scaledDensity);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            chipHeight = (float) Math.ceil((fm.descent - fm.ascent) + padV * 2);
        }

        void setChipColors(int normalBg, int normalText, int selBg, int selText) {
            chipColor = normalBg;
            textColor = normalText;
            selectedColor = selBg;
            selectedText = selText;
            invalidate();
        }

        void setOnSelectionListener(SelectionListener l) {
            listener = l;
        }

        void scrollToTop() {
            if (scrollParent != null) scrollParent.scrollTo(0, 0);
            post(new Runnable() {
                @Override
                public void run() {
                    if (scrollParent != null) scrollParent.scrollTo(0, 0);
                }
            });
        }

        void setTokens(List<String> list) {
            stopGesture();
            tokens = new ArrayList<>();
            if (list != null) tokens.addAll(list);
            shownTokens.clear();
            for (int i = 0; i < tokens.size(); i++) {
                String raw = tokens.get(i);
                String show = raw;
                if ("\n".equals(raw)) show = "↵";
                else if ("\t".equals(raw)) show = "⇥";
                else if (raw.trim().length() == 0) show = "␣";
                shownTokens.add(show);
            }
            selected.clear();
            for (int i = 0; i < tokens.size(); i++) selected.add(Boolean.FALSE);
            chipRects.clear();
            laidOutWidth = -1;
            refreshMetrics();
            requestLayout();
            invalidate();
        }

        void clearSelection() {
            stopGesture();
            boolean changed = false;
            for (int i = 0; i < selected.size(); i++) {
                if (selected.get(i)) {
                    selected.set(i, Boolean.FALSE);
                    changed = true;
                }
            }
            if (changed) updateVisuals();
            notifySelection();
        }

        private void layoutChips(int width) {
            int avail = width - getPaddingLeft() - getPaddingRight();
            if (avail <= 0) avail = Math.max(1, width);
            chipRects.clear();
            if (shownTokens.isEmpty()) {
                contentHeight = 0;
                laidOutWidth = width;
                return;
            }
            int ch = Math.round(chipHeight);
            float[] widths = new float[shownTokens.size()];
            float maxCw = 0f;
            for (int i = 0; i < shownTokens.size(); i++) {
                float cw = (float) Math.ceil(textPaint.measureText(shownTokens.get(i))) + padH * 2;
                widths[i] = cw;
                if (cw > maxCw) maxCw = cw;
            }
            // 按等宽格子铺满整行，避免每行右边空出一整列
            float unit = maxCw + margin * 2;
            int columns = Math.max(1, (int) Math.floor(avail / unit));
            float cellW = (float) avail / columns;
            float rowH = ch + margin * 2;
            int col = 0;
            int row = 0;
            for (int i = 0; i < shownTokens.size(); i++) {
                if (col >= columns) {
                    col = 0;
                    row++;
                }
                float cw = widths[i];
                float l = getPaddingLeft() + col * cellW + (cellW - cw) / 2f;
                float t = getPaddingTop() + row * rowH + margin;
                chipRects.add(new RectF(l, t, l + cw, t + ch));
                col++;
            }
            int rows = row + 1;
            contentHeight = (int) Math.ceil(rows * rowH);
            gridColumns = columns;
            gridRows = rows;
            gridCellW = cellW;
            gridRowH = rowH;
            laidOutWidth = width;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int width = MeasureSpec.getSize(widthMeasureSpec);
            if (width <= 0) width = ctx.getResources().getDisplayMetrics().widthPixels - dp(ctx, 28);
            if (laidOutWidth != width) layoutChips(width);
            int height = contentHeight + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(width, height);
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l;
            if (laidOutWidth != width) layoutChips(width);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Rect clip = new Rect();
            canvas.getClipBounds(clip);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baselineOffset = -(fm.ascent + fm.descent) / 2f;
            for (int i = 0; i < chipRects.size() && i < shownTokens.size(); i++) {
                RectF rect = chipRects.get(i);
                if (rect.bottom < clip.top || rect.top > clip.bottom) continue;
                boolean sel = i < selected.size() && selected.get(i);
                chipPaint.setColor(sel ? selectedColor : chipColor);
                canvas.drawRoundRect(rect, chipCorner, chipCorner, chipPaint);
                textPaint.setColor(sel ? selectedText : textColor);
                canvas.drawText(shownTokens.get(i), rect.centerX(), rect.centerY() + baselineOffset, textPaint);
            }
        }

        private int hitIndex(float px, float py) {
            if (gridColumns <= 0 || gridRows <= 0 || chipRects.isEmpty()) return -1;
            float relX = px - getPaddingLeft();
            float relY = py - getPaddingTop();
            if (relX < 0f || relY < 0f) return -1;
            int col = (int) Math.floor(relX / gridCellW);
            int row = (int) Math.floor(relY / gridRowH);
            if (col < 0 || col >= gridColumns || row < 0 || row >= gridRows) return -1;
            int idx = row * gridColumns + col;
            if (idx < 0 || idx >= chipRects.size()) return -1;
            RectF r = chipRects.get(idx);
            if (px >= r.left && px <= r.right && py >= r.top && py <= r.bottom) return idx;
            return -1;
        }

        /** 划词拖动时用：手指滑到某一行右边的空白处，也按同一行最近的字继续选。 */
        private int hitIndexForDrag(float px, float py) {
            if (gridColumns <= 0 || gridRows <= 0 || chipRects.isEmpty()) return -1;
            int lastIdx = chipRects.size() - 1;
            float relX = px - getPaddingLeft();
            float relY = py - getPaddingTop();
            int col = (int) Math.floor(relX / gridCellW);
            int row = (int) Math.floor(relY / gridRowH);
            if (row < 0) row = 0;
            if (row >= gridRows) row = gridRows - 1;
            if (col < 0) col = 0;
            if (col >= gridColumns) col = gridColumns - 1;
            int rowFirst = row * gridColumns;
            if (rowFirst > lastIdx) rowFirst = (lastIdx / gridColumns) * gridColumns;
            int rowLast = Math.min(lastIdx, rowFirst + gridColumns - 1);
            int idx = row * gridColumns + col;
            if (idx < rowFirst) idx = rowFirst;
            if (idx > rowLast) idx = rowLast;
            return idx;
        }

        private int appliedA = -1;
        private int appliedB = -1;

        private void beginDrag(int idx) {
            if (idx < 0 || idx >= selected.size()) return;
            dragging = true;
            dragStart = idx;
            dragLast = idx;
            dragSelect = !selected.get(idx);
            dragSnapshot = new ArrayList<>(selected);
            appliedA = idx;
            appliedB = idx;
            if (selected.get(idx) != dragSelect) {
                selected.set(idx, dragSelect);
                updateVisuals();
                notifySelection();
            }
        }

        private void setSelectedRange(int from, int to, boolean value, boolean[] changed) {
            int lo = Math.max(0, from);
            int hi = Math.min(selected.size() - 1, to);
            for (int i = lo; i <= hi; i++) {
                if (selected.get(i) != value) {
                    selected.set(i, value);
                    changed[0] = true;
                }
            }
        }

        private void restoreSnapshotRange(int from, int to, boolean[] changed) {
            if (dragSnapshot == null) return;
            int lo = Math.max(0, from);
            int hi = Math.min(Math.min(selected.size(), dragSnapshot.size()) - 1, to);
            for (int i = lo; i <= hi; i++) {
                boolean v = dragSnapshot.get(i);
                if (selected.get(i) != v) {
                    selected.set(i, v);
                    changed[0] = true;
                }
            }
        }

        private void applyRange(int current) {
            if (!dragging || dragStart < 0 || current < 0 || current >= selected.size()) return;
            int a = Math.min(dragStart, current);
            int b = Math.max(dragStart, current);
            boolean[] changed = new boolean[]{false};
            if (appliedA < 0) {
                // 本次滑动范围内的字统一设为 dragSelect
                setSelectedRange(a, b, dragSelect, changed);
            } else {
                // 只改动新旧选区差集，不再每次遍历全部字
                if (a < appliedA) setSelectedRange(a, appliedA - 1, dragSelect, changed);
                if (b > appliedB) setSelectedRange(appliedB + 1, b, dragSelect, changed);
                if (a > appliedA) restoreSnapshotRange(appliedA, Math.min(appliedB, a - 1), changed);
                if (b < appliedB) restoreSnapshotRange(Math.max(appliedA, b + 1), appliedB, changed);
            }
            appliedA = a;
            appliedB = b;
            if (changed[0]) {
                updateVisuals();
                notifySelection();
            }
        }

        private void stopGesture() {
            dragging = false;
            dragStart = -1;
            dragLast = -1;
            dragSnapshot = null;
            appliedA = -1;
            appliedB = -1;
            touchMode = MODE_NONE;
            pendingIdx = -1;
            pendingPointerId = -1;
            selectPointerId = -1;
            scrollPointerId = -1;
            removeCallbacks(longPressRunnable);
            stopAutoScroll();
            scrollRemainder = 0f;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        }

        private float winX(MotionEvent ev, int pointerIndex) {
            getLocationInWindow(tmpLoc);
            return ev.getX(pointerIndex) + tmpLoc[0];
        }

        private float winY(MotionEvent ev, int pointerIndex) {
            getLocationInWindow(tmpLoc);
            return ev.getY(pointerIndex) + tmpLoc[1];
        }

        private void onWordLongPress() {
            if (touchMode != MODE_PENDING || pendingIdx < 0 || pendingIdx >= selected.size()) return;
            touchMode = MODE_SELECT;
            selectPointerId = pendingPointerId;
            selectWinX = lastWinX;
            selectWinY = lastWinY;
            beginDrag(pendingIdx);
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            updateAutoScroll();
            Log.i(TAG, "slide word long press start idx=" + pendingIdx);
        }

        private void updateSelectionFromPointer() {
            if (selectPointerId < 0 || !dragging) return;
            getLocationInWindow(tmpLoc);
            float lx = selectWinX - tmpLoc[0];
            float ly = selectWinY - tmpLoc[1];
            // 上滑/下滑时手指可以划出词面板区域，这里把落点夹在当前可见区域边缘，
            // 页面自动滚动时选区继续跟着可见的那一行走，不会因为手指在区域外就断掉。
            if (scrollParent != null && scrollParent.getHeight() > 0) {
                int viewTop = scrollParent.getScrollY() + dp(ctx, 2);
                int viewBottom = scrollParent.getScrollY() + scrollParent.getHeight() - dp(ctx, 2);
                if (ly < viewTop) ly = viewTop;
                else if (ly > viewBottom) ly = viewBottom;
            }
            int idx = hitIndexForDrag(lx, ly);
            if (idx >= 0 && idx != dragLast) {
                dragLast = idx;
                applyRange(idx);
            }
        }

        private void scrollByFinger(float dy) {
            if (scrollParent == null) return;
            scrollRemainder += dy;
            int d = Math.round(scrollRemainder);
            if (d != 0) {
                scrollRemainder -= d;
                scrollParent.scrollBy(0, d);
            }
        }

        private int maxScrollY() {
            if (scrollParent == null || scrollParent.getChildCount() == 0) return 0;
            View child = scrollParent.getChildAt(0);
            return Math.max(0, child.getHeight() - scrollParent.getHeight());
        }

        private void stopFling() {
            flinging = false;
            removeCallbacks(flingRunnable);
            if (scroller != null) scroller.forceFinished(true);
        }

        private void startFling(float scrollVelocityPxPerSec) {
            if (scrollParent == null) return;
            int maxY = maxScrollY();
            if (maxY <= 0) return;
            int startY = Math.max(0, Math.min(maxY, scrollParent.getScrollY()));
            flinging = true;
            scroller.forceFinished(true);
            // 惯性收短：摩擦调大 + 初速度打七折，再限个上限，松手后滑一小段就停
            scroller.setFriction(0.05f);
            float v = scrollVelocityPxPerSec * 0.7f;
            v = Math.max(-4200f, Math.min(4200f, v));
            scroller.fling(0, startY, 0, Math.round(v), 0, 0, 0, maxY);
            postOnAnimation(flingRunnable);
        }

        private void stopAutoScroll() {
            autoScrollDir = 0;
            autoScrollRunning = false;
            autoScrollRemainder = 0f;
            removeCallbacks(autoScrollRunnable);
        }

        /** 单手划词时，手指靠近词面板上/下边缘就自动滚动页面，滚出的新字会跟着选中。 */
        private void updateAutoScroll() {
            if (touchMode != MODE_SELECT || scrollParent == null || scrollPointerId >= 0) {
                stopAutoScroll();
                return;
            }
            scrollParent.getLocationInWindow(tmpLoc);
            int panelTop = tmpLoc[1];
            int panelBottom = panelTop + scrollParent.getHeight();
            int edge = dp(ctx, AUTO_SCROLL_EDGE_DP);
            if (edge * 2 > scrollParent.getHeight()) edge = Math.max(1, scrollParent.getHeight() / 4);
            int dir = 0;
            if (selectWinY < panelTop + edge) {
                dir = -1;
            } else if (selectWinY > panelBottom - edge) {
                dir = 1;
            }
            if (dir == 0) {
                stopAutoScroll();
                return;
            }
            if (dir != autoScrollDir) {
                autoScrollDir = dir;
                autoScrollRemainder = 0f;
            }
            // 已经在滚就只更新方向，不要每次手抖都重置计时器，避免一顿一顿
            if (!autoScrollRunning) {
                autoScrollRunning = true;
                autoScrollLastTime = SystemClock.uptimeMillis();
                postOnAnimation(autoScrollRunnable);
            }
        }

        private void trackScrollVelocity(float wy, long t) {
            long dt = t - scrollLastMoveT;
            if (dt > 0L && dt <= 120L) {
                float inst = (wy - scrollLastMoveY) / dt;
                scrollVelY = Math.abs(scrollVelY) < 0.001f ? inst : scrollVelY * 0.65f + inst * 0.35f;
                scrollLastMoveY = wy;
                scrollLastMoveT = t;
            } else if (dt > 0L) {
                scrollVelY = 0f;
                scrollLastMoveY = wy;
                scrollLastMoveT = t;
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                stopFling();
                stopAutoScroll();
                scrollRemainder = 0f;
                scrollVelY = 0f;
                int idx = hitIndex(ev.getX(), ev.getY());
                downWinX = winX(ev, 0);
                downWinY = winY(ev, 0);
                lastWinX = downWinX;
                lastWinY = downWinY;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                removeCallbacks(longPressRunnable);
                if (idx < 0) {
                    // 空白处开始滑动直接控制页面滚动
                    touchMode = MODE_SCROLL;
                    scrollPointerId = ev.getPointerId(0);
                    scrollLastWinY = downWinY;
                    scrollLastMoveY = downWinY;
                    scrollLastMoveT = ev.getEventTime();
                    pendingIdx = -1;
                } else {
                    // 先等一下：不动就是长按划词，直接滑走就是滚动页面
                    touchMode = MODE_PENDING;
                    pendingIdx = idx;
                    pendingPointerId = ev.getPointerId(0);
                    selectPointerId = -1;
                    scrollPointerId = -1;
                    postDelayed(longPressRunnable, WORD_LONG_PRESS_MS);
                }
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (touchMode == MODE_SELECT) {
                    int pi = ev.getActionIndex();
                    if (scrollPointerId < 0) {
                        scrollPointerId = ev.getPointerId(pi);
                        scrollLastWinY = winY(ev, pi);
                        scrollRemainder = 0f;
                        stopAutoScroll();
                    }
                }
                return true;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                if (touchMode == MODE_NONE) {
                    // 剪贴板条长按后不松手继续滑：以当前手指所在字作为划词起点
                    int idx = hitIndex(ev.getX(), ev.getY());
                    if (idx >= 0) {
                        stopFling();
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        touchMode = MODE_SELECT;
                        selectPointerId = ev.getPointerId(0);
                        selectWinX = winX(ev, 0);
                        selectWinY = winY(ev, 0);
                        beginDrag(idx);
                    }
                    return true;
                }
                if (touchMode == MODE_PENDING) {
                    int pi = ev.findPointerIndex(pendingPointerId);
                    if (pi < 0) pi = 0;
                    lastWinX = winX(ev, pi);
                    lastWinY = winY(ev, pi);
                    float dx = lastWinX - downWinX;
                    float dy = lastWinY - downWinY;
                    if (dx * dx + dy * dy > (float) touchSlop * touchSlop) {
                        // 没等到长按就滑走：按普通滑动处理，只滚动不选词
                        removeCallbacks(longPressRunnable);
                        touchMode = MODE_SCROLL;
                        scrollPointerId = pendingPointerId;
                        scrollLastWinY = lastWinY;
                        scrollLastMoveY = lastWinY;
                        scrollLastMoveT = ev.getEventTime();
                        scrollVelY = 0f;
                        scrollRemainder = 0f;
                        pendingIdx = -1;
                    }
                    return true;
                }
                if (touchMode == MODE_SCROLL) {
                    int pi = scrollPointerId >= 0 ? ev.findPointerIndex(scrollPointerId) : -1;
                    if (pi >= 0) {
                        float wy = winY(ev, pi);
                        trackScrollVelocity(wy, ev.getEventTime());
                        scrollByFinger(scrollLastWinY - wy);
                        scrollLastWinY = wy;
                    }
                    return true;
                }
                if (touchMode == MODE_SELECT) {
                    int si = selectPointerId >= 0 ? ev.findPointerIndex(selectPointerId) : -1;
                    if (si >= 0) {
                        selectWinX = winX(ev, si);
                        selectWinY = winY(ev, si);
                    }
                    if (scrollPointerId >= 0) {
                        int ki = ev.findPointerIndex(scrollPointerId);
                        if (ki >= 0) {
                            float wy = winY(ev, ki);
                            scrollByFinger(scrollLastWinY - wy);
                            scrollLastWinY = wy;
                        }
                    }
                    if (si >= 0) updateSelectionFromPointer();
                    if (si >= 0) updateAutoScroll();
                    return true;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_POINTER_UP) {
                int upId = ev.getPointerId(ev.getActionIndex());
                if (touchMode == MODE_SELECT) {
                    if (upId == scrollPointerId) {
                        scrollPointerId = -1;
                        scrollRemainder = 0f;
                        updateAutoScroll();
                    } else if (upId == selectPointerId) {
                        // 划词的手指抬起，选区保留
                        stopGesture();
                    }
                } else if (touchMode == MODE_SCROLL && upId == scrollPointerId) {
                    scrollPointerId = -1;
                }
                return true;
            }
            if (action == MotionEvent.ACTION_UP) {
                if (touchMode == MODE_SCROLL && scrollParent != null) {
                    long t = ev.getEventTime();
                    int pi = scrollPointerId >= 0 ? ev.findPointerIndex(scrollPointerId) : -1;
                    if (pi >= 0) {
                        trackScrollVelocity(winY(ev, pi), t);
                    }
                    // 松手带惯性继续滑一段，不会立刻停住
                    if (t - scrollLastMoveT <= 130L && Math.abs(scrollVelY) > 0.08f) {
                        startFling(-scrollVelY * 1000f);
                    }
                } else if (touchMode == MODE_PENDING) {
                    removeCallbacks(longPressRunnable);
                    if (pendingIdx >= 0 && pendingIdx < selected.size()) {
                        // 轻点一下：切换这个字的选中状态
                        beginDrag(pendingIdx);
                    }
                }
                // 松手后选区保留、面板保留；输入框已经实时同步为当前选区内容
                stopGesture();
                return true;
            }
            if (action == MotionEvent.ACTION_CANCEL) {
                stopFling();
                if (touchMode == MODE_SELECT && dragging && dragSnapshot != null
                        && dragSnapshot.size() == selected.size()) {
                    selected.clear();
                    selected.addAll(dragSnapshot);
                    updateVisuals();
                    notifySelection();
                }
                stopGesture();
                return true;
            }
            return true;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            android.view.ViewParent p = getParent();
            while (p instanceof View) {
                if (p instanceof ScrollView) {
                    scrollParent = (ScrollView) p;
                    break;
                }
                p = ((View) p).getParent();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            stopGesture();
            stopAutoScroll();
            stopFling();
            scrollParent = null;
            super.onDetachedFromWindow();
        }

        private void updateVisuals() {
            invalidate();
        }

        private void notifySelection() {
            StringBuilder sb = new StringBuilder();
            int chars = 0;
            for (int i = 0; i < tokens.size() && i < selected.size(); i++) {
                if (selected.get(i)) {
                    String t = tokens.get(i);
                    sb.append(t);
                    chars += t.length();
                }
            }
            if (listener != null) listener.onSelectionChanged(sb.toString(), chars);
        }
    }
}
