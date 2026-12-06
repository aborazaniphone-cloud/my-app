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

    private var lastScan = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg0 = event?.packageName?.toString()
        if (pkg0 == WaInbox.PKG_BUSINESS || pkg0 == WaInbox.PKG_WHATSAPP) {
            lastWaEventAt = System.currentTimeMillis()
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
                val vid = event.source?.viewIdResourceName.orEmpty()
                if ("voice" in vid || "mic" in vid || "ptt" in vid) recordingAt = System.currentTimeMillis()
            }
            val now = System.currentTimeMillis()
            if (now - lastScan > 700) {
                lastScan = now
                trackChat(pkg0)
            }
        }
        if (playArmedUntil > System.currentTimeMillis() && (pkg0 == WaInbox.PKG_BUSINESS || pkg0 == WaInbox.PKG_WHATSAPP) && !playing) {
            tryPlay(pkg0!!)
            return
        }
        if (System.currentTimeMillis() > armedUntil) return
        val pkg = event?.packageName?.toString() ?: return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            event_window_title = event.className?.toString()?.substringAfterLast('.')
        }
        if (pkg != WaInbox.PKG_BUSINESS && pkg != WaInbox.PKG_WHATSAPP) return
        tryClick(pkg)
    }

    /**
     * After the reply is sent WhatsApp is inside the customer's chat: tap Play on their voice notes
     * there (no reopening by number), then go back. Without a play request, just go back.
     */
    private fun afterSend(pkg: String) {
        if (playPending == null) {
            handler.postDelayed({ performGlobalAction(GLOBAL_ACTION_BACK) }, 1200)
            return
        }
        playArmedUntil = System.currentTimeMillis() + 7000
        handler.postDelayed({ if (!playing && System.currentTimeMillis() < playArmedUntil) tryPlay(pkg) }, 1500)
        handler.postDelayed({
            val p = playPending
            if (p != null && !p.isCompleted && !playing) {
                playArmedUntil = 0L
                playPending = null
                p.complete(0)
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        }, 7000)
    }

    // ---------------- "listened" marking ----------------

    @Volatile private var playing = false

    private fun isOutgoing(node: AccessibilityNodeInfo, pkg: String): Boolean {
        var row: AccessibilityNodeInfo? = node
        repeat(6) {
            row = row?.parent ?: return false
            val r = row ?: return false
            if (r.findAccessibilityNodeInfosByViewId("$pkg:id/status").isNotEmpty()) return true
        }
        return false
    }

    private fun tryPlay(pkg: String) {
        val root = rootInActiveWindow ?: return
        if (root.findAccessibilityNodeInfosByViewId("$pkg:id/conversation_contact_name").isEmpty()) return
        val buttons = PLAY_LABELS.flatMap { root.findAccessibilityNodeInfosByText(it) }
            .filter { n ->
                val t = (n.contentDescription ?: n.text)?.toString()?.trim()?.lowercase().orEmpty()
                n.isVisibleToUser && PLAY_LABELS.any { it.lowercase() == t } && !isOutgoing(n, pkg)
            }
            .distinctBy { n -> android.graphics.Rect().also { n.getBoundsInScreen(it) }.toShortString() }
            .sortedByDescending { n -> android.graphics.Rect().also { n.getBoundsInScreen(it) }.top }
            .take(3)
        if (buttons.isEmpty()) return
        playing = true
        var delayMs = 0L
        buttons.forEach { b ->
            handler.postDelayed({
                clickUp(b)
                handler.postDelayed({ pauseAny(pkg) }, 700)
            }, delayMs)
            delayMs += 1300
        }
        handler.postDelayed({
            playArmedUntil = 0L
            playing = false
            performGlobalAction(GLOBAL_ACTION_BACK)
            val d = playPending; playPending = null
            d?.complete(buttons.size)
        }, delayMs + 300)
    }

    private fun clickUp(n: AccessibilityNodeInfo) {
        var t: AccessibilityNodeInfo? = n
        var hops = 0
        while (t != null && !t.isClickable && hops < 4) { t = t.parent; hops++ }
        t?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun pauseAny(pkg: String) {
        val root = rootInActiveWindow ?: return
        PAUSE_LABELS.flatMap { root.findAccessibilityNodeInfosByText(it) }
            .firstOrNull { n -> PAUSE_LABELS.any { it.lowercase() == (n.contentDescription ?: n.text)?.toString()?.trim()?.lowercase() } }
            ?.let { clickUp(it) }
    }

    /** Remembers which conversation is open and whether the user is recording a voice note. */
    private fun trackChat(pkg: String) {
        val root = rootInActiveWindow ?: return
        val title = root.findAccessibilityNodeInfosByViewId("$pkg:id/conversation_contact_name").firstOrNull()?.text?.toString()
        if (!title.isNullOrBlank()) { currentChat = title; currentChatAt = System.currentTimeMillis(); currentPkg = pkg }
        else if (root.findAccessibilityNodeInfosByViewId("$pkg:id/entry").isEmpty()) currentChat = null
        for (t in listOf("للإلغاء", "slide to cancel", "Slide to cancel", "اسحب للإلغاء")) {
            if (root.findAccessibilityNodeInfosByText(t).isNotEmpty()) { recordingAt = System.currentTimeMillis(); break }
        }
    }

    private fun tryClick(pkg: String) {
        val root = rootInActiveWindow ?: return
        lastSeen = (root.className?.toString()?.substringAfterLast('.') ?: "?") + " / " +
            (event_window_title ?: "")
        val node = findSend(root, pkg) ?: return
        var target: AccessibilityNodeInfo? = node
        var hops = 0
        while (target != null && !target.isClickable && hops < 4) { target = target.parent; hops++ }
        val label = (node.text ?: node.contentDescription)?.toString()?.trim()?.lowercase().orEmpty()
        val isConfirm = label in setOf("ok", "موافق", "حسناً", "حسنًا", "حسنا", "مشاركة", "share")
        if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            if (isConfirm) {
                // A "Share with …?" dialog: keep armed for the send screen that follows.
                armedUntil = System.currentTimeMillis() + 2500
                lastConfirmAt = System.currentTimeMillis()
                handler.postDelayed({ if (System.currentTimeMillis() < armedUntil) tryClick(pkg) }, 1000)
                // WhatsApp usually sends right after OK; if no send screen appears, count it as sent.
                handler.postDelayed({
                    val d = pending
                    if (d != null && !d.isCompleted) {
                        armedUntil = 0L
                        pending = null
                        d.complete(true)
                        afterSend(pkg)
                    }
                }, 2600)
                return
            }
            armedUntil = 0L
            val d = pending
            pending = null
            d?.complete(true)
            afterSend(pkg)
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
        private val SEND_LABELS = listOf(
            "إرسال", "ارسال", "أرسل", "Send", "SEND",
            "OK", "Ok", "موافق", "حسناً", "حسنًا", "حسنا", "مشاركة", "Share", "SHARE",
        )

        @Volatile var instance: WaAutoSendService? = null
        /** Last WhatsApp screen seen while armed (for the diagnostics log). */
        @Volatile var lastSeen: String = "لم تظهر شاشة واتساب"
        private val PLAY_LABELS = listOf("Play", "تشغيل", "Play voice message", "تشغيل الرسالة الصوتية", "Play audio", "تشغيل الصوت")
        private val PAUSE_LABELS = listOf("Pause", "إيقاف مؤقت", "إيقاف")
        @Volatile private var playArmedUntil = 0L
        @Volatile private var playPending: CompletableDeferred<Int>? = null

        /** Arms one "tap Play on the customer's voice notes" pass; completes with how many were played. */
        fun armPlay(ms: Long = 9000): CompletableDeferred<Int> {
            val d = CompletableDeferred<Int>()
            playPending?.complete(0)
            playPending = d
            playArmedUntil = System.currentTimeMillis() + ms
            return d
        }

        @Volatile var lastWaEventAt = 0L
        @Volatile var currentChat: String? = null
        @Volatile var currentChatAt = 0L
        @Volatile var currentPkg: String? = null
        @Volatile var recordingAt = 0L
        @Volatile private var lastConfirmAt = 0L

        /** Name of the WhatsApp conversation that is open right now, if any. */
        fun openChat(): String? =
            if (System.currentTimeMillis() - lastWaEventAt < 20_000) currentChat else null
        @Volatile private var armedUntil = 0L
        @Volatile private var pending: CompletableDeferred<Boolean>? = null

        fun isEnabled(ctx: Context): Boolean {
            val cn = ComponentName(ctx, WaAutoSendService::class.java).flattenToString()
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return list.split(':').any { it.equals(cn, ignoreCase = true) }
        }

        /** Arms the auto-tap for [ms]; the returned deferred completes true once Send was tapped. */
        fun arm(ms: Long = 12_000, playAfter: Boolean = false): CompletableDeferred<Boolean> {
            val d = CompletableDeferred<Boolean>()
            pending?.complete(false)
            pending = d
            playPending?.complete(0)
            playPending = if (playAfter) CompletableDeferred() else null
            playArmedUntil = 0L
            armedUntil = System.currentTimeMillis() + ms
            return d
        }

        /** Result of the play pass that follows a send armed with playAfter (number of voice notes played). */
        fun playResult(): CompletableDeferred<Int>? = playPending

        fun disarm() {
            playArmedUntil = 0L
            playPending?.complete(0)
            playPending = null
            armedUntil = 0L
            pending?.complete(false)
            pending = null
        }
    }
}
