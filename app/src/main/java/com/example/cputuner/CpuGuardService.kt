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
            val intent = Intent(context, CpuGuardService::class.java).apply {
                putExtra(EXTRA_MIN_P0, minP0)
                putExtra(EXTRA_MAX_P0, maxP0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stopGuard(context: Context) {
            val intent = Intent(context, CpuGuardService::class.java).apply {
                action = ACTION_STOP_SERVICE
            }
            context.startService(intent)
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
                val check = PayloadRunner.enforcePolicy0OnceAndRead(targetMin, targetMax)
                if (check.fixedNow) {
                    fixCount += 1
                    lastEvent = "تم منع النزول لـ 300 وإرجاعه لـ $targetMax (مرة #$fixCount)"
                } else if (check.minFreq != null && check.minFreq < targetMin) {
                    lastEvent = "رُصد هبوط (${check.minFreq}) وجارٍ التثبيت"
                } else {
                    lastEvent = "مستقر على $targetMax | 2400 حر التغير"
                }

                val summaryLine =
                    "policy0: min=${check.minFreq ?: "-"} max=${check.maxFreq ?: "-"} \vert{} low_power=${check.lowPower}"
                val detailLine = "$lastEvent \vert{} تصحيحات: $fixCount"

                handler.post {
                    updateNotification(summaryLine, detailLine)
                }
            }.start()

            handler.postDelayed(this, CHECK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification(
                title = "مراقب المعالج نشط (CPU Tuner)",
                line1 = "جاري بدء المراقبة وتثبيت policy0 (كل 20 ثانية)...",
                line2 = lastEvent
            )
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_SERVICE) {
            handler.removeCallbacks(monitorRunnable)
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        targetMin = intent?.getIntExtra(EXTRA_MIN_P0, PayloadRunner.MIN_P0) ?: PayloadRunner.MIN_P0
        targetMax = intent?.getIntExtra(EXTRA_MAX_P0, PayloadRunner.MAX_P0) ?: PayloadRunner.MAX_P0

        handler.removeCallbacks(monitorRunnable)
        handler.post(monitorRunnable)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(monitorRunnable)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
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
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(
            NOTIFICATION_ID,
            buildNotification(
                title = "مراقب المعالج نشط (CPU Tuner)",
                line1 = line1,
                line2 = line2
            )
        )
    }
}
