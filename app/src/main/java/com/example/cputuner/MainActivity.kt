package com.example.cputuner

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : Activity() {

    private val prefsName = "cpu_tuner_prefs"
    private val keyAutoBoot = "auto_on_boot"

    private lateinit var tvStatusHeader: TextView
    private lateinit var tvLiveSummary: TextView
    private lateinit var tvActionState: TextView
    private lateinit var switchAutoBoot: Switch
    private lateinit var btnApply: Button
    private lateinit var btnRestore: Button

    private val uiHandler = Handler(Looper.getMainLooper())
    private var isBusy = false

    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!isBusy) {
                refreshStatusAsync()
            }
            uiHandler.postDelayed(this, 4000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        try {
            requestNotificationPermissionIfNeeded()
            buildUi()
            bindEvents()
            refreshStatusAsync()
        } catch (e: Throwable) {
            setContentView(TextView(this).apply {
                text = "خطأ أثناء تشغيل الواجهة: ${e.message ?: e.javaClass.simpleName}"
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.BLACK)
                setPadding(36, 36, 36, 36)
            })
        }
    }

    override fun onResume() {
        super.onResume()
        uiHandler.removeCallbacks(refreshRunnable)
        uiHandler.postDelayed(refreshRunnable, 1500L)
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(refreshRunnable)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    1001
                )
            }
        }
    }

    private fun buildUi() {
        val prefs = getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val autoBootEnabled = prefs.getBoolean(keyAutoBoot, false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121218"))
            setPadding(40, 56, 40, 48)
        }

        tvStatusHeader = TextView(this).apply {
            text = "الجهاز: ${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}"
            textSize = 14f
            setTextColor(Color.parseColor("#D8C8F0"))
            gravity = Gravity.END
        }

        tvLiveSummary = TextView(this).apply {
            text = "جاري قراءة الحالة..."
            textSize = 14f
            setTextColor(Color.parseColor("#EFEAF7"))
            setBackgroundColor(Color.parseColor("#1D1B26"))
            setPadding(28, 24, 28, 24)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 28
                bottomMargin = 32
            }
            layoutParams = lp
        }

        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 32
            }
            layoutParams = lp
        }

        val tvSwitchLabel = TextView(this).apply {
            text = "تفعيل تلقائي مع الإقلاع (Auto on Boot)"
            textSize = 16f
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        }

        switchAutoBoot = Switch(this).apply {
            isChecked = autoBootEnabled
        }

        switchRow.addView(switchAutoBoot)
        switchRow.addView(tvSwitchLabel)

        btnApply = Button(this).apply {
            text = "تطبيق البايلود الآن"
            textSize = 16f
            setTextColor(Color.parseColor("#1A0F2E"))
            setBackgroundColor(Color.parseColor("#D0BCFF"))
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                130
            ).apply {
                bottomMargin = 24
            }
            layoutParams = lp
        }

        btnRestore = Button(this).apply {
            text = "إيقاف / استعادة الوضع الطبيعي"
            textSize = 16f
            setTextColor(Color.parseColor("#1A0F2E"))
            setBackgroundColor(Color.parseColor("#E8DEF8"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                130
            )
        }

        tvActionState = TextView(this).apply {
            text = "الحالة: جاهز"
            textSize = 14f
            setTextColor(Color.parseColor("#B8B2C6"))
            gravity = Gravity.END
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = 24
            }
            layoutParams = lp
        }

        root.addView(tvStatusHeader)
        root.addView(tvLiveSummary)
        root.addView(switchRow)
        root.addView(btnApply)
        root.addView(btnRestore)
        root.addView(tvActionState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#121218"))
            addView(root)
        }
        setContentView(scroll)
    }

    private fun bindEvents() {
        switchAutoBoot.setOnCheckedChangeListener { _, isChecked ->
            getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(keyAutoBoot, isChecked)
                .apply()
            tvActionState.text = if (isChecked) {
                "الحالة: تم تفعيل التشغيل التلقائي عند الإقلاع"
            } else {
                "الحالة: تم إيقاف التشغيل التلقائي عند الإقلاع"
            }
        }

        btnApply.setOnClickListener {
            if (isBusy) return@setOnClickListener
            isBusy = true
            tvActionState.text = "الحالة: جاري تطبيق البايلود..."

            Thread {
                val msg = try {
                    val res = PayloadRunner.runPayload(
                        context = applicationContext,
                        p0_min = PayloadRunner.MIN_P0,
                        p0_max = PayloadRunner.MAX_P0
                    )
                    if (res.success) {
                        "الحالة: تم التطبيق بنجاح (${res.output.lineSequence().firstOrNull() ?: "OK"})"
                    } else {
                        "الحالة: فشل التطبيق (كود ${res.exitCode}) - ${res.output.lineSequence().firstOrNull() ?: ""}"
                    }
                } catch (e: Throwable) {
                    "الحالة: خطأ أثناء التطبيق - ${e.message ?: e.javaClass.simpleName}"
                }

                uiHandler.post {
                    tvActionState.text = msg
                    isBusy = false
                    refreshStatusAsync()
                }
            }.start()
        }

        btnRestore.setOnClickListener {
            if (isBusy) return@setOnClickListener
            isBusy = true
            tvActionState.text = "الحالة: جاري الإيقاف واستعادة الوضع الطبيعي..."

            Thread {
                val msg = try {
                    val res = PayloadRunner.stopAndRestore(applicationContext)
                    if (res.success) {
                        "الحالة: تم الإيقاف واستعادة الوضع الطبيعي"
                    } else {
                        "الحالة: فشل الاستعادة (كود ${res.exitCode})"
                    }
                } catch (e: Throwable) {
                    "الحالة: خطأ أثناء الاستعادة - ${e.message ?: e.javaClass.simpleName}"
                }

                uiHandler.post {
                    tvActionState.text = msg
                    isBusy = false
                    refreshStatusAsync()
                }
            }.start()
        }
    }

    private fun refreshStatusAsync() {
        Thread {
            val summary = try {
                PayloadRunner.readCurrentFreqSummary(applicationContext)
            } catch (e: Throwable) {
                "تعذر قراءة الحالة: ${e.message ?: e.javaClass.simpleName}"
            }

            uiHandler.post {
                if (!isFinishing && !isDestroyed) {
                    tvLiveSummary.text = summary
                }
            }
        }.start()
    }
}
