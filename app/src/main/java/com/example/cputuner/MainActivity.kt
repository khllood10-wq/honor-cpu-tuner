package com.example.cputuner

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private val prefsName = "tuner_prefs"
    private val keyAutoBoot = "auto_on_boot"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val tvDeviceInfo = findViewById<TextView>(R.id.tvDeviceInfo)
        val tvLiveFreq = findViewById<TextView>(R.id.tvLiveFreq)
        val switchAutoBoot = findViewById<MaterialSwitch>(R.id.switchAutoBoot)
        val btnApply = findViewById<Button>(R.id.btnApply)
        val btnStop = findViewById<Button>(R.id.btnStop)
        val tvStatus = findViewById<TextView>(R.id.tvStatus)

        tvDeviceInfo.text = "الجهاز: ${Build.BRAND} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}"
        switchAutoBoot.isChecked = prefs.getBoolean(keyAutoBoot, false)

        switchAutoBoot.setOnCheckedChangeListener { _, isChecked ->
            prefs.edit().putBoolean(keyAutoBoot, isChecked).apply()
            tvStatus.text = if (isChecked) {
                "الحالة: تم تفعيل التشغيل التلقائي مع الإقلاع"
            } else {
                "الحالة: تم إيقاف التشغيل التلقائي مع الإقلاع"
            }
        }

        btnApply.setOnClickListener {
            tvStatus.text = "الحالة: جاري تطبيق البايلود..."
            thread {
                val (_, msg) = PayloadRunner.runPayload(this)
                val freqInfo = PayloadRunner.readCurrentFreqSummary()
                runOnUiThread {
                    tvStatus.text = "الحالة: $msg"
                    tvLiveFreq.text = freqInfo
                }
            }
        }

        btnStop.setOnClickListener {
            tvStatus.text = "الحالة: جاري الإيقاف والاستعادة..."
            thread {
                val (_, msg) = PayloadRunner.stopAndRestore()
                val freqInfo = PayloadRunner.readCurrentFreqSummary()
                runOnUiThread {
                    tvStatus.text = "الحالة: $msg"
                    tvLiveFreq.text = freqInfo
                }
            }
        }

        thread {
            val freqInfo = PayloadRunner.readCurrentFreqSummary()
            runOnUiThread { tvLiveFreq.text = freqInfo }
        }
    }
}
