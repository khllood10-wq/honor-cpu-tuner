package com.example.cputuner

import android.content.Context
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.InputStreamReader

object PayloadRunner {
    // 1900 MHz = 1900000 kHz
    const val MIN_P0 = 1900000
    const val MAX_P0 = 1900000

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
            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                min_avail=$(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_min_freq 2>/dev/null)
                max_avail=$(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_max_freq 2>/dev/null)
                if [ -n "${'$'}min_avail" ] && [ -n "${'$'}max_avail" ]; then
                    echo "${'$'}min_avail" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || true
                    echo "${'$'}max_avail" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                fi
                cur_min=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)
                cur_max=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)
                echo "restored policy0 min=${'$'}cur_min max=${'$'}cur_max"
            else
                echo "policy0 directory not found"
            fi
        """.trimIndent()
        return executeAsRoot(restoreScript)
    }

    fun readCurrentFreqSummary(context: Context? = null): String {
        @Suppress("UNUSED_PARAMETER")
        val appContext = context?.applicationContext
        val readScript = """
            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                cur=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null || echo "N/A")
                minf=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null || echo "N/A")
                maxf=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || echo "N/A")
                echo "policy0 cur=${'$'}cur kHz | min=${'$'}minf kHz | max=${'$'}maxf kHz"
            else
                echo "policy0 unavailable"
            fi
        """.trimIndent()
        val res = executeAsRoot(readScript)
        return if (res.output.isNotBlank()) res.output else "Unable to read policy0 frequencies"
    }

    fun buildCommand(
        p0_min: Int = MIN_P0,
        p0_max: Int = MAX_P0
    ): String {
        val minVal = p0_min.coerceAtLeast(1)
        val maxVal = p0_max.coerceAtLeast(minVal)

        return """
            if [ -d /sys/devices/system/cpu/cpufreq/policy0 ]; then
                chmod 644 /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq \
                          /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null || true
                echo "$minVal" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq
                echo "$maxVal" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq
                cur_min=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)
                cur_max=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)
                echo "policy0 min=${'$'}cur_min max=${'$'}cur_max"
            else
                echo "policy0 directory not found"
            fi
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
                    outputBuilder.appendLine("ERR: $line")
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
                output = e.message ?: "Unknown root execution error",
                exitCode = -1
            )
        }
    }
}
