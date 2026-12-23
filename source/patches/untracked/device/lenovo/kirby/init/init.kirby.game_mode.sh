#!/vendor/bin/sh
# Auto-detecting SM8650 WALT/cpufreq/bus_dcvs tuning triggered by sys.kirby.game_mode.
# Mode: 0=Boot daily default & Exit/Restore, 1=Balanced, 2=Performance, 3=Battery

MODE="${1:-0}"

w() {
    [ -e "$1" ] && echo "$2" > "$1" 2>/dev/null || true
}

set_bus_dcvs() {
    ddr_max="$1"
    llcc_gold_max="$2"
    l3_max="$3"
    BUS="/sys/devices/system/cpu/bus_dcvs"
    w "$BUS/DDR/24091000.qcom,bwmon-ddr/max_freq" "$ddr_max"
    w "$BUS/DDR/soc:qcom,memlat:ddr:gold/max_freq" "$ddr_max"
    w "$BUS/DDR/soc:qcom,memlat:ddr:prime/max_freq" "$ddr_max"
    w "$BUS/DDR/soc:qcom,memlat:ddr:prime-latfloor/max_freq" "$ddr_max"
    w "$BUS/LLCC/soc:qcom,memlat:llcc:gold/max_freq" "$llcc_gold_max"
    w "$BUS/L3/soc:qcom,memlat:l3:gold/max_freq" "$l3_max"
    w "$BUS/L3/soc:qcom,memlat:l3:prime/max_freq" "$l3_max"
    w "$BUS/L3/soc:qcom,memlat:l3:prime-compute/max_freq" "$l3_max"
    w "$BUS/L3/soc:qcom,memlat:l3:silver/max_freq" "$l3_max"
}

restore_max_freqs() {
    for p in 2 5 7; do
        if [ -r "/sys/devices/system/cpu/cpufreq/policy$p/cpuinfo_max_freq" ]; then
            maxf=$(cat "/sys/devices/system/cpu/cpufreq/policy$p/cpuinfo_max_freq" 2>/dev/null || true)
            [ -n "$maxf" ] && w "/sys/devices/system/cpu/cpufreq/policy$p/scaling_max_freq" "$maxf"
        fi
    done
}

# Detect Scene daemon active scheduling via chmod 444/440/400 (cannot use [ -w ] as root).
SCENE_ACTIVE=0
for probe in \
    /sys/devices/system/cpu/cpufreq/policy0/walt/hispeed_load \
    /sys/devices/system/cpu/cpufreq/policy2/walt/hispeed_freq \
    /sys/devices/system/cpu/cpufreq/policy5/walt/hispeed_freq \
    /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_freq \
    /sys/devices/system/cpu/cpufreq/policy2/scaling_max_freq \
    /sys/devices/system/cpu/cpufreq/policy5/scaling_max_freq \
    /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq \
    /sys/kernel/msm_performance/parameters/cpu_max_freq; do
    if [ -e "$probe" ]; then
        perm=$(stat -c %a "$probe" 2>/dev/null || true)
        case "$perm" in
            444|440|400) SCENE_ACTIVE=1 ;;
        esac
    fi
done

case "$MODE" in
    1) # Balanced
        w /proc/sys/walt/input_boost/input_boost_ms 0
        w /sys/devices/system/cpu/cpufreq/policy5/walt/pl 0
        w /sys/devices/system/cpu/cpufreq/policy7/walt/pl 0
        w /proc/sys/walt/sched_upmigrate "88 88 88"
        w /proc/sys/walt/sched_downmigrate "74 74 74"
        set_bus_dcvs 3187000 1066000 2035200
        if [ "$SCENE_ACTIVE" = "0" ]; then
            w /sys/devices/system/cpu/cpufreq/policy2/walt/hispeed_freq 1401600
            w /sys/devices/system/cpu/cpufreq/policy5/walt/hispeed_freq 1401600
            w /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_freq 1248000
            w /sys/devices/system/cpu/cpufreq/policy2/scaling_max_freq 2630400
            w /sys/devices/system/cpu/cpufreq/policy5/scaling_max_freq 2515200
            w /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq 2688000
        fi
        ;;
    2) # Performance
        w /proc/sys/walt/input_boost/input_boost_ms 0
        w /sys/devices/system/cpu/cpufreq/policy5/walt/pl 1
        w /sys/devices/system/cpu/cpufreq/policy7/walt/pl 1
        w /proc/sys/walt/sched_upmigrate "80 80 80"
        w /proc/sys/walt/sched_downmigrate "65 65 65"
        set_bus_dcvs 4224000 1066000 2035200
        if [ "$SCENE_ACTIVE" = "0" ]; then
            w /sys/devices/system/cpu/cpufreq/policy2/walt/hispeed_freq 1612800
            w /sys/devices/system/cpu/cpufreq/policy5/walt/hispeed_freq 1612800
            w /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_freq 1708800
            restore_max_freqs
        fi
        ;;
    3) # Battery / PowerSave
        w /proc/sys/walt/input_boost/input_boost_ms 0
        w /sys/devices/system/cpu/cpufreq/policy5/walt/pl 0
        w /sys/devices/system/cpu/cpufreq/policy7/walt/pl 0
        w /proc/sys/walt/sched_upmigrate "92 92 92"
        w /proc/sys/walt/sched_downmigrate "78 78 78"
        set_bus_dcvs 2736000 806000 1747200
        if [ "$SCENE_ACTIVE" = "0" ]; then
            w /sys/devices/system/cpu/cpufreq/policy2/walt/hispeed_freq 1075200
            w /sys/devices/system/cpu/cpufreq/policy5/walt/hispeed_freq 1075200
            w /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_freq 1017600
            w /sys/devices/system/cpu/cpufreq/policy2/scaling_max_freq 2246400
            w /sys/devices/system/cpu/cpufreq/policy5/scaling_max_freq 2131200
            w /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq 2304000
        fi
        ;;
    0|*) # Boot daily power-saving default & Exit / Restore
        w /proc/sys/walt/input_boost/input_boost_ms 40
        w /sys/devices/system/cpu/cpufreq/policy5/walt/pl 1
        w /sys/devices/system/cpu/cpufreq/policy7/walt/pl 1
        w /proc/sys/walt/sched_upmigrate "85 85 85"
        w /proc/sys/walt/sched_downmigrate "70 70 70"
        set_bus_dcvs 3187000 806000 1843200
        if [ "$SCENE_ACTIVE" = "0" ]; then
            w /sys/devices/system/cpu/cpufreq/policy2/walt/hispeed_freq 1612800
            w /sys/devices/system/cpu/cpufreq/policy5/walt/hispeed_freq 1612800
            w /sys/devices/system/cpu/cpufreq/policy7/walt/hispeed_freq 1593600
            restore_max_freqs
        fi
        ;;
esac

if [ -x /vendor/bin/log ]; then
    /vendor/bin/log -p i -t kirby_game_mode "mode=$MODE scene_active=$SCENE_ACTIVE"
elif command -v log >/dev/null 2>&1; then
    log -p i -t kirby_game_mode "mode=$MODE scene_active=$SCENE_ACTIVE"
fi
