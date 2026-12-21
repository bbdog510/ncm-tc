package com.bbdog510.ncmtc;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.widget.TextView;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/**
 * 字體相關功能：
 *  - 強制使用系統字體（保留原本的粗細與斜體）
 *  - 字體加粗一級（字重 +100，例如 400 → 500）
 * 做法是攔截 Paint.setTypeface，並在 TextView 建立時補一次（處理沒有指定字體的文字）。
 */
final class FontHook {

    private static volatile boolean forceSystem;
    private static volatile boolean bolder;

    /** 我們自己產生的字體，避免重複處理。 */
    private static final Set<Typeface> ours =
            Collections.newSetFromMap(Collections.synchronizedMap(new WeakHashMap<Typeface, Boolean>()));
    private static final Map<Typeface, Typeface> perTypeface =
            Collections.synchronizedMap(new WeakHashMap<Typeface, Typeface>());
    private static final Map<Integer, Typeface> systemCache = new HashMap<>();

    private FontHook() {
    }

    static void install(boolean system, boolean bold) {
        forceSystem = system;
        bolder = bold;
        int ok = 0;

        ok += Hook.hook(() -> XposedBridge.hookAllMethods(Paint.class, "setTypeface", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    Object[] a = param.args;
                    if (a != null && a.length == 1 && (a[0] == null || a[0] instanceof Typeface)) {
                        a[0] = transform((Typeface) a[0]);
                    }
                } catch (Throwable ignored) {
                }
            }
        }));

        // 沒有指定字體的 TextView（用預設字體），建立完成後補套一次
        ok += Hook.hook(() -> XposedBridge.hookAllConstructors(TextView.class, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    Paint p = ((TextView) param.thisObject).getPaint();
                    if (p == null) return;
                    Typeface cur = p.getTypeface();
                    if (cur == null || !ours.contains(cur)) p.setTypeface(cur);
                } catch (Throwable ignored) {
                }
            }
        }));

        XposedBridge.log("[NCM-TC] 字體功能已安裝（系統字體=" + system + "，加粗=" + bold + "），成功 " + ok + " 個 hook");
    }

    static Typeface transform(Typeface tf) {
        try {
            if (tf != null && ours.contains(tf)) return tf;
            Typeface base = (tf == null) ? Typeface.DEFAULT : tf;
            int w = base.getWeight();
            boolean italic = base.isItalic();
            if (bolder) w = Math.min(1000, w + 100);
            w = Math.max(1, w);

            Typeface out;
            if (forceSystem) {
                int key = w * 2 + (italic ? 1 : 0);
                synchronized (systemCache) {
                    out = systemCache.get(key);
                    if (out == null) {
                        out = Typeface.create(Typeface.DEFAULT, w, italic);
                        systemCache.put(key, out);
                        ours.add(out);
                    }
                }
            } else if (bolder) {
                out = perTypeface.get(base);
                if (out == null) {
                    out = Typeface.create(base, w, italic);
                    perTypeface.put(base, out);
                    ours.add(out);
                }
            } else {
                return tf;
            }
            return out;
        } catch (Throwable t) {
            return tf;
        }
    }
}
