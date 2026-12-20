package com.jboard.imebench;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;

/** One plain text field; records when its text changes (System.nanoTime, same clock as Bench). */
public class BenchActivity extends Activity {
    public CountingEditText et;
    public FrameLayout root;
    public volatile int changes = 0;
    public volatile boolean armed = false;
    public volatile long firstChangeNanos = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // Benchmarks run unattended: wake the screen, show over the lock screen, keep it on while open.
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        et = new CountingEditText(this);
        et.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        et.setGravity(Gravity.TOP | Gravity.START);
        et.setMinLines(3);
        et.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int c, int d) {}
            public void afterTextChanged(Editable s) {
                long now = System.nanoTime();
                if (armed && firstChangeNanos == 0) firstChangeNanos = now;
                changes++;
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        lp.topMargin = 120;
        root.addView(et, lp);
        setContentView(root);
        et.requestFocus();
    }

    public int imeHeight() {
        WindowInsets w = root.getRootWindowInsets();
        return w == null ? 0 : w.getInsets(WindowInsets.Type.ime()).bottom;
    }
}
