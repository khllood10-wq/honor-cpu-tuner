#!/system/bin/sh
# Payload: apply once without continuous loop or 0444 lock

if [ -w /sys/devices/system/cpu/cpufreq/policy0/scaling_governor ]; then
  echo "walt" > /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null
fi
if [ -w /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq ]; then
  echo "1900800" > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
fi
if [ -w /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq ]; then
  echo "691200" > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null
fi

settings put global low_power 1 2>/dev/null
settings put global low_power_sticky 1 2>/dev/null

echo "$(date '+%Y-%m-%d %H:%M:%S') APPLIED p0=$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null)-$(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null)" > /data/local/tmp/tuner_app.log
