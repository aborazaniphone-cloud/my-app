package com.sawti.studio.wa

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.sawti.studio.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Foreground service that draws the floating bubble over other apps. */
class BubbleService : Service() {

    private var wm: WindowManager? = null
    private var bubble: View? = null
    private var badge: TextView? = null
    private var ring: GradientDrawable? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        WaInbox.init(applicationContext)
        startAsForeground()
        if (Settings.canDrawOverlays(this)) addBubble()
        scope.launch {
            WaInbox.items.collect { updateBadge() }
        }
        scope.launch {
            while (true) {
                try { WaInbox.pollFolder() } catch (_: Exception) { }
                try { WaInbox.ensureListener() } catch (_: Exception) { }
                // Some phones never send "unlocked"; check ourselves and send what was waiting.
                try { if (WaInbox.hasQueued() && WaInbox.screenUsable()) WaInbox.flushQueued() } catch (_: Exception) { }
                kotlinx.coroutines.delay(3000)
            }
        }
        val f = android.content.IntentFilter(Intent.ACTION_USER_PRESENT)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(unlockReceiver, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(unlockReceiver, f)
    }

    private val unlockReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            WaInbox.flushQueued()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        updateBadge()
        return START_STICKY
    }

    override fun onDestroy() {
        try { unregisterReceiver(unlockReceiver) } catch (_: Exception) { }
        scope.cancel()
        bubble?.let { try { wm?.removeView(it) } catch (_: Exception) { } }
        bubble = null
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "فقاعة واتساب", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 1, Intent(this, BubbleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, BubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("صوتي يراقب فويسات واتساب")
            .setContentText("اضغط لفتح الردود")
            .setContentIntent(open)
            .addAction(0, "إيقاف", stop)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(
            this, NOTIF_ID, n,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val d = resources.displayMetrics.density
        val size = (62 * d).toInt()

        val root = FrameLayout(this)
        val circle = ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_foreground)
            scaleType = ImageView.ScaleType.CENTER_CROP
            val g = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#2A2366"), Color.parseColor("#17134A")),
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke((2.5f * d).toInt(), Color.parseColor("#FFCF3F"))
            }
            ring = g
            background = g
            elevation = 8 * d
        }
        root.addView(circle, FrameLayout.LayoutParams(size, size))
        val b = TextView(this).apply {
            setTextColor(Color.parseColor("#1A1530"))
            textSize = 11f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#FFCF3F")) }
            visibility = View.GONE
            elevation = 10 * d
        }
        badge = b
        root.addView(b, FrameLayout.LayoutParams((22 * d).toInt(), (22 * d).toInt(), Gravity.TOP or Gravity.END))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - size - (8 * d).toInt()
            y = (resources.displayMetrics.heightPixels * 0.35f).toInt()
        }

        var startX = 0; var startY = 0; var touchX = 0f; var touchY = 0f; var moved = false
        root.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x; startY = lp.y; touchX = e.rawX; touchY = e.rawY; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - touchX; val dy = e.rawY - touchY
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                    try { w.updateViewLayout(v, lp) } catch (_: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) openPanel() else {
                        // snap to nearest edge
                        val screenW = resources.displayMetrics.widthPixels
                        lp.x = if (lp.x + size / 2 < screenW / 2) (4 * d).toInt() else screenW - size - (4 * d).toInt()
                        try { w.updateViewLayout(v, lp) } catch (_: Exception) { }
                    }
                    true
                }
                else -> false
            }
        }
        bubble = root
        try { w.addView(root, lp) } catch (_: Exception) { bubble = null }
        updateBadge()
    }

    private fun openPanel() {
        startActivity(Intent(this, BubbleActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    private fun updateBadge() {
        val items = WaInbox.items.value.filter { !it.sent && it.status != "ignored" }
        val ready = items.count { it.status == "ready" }
        val working = items.any { it.status in setOf("waiting_file", "transcribing", "thinking", "speaking") }
        badge?.let {
            val n = items.size
            it.text = if (n > 9) "9+" else n.toString()
            it.visibility = if (n > 0) View.VISIBLE else View.GONE
        }
        ring?.setStroke(
            (2.5f * resources.displayMetrics.density).toInt(),
            Color.parseColor(if (ready > 0) "#4ADE9A" else if (working) "#8B7BFF" else "#FFCF3F"),
        )
    }

    companion object {
        private const val CHANNEL = "sawti_bubble"
        private const val NOTIF_ID = 4242
        const val ACTION_STOP = "com.sawti.studio.BUBBLE_STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, BubbleService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BubbleService::class.java))
        }

        /** Nudge a running bubble to refresh (no-op if it is not running). */
        fun refresh(ctx: Context) {
            if (WaInbox.enabled && Settings.canDrawOverlays(ctx)) {
                try { start(ctx) } catch (_: Exception) { }
            }
        }
    }
}
