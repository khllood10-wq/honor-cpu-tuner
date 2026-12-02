package com.example.cputuner

import android.content.Context
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

object PayloadRunner {
    const val MIN_P0 = 1900000
    const val MAX_P0 = 1900000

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

    data class GuardStatus(
        val minFreq: Int?,
        val maxFreq: Int?,
        val lowPower: String,
        val fixedNow: Boolean
    )

    fun runPayload(
        context: Context? = null,
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): RunResult {
        val safeMin = if (p0_min >= 1900000) p0_min else MIN_P0
        val safeMax = if (p0_max >= safeMin) p0_max else MAX_P0
        val appContext = context?.applicationContext

        try {
            appContext?.let { CpuGuardService.startGuard(it, safeMin, safeMax) }
        } catch (_: Throwable) {
        }

        return applyPolicy0(p0_min = safeMin, p0_max = safeMax)
    }

    fun stopAndRestore(context: Context? = null): RunResult {
        val appContext = context?.applicationContext
        try {
            appContext?.let { CpuGuardService.stopGuard(it) }
        } catch (_: Throwable) {
        }

        val restoreScript = """
            rm -f /dev/.cputuner_guard.stop
            touch /dev/.cputuner_guard.stop
            for pid in ${'$'}(ps -ef 2>/dev/null | grep "cputuner_policy0_guard" | grep -v grep | awk '{print ${'$'}2}'); do
                kill -9 "${'$'}pid" 2>/dev/null || true
            done

            settings put global low_power 0 2>/dev/null || true
            settings put global low_power_sticky 0 2>/dev/null || true
            settings delete global activity_manager_constants 2>/dev/null || true

            for pol in /sys/devices/system/cpu/cpufreq/policy*; do
                [ -d "${'$'}pol" ] || continue
                min_avail=${'$'}(cat "${'$'}pol/cpuinfo_min_freq" 2>/dev/null)
                max_avail=${'$'}(cat "${'$'}pol/cpuinfo_max_freq" 2>/dev/null)
                if [ -n "${'$'}min_avail" ] && [ -n "${'$'}max_avail" ]; then
                    chmod 644 "${'$'}pol/scaling_min_freq" "${'$'}pol/scaling_max_freq" 2>/dev/null || true
                    echo "${'$'}max_avail" > "${'$'}pol/scaling_max_freq" 2>/dev/null || true
                    echo "${'$'}min_avail" > "${'$'}pol/scaling_min_freq" 2>/dev/null || true
                fi
            done
            rm -f /dev/.cputuner_guard.stop
            echo "تم إيقاف الحماية واستعادة الإعدادات والترددات"
        """.trimIndent()
        return executeAsRoot(restoreScript)
    }

    fun readCurrentFreqSummary(context: Context? = null): String {
        @Suppress("UNUSED_PARAMETER")
        val appContext = context?.applicationContext
        val readScript = """
            lp=${'$'}(settings get global low_power 2>/dev/null || echo "N/A")
            lps=${'$'}(settings get global low_power_sticky 2>/dev/null || echo "N/A")
            p0_summary="policy0 غير متاح"
            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                cur=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null || echo "N/A")
                minf=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || echo "N/A")
                maxf=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || echo "N/A")
                p0_summary="policy0 cur=${'$'}cur | min=${'$'}minf | max=${'$'}maxf"
            fi
            echo "${'$'}p0_summary | low_power=${'$'}lp | sticky=${'$'}lps"
        """.trimIndent()
        val res = executeAsRoot(readScript)
        return if (res.output.isNotBlank()) res.output else "تعذر قراءة الحالة الحالية"
    }

    fun enforcePolicy0OnceAndRead(
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): GuardStatus {
        val safeMin = if (p0_min >= 1900000) p0_min else MIN_P0
        val safeMax = if (p0_max >= safeMin) p0_max else MAX_P0

        val script = """
            fixed=0
            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                minf=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)
                maxf=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)
                if [ "${'$'}minf" != "$safeMin" ] || [ "${'$'}maxf" != "$safeMax" ]; then
                    chmod 644 /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq \
                              /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                    echo "$safeMax" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                    echo "$safeMin" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || true
                    echo "$safeMax" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                    fixed=1
                fi
                minf=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)
                maxf=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)
            else
                minf=""
                maxf=""
            fi
            lp=${'$'}(settings get global low_power 2>/dev/null || echo "N/A")
            echo "${'$'}{minf}|${'$'}{maxf}|${'$'}{lp}|${'$'}{fixed}"
        """.trimIndent()

        val res = executeAsRoot(script)
        val lastLine: String = res.output.lineSequence().lastOrNull() ?: ""
        val parts: List<String> = if (lastLine.isNotEmpty()) lastLine.split("|") else emptyList()
        return GuardStatus(
            minFreq = parts.getOrNull(0)?.trim()?.toIntOrNull(),
            maxFreq = parts.getOrNull(1)?.trim()?.toIntOrNull(),
            lowPower = parts.getOrNull(2)?.trim()?.ifBlank { "N/A" } ?: "N/A",
            fixedNow = parts.getOrNull(3)?.trim() == "1"
        )
    }

    fun buildCommand(
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): String {
        val safeMin = if (p0_min >= 1900000) p0_min else MIN_P0
        val safeMax = if (p0_max >= safeMin) p0_max else MAX_P0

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

            rm -f /dev/.cputuner_guard.stop
            for pid in ${'$'}(ps -ef 2>/dev/null | grep "cputuner_policy0_guard" | grep -v grep | awk '{print ${'$'}2}'); do
                kill -9 "${'$'}pid" 2>/dev/null || true
            done

            setsid sh -c '
                while [ ! -f /dev/.cputuner_guard.stop ]; do
                    sleep 20
                    [ -f /dev/.cputuner_guard.stop ] && break
                    if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                        m_now=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)
                        x_now=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)
                        if [ "${'$'}m_now" != "$safeMin" ] || [ "${'$'}x_now" != "$safeMax" ]; then
                            chmod 644 /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq \
                                      /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                            echo "$safeMax" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                            echo "$safeMin" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || true
                            echo "$safeMax" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                        fi
                    fi
                done
            ' </dev/null >/dev/null 2>&1 &

            echo "applied policy0=$safeMin/$safeMax low_power=${'$'}(settings get global low_power 2>/dev/null)"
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

            val outThread = Thread {
                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            synchronized(outputBuilder) {
                                outputBuilder.appendLine(line)
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }

            val errThread = Thread {
                try {
                    BufferedReader(InputStreamReader(process.errorStream)).use { errReader ->
                        var line: String?
                        while (errReader.readLine().also { line = it } != null) {
                            synchronized(outputBuilder) {
                                outputBuilder.appendLine("err: $line")
                            }
                        }
                    }
                } catch (_: Throwable) {
                }
            }

            outThread.start()
            errThread.start()

            DataOutputStream(process.outputStream).use { os ->
                os.writeBytes("$command\n")
                os.writeBytes("exit\n")
                os.flush()
            }

            val finished = process.waitFor(8, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return RunResult(
                    success = false,
                    output = "انتهت مهلة تنفيذ أمر الروت",
                    exitCode = -2
                )
            }

            outThread.join(1000)
            errThread.join(1000)

            val exitCode = process.exitValue()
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
