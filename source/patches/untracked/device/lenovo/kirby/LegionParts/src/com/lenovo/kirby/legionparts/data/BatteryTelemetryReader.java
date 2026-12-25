package com.lenovo.kirby.legionparts.data;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

/**
 * Read-only dual-cell (FG1/FG2) and USB input telemetry reader for TB321FU / kirby.
 */
public final class BatteryTelemetryReader {
    private static final String QCOM_BAT = "/sys/class/qcom-battery/";
    private static final String USB_PSY = "/sys/class/power_supply/usb/";

    public static final class CellData {
        public final int soh;          // % or -1
        public final int cycles;       // count or -1
        public final float voltageV;   // V or NaN
        public final float tempC;      // C or NaN

        CellData(int soh, int cycles, float voltageV, float tempC) {
            this.soh = soh;
            this.cycles = cycles;
            this.voltageV = voltageV;
            this.tempC = tempC;
        }
    }

    public static final class Snapshot {
        public final CellData fg1;
        public final CellData fg2;
        public final float usbWatts;   // W or NaN

        Snapshot(CellData fg1, CellData fg2, float usbWatts) {
            this.fg1 = fg1;
            this.fg2 = fg2;
            this.usbWatts = usbWatts;
        }
    }

    private BatteryTelemetryReader() {}

    public static Snapshot read() {
        CellData fg1 = readCell("fg1");
        CellData fg2 = readCell("fg2");
        float usbWatts = readUsbWatts();
        return new Snapshot(fg1, fg2, usbWatts);
    }

    private static CellData readCell(String prefix) {
        int rawSoh = readInt(QCOM_BAT + prefix + "_soh");
        int soh = -1;
        if (rawSoh >= 0) {
            soh = rawSoh > 100 ? Math.round(rawSoh / 10f) : rawSoh;
            soh = Math.max(0, Math.min(100, soh));
        }
        int cycles = readInt(QCOM_BAT + prefix + "_cycle_count");
        float voltageV = normalizeVoltage(readLong(QCOM_BAT + prefix + "_voltage"));
        float tempC = normalizeTemp(readLong(QCOM_BAT + prefix + "_temp"));
        return new CellData(soh, cycles, voltageV, tempC);
    }

    private static float readUsbWatts() {
        long online = readLong(USB_PSY + "online");
        if (online == 0) return Float.NaN;
        float v = normalizeVoltage(readLong(USB_PSY + "voltage_now"));
        long rawI = readLong(USB_PSY + "current_now");
        if (Float.isNaN(v) || rawI == Long.MIN_VALUE) return Float.NaN;
        float a = Math.abs(rawI) > 100_000L
                ? Math.abs(rawI) / 1_000_000f
                : Math.abs(rawI) / 1_000f;
        return v * a;
    }

    private static float normalizeVoltage(long raw) {
        if (raw == Long.MIN_VALUE || raw <= 0) return Float.NaN;
        if (raw > 100_000L) return raw / 1_000_000f;
        if (raw > 100L) return raw / 1_000f;
        return (float) raw;
    }

    private static float normalizeTemp(long raw) {
        if (raw == Long.MIN_VALUE) return Float.NaN;
        if (raw > 2000L) return (raw - 2732L) / 10f;
        if (Math.abs(raw) > 100L) return raw / 10f;
        return (float) raw;
    }

    private static int readInt(String path) {
        long v = readLong(path);
        return v == Long.MIN_VALUE ? -1 : (int) v;
    }

    private static long readLong(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            if (line == null) return Long.MIN_VALUE;
            return Long.parseLong(line.trim());
        } catch (IOException | NumberFormatException e) {
            return Long.MIN_VALUE;
        }
    }
}
