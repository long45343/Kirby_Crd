package com.android.settings.connecteddevice.display;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.BroadcastOptions;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.Display;
import android.view.WindowManagerGlobal;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.preference.Preference;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settings.R;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Kirby controls share the native external display page and topology editor. */
final class KirbyDisplayPanel {
    private final ExternalDisplayPreferenceFragment host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Display display;
    private String lastState;
    private AlertDialog dialog;
    private int token;
    private long expires;
    private long lastError;
    private boolean active;

    KirbyDisplayPanel(ExternalDisplayPreferenceFragment fragment) { host = fragment; }
    static boolean supported() {
        return "kirby".equals(android.os.SystemProperties.get("ro.product.system.device"))
                && UserHandle.myUserId() == 0;
    }
    private Context context() { return host.requireContext(); }
    private int read(String key) {
        return Settings.Secure.getInt(context().getContentResolver(), "kirby_ext_" + key, 0);
    }
    private boolean mirror() {
        return Settings.Secure.getInt(context().getContentResolver(),
                Settings.Secure.MIRROR_BUILT_IN_DISPLAY, 0) != 0;
    }
    private final ContentObserver observer = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) {
            if (!active) return;
            long error = Settings.Secure.getLong(context().getContentResolver(),
                    "kirby_ext_error", 0);
            if (error != lastError) {
                Toast.makeText(context(), R.string.kx_error, Toast.LENGTH_LONG).show();
                lastError = error;
            }
            if (token != 0 && read("pending") == 0 && SystemClock.elapsedRealtime() >= expires) {
                dismiss();
            }
            host.scheduleUpdate();
        }
    };

    void start() {
        active = true;
        lastState = null;
        lastError = Settings.Secure.getLong(context().getContentResolver(), "kirby_ext_error", 0);
        for (String key : List.of("kirby_ext_pending", "kirby_ext_speaker", "kirby_ext_panel",
                "kirby_ext_error", Settings.Secure.MIRROR_BUILT_IN_DISPLAY)) {
            context().getContentResolver().registerContentObserver(
                    Settings.Secure.getUriFor(key), false, observer);
        }
    }

    void invalidate() {
        dismiss();
        display = null;
        lastState = null;
    }

    void stop() {
        active = false;
        context().getContentResolver().unregisterContentObserver(observer);
        dismiss();
        handler.removeCallbacksAndMessages(null);
    }

    private void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        token = 0;
    }

    private void send(String op, int value) {
        if (display == null || !active || !display.isValid()) return;
        Intent i = new Intent("com.lenovo.kirby.DISPLAY_CONTROL").setPackage("android")
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("id", display.getDisplayId()).putExtra("unique", display.getUniqueId())
                .putExtra("op", op).putExtra("value", value).putExtra("token", token)
                .putExtra("pad", read("pad") != 0);
        context().sendBroadcastAsUser(i, UserHandle.SYSTEM, null,
                BroadcastOptions.makeBasic().setShareIdentityEnabled(true).toBundle());
    }

    private Preference row(PreferenceScreen screen, int title, String summary, Runnable action) {
        Preference p = new Preference(context());
        p.setPersistent(false);
        p.setTitle(title);
        p.setSummary(summary);
        if (action == null) p.setSelectable(false);
        else p.setOnPreferenceClickListener(item -> { action.run(); return true; });
        screen.addPreference(p);
        return p;
    }

    private void toggle(PreferenceScreen screen, int label, String key) {
        SwitchPreferenceCompat p = new SwitchPreferenceCompat(context());
        p.setPersistent(false);
        p.setTitle(label);
        p.setChecked(read(key) != 0);
        p.setOnPreferenceChangeListener((pref, value) -> {
            boolean ok = Settings.Secure.putInt(context().getContentResolver(),
                    "kirby_ext_" + key, (Boolean) value ? 1 : 0);
            if (ok && "pad".equals(key) && read("panel") != 0) send("mode", 2);
            return ok;
        });
        screen.addPreference(p);
    }

    private void choose(int title, String[] items, int selected,
            java.util.function.IntConsumer action) {
        dismiss();
        dialog = new AlertDialog.Builder(context()).setTitle(title)
                .setSingleChoiceItems(items, selected, (d, which) -> {
                    d.dismiss();
                    action.accept(which);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private String hz(Display.Mode m) {
        return String.format(Locale.getDefault(), "%.2f Hz", m.getRefreshRate());
    }
    private String size(Display.Mode m) {
        return m.getPhysicalWidth() + " × " + m.getPhysicalHeight();
    }
    private static boolean sameMode(Display.Mode a, Display.Mode b) {
        if (a == null || b == null) return false;
        return a.getModeId() == b.getModeId()
                || (a.getPhysicalWidth() == b.getPhysicalWidth()
                && a.getPhysicalHeight() == b.getPhysicalHeight()
                && Math.abs(a.getRefreshRate() - b.getRefreshRate()) < 0.2f);
    }

    private void rates(List<Display.Mode> list) {
        String[] labels = new String[list.size()];
        int checked = -1;
        for (int i = 0; i < labels.length; i++) {
            labels[i] = hz(list.get(i));
            if (list.get(i).getModeId() == display.getMode().getModeId()) checked = i;
        }
        choose(R.string.kx_rate, labels, checked, i -> preview(list.get(i)));
    }

    private void preview(Display.Mode choice) {
        dismiss();
        token = (int) (SystemClock.elapsedRealtime() & 0x7fffffff) | 1;
        final int id = token;
        expires = SystemClock.elapsedRealtime() + 15000;
        send("preview", choice.getModeId());
        dialog = new AlertDialog.Builder(context()).setTitle(R.string.kx_keep)
                .setMessage(size(choice) + " · " + hz(choice))
                .setPositiveButton(android.R.string.ok, (d, w) -> send("confirm", id))
                .setNegativeButton(android.R.string.cancel, (d, w) -> send("cancel", id))
                .setOnCancelListener(d -> send("cancel", id)).show();
        handler.post(new Runnable() {
            @Override public void run() {
                if (token != id || dialog == null || !dialog.isShowing()) return;
                long left = expires - SystemClock.elapsedRealtime();
                if (left <= 0) { dismiss(); return; }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(read("pending") == id
                        && sameMode(display.getMode(), choice));
                dialog.setMessage(size(choice) + " · " + hz(choice) + "\n"
                        + context().getString(R.string.kx_timeout, (left + 999) / 1000));
                handler.postDelayed(this, 250);
            }
        });
    }

    private void density(int current) {
        dismiss();
        SeekBar slider = new SeekBar(context());
        slider.setMin(96);
        slider.setMax(640);
        slider.setProgress(current);
        slider.setPadding(60, 32, 60, 32);
        dialog = new AlertDialog.Builder(context()).setTitle(current + " dpi").setView(slider)
                .setPositiveButton(android.R.string.ok, (d, w) -> send("dpi", slider.getProgress()))
                .setNeutralButton(R.string.kx_reset, (d, w) -> send("dpi", 0))
                .setNegativeButton(android.R.string.cancel, null).show();
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int value, boolean user) {
                if (dialog != null) dialog.setTitle(value + " dpi");
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
    }

    void render(PreferenceScreen screen) {
        Display next = null;
        for (Display d : context().getSystemService(DisplayManager.class).getDisplays()) {
            if (d.getType() == Display.TYPE_EXTERNAL && d.isValid()
                    && (d.getFlags() & Display.FLAG_PRIVATE) == 0) { next = d; break; }
        }
        if (next == null) {
            dismiss();
            display = null;
            lastState = null;
            screen.removeAll();
            row(screen, R.string.external_display_settings_title,
                    context().getString(R.string.kx_connect), null);
            return;
        }
        if (display != null && (display.getDisplayId() != next.getDisplayId()
                || !java.util.Objects.equals(display.getUniqueId(), next.getUniqueId()))) invalidate();
        display = next;
        int dpi;
        int rotation;
        try {
            var wm = WindowManagerGlobal.getWindowManagerService();
            dpi = wm.getBaseDisplayDensity(display.getDisplayId());
            rotation = wm.getDisplayUserRotation(display.getDisplayId());
        } catch (android.os.RemoteException e) { return; }
        final int panel = read("panel");
        final int mode = panel != 0 ? 2 : mirror() ? 1 : 0;
        Display.Mode now = display.getMode();
        int speaker = read("speaker");
        boolean locked = context().getSystemService(ActivityManager.class).getLockTaskModeState()
                != ActivityManager.LOCK_TASK_MODE_NONE;
        String state = display.getDisplayId() + "/" + now.getModeId() + "/" + mode + "/"
                + panel + "/" + speaker + "/" + dpi + "/" + rotation + "/" + locked;
        if (state.equals(lastState)) return;
        lastState = state;
        screen.removeAll();
        if (locked) {
            dismiss();
            row(screen, R.string.external_display_settings_title, context().getString(R.string.kx_locked), null);
            return;
        }
        String[] modes = context().getResources().getStringArray(R.array.kx_modes);
        row(screen, R.string.kx_mode, display.getName() + " · " + modes[mode],
                () -> choose(R.string.kx_mode, modes, mode, n -> send("mode", n)));
        if (mode == 0) screen.addPreference(host.getDisplayTopologyPreference());
        LinkedHashMap<String, List<Display.Mode>> groups = new LinkedHashMap<>();
        for (Display.Mode m : display.getSystemSupportedModes()) {
            if (!m.isSynthetic()) groups.computeIfAbsent(size(m), k -> new ArrayList<>()).add(m);
        }
        groups.values().forEach(list -> list.sort(
                Comparator.comparingDouble(Display.Mode::getRefreshRate).reversed()));
        String[] sizes = groups.keySet().toArray(new String[0]);
        row(screen, R.string.kx_size, size(now), () -> choose(R.string.kx_size, sizes,
                new ArrayList<>(groups.keySet()).indexOf(size(now)),
                i -> rates(groups.get(sizes[i])))).setEnabled(sizes.length > 0);
        row(screen, R.string.kx_rate, hz(now), () -> rates(groups.get(size(now))))
                .setEnabled(groups.containsKey(size(now)));
        row(screen, R.string.kx_dpi, dpi + " dpi", () -> density(dpi));
        String[] angles = {"0°", "90°", "180°", "270°"};
        row(screen, R.string.kx_rotation, angles[rotation & 3],
                () -> choose(R.string.kx_rotation, angles, rotation, n -> send("rotation", n)));
        String[] outputs = context().getResources().getStringArray(R.array.kx_outputs);
        row(screen, R.string.kx_audio, outputs[speaker == 1 ? 1 : 0],
                () -> choose(R.string.kx_audio, outputs, speaker, n -> send("audio", n)));
        toggle(screen, R.string.kx_pad, "pad");
        toggle(screen, R.string.kx_invert_y, "invert_y");
        String[] speeds = context().getResources().getStringArray(R.array.kx_scroll_speeds);
        int curSpeed = Math.max(0, Math.min(speeds.length - 1,
                Settings.Secure.getInt(context().getContentResolver(), "kirby_ext_scroll_speed", 1)));
        row(screen, R.string.kx_scroll_speed, speeds[curSpeed],
                () -> choose(R.string.kx_scroll_speed, speeds, curSpeed, n -> {
                    Settings.Secure.putInt(context().getContentResolver(), "kirby_ext_scroll_speed", n);
                    lastState = null;
                    host.scheduleUpdate();
                }));
        row(screen, R.string.kx_recover, context().getString(R.string.kx_hint),
                () -> send("exit", 0)).setEnabled(panel != 0);
    }
}
