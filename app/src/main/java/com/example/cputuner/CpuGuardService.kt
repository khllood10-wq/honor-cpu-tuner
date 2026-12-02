package com.example.cputuner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

class CpuGuardService : Service() {

    companion object {
        const val CHANNEL_ID = "cpu_tuner_live_channel"
        const val NOTIFICATION_ID = 1090
        const val EXTRA_MIN_P0 = "extra_min_p0"
        const val EXTRA_MAX_P0 = "extra_max_p0"
        const val ACTION_STOP_SERVICE = "action_stop_cpu_guard_service"
        private const val CHECK_INTERVAL_MS = 20000L

        fun startGuard(
            context: Context,
            minP0: Int = PayloadRunner.MIN_P0,
            maxP0: Int = PayloadRunner.MAX_P0
        ) {
            try {
                val intent = Intent(context, CpuGuardService::class.java).apply {
                    putExtra(EXTRA_MIN_P0, minP0)
                    putExtra(EXTRA_MAX_P0, maxP0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Throwable) {
            }
        }

        fun stopGuard(context: Context) {
            try {
                val intent = Intent(context, CpuGuardService::class.java).apply {
                    action = ACTION_STOP_SERVICE
                }
                context.startService(intent)
            } catch (_: Throwable) {
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var targetMin = PayloadRunner.MIN_P0
    private var targetMax = PayloadRunner.MAX_P0
    private var fixCount = 0
    private var lastEvent = "تم التفعيل وتثبيت policy0 على 1900000 (فحص كل 20ث)"

    private val monitorRunnable = object : Runnable {
        override fun run() {
            Thread {
                try {
                    val check = PayloadRunner.enforcePolicy0OnceAndRead(targetMin, targetMax)
                    if (check.fixedNow) {
                        fixCount += 1
                        lastEvent = "تم منع الهبوط الى 300 واعادته الى $targetMax (مرة #$fixCount)"
                    } else if (check.minFreq != null && check.minFreq < targetMin) {
                        lastEvent = "رصد هبوط (${check.minFreq}) وجاري التثبيت"
                    } else {
                        lastEvent = "مستقر على $targetMax | 2400 حر التغير"
                    }

                    val summaryLine =
                        "policy0: min=${check.minFreq ?: "-"} max=${check.maxFreq ?: "-"} | low_power=${check.lowPower}"
                    val detailLine = "$lastEvent | تصحيحات: $fixCount"

                    handler.post {
                        updateNotification(summaryLine, detailLine)
                    }
                } catch (_: Throwable) {
                }
            }.start()

            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            createNotificationChannel()
            startForegroundSafely(
                line1 = "جاري بدء المراقبة وتثبيت policy0 (كل 20 ثانية)...",
                line2 = lastEvent
            )
        } catch (_: Throwable) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            createNotificationChannel()
            startForegroundSafely(
                line1 = "مراقبة policy0 نشطة (كل 20 ثانية)...",
                line2 = lastEvent
            )

            if (intent?.action == ACTION_STOP_SERVICE) {
                handler.removeCallbacks(monitorRunnable)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
                return START_NOT_STICKY
            }

            targetMin = intent?.getIntExtra(EXTRA_MIN_P0, PayloadRunner.MIN_P0) ?: PayloadRunner.MIN_P0
            targetMax = intent?.getIntExtra(EXTRA_MAX_P0, PayloadRunner.MAX_P0) ?: PayloadRunner.MAX_P0

            handler.removeCallbacks(monitorRunnable)
            handler.postDelayed(monitorRunnable, 1500L)
        } catch (_: Throwable) {
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(monitorRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundSafely(line1: String, line2: String) {
        try {
            val notif = buildNotification(
                title = "مراقب المعالج نشط (CPU Tuner)",
                line1 = line1,
                line2 = line2
            )
            startForeground(NOTIFICATION_ID, notif)
        } catch (_: Throwable) {
        }
    }

    private fun createNotificationChannel() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "حالة تثبيت المعالج والطاقة",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "يعرض التحديث المباشر لحالة policy0 وتوفير الطاقة"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        } catch (_: Throwable) {
        }
    }

    private fun buildNotification(title: String, line1: String, line2: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_manage)
            .setContentTitle(title)
            .setContentText(line1)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$line1\n$line2")
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun updateNotification(line1: String, line2: String) {
        try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.notify(
                NOTIFICATION_ID,
                buildNotification(
                    title = "مراقب المعالج نشط (CPU Tuner)",
                    line1 = line1,
                    line2 = line2
                )
            )
        } catch (_: Throwable) {
        }
    }
}
 
