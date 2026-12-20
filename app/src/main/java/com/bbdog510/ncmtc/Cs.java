package com.bbdog510.ncmtc;

import android.text.Editable;
import android.text.Spanned;
import android.text.SpannableString;

/** 處理 CharSequence（含 Span 樣式）的轉換。 */
final class Cs {
    private Cs() {
    }

    static CharSequence conv(CharSequence cs) {
        if (cs == null || !Converter.isReady()) return cs;
        if (cs instanceof String) return Converter.convert((String) cs);
        if (cs instanceof Editable) return cs; // 使用者輸入中的文字不動
        int n = cs.length();
        if (n == 0 || !Converter.needs(cs)) return cs;
        String s = cs.toString();
        String t = Converter.convert(s);
        if (t == s || t.equals(s)) return cs;
        if (cs instanceof Spanned) {
            Spanned sp = (Spanned) cs;
            SpannableString out = new SpannableString(t);
            Object[] spans = sp.getSpans(0, n, Object.class);
            for (Object o : spans) {
                out.setSpan(o, sp.getSpanStart(o), sp.getSpanEnd(o), sp.getSpanFlags(o));
            }
            return out;
        }
        return t;
    }
}
