package com.bbdog510.ncmtc;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setPadding(56, 120, 56, 56);
        tv.setTextSize(16);
        tv.setText("網易雲音樂 簡轉繁\n\n"
                + "使用方式：\n"
                + "1. 開啟 LSPosed → 模組 → 啟用「網易雲繁體化」\n"
                + "2. 作用域只勾選「網易雲音樂」\n"
                + "3. 到系統設定強制停止網易雲音樂，再重新開啟\n\n"
                + "本模組只轉換畫面上的文字內容，不更換字體，會沿用系統字體。\n"
                + "要關閉的話，在 LSPosed 把模組關掉並重啟網易雲音樂即可。");
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        setContentView(sv);
    }
}
