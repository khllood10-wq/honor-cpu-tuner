package com.example.cputuner

import android.content.Context
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

object PayloadRunner {
    // تثبيت مجموعة المعالج policy0 على 1900 ميغاهرتز (1900000 كيلوهرتز)
    const val MIN_P0 = 1900000
    const val MAX_P0 = 1900000

    // جميع ثوابت مدير العمليات والذاكرة والطاقة كما وردت في السجل الملتقط
    const val ACTIVITY_MANAGER_CONSTANTS =
        "max_cached_processes=16," +
            "background_settle_time=60000," +
            "fgservice_min_shown_time=2000," +
            "fgservice_min_report_time=3000," +
            "fgservice_screen_on_before_time=1000," +
            "fgservice_screen_on_after_time=5000," +
            "content_provider_retain_time=20000," +
            "gc_timeout=5000," +
            "gc_min_interval=60000," +
            "force_bg_check_on_restricted=true," +
            "full_pss_min_interval=1200000," +
            "full_pss_lowered_interval=300000," +
            "power_check_interval=300000," +
            "power_check_max_cpu_1=20," +
            "power_check_max_cpu_2=20," +
            "power_check_max_cpu_3=10," +
            "power_check_max_cpu_4=5," +
            "service_usage_interaction_time=1800000," +
            "usage_stats_interaction_interval=7200000," +
            "service_restart_duration=1000," +
            "service_reset_run_duration=60000," +
            "service_restart_duration_factor=4," +
            "service_min_restart_time_between=10000," +
            "service_max_inactivity=1800000," +
            "service_bg_start_timeout=15000," +
            "service_bg_activity_start_timeout=10000," +
            "service_crash_restart_duration=1800000," +
            "service_crash_max_retry=16," +
            "process_start_async=true," +
            "memory_info_throttle_time=300000," +
            "top_to_fgs_grace_duration=15000," +
            "min_assoc_log_duration=300000," +
            "fgs_start_foreground_timeout=10000"

    data class RunResult(
        val success: Boolean,
        val output: String,
        val exitCode: Int
    )

    fun runPayload(
        context: Context? = null,
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): RunResult {
        @Suppress("UNUSED_PARAMETER")
        val appContext = context?.applicationContext
        return applyPolicy0(p0_min = p0_min, p0_max = p0_max)
    }

    fun stopAndRestore(context: Context? = null): RunResult {
        @Suppress("UNUSED_PARAMETER")
        val appContext = context?.applicationContext
        val restoreScript = """
            settings put global low_power 0 2>/dev/null || true
            settings put global low_power_sticky 0 2>/dev/null || true
            settings delete global activity_manager_constants 2>/dev/null || true

            for pol in /sys/devices/system/cpu/cpufreq/policy*; do
                [ -d "${'$'}pol" ] || continue
                min_avail=$(cat "${'$'}pol/cpuinfo_min_freq" 2>/dev/null)
                max_avail=$(cat "${'$'}pol/cpuinfo_max_freq" 2>/dev/null)
                if [ -n "${'$'}min_avail" ] && [ -n "${'$'}max_avail" ]; then
                    chmod 644 "${'$'}pol/scaling_min_freq" "${'$'}pol/scaling_max_freq" 2>/dev/null || true
                    echo "${'$'}max_avail" > "${'$'}pol/scaling_max_freq" 2>/dev/null || true
                    echo "${'$'}min_avail" > "${'$'}pol/scaling_min_freq" 2>/dev/null || true
                fi
            done
            echo "تمت استعادة الإعدادات وترددات المعالج"
        """.trimIndent()
        return executeAsRoot(restoreScript)
    }

