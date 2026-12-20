package com.bbdog510.ncmtc;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 簡體 → 繁體（台灣字形）轉換核心。
 * 字典來自 OpenCC（s2t + TWVariants），所有詞組轉換都不改變字串長度，
 * 因此可以安全地套用在有樣式（Span）或有索引範圍的文字上。
 */
final class Converter {

    private static final String ASSET = "assets/s2tw.tsv";

    private static final class Phrase {
        final char[] key;
        final char[] val;

        Phrase(String k, String v) {
            key = k.toCharArray();
            val = v.toCharArray();
        }
    }

    private static final char[] charMap = new char[65536];
    private static final Phrase[][] phrases = new Phrase[65536][];
    private static volatile boolean ready = false;
    private static String webJs;

    private static final Map<String, String> cache = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(1024, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 4096;
                }
            });

    private Converter() {
    }

    static boolean isReady() {
        return ready;
    }

    /** 在模組 APK 內找到字典並載入。 */
    static synchronized void init(String modulePath) throws IOException {
        if (ready) return;
        InputStream in = null;
        ZipFile zip = null;
        try {
            String path = modulePath;
            if (path == null) {
                // 備援：從 ClassLoader 的描述文字抓出 APK 路徑
                Matcher m = Pattern.compile("zip file \"([^\"]+)\"")
                        .matcher(String.valueOf(Converter.class.getClassLoader()));
                if (m.find()) path = m.group(1);
            }
            if (path != null) {
                zip = new ZipFile(path);
                ZipEntry e = zip.getEntry(ASSET);
                if (e != null) in = zip.getInputStream(e);
            }
            if (in == null) {
                in = Converter.class.getClassLoader().getResourceAsStream(ASSET);
            }
            if (in == null) throw new IOException("找不到字典檔 " + ASSET);
            load(in);
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
            if (zip != null) try { zip.close(); } catch (IOException ignored) { }
        }
    }

    static synchronized void load(InputStream in) throws IOException {
        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"), 1 << 16);
        Map<Character, List<Phrase>> byFirst = new LinkedHashMap<>();
        String line;
        while ((line = br.readLine()) != null) {
            int tab = line.indexOf('\t');
            if (tab <= 0) continue;
            String k = line.substring(0, tab);
            String v = line.substring(tab + 1);
            if (k.length() != v.length()) continue;
            if (k.length() == 1) {
                charMap[k.charAt(0)] = v.charAt(0);
            } else {
                List<Phrase> l = byFirst.get(k.charAt(0));
                if (l == null) {
                    l = new ArrayList<>();
                    byFirst.put(k.charAt(0), l);
                }
                l.add(new Phrase(k, v));
            }
        }
        for (Map.Entry<Character, List<Phrase>> e : byFirst.entrySet()) {
            List<Phrase> l = e.getValue();
            Collections.sort(l, (a, b) -> b.key.length - a.key.length); // 長詞優先
            phrases[e.getKey()] = l.toArray(new Phrase[0]);
        }
        ready = true;
    }

    static boolean needs(CharSequence s) {
        return ready && s != null && needsConvert(s, 0, s.length());
    }

    private static boolean needsConvert(CharSequence s, int lo, int hi) {
        for (int i = lo; i < hi; i++) {
            char c = s.charAt(i);
            if (c >= 0x2E80 && charMap[c] != 0) return true;
        }
        return false;
    }

    private static boolean needsConvert(char[] s, int lo, int hi) {
        for (int i = lo; i < hi; i++) {
            char c = s[i];
            if (c >= 0x2E80 && charMap[c] != 0) return true;
        }
        return false;
    }

    /** 就地轉換 a[lo, hi)，回傳是否有改變。 */
    private static boolean convertRegion(char[] a, int lo, int hi) {
        boolean changed = false;
        int i = lo;
        while (i < hi) {
            char c = a[i];
            if (c < 0x2E80) {
                i++;
                continue;
            }
            Phrase[] ps = phrases[c];
            if (ps != null) {
                boolean hit = false;
                for (Phrase p : ps) {
                    int len = p.key.length;
                    if (i + len > hi) continue;
                    int j = 1;
                    while (j < len && a[i + j] == p.key[j]) j++;
                    if (j == len) {
                        for (int x = 0; x < len; x++) {
                            if (a[i + x] != p.val[x]) {
                                a[i + x] = p.val[x];
                                changed = true;
                            }
                        }
                        i += len;
                        hit = true;
                        break;
                    }
                }
                if (hit) continue;
            }
            char m = charMap[c];
            if (m != 0) {
                a[i] = m;
                changed = true;
            }
            i++;
        }
        return changed;
    }

    /** 轉換字串；沒有需要轉換的內容時回傳原物件。 */
    static String convert(String s) {
        if (!ready || s == null) return s;
        int n = s.length();
        if (n == 0 || !needsConvert(s, 0, n)) return s;
        boolean cacheable = n <= 512;
        if (cacheable) {
            String hit = cache.get(s);
            if (hit != null) return hit;
        }
        char[] a = s.toCharArray();
        String r = convertRegion(a, 0, n) ? new String(a) : s;
        if (cacheable) cache.put(s, r);
        return r;
    }

    /** 轉換 char[] 的 [lo, hi) 範圍；回傳新陣列（有改變時）或原陣列。 */
    static char[] convertChars(char[] src, int lo, int hi) {
        if (!ready || src == null) return src;
        if (lo < 0 || hi > src.length || lo >= hi) return src;
        if (!needsConvert(src, lo, hi)) return src;
        char[] copy = src.clone();
        return convertRegion(copy, lo, hi) ? copy : src;
    }

    /** 給 WebView 注入用的 JavaScript（包含完整字典）。 */
    static synchronized String webScript() {
        if (webJs != null) return webJs;
        StringBuilder sb = new StringBuilder(400000);
        sb.append("(function(){try{if(window.__tc)return;window.__tc=1;var C={");
        boolean first = true;
        for (int c = 0x2E80; c < 65536; c++) {
            if (charMap[c] == 0) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append((char) c).append("\":\"").append(charMap[c]).append('"');
        }
        sb.append("};var P={");
        first = true;
        for (int c = 0x2E80; c < 65536; c++) {
            Phrase[] ps = phrases[c];
            if (ps == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append((char) c).append("\":[");
            for (int i = 0; i < ps.length; i++) {
                if (i > 0) sb.append(',');
                sb.append("[\"").append(ps[i].key).append("\",\"").append(ps[i].val).append("\"]");
            }
            sb.append(']');
        }
        sb.append("};")
          .append("var R=/[\\u3400-\\u9fff]/;")
          .append("function cv(s){if(!s||!R.test(s))return s;var n=s.length,o=[],i=0,ch=false;")
          .append("while(i<n){var c=s.charAt(i),ps=P[c],hit=false;")
          .append("if(ps){for(var j=0;j<ps.length;j++){var k=ps[j][0],L=k.length;")
          .append("if(i+L<=n&&s.substr(i,L)===k){o.push(ps[j][1]);if(ps[j][1]!==k)ch=true;i+=L;hit=true;break;}}}")
          .append("if(hit)continue;var m=C[c];if(m){o.push(m);ch=true;}else o.push(c);i++;}")
          .append("return ch?o.join(''):s;}")
          .append("function walk(n){var t=n.nodeType;")
          .append("if(t===3){var v=n.nodeValue,r=cv(v);if(r!==v)n.nodeValue=r;return;}")
          .append("if(t!==1&&t!==9&&t!==11)return;")
          .append("if(t===1){var nm=n.nodeName;if(nm==='SCRIPT'||nm==='STYLE'||nm==='TEXTAREA'||nm==='NOSCRIPT')return;")
          .append("if(n.isContentEditable)return;")
          .append("var a=['placeholder','title','alt'];for(var q=0;q<a.length;q++){var av=n.getAttribute(a[q]);if(av){var nv=cv(av);if(nv!==av)n.setAttribute(a[q],nv);}}}")
          .append("var cs=n.childNodes;for(var i=0;i<cs.length;i++)walk(cs[i]);}")
          .append("walk(document.documentElement);document.title=cv(document.title);")
          .append("new MutationObserver(function(ms){for(var i=0;i<ms.length;i++){var m=ms[i];")
          .append("if(m.type==='characterData'){walk(m.target);}")
          .append("else{for(var j=0;j<m.addedNodes.length;j++)walk(m.addedNodes[j]);}}})")
          .append(".observe(document.documentElement,{childList:true,subtree:true,characterData:true});")
          .append("}catch(e){}})();");
        webJs = sb.toString();
        return webJs;
    }
}
