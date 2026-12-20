package com.bbdog510.ncmtc;

import android.app.Notification;
import android.media.MediaMetadata;
import android.text.StaticLayout;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.RemoteViews;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashSet;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 網易雲音樂 簡體 → 繁體。
 * 只改「顯示的文字內容」，不碰字體，所以會沿用系統（小米）字體。
 */
public class Hook implements IXposedHookZygoteInit, IXposedHookLoadPackage {

    private static final String TARGET = "com.netease.cloudmusic";
    private static final String TAG = "[NCM-TC] ";

    private static String modulePath;
    private static boolean installed = false;
    private static final Set<Class<?>> hookedClients = new HashSet<>();

    @Override
    public void initZygote(IXposedHookZygoteInit.StartupParam startupParam) {
        modulePath = startupParam.modulePath;
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET.equals(lpparam.packageName) || installed) return;
        installed = true;

        try {
            Converter.init(modulePath);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "字典載入失敗：" + t);
            return;
        }

        final ClassLoader cl = lpparam.classLoader;
        int ok = 0;

        // 1. 一般介面文字（絕大多數畫面）
        ok += hook(() -> XposedHelpers.findAndHookMethod(TextView.class, "setText",
                CharSequence.class, TextView.BufferType.class, new ArgHook(0, true)));
        ok += hook(() -> XposedHelpers.findAndHookMethod(TextView.class, "setHint",
                CharSequence.class, new ArgHook(0, false)));
        ok += hook(() -> XposedBridge.hookAllMethods(TextView.class, "append", new ArgHook(0, true)));

        // 2. 自己排版的文字（歌詞頁、Compose 等會走這裡）
        ok += hook(() -> XposedHelpers.findAndHookMethod("android.text.StaticLayout$Builder", cl, "obtain",
                CharSequence.class, int.class, int.class, android.text.TextPaint.class, int.class,
                new ArgHook(0, false)));
        ok += hook(() -> XposedBridge.hookAllConstructors(StaticLayout.class, new ArgHook(0, false)));

        // 3. 直接用 Canvas 畫的文字
        final XC_MethodHook drawHook = new DrawTextHook();
        for (String name : new String[]{
                "android.graphics.Canvas",
                "android.graphics.BaseCanvas",
                "android.graphics.BaseRecordingCanvas"}) {
            final String n = name;
            ok += hook(() -> {
                Class<?> c = XposedHelpers.findClassIfExists(n, cl);
                if (c != null) XposedBridge.hookAllMethods(c, "drawText", drawHook);
            });
        }

        // 4. Toast、通知、鎖屏/控制中心的歌曲資訊
        ok += hook(() -> XposedBridge.hookAllMethods(Toast.class, "makeText", new ArgHook(1, false)));
        ok += hook(() -> XposedBridge.hookAllMethods(Toast.class, "setText", new ArgHook(0, false)));
        for (String m : new String[]{"setContentTitle", "setContentText", "setSubText", "setTicker", "setContentInfo"}) {
            final String name = m;
            ok += hook(() -> XposedBridge.hookAllMethods(Notification.Builder.class, name, new ArgHook(0, false)));
        }
        ok += hook(() -> XposedBridge.hookAllMethods(RemoteViews.class, "setTextViewText", new ArgHook(1, false)));
        ok += hook(() -> XposedBridge.hookAllMethods(MediaMetadata.Builder.class, "putString", new ArgHook(1, false)));
        ok += hook(() -> XposedBridge.hookAllMethods(MediaMetadata.Builder.class, "putText", new ArgHook(1, false)));

        // 5. 內嵌網頁（H5 頁面）
        final XC_MethodHook pageHook = new PageFinishedHook();
        ok += hook(() -> XposedHelpers.findAndHookMethod(WebViewClient.class, "onPageFinished",
                WebView.class, String.class, pageHook));
        ok += hook(() -> XposedHelpers.findAndHookMethod(WebView.class, "setWebViewClient",
                WebViewClient.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        try {
                            Object client = param.args[0];
                            if (client != null) hookClientClass(client.getClass(), pageHook);
                        } catch (Throwable ignored) {
                        }
                    }
                }));

        XposedBridge.log(TAG + "已載入（" + lpparam.processName + "），成功安裝 " + ok + " 個 hook");
    }

    // ------------------------------------------------------------------

    private interface HookAction {
        void run() throws Throwable;
    }

    private static int hook(HookAction a) {
        try {
            a.run();
            return 1;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "hook 失敗：" + t);
            return 0;
        }
    }

    private static void hookClientClass(Class<?> k, XC_MethodHook pageHook) {
        while (k != null && k != WebViewClient.class && k != Object.class) {
            boolean fresh;
            synchronized (hookedClients) {
                fresh = hookedClients.add(k);
            }
            if (fresh) {
                try {
                    XposedHelpers.findAndHookMethod(k, "onPageFinished", WebView.class, String.class, pageHook);
                } catch (Throwable ignored) {
                    // 這個類別沒有自己實作 onPageFinished，略過
                }
            }
            k = k.getSuperclass();
        }
    }

    /** 轉換第 idx 個參數（如果它是文字）。 */
    private static final class ArgHook extends XC_MethodHook {
        private final int idx;
        private final boolean skipEditText;

        ArgHook(int idx, boolean skipEditText) {
            this.idx = idx;
            this.skipEditText = skipEditText;
        }

        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            try {
                if (skipEditText && param.thisObject instanceof EditText) return;
                Object[] a = param.args;
                if (a != null && a.length > idx && a[idx] instanceof CharSequence) {
                    a[idx] = Cs.conv((CharSequence) a[idx]);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** Canvas.drawText 的各種多載（String / CharSequence / char[]）。 */
    private static final class DrawTextHook extends XC_MethodHook {
        @Override
        protected void beforeHookedMethod(MethodHookParam param) {
            try {
                Object[] a = param.args;
                if (a == null || a.length == 0) return;
                Object t = a[0];
                if (t instanceof String) {
                    a[0] = Converter.convert((String) t);
                } else if (t instanceof char[]) {
                    if (a.length > 2 && a[1] instanceof Integer && a[2] instanceof Integer) {
                        int lo = (Integer) a[1];
                        int cnt = (Integer) a[2];
                        a[0] = Converter.convertChars((char[]) t, lo, lo + cnt);
                    }
                } else if (t instanceof CharSequence) {
                    CharSequence cs = (CharSequence) t;
                    if (Converter.needs(cs)) a[0] = Converter.convert(cs.toString());
                }
            } catch (Throwable ignored) {
            }
        }
    }

    /** 網頁載入完成後注入轉換腳本。 */
    private static final class PageFinishedHook extends XC_MethodHook {
        @Override
        protected void afterHookedMethod(MethodHookParam param) {
            try {
                WebView v = (WebView) param.args[0];
                if (v != null) v.evaluateJavascript(Converter.webScript(), null);
            } catch (Throwable ignored) {
            }
        }
    }
}