    fun readCurrentFreqSummary(context: Context? = null): String {
        @Suppress("UNUSED_PARAMETER")
        val appContext = context?.applicationContext
        val readScript = """
            lp=$(settings get global low_power 2>/dev/null || echo "غير متاح")
            lps=$(settings get global low_power_sticky 2>/dev/null || echo "غير متاح")
            amc=$(settings get global activity_manager_constants 2>/dev/null || echo "غير متاح")
            p0_summary="policy0 غير متاح"
            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                cur=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null || echo "غير متاح")
                minf=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || echo "غير متاح")
                maxf=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || echo "غير متاح")
                p0_summary="policy0 الحالي=${'$'}cur | الأدنى=${'$'}minf | الأقصى=${'$'}maxf"
            fi
            echo "${'$'}p0_summary | توفير الطاقة=${'$'}lp | الثابت=${'$'}lps | constants=${'$'}amc"
        """.trimIndent()
        val res = executeAsRoot(readScript)
        return if (res.output.isNotBlank()) res.output else "تعذر قراءة الحالة الحالية"
    }

    fun buildCommand(
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): String {
        val safeMin = p0_min.coerceAtLeast(1)
        val safeMax = p0_max.coerceAtLeast(safeMin)

        return """
            settings put global low_power 1 2>/dev/null || true
            settings put global low_power_sticky 1 2>/dev/null || true
            settings put global activity_manager_constants "$ACTIVITY_MANAGER_CONSTANTS" 2>/dev/null || true

            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                chmod 644 /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq \
                          /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                echo "$safeMax" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                echo "$safeMin" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || true
                echo "$safeMax" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
            fi

            for pol in /sys/devices/system/cpu/cpufreq/policy*; do
                [ -d "${'$'}pol" ] || continue
                [ "${'$'}pol" = "/sys/devices/system/cpu/cpufreq/policy0" ] && continue
                max_avail=$(cat "${'$'}pol/cpuinfo_max_freq" 2>/dev/null)
                if [ -n "${'$'}max_avail" ] && [ "${'$'}max_avail" -gt 1900000 ] 2>/dev/null; then
                    min_avail=$(cat "${'$'}pol/cpuinfo_min_freq" 2>/dev/null)
                    chmod 644 "${'$'}pol/scaling_min_freq" "${'$'}pol/scaling_max_freq" 2>/dev/null || true
                    if [ -n "${'$'}max_avail" ]; then
                        echo "${'$'}max_avail" > "${'$'}pol/scaling_max_freq" 2>/dev/null || true
                    fi
                    if [ -n "${'$'}min_avail" ]; then
                        echo "${'$'}min_avail" > "${'$'}pol/scaling_min_freq" 2>/dev/null || true
                    fi
                fi
            done

            echo "تم التطبيق: policy0=$safeMin/$safeMax | توفير الطاقة=$(settings get global low_power 2>/dev/null) | الثابت=$(settings get global low_power_sticky 2>/dev/null)"
        """.trimIndent()
    }

    fun applyPolicy0(
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): RunResult {
        val script = buildCommand(p0_min = p0_min, p0_max = p0_max)
        return executeAsRoot(script)
    }

    fun executeAsRoot(command: String): RunResult {
        return try {
            val process = Runtime.getRuntime().exec("su")
            val outputBuilder = StringBuilder()

            DataOutputStream(process.outputStream).use { os ->
                os.writeBytes("$command\n")
                os.writeBytes("exit\n")
                os.flush()
            }

            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    outputBuilder.appendLine(line)
                }
            }

            BufferedReader(InputStreamReader(process.errorStream)).use { errReader ->
                var line: String?
                while (errReader.readLine().also { line = it } != null) {
                    outputBuilder.appendLine("خطأ: $line")
                }
            }

            val exitCode = process.waitFor()
            RunResult(
                success = exitCode == 0,
                output = outputBuilder.toString().trim(),
                exitCode = exitCode
            )
        } catch (e: Exception) {
            RunResult(
                success = false,
                output = e.message ?: "خطأ غير معروف عند تنفيذ أمر الروت",
                exitCode = -1
            )
        }
    }
}
