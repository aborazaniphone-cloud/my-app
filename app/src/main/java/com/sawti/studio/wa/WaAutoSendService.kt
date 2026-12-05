package com.sawti.studio.wa

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.CompletableDeferred

/**
 * Taps WhatsApp's Send button right after Sawti opens the chat with the reply attached.
 * It only acts while "armed" (a few seconds after an auto-send starts) and only inside WhatsApp.
 */
class WaAutoSendService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onInterrupt() {}

    private var event_window_title: String? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (System.currentTimeMillis() > armedUntil) return
        val pkg = event?.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event_window_title = event.className?.toString()?.substringAfterLast('.')
        }
        if (pkg != WaInbox.PKG_BUSINESS && pkg != WaInbox.PKG_WHATSAPP) return
        tryClick(pkg)
    }

    private fun tryClick(pkg: String) {
        val root = rootInActiveWindow ?: return
        lastSeen = (root.className?.toString()?.substringAfterLast('.') ?: "?") + " / " +
            (event_window_title ?: "")
        val node = findSend(root, pkg) ?: return
        var target: AccessibilityNodeInfo? = node
        var hops = 0
        while (target != null && !target.isClickable && hops < 4) { target = target.parent; hops++ }
        if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            armedUntil = 0L
            val d = pending
            pending = null
            // Leave WhatsApp and go back to what the user was doing.
            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 1200)
            handler.postDelayed({ d?.complete(true) }, 1300)
        }
    }

    private fun findSend(root: AccessibilityNodeInfo, pkg: String): AccessibilityNodeInfo? {
        for (id in listOf("send", "send_btn", "send_button")) {
            val hit = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id").firstOrNull { it.isVisibleToUser && it.isEnabled }
            if (hit != null) return hit
        }
        for (id in listOf("$pkg:id/positive_button", "android:id/button1")) {
            val hit = root.findAccessibilityNodeInfosByViewId(id).firstOrNull { it.isVisibleToUser && isSendLabel(it) }
            if (hit != null) return hit
        }
        for (label in SEND_LABELS) {
            val hit = root.findAccessibilityNodeInfosByText(label).firstOrNull { it.isVisibleToUser && it.isEnabled && isSendLabel(it) }
            if (hit != null) return hit
        }
        return null
    }

    private fun isSendLabel(n: AccessibilityNodeInfo): Boolean {
        val t = (n.text ?: n.contentDescription)?.toString()?.trim()?.lowercase() ?: return false
        return t in SEND_LABELS.map { it.lowercase() }
    }

    companion object {
        private val SEND_LABELS = listOf("إرسال", "ارسال", "أرسل", "Send", "SEND")

        @Volatile var instance: WaAutoSendService? = null
        /** Last WhatsApp screen seen while armed (for the diagnostics log). */
        @Volatile var lastSeen: String = "لم تظهر شاشة واتساب"
        @Volatile private var armedUntil = 0L
        @Volatile private var pending: CompletableDeferred<Boolean>? = null

        fun isEnabled(ctx: Context): Boolean {
            val cn = ComponentName(ctx, WaAutoSendService::class.java).flattenToString()
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.equals(cn, ignoreCase = true) }
        }

        /** Arms the auto-tap for [ms]; the returned deferred completes true once Send was tapped. */
        fun arm(ms: Long = 12_000): CompletableDeferred<Boolean> {
            val d = CompletableDeferred<Boolean>()
            pending?.complete(false)
            pending = d
            armedUntil = System.currentTimeMillis() + ms
            return d
        }

        fun disarm() {
            armedUntil = 0L
            pending?.complete(false)
            pending = null
        }
    }
}
