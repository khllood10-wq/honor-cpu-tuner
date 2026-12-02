package com.example.cputuner

import android.content.Context
import java.io.File
import java.io.FileOutputStream

object PayloadRunner {

    fun runPayload(context: Context): Pair<Boolean, String> {
        return try {
            val outFile = File(context.filesDir, "payload.sh")
            context.assets.open("payload.sh").use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            outFile.setExecutable(true)

            val cmd = "su -c 'sh \"${outFile.absolutePath}\"'"
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
            val exitCode = proc.waitFor()
            val err = proc.errorStream.bufferedReader().readText().trim()

            if (exitCode == 0) {
                Pair(true, "تم تطبيق البايلود بنجاح")
            } else {
                Pair(false, "فشل التطبيق (رمز $exitCode): $err")
            }
        } catch (e: Exception) {
            Pair(false, "خطأ: ${e.message}")
        }
    }

    fun stopAndRestore(): Pair<Boolean, String> {
        return try {
            val restoreCmd = """
                su -c '
                pkill -9 -f "payload.sh" 2>/dev/null || true
                settings put global low_power 0 2>/dev/null
                settings put global low_power_sticky 0 2>/dev/null
                MAX_P0=$(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_max_freq 2>/dev/null)
                MIN_P0=$(cat /sys/devices/system/cpu/cpufreq/policy0/cpuinfo_min_freq 2>/dev/null)
                [ -n "$MAX_P0" ] && echo "$MAX_P0" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
                [ -n "$MIN_P0" ] && echo "$MIN_P0" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null
                '
            """.trimIndent()
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", restoreCmd))
            val code = proc.waitFor()
            if (code == 0) Pair(true, "تم الإيقاف واستعادة حدود النظام الافتراضية")
            else Pair(false, "تعذر الإيقاف الكامل (رمز $code)")
        } catch (e: Exception) {
            Pair(false, "خطأ أثناء الإيقاف: ${e.message}")
        }
    }

    fun readCurrentFreqSummary(): String {
        return try {
            val cmd = """
                su -c '
                p0_min=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)
                p0_max=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)
                p4_cur=$(cat /sys/devices/system/cpu/cpufreq/policy4/scaling_cur_freq 2>/dev/null)
                echo "policy0: ${p0_min} - ${p0_max} KHz | policy4 cur: ${p4_cur} KHz"
                '
            """.trimIndent()
            val proc = Runtime.getRuntime().exec(arrayOf("sh", "-c", cmd))
            val out = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            if (out.isNotEmpty()) out else "تعذر قراءة الترددات (تأكد من صلاحية الروت)"
        } catch (_: Exception) {
            "تعذر قراءة الترددات"
        }
    }
}
