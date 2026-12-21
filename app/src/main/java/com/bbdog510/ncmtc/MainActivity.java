package com.bbdog510.ncmtc;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 設定頁：選 App，再勾選要套用的功能。 */
public class MainActivity extends Activity {

    private static final String NCM = "com.netease.cloudmusic";
    private static final String[] NAMES = {"簡體轉繁體", "強制使用系統字體", "字體加粗一級"};
    private static final String[] KEYS = {"s2t", "font", "bold"};

    private static final class AppItem {
        String pkg;
        String label;
        Drawable icon;
    }

    private SharedPreferences sp;
    private final List<AppItem> all = new ArrayList<>();
    private final List<AppItem> shown = new ArrayList<>();
    private AppAdapter adapter;
    private String query = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = openPrefs();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(40), dp(16), dp(8));

        TextView title = new TextView(this);
        title.setText("文字與字體調整");
        title.setTextSize(22);
        title.setTextColor(Color.BLACK);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("① 點下面的 App，勾選要套用的功能\n"
                + "② 到 LSPosed 啟用本模組，並把該 App 勾進作用域\n"
                + "③ 強制停止該 App 後重新開啟才會生效");
        hint.setTextSize(13);
        hint.setPadding(0, dp(6), 0, dp(8));
        root.addView(hint);

        EditText search = new EditText(this);
        search.setHint("搜尋 App");
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                query = s.toString().trim().toLowerCase();
                applyFilter();
            }
        });
        root.addView(search);

        ListView list = new ListView(this);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                showDialog(shown.get(position));
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        loadApps();
    }

    private SharedPreferences openPrefs() {
        try {
            //noinspection deprecation
            return getSharedPreferences("config", MODE_WORLD_READABLE);
        } catch (SecurityException e) {
            Toast.makeText(this, "請先在 LSPosed 啟用本模組，否則設定無法傳給其他 App", Toast.LENGTH_LONG).show();
            return getSharedPreferences("config", MODE_PRIVATE);
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private boolean flag(String pkg, int i) {
        boolean def = i == 0 && NCM.equals(pkg) && !sp.getBoolean(pkg + ".cfg", false);
        return sp.getBoolean(pkg + "." + KEYS[i], def);
    }

    private String summary(String pkg) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < KEYS.length; i++) {
            if (flag(pkg, i)) {
                if (sb.length() > 0) sb.append(" ・ ");
                sb.append(NAMES[i]);
            }
        }
        return sb.length() == 0 ? "未啟用" : sb.toString();
    }

    private boolean isConfigured(String pkg) {
        return flag(pkg, 0) || flag(pkg, 1) || flag(pkg, 2);
    }

    private void loadApps() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                PackageManager pm = getPackageManager();
                Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> infos = pm.queryIntentActivities(intent, 0);
                Map<String, AppItem> map = new HashMap<>();
                for (ResolveInfo ri : infos) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(getPackageName()) || map.containsKey(pkg)) continue;
                    AppItem it = new AppItem();
                    it.pkg = pkg;
                    it.label = String.valueOf(ri.loadLabel(pm));
                    it.icon = ri.loadIcon(pm);
                    map.put(pkg, it);
                }
                final List<AppItem> items = new ArrayList<>(map.values());
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        all.clear();
                        all.addAll(items);
                        applyFilter();
                    }
                });
            }
        }).start();
    }

    private void applyFilter() {
        shown.clear();
        for (AppItem a : all) {
            if (query.isEmpty()
                    || a.label.toLowerCase().contains(query)
                    || a.pkg.toLowerCase().contains(query)) {
                shown.add(a);
            }
        }
        Collections.sort(shown, new Comparator<AppItem>() {
            @Override
            public int compare(AppItem x, AppItem y) {
                boolean cx = isConfigured(x.pkg);
                boolean cy = isConfigured(y.pkg);
                if (cx != cy) return cx ? -1 : 1; // 已設定的排在最前面
                return x.label.compareToIgnoreCase(y.label);
            }
        });
        adapter.notifyDataSetChanged();
    }

    private void showDialog(final AppItem app) {
        final boolean[] checked = new boolean[KEYS.length];
        for (int i = 0; i < KEYS.length; i++) checked[i] = flag(app.pkg, i);
        new AlertDialog.Builder(this)
                .setTitle(app.label)
                .setMultiChoiceItems(NAMES, checked, new android.content.DialogInterface.OnMultiChoiceClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which, boolean isChecked) {
                        checked[which] = isChecked;
                    }
                })
                .setPositiveButton("儲存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        SharedPreferences.Editor ed = sp.edit();
                        for (int i = 0; i < KEYS.length; i++) ed.putBoolean(app.pkg + "." + KEYS[i], checked[i]);
                        ed.putBoolean(app.pkg + ".cfg", true);
                        ed.apply();
                        applyFilter();
                        Toast.makeText(MainActivity.this,
                                "已儲存。請確認 LSPosed 作用域有勾選此 App，並強制停止後重開", Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private final class AppAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return shown.size();
        }

        @Override
        public Object getItem(int position) {
            return shown.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            ImageView icon;
            TextView name;
            TextView sub;
            if (convertView == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(8), 0, dp(8));
                icon = new ImageView(MainActivity.this);
                row.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setPadding(dp(12), 0, 0, 0);
                name = new TextView(MainActivity.this);
                name.setTextSize(16);
                name.setTextColor(Color.BLACK);
                sub = new TextView(MainActivity.this);
                sub.setTextSize(12);
                col.addView(name);
                col.addView(sub);
                row.addView(col);
                row.setTag(new View[]{icon, name, sub});
            } else {
                row = (LinearLayout) convertView;
            }
            View[] v = (View[]) row.getTag();
            icon = (ImageView) v[0];
            name = (TextView) v[1];
            sub = (TextView) v[2];
            AppItem a = shown.get(position);
            icon.setImageDrawable(a.icon);
            name.setText(a.label);
            sub.setText(summary(a.pkg));
            sub.setTextColor(isConfigured(a.pkg) ? Color.rgb(0, 120, 80) : Color.GRAY);
            return row;
        }
    }
}
