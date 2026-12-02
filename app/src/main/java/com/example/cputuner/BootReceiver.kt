package com.example.cputuner

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.concurrent.thread

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return

        val prefs = context.getSharedPreferences("tuner_prefs", Context.MODE_PRIVATE)
        val autoEnabled = prefs.getBoolean("auto_on_boot", false)
        if (!autoEnabled) return

        val appContext = context.applicationContext
        thread {
            try {
                var booted = false
                for (i in 1..60) {
                    val p = Runtime.getRuntime().exec(arrayOf("sh", "-c", "getprop sys.boot_completed"))
                    val state = p.inputStream.bufferedReader().readText().trim()
                    p.waitFor()
                    if (state == "1") {
                        booted = true
                        break
                    }
                    Thread.sleep(2000)
                }
                if (!booted) return@thread

                for (i in 1..60) {
                    val p = Runtime.getRuntime().exec(
                        arrayOf("sh", "-c", "dumpsys window policy 2>/dev/null | grep -E 'mShowingLockscreen|isKeyguardShowing' | head -n 1")
                    )
                    val lockOut = p.inputStream.bufferedReader().readText()
                    p.waitFor()
                    if (!lockOut.contains("true")) break
                    Thread.sleep(2000)
                }

                Thread.sleep(20000)
                PayloadRunner.runPayload(appContext)
            } catch (_: Exception) {
            }
        }
    }
}
