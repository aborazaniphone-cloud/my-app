package com.sawti.studio.wa

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/** Watches WhatsApp notifications for incoming voice notes. */
class WaNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        WaInbox.init(applicationContext)
        WaInbox.listenerConnected = true
    }

    override fun onListenerDisconnected() {
        WaInbox.listenerConnected = false
        try {
            requestRebind(android.content.ComponentName(this, WaNotificationListener::class.java))
        } catch (_: Exception) { }
    }

    override fun onDestroy() {
        WaInbox.listenerConnected = false
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val pkg = sbn.packageName
        if (pkg != WaInbox.PKG_BUSINESS && pkg != WaInbox.PKG_WHATSAPP) return
        WaInbox.init(applicationContext)
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val ex = n.extras ?: return

        var text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        var sender = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

        // MessagingStyle: take the newest message.
        val msgs = if (Build.VERSION.SDK_INT >= 33)
            ex.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)
        else @Suppress("DEPRECATION") ex.getParcelableArray(Notification.EXTRA_MESSAGES)
        val last = msgs?.lastOrNull() as? android.os.Bundle
        if (last != null) {
            last.getCharSequence("text")?.toString()?.let { text = it }
            val conv = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            val who = last.getCharSequence("sender")?.toString()
            if (!who.isNullOrBlank()) sender = if (conv.isNullOrBlank()) who else "$conv: $who"
        }

        val jid0 = n.shortcutId?.takeIf { it.contains("@") }
        val chatName = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        if (chatName != null) WaInbox.rememberContact(chatName.substringBefore(" (").trim(), jid0)

        if (!isVoice(text)) return
        // Groups are never answered.
        val isGroup = (Build.VERSION.SDK_INT >= 28 && ex.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) ||
            jid0?.endsWith("@g.us") == true
        if (isGroup) return
        val jid = n.shortcutId?.takeIf { it.contains("@") }
        val reply = n.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
            ?: android.app.Notification.WearableExtender(n).actions.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
        val all = (n.actions?.toList() ?: emptyList()) + android.app.Notification.WearableExtender(n).actions
        val read = all.firstOrNull { a ->
            val t = a.title?.toString()?.lowercase().orEmpty()
            "read" in t || "مقروء" in t || "قراءة" in t
        }
        val secs = Regex("\\((\\d+):(\\d{2})\\)").find(text)?.let { m ->
            m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        }
        WaInbox.onVoiceNotification(pkg, sbn.key, sender.ifBlank { "رسالة صوتية" }, jid, sbn.postTime, reply, read, secs)
        BubbleService.refresh(applicationContext)
    }

    private fun isVoice(text: String): Boolean {
        val t = text.lowercase()
        return "🎤" in text || "رسالة صوتية" in text || "مقطع صوتي" in text || "voice message" in t || "ptt" in t
    }
}
