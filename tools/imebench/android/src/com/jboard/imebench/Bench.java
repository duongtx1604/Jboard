package com.jboard.imebench;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.view.inputmethod.InputMethodManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * IME benchmark driven by `am instrument`. Phases (arg "phase"):
 *   calib     – find the keyboard window and every letter / space key (accessibility tree or probe taps)
 *   type      – type a word set ("set" = sentences | autocorrect | preserve | burst) with Gaussian touch
 *               noise "sigma" (fraction of key size); measures touch→commit latency and accuracy
 *   show      – keyboard show latency (hide → show) "n" times
 * Results: <externalFiles>/<tag>.json (tag = arg "tag").
 */
public class Bench extends Instrumentation {
    private static final String T = "IMEBENCH";
    private Bundle args;
    /** First missed taps (char, x, y, text before) – and a screenshot of the first one – for diagnosis. */
    private final JSONArray missLog = new JSONArray();
    private BenchActivity act;
    private UiAutomation ua;
    private InputMethodManager imm;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        args = arguments;
        start();
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            String phase = args.getString("phase", "calib");
            // Everything that types runs with accessibility OFF (2 = FLAG_DONT_USE_ACCESSIBILITY) so the
            // keyboards behave as for a normal user; only the "a11y" phase turns it on.
            int flags = "a11y".equals(phase) ? 0 : Integer.parseInt(args.getString("uaflags", "2"));
            ua = getUiAutomation(flags);
            Intent i = new Intent(getTargetContext(), BenchActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act = (BenchActivity) startActivitySync(i);
            imm = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
            waitForIdleSync();
            showKeyboard();
            JSONObject r;
            switch (phase) {
                case "calib": r = calib(); break;
                case "a11y": r = a11yPhase(); break;
                case "verify": r = verifyPhase(); break;
                case "swipe": r = swipePhase(); break;
                case "langprobe": r = langProbe(); break;
                case "hold": sleep(Long.parseLong(args.getString("ms", "8000"))); r = new JSONObject().put("held", true); break;
                case "type": r = typePhase(); break;
                case "show": r = showPhase(); break;
                default: throw new IllegalArgumentException("phase " + phase);
            }
            String tag = args.getString("tag", phase);
            write(tag + ".json", r.toString(1));
            out.putString("result", "ok " + tag);
            finish(0, out);
        } catch (Throwable e) {
            Log.e(T, "failed", e);
            out.putString("result", "error " + e);
            finish(1, out);
        }
    }

    // ------------------------------------------------------------------ helpers

    private void sleep(long ms) { SystemClock.sleep(ms); }

    private void write(String name, String s) throws Exception {
        File d = getTargetContext().getExternalFilesDir(null);
        try (FileOutputStream f = new FileOutputStream(new File(d, name))) { f.write(s.getBytes(StandardCharsets.UTF_8)); }
    }

    private String read(String name) throws Exception {
        File f = new File(getTargetContext().getExternalFilesDir(null), name);
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private String text() {
        final String[] t = new String[1];
        runOnMainSync(() -> t[0] = act.et.getText().toString());
        return t[0];
    }

    private void clearField() {
        runOnMainSync(() -> { act.et.setText(""); imm.restartInput(act.et); });
        sleep(350);
    }

    private void showKeyboard() {
        runOnMainSync(() -> { act.et.requestFocus(); imm.showSoftInput(act.et, InputMethodManager.SHOW_IMPLICIT); });
        long until = SystemClock.uptimeMillis() + 5000;
        int last = -1; long stableSince = 0;
        while (SystemClock.uptimeMillis() < until) {
            int h = act.imeHeight();
            if (h > 0 && h == last) { if (stableSince == 0) stableSince = SystemClock.uptimeMillis(); else if (SystemClock.uptimeMillis() - stableSince > 400) break; }
            else stableSince = 0;
            last = h; sleep(20);
        }
        sleep(300);
    }

    private MotionEvent ev(long down, long t, int a, float x, float y) {
        MotionEvent e = MotionEvent.obtain(down, t, a, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        return e;
    }

    /** Taps (x,y); returns {downNanos, upNanos}. */
    private long[] tap(float x, float y, long holdMs) {
        long down = SystemClock.uptimeMillis();
        long dn = System.nanoTime();
        MotionEvent d = ev(down, down, MotionEvent.ACTION_DOWN, x, y);
        ua.injectInputEvent(d, true); d.recycle();
        if (holdMs > 0) sleep(holdMs);
        long up = SystemClock.uptimeMillis();
        long un = System.nanoTime();
        MotionEvent u = ev(down, up, MotionEvent.ACTION_UP, x, y);
        ua.injectInputEvent(u, true); u.recycle();
        return new long[]{dn, un};
    }

    /** Tap and wait for the field to change. Returns {downNanos, upNanos, firstChangeNanos or 0}. */
    private long[] tapAndWait(float x, float y, long holdMs, long timeoutMs) {
        act.firstChangeNanos = 0; act.armed = true;
        long[] t = tap(x, y, holdMs);
        long until = SystemClock.uptimeMillis() + timeoutMs;
        while (act.firstChangeNanos == 0 && SystemClock.uptimeMillis() < until) sleep(1);
        act.armed = false;
        return new long[]{t[0], t[1], act.firstChangeNanos};
    }

    private Rect imeBounds() {
        Rect r = new Rect();
        try {
            for (AccessibilityWindowInfo w : ua.getWindows()) {
                if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) { w.getBoundsInScreen(r); return r; }
            }
        } catch (Throwable ignored) { /* no accessibility connection: use the IME insets */ }
        // Fallback: insets
        int h = act.imeHeight();
        int[] loc = new int[2];
        final int[] size = new int[2];
        runOnMainSync(() -> { act.root.getRootView().getLocationOnScreen(loc); size[0] = act.root.getRootView().getWidth(); size[1] = act.root.getRootView().getHeight(); });
        r.set(0, loc[1] + size[1] - h, size[0], loc[1] + size[1]);
        return r;
    }

    // ------------------------------------------------------------------ calib

    private void collectNodes(AccessibilityNodeInfo n, JSONArray out, int depth) throws Exception {
        if (n == null || depth > 30) return;
        CharSequence txt = n.getText(), desc = n.getContentDescription();
        Rect b = new Rect(); n.getBoundsInScreen(b);
        if ((txt != null && txt.length() > 0) || (desc != null && desc.length() > 0)) {
            out.put(new JSONObject().put("t", txt == null ? "" : txt.toString()).put("d", desc == null ? "" : desc.toString())
                    .put("x", b.centerX()).put("y", b.centerY()).put("w", b.width()).put("h", b.height()));
        }
        for (int i = 0; i < n.getChildCount(); i++) collectNodes(n.getChild(i), out, depth + 1);
    }

    private JSONObject calib() throws Exception {
        Rect kb = imeBounds();
        JSONObject r = new JSONObject();
        r.put("kb", new JSONArray(Arrays.asList(kb.left, kb.top, kb.right, kb.bottom)));
        Map<Character, float[]> keys = new HashMap<>();
        boolean fromA11y = false;
        int probes = 0;
        {
            // Probe taps: vertical scan at x = 43% (hits a letter in all 3 rows), from 12% to 80% height.
            float x = kb.left + 0.43f * kb.width();
            Map<Float, Character> rowHit = new java.util.TreeMap<>();
            for (float fy = 0.12f; fy <= 0.80f; fy += 0.02f) {
                float y = kb.top + fy * kb.height();
                clearField();
                tapAndWait(x, y, 50, 600); probes++;
                String t = text();
                if (t.length() == 1 && Character.isLetter(t.charAt(0))) {
                    char c = Character.toLowerCase(t.charAt(0));
                    if (c == '\u01b0') c = 'w'; // Vietnamese Telex maps standalone w -> ư
                    rowHit.put(y, c);
                }
            }
            List<Float> rowYs = new ArrayList<>();
            Character prev = null; float start = 0, last = 0;
            for (Map.Entry<Float, Character> e : rowHit.entrySet()) {
                if (prev == null || e.getValue() != prev || e.getKey() - last > 0.05f * kb.height()) {
                    if (prev != null) rowYs.add((start + last) / 2f);
                    prev = e.getValue(); start = e.getKey();
                }
                last = e.getKey();
            }
            if (prev != null) rowYs.add((start + last) / 2f);
            r.put("rowYs", new JSONArray(rowYs));
            for (float y : rowYs) {
                Map<Character, List<Float>> xs = new HashMap<>();
                for (float fx = 0.01f; fx <= 0.99f; fx += 0.0125f) {
                    float px = kb.left + fx * kb.width();
                    clearField();
                    tapAndWait(px, y, 50, 600); probes++;
                    String t = text();
                    if (t.length() == 1 && Character.isLetter(t.charAt(0))) {
                        char c = Character.toLowerCase(t.charAt(0));
                        if (c == '\u01b0') c = 'w'; // Vietnamese Telex maps standalone w -> ư
                        xs.computeIfAbsent(c, k -> new ArrayList<>()).add(px);
                    }
                }
                for (Map.Entry<Character, List<Float>> e : xs.entrySet()) {
                    float s = 0; for (float v : e.getValue()) s += v;
                    if (!keys.containsKey(e.getKey())) keys.put(e.getKey(), new float[]{s / e.getValue().size(), y});
                }
            }
        }
        r.put("source", "probe").put("probes", probes);
        // Key size from q-w-e... spacing and row spacing.
        float kw = Math.abs(keys.get('w')[0] - keys.get('q')[0]);
        float kh = Math.abs(keys.get('a')[1] - keys.get('q')[1]);
        // Space: bottom row center.
        float spaceY = keys.get('z')[1] + kh;
        float spaceX = kb.left + 0.5f * kb.width();
        clearField();
        clearField();
        tapAndWait(kb.left + 0.43f * kb.width(), keys.get('a')[1], 50, 600); // "a"
        tapAndWait(spaceX, spaceY, 50, 600);
        String sp = text();
        r.put("spaceCheck", sp);
        r.put("spaceOk", sp.endsWith(" "));
        JSONObject km = new JSONObject();
        for (Map.Entry<Character, float[]> e : keys.entrySet())
            km.put(String.valueOf(e.getKey()), new JSONArray(Arrays.asList(e.getValue()[0], e.getValue()[1])));
        km.put(" ", new JSONArray(Arrays.asList(spaceX, spaceY)));
        r.put("keys", km).put("kw", kw).put("kh", kh).put("letters", keys.size());
        clearField();
        write("keymap.json", r.toString());
        return r;
    }

    /** Accessibility: how many nodes / letter keys the keyboard exposes to screen readers (TalkBack). */
    private JSONObject a11yPhase() throws Exception {
        AccessibilityServiceInfo info = ua.getServiceInfo();
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        ua.setServiceInfo(info);
        sleep(800);
        JSONArray nodes = new JSONArray();
        for (AccessibilityWindowInfo w : ua.getWindows())
            if (w.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) collectNodes(w.getRoot(), nodes, 0);
        java.util.Set<Character> letters = new java.util.HashSet<>();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject n = nodes.getJSONObject(i);
            String t = n.getString("t").isEmpty() ? n.getString("d") : n.getString("t");
            if (t.length() == 1 && Character.isLetter(t.charAt(0))) letters.add(Character.toLowerCase(t.charAt(0)));
        }
        return new JSONObject().put("nodes", nodes.length()).put("letterKeys", letters.size());
    }

    /**
     * Language switch for keyboards that change language by swiping the space bar (Samsung): swipes
     * from (x,y) by dx px over ~300 ms (optional), then taps (wx,wy) – the "w" key – and reports what
     * it typed ("w" = English, "ư" = Vietnamese Telex, "ㅈ" = Korean).
     */
    private JSONObject swipePhase() throws Exception {
        float x = Float.parseFloat(args.getString("x")), y = Float.parseFloat(args.getString("y"));
        float dx = Float.parseFloat(args.getString("dx", "0"));
        if (args.getString("tx") != null) { // plain tap first (e.g. the 🌐 key)
            tap(Float.parseFloat(args.getString("tx")), Float.parseFloat(args.getString("ty")), 45);
            sleep(800);
        }
        if (dx != 0) {
            long down = SystemClock.uptimeMillis();
            MotionEvent d = ev(down, down, MotionEvent.ACTION_DOWN, x, y); ua.injectInputEvent(d, true); d.recycle();
            for (int i = 1; i <= 15; i++) {
                sleep(20);
                MotionEvent m = ev(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, x + dx * i / 15f, y);
                ua.injectInputEvent(m, true); m.recycle();
            }
            MotionEvent u = ev(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x + dx, y); ua.injectInputEvent(u, true); u.recycle();
            sleep(800);
        }
        clearField();
        tapAndWait(Float.parseFloat(args.getString("wx")), Float.parseFloat(args.getString("wy")), 45, 600);
        String t = text();
        clearField();
        return new JSONObject().put("typed", t);
    }

    /**
     * Which language is the keyboard really typing? Types "w" and "ten " at the calibrated keys:
     * English gives "w" / "ten", Vietnamese Telex "ư" / "tên", Korean 2-beolsik "ㅈ" / Hangul.
     */
    private JSONObject langProbe() throws Exception {
        JSONObject km = new JSONObject(read("keymap.json")).getJSONObject("keys");
        float kw = 1, kh = 1; Random rnd = new Random(1);
        List<Double> a = new ArrayList<>(), b = new ArrayList<>(), c = new ArrayList<>(); int[] m = {0};
        clearField(); typeString(km, "w", 0, kw, kh, rnd, 45, 120, a, b, c, m); sleep(300);
        String w = text().trim();
        clearField(); typeString(km, "ten ", 0, kw, kh, rnd, 45, 120, a, b, c, m); sleep(400);
        String ten = text().trim();
        clearField();
        String lang = "unknown";
        String lw = w.toLowerCase(Locale.ROOT), lt = ten.toLowerCase(Locale.ROOT);
        if (lt.equals("ten") && lw.equals("w")) lang = "en";
        else if (lt.contains("ê") || lw.equals("ư")) lang = "vi";
        else if (lt.codePoints().anyMatch(cp -> (cp >= 0xAC00 && cp <= 0xD7A3) || (cp >= 0x3131 && cp <= 0x318E))) lang = "ko";
        return new JSONObject().put("w", w).put("ten", ten).put("language", lang);
    }

    /** Taps every letter once at its calibrated centre: the keymap is only trusted if all 26 come out right. */
    private JSONObject verifyPhase() throws Exception {
        JSONObject km = new JSONObject(read("keymap.json")).getJSONObject("keys");
        JSONArray bad = new JSONArray();
        for (char c = 'a'; c <= 'z'; c++) {
            clearField();
            float[] k = key(km, c);
            tapAndWait(k[0], k[1], 45, 600);
            String t = text().toLowerCase(Locale.ROOT);
            boolean ok = t.equals(String.valueOf(c)) || (c == 'w' && t.equals("\u01b0"));
            if (!ok) bad.put(c + "->" + t);
        }
        clearField();
        return new JSONObject().put("ok", bad.length() == 0).put("bad", bad);
    }

    // ------------------------------------------------------------------ typing

    static final String[] SENTENCES = {
        "i will be there in ten minutes",
        "can you send me the file when you get home",
        "thanks for the help yesterday it was really useful",
        "what time does the meeting start tomorrow morning",
        "let me know if you need anything else from me",
        "the weather is nice today so we should go outside",
        "i think we should order pizza for dinner tonight",
        "please call me back when you have a moment",
        "my phone battery is almost dead so i will text later",
        "we are going to the beach this weekend with friends",
    };
    static final String[][] TYPOS = {
        {"teh","the"},{"recieve","receive"},{"adn","and"},{"wiht","with"},{"becuase","because"},{"thier","their"},
        {"definately","definitely"},{"seperate","separate"},{"occured","occurred"},{"untill","until"},{"beleive","believe"},
        {"freind","friend"},{"tommorow","tomorrow"},{"wierd","weird"},{"goign","going"},{"knwo","know"},{"waht","what"},
        {"jsut","just"},{"peopel","people"},{"abotu","about"},{"woudl","would"},{"thnaks","thanks"},{"plese","please"},
        {"realy","really"},{"beautful","beautiful"},{"accomodate","accommodate"},{"begining","beginning"},{"calender","calendar"},
        {"enviroment","environment"},{"goverment","government"},{"happend","happened"},{"neccessary","necessary"},
        {"recomend","recommend"},{"succesful","successful"},{"suprise","surprise"},{"truely","truly"},{"writting","writing"},
        {"yuo","you"},{"hwo","how"},{"messgae","message"},{"meetign","meeting"},{"helo","hello"},{"thsi","this"},{"taht","that"},
        {"whne","when"},{"coudl","could"},{"shoudl","should"},{"tge","the"},{"amd","and"},{"yoi","you"},{"hekko","hello"},
        {"wprk","work"},{"hpme","home"},{"gpod","good"},{"nighr","night"},{"mornimg","morning"},{"lunvh","lunch"},{"thabks","thanks"},
    };
    /** Vietnamese Telex: keystrokes → expected text (words with one unambiguous tone position only). */
    static final String[][] VI = {
        {"tooi ddang ddi lamf", "tôi đang đi làm"},
        {"hoom nay trowif ddepj quas", "hôm nay trời đẹp quá"},
        {"banj cos ranhr khoong", "bạn có rảnh không"},
        {"chungs ta ddi awn trwa nhes", "chúng ta đi ăn trưa nhé"},
        {"camr own banj raats nhieeuf", "cảm ơn bạn rất nhiều"},
        {"tooi sex goij laij sau", "tôi sẽ gọi lại sau"},
        {"nguwowif vieetj nam", "người việt nam"},
        {"dduwowcj rooif ddeer mai nhes", "được rồi để mai nhé"},
        {"chieeuf nay minhf hojp lucs ba giowf", "chiều nay mình họp lúc ba giờ"},
        {"anh ddax ddeens nowi chuwa", "anh đã đến nơi chưa"},
    };
    static final String[] PRESERVE = {"quokka","zephyr","fjord","sleuth","bayou","tofu","kayak","gazebo","haiku","sushi",
        "ramen","podcast","blog","selfie","emoji","tweet","vlog","hmm","lol","github"};

    private float[] key(JSONObject km, char c) throws Exception {
        JSONArray a = km.getJSONArray(String.valueOf(c));
        return new float[]{(float) a.getDouble(0), (float) a.getDouble(1)};
    }

    private static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", " ").replaceAll("\\s+", " ").trim();
    }

    private static int wordDistance(String[] a, String[] b) {
        int[][] d = new int[a.length + 1][b.length + 1];
        for (int i = 0; i <= a.length; i++) d[i][0] = i;
        for (int j = 0; j <= b.length; j++) d[0][j] = j;
        for (int i = 1; i <= a.length; i++) for (int j = 1; j <= b.length; j++)
            d[i][j] = Math.min(Math.min(d[i-1][j] + 1, d[i][j-1] + 1), d[i-1][j-1] + (a[i-1].equals(b[j-1]) ? 0 : 1));
        return d[a.length][b.length];
    }

    private static int charDistance(String a, String b) {
        int[] p = new int[b.length() + 1], c = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) p[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            c[0] = i;
            for (int j = 1; j <= b.length(); j++) c[j] = Math.min(Math.min(p[j] + 1, c[j-1] + 1), p[j-1] + (a.charAt(i-1) == b.charAt(j-1) ? 0 : 1));
            int[] t = p; p = c; c = t;
        }
        return p[b.length()];
    }

    /** Types s; returns per-tap latencies (ms, UP→commit) split into letters / spaces. */
    private void typeString(JSONObject km, String s, float sigma, float kw, float kh, Random rnd, long hold, long gap,
                            List<Double> letterLat, List<Double> letterDownLat, List<Double> spaceLat, int[] missed) throws Exception {
        for (char c : s.toCharArray()) {
            float[] k = key(km, c);
            float x = k[0], y = k[1];
            if (sigma > 0 && c != ' ') { x += (float) rnd.nextGaussian() * sigma * kw; y += (float) rnd.nextGaussian() * sigma * kh; }
            String before = missLog.length() < 5 ? text() : null;
            long[] t = tapAndWait(x, y, hold, 800);
            if (t[2] == 0) {
                missed[0]++;
                if (before != null) {
                    missLog.put(new JSONObject().put("ch", String.valueOf(c)).put("x", x).put("y", y).put("before", before));
                    if (missLog.length() == 1) {
                        android.graphics.Bitmap bmp = ua.takeScreenshot();
                        if (bmp != null) try (FileOutputStream f = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), args.getString("tag", "type") + "_miss.png"))) {
                            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, f);
                        }
                    }
                }
            }
            else {
                double up = (t[2] - t[1]) / 1e6, dn = (t[2] - t[0]) / 1e6;
                if (c == ' ') spaceLat.add(up); else { letterLat.add(up); letterDownLat.add(dn); }
            }
            if (gap > 0) sleep(gap);
        }
    }

    private static JSONObject stats(List<Double> v) throws Exception {
        JSONObject o = new JSONObject();
        if (v.isEmpty()) return o.put("n", 0);
        JSONArray raw = new JSONArray();
        for (double x : v) raw.put(Math.round(x * 1000) / 1000.0);
        o.put("samples", raw);
        Double[] a = v.toArray(new Double[0]); Arrays.sort(a);
        double s = 0; for (double x : a) s += x;
        return o.put("n", a.length).put("mean", s / a.length).put("p50", a[a.length / 2])
                .put("p90", a[(int) Math.min(a.length - 1, Math.floor(a.length * 0.9))])
                .put("p99", a[(int) Math.min(a.length - 1, Math.floor(a.length * 0.99))]).put("max", a[a.length - 1]);
    }

    private JSONObject typePhase() throws Exception {
        CountingEditText.CALLS.clear();
        JSONObject cal = new JSONObject(read("keymap.json"));
        JSONObject km = cal.getJSONObject("keys");
        float kw = (float) cal.getDouble("kw"), kh = (float) cal.getDouble("kh");
        String set = args.getString("set", "sentences");
        float sigma = Float.parseFloat(args.getString("sigma", "0"));
        long hold = Long.parseLong(args.getString("hold", "45"));
        long gap = Long.parseLong(args.getString("gap", "90"));
        Random rnd = new Random(Long.parseLong(args.getString("seed", "1234")));
        List<Double> ll = new ArrayList<>(), ld = new ArrayList<>(), sl = new ArrayList<>();
        int[] missed = {0};
        JSONObject r = new JSONObject().put("set", set).put("sigma", sigma).put("hold", hold).put("gap", gap);
        JSONArray items = new JSONArray();
        long t0 = SystemClock.uptimeMillis();
        switch (set) {
            case "sentences": case "burst": {
                int words = 0, wordErr = 0, chars = 0, charErr = 0;
                for (String s : SENTENCES) {
                    clearField();
                    typeString(km, s + " ", sigma, kw, kh, rnd, hold, gap, ll, ld, sl, missed);
                    sleep(400);
                    String got = norm(text());
                    String[] ref = s.split(" "), hyp = got.isEmpty() ? new String[0] : got.split(" ");
                    int we = wordDistance(ref, hyp), ce = charDistance(s, got);
                    words += ref.length; wordErr += we; chars += s.length(); charErr += ce;
                    items.put(new JSONObject().put("ref", s).put("got", got).put("wordErr", we));
                }
                r.put("words", words).put("wordErrors", wordErr).put("wordAccuracy", 1.0 - (double) wordErr / words)
                 .put("chars", chars).put("charErrors", charErr).put("charAccuracy", 1.0 - (double) charErr / chars);
                break;
            }
            case "vi": {
                int words = 0, wordErr = 0, chars = 0, charErr = 0;
                for (String[] p : VI) {
                    clearField();
                    typeString(km, p[0] + " ", sigma, kw, kh, rnd, hold, gap, ll, ld, sl, missed);
                    sleep(400);
                    String got = java.text.Normalizer.normalize(text(), java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                            .replaceAll("[^\\p{L} ]", " ").replaceAll("\\s+", " ").trim();
                    String want = java.text.Normalizer.normalize(p[1], java.text.Normalizer.Form.NFC);
                    String[] ref = want.split(" "), hyp = got.isEmpty() ? new String[0] : got.split(" ");
                    int we = wordDistance(ref, hyp), ce = charDistance(want, got);
                    words += ref.length; wordErr += we; chars += want.length(); charErr += ce;
                    items.put(new JSONObject().put("typed", p[0]).put("ref", want).put("got", got).put("wordErr", we));
                }
                r.put("words", words).put("wordErrors", wordErr).put("wordAccuracy", 1.0 - (double) wordErr / words)
                 .put("chars", chars).put("charErrors", charErr).put("charAccuracy", 1.0 - (double) charErr / chars);
                break;
            }
            case "custom": {
                String s = args.getString("text", "te");
                clearField();
                typeString(km, s, sigma, kw, kh, rnd, hold, gap, ll, ld, sl, missed);
                sleep(600);
                android.graphics.Bitmap bmp = ua.takeScreenshot();
                if (bmp != null) try (FileOutputStream f = new FileOutputStream(new File(getTargetContext().getExternalFilesDir(null), args.getString("tag", "custom") + ".png"))) {
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, f);
                }
                r.put("got", text());
                break;
            }
            case "autocorrect": case "preserve": {
                int ok = 0, unchanged = 0, n = 0;
                List<String[]> list = new ArrayList<>();
                if (set.equals("autocorrect")) for (String[] p : TYPOS) list.add(p);
                else for (String w : PRESERVE) list.add(new String[]{w, w});
                for (String[] p : list) {
                    clearField();
                    typeString(km, p[0] + " ", 0f, kw, kh, rnd, hold, gap, ll, ld, sl, missed);
                    sleep(400);
                    String got = norm(text());
                    boolean good = got.equals(p[1]);
                    if (good) ok++;
                    if (got.equals(p[0])) unchanged++;
                    n++;
                    items.put(new JSONObject().put("typed", p[0]).put("want", p[1]).put("got", got).put("ok", good));
                }
                r.put("n", n).put("correct", ok).put("unchanged", unchanged).put("rate", (double) ok / n);
                break;
            }
            default: throw new IllegalArgumentException("set " + set);
        }
        r.put("durationMs", SystemClock.uptimeMillis() - t0);
        // IME→app InputConnection calls during this phase (reads are blocking round-trips for the IME).
        JSONObject calls = new JSONObject(); int reads = 0, taps = ll.size() + sl.size() + missed[0];
        for (Map.Entry<String, java.util.concurrent.atomic.AtomicInteger> e : CountingEditText.CALLS.entrySet()) {
            calls.put(e.getKey(), e.getValue().get());
            if (e.getKey().startsWith("get")) reads += e.getValue().get();
        }
        r.put("icCalls", calls).put("icReads", reads).put("taps", taps).put("icReadsPerTap", taps == 0 ? 0 : (double) reads / taps);
        r.put("letterUpToCommitMs", stats(ll)).put("letterDownToCommitMs", stats(ld)).put("spaceUpToCommitMs", stats(sl))
         .put("missedTaps", missed[0]).put("missLog", missLog).put("items", items);
        clearField();
        return r;
    }

    // ------------------------------------------------------------------ show latency

    private JSONObject showPhase() throws Exception {
        int n = Integer.parseInt(args.getString("n", "15"));
        List<Double> first = new ArrayList<>(), full = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            runOnMainSync(() -> imm.hideSoftInputFromWindow(act.et.getWindowToken(), 0));
            long until = SystemClock.uptimeMillis() + 3000;
            while (act.imeHeight() > 0 && SystemClock.uptimeMillis() < until) sleep(5);
            sleep(700);
            final long[] t0 = new long[1];
            runOnMainSync(() -> { t0[0] = System.nanoTime(); imm.showSoftInput(act.et, InputMethodManager.SHOW_IMPLICIT); });
            long f = 0, s = 0; int last = -1; long lastChange = 0;
            until = SystemClock.uptimeMillis() + 4000;
            while (SystemClock.uptimeMillis() < until) {
                int h = act.imeHeight(); long now = System.nanoTime();
                if (h > 0 && f == 0) f = now;
                if (h != last) { lastChange = now; last = h; }
                if (h > 0 && now - lastChange > 300_000_000L) { s = lastChange; break; }
                sleep(2);
            }
            if (f > 0) first.add((f - t0[0]) / 1e6);
            if (s > 0) full.add((s - t0[0]) / 1e6);
        }
        return new JSONObject().put("n", n).put("firstInsetMs", stats(first)).put("settledMs", stats(full));
    }
}
