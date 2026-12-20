package com.jboard.imebench;

import android.content.Context;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.widget.EditText;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** EditText whose InputConnection counts every call the keyboard makes (IME↔app IPC "chattiness"). */
public class CountingEditText extends EditText {
    public static final Map<String, AtomicInteger> CALLS = new ConcurrentHashMap<>();
    static void hit(String m) { CALLS.computeIfAbsent(m, k -> new AtomicInteger()).incrementAndGet(); }

    public CountingEditText(Context c) { super(c); }

    @Override public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        InputConnection base = super.onCreateInputConnection(outAttrs);
        if (base == null) return null;
        return new InputConnectionWrapper(base, true) {
            @Override public CharSequence getTextBeforeCursor(int n, int f) { hit("getTextBeforeCursor"); return super.getTextBeforeCursor(n, f); }
            @Override public CharSequence getTextAfterCursor(int n, int f) { hit("getTextAfterCursor"); return super.getTextAfterCursor(n, f); }
            @Override public CharSequence getSelectedText(int f) { hit("getSelectedText"); return super.getSelectedText(f); }
            @Override public ExtractedText getExtractedText(ExtractedTextRequest r, int f) { hit("getExtractedText"); return super.getExtractedText(r, f); }
            @Override public int getCursorCapsMode(int m) { hit("getCursorCapsMode"); return super.getCursorCapsMode(m); }
            @Override public android.view.inputmethod.SurroundingText getSurroundingText(int b, int a, int f) { hit("getSurroundingText"); return super.getSurroundingText(b, a, f); }
            @Override public boolean commitText(CharSequence t, int p) { hit("commitText"); return super.commitText(t, p); }
            @Override public boolean setComposingText(CharSequence t, int p) { hit("setComposingText"); return super.setComposingText(t, p); }
            @Override public boolean finishComposingText() { hit("finishComposingText"); return super.finishComposingText(); }
            @Override public boolean deleteSurroundingText(int b, int a) { hit("deleteSurroundingText"); return super.deleteSurroundingText(b, a); }
            @Override public boolean setComposingRegion(int s, int e) { hit("setComposingRegion"); return super.setComposingRegion(s, e); }
            @Override public boolean setSelection(int s, int e) { hit("setSelection"); return super.setSelection(s, e); }
            @Override public boolean beginBatchEdit() { hit("beginBatchEdit"); return super.beginBatchEdit(); }
            @Override public boolean endBatchEdit() { hit("endBatchEdit"); return super.endBatchEdit(); }
            @Override public boolean sendKeyEvent(android.view.KeyEvent e) { hit("sendKeyEvent"); return super.sendKeyEvent(e); }
            @Override public boolean requestCursorUpdates(int m) { hit("requestCursorUpdates"); return super.requestCursorUpdates(m); }
        };
    }
}
