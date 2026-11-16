package com.aborazan.myapp;

import android.accessibilityservice.AccessibilityService;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.List;

/**
 * Optional accessibility service. Its only job: find the text box the user
 * is typing in (WhatsApp, Chrome, ...) and paste a chosen reply into it.
 */
public class InsertService extends AccessibilityService {
    static InsertService instance;
    private AccessibilityNodeInfo lastEditable;

    @Override
    protected void onServiceConnected() {
        instance = this;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        int t = e.getEventType();
        if (t != AccessibilityEvent.TYPE_VIEW_FOCUSED
                && t != AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) return;
        AccessibilityNodeInfo src = e.getSource();
        if (src != null && src.isEditable() && !ours(src)) lastEditable = src;
    }

    @Override
    public void onInterrupt() {}

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    private boolean ours(AccessibilityNodeInfo n) {
        CharSequence p = n.getPackageName();
        return p != null && p.toString().equals(getPackageName());
    }

    private AccessibilityNodeInfo focusedEditable() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                AccessibilityNodeInfo f = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (f != null && f.isEditable() && !ours(f)) return f;
            }
            List<AccessibilityWindowInfo> ws = getWindows();
            for (AccessibilityWindowInfo w : ws) {
                if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
                AccessibilityNodeInfo r = w.getRoot();
                if (r == null) continue;
                AccessibilityNodeInfo f = r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                if (f != null && f.isEditable() && !ours(f)) return f;
            }
        } catch (Exception ignored) {}
        if (lastEditable != null && lastEditable.refresh() && lastEditable.isEditable()) return lastEditable;
        return null;
    }

    boolean pasteInto(String text) {
        AccessibilityNodeInfo n = focusedEditable();
        if (n == null) return false;
        if (n.performAction(AccessibilityNodeInfo.ACTION_PASTE)) return true;
        CharSequence cur = n.isShowingHintText() ? "" : n.getText();
        String merged = (cur == null ? "" : cur.toString()) + text;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, merged);
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }
}
