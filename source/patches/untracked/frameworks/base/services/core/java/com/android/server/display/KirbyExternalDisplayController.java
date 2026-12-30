package com.android.server.display;

import android.app.ActivityManager;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.hardware.input.IVirtualInputDevice;
import android.hardware.input.VirtualKeyboardConfig;
import android.hardware.input.VirtualMouseConfig;
import android.media.AudioAttributes;
import android.media.AudioDeviceAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.audiopolicy.AudioProductStrategy;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.SystemProperties;
import android.provider.Settings;
import android.util.Slog;
import android.view.Display;
import android.view.IWindowManager;
import android.view.WindowManagerGlobal;

import com.android.server.SystemService;
import com.android.server.input.InputManagerInternal;
import com.android.server.input.InputManagerService;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Unified native-desktop external display controller.
 * Both Extended and External-Only run the exact same native secondary-display desktop.
 * External-Only simply blanks/touchpad-maps the internal panel and temporarily removes
 * Display 0 from the display topology so pointers stay confined to the external monitor.
 * No Display 0 resolution, DPI, rotation, StatusBar, or windowing-mode overrides are performed.
 */
public final class KirbyExternalDisplayController extends SystemService
        implements DisplayManager.DisplayListener {
    private static final String TAG = "KirbyDisplay";
    private static final String ACTION = "com.lenovo.kirby.DISPLAY_CONTROL";
    private static final String LIGHT = "/sys/class/backlight/panel0-backlight/brightness";
    private static final String PROP_TOUCHPAD = "sys.kirby.touchpad_active";
    private static volatile KirbyExternalDisplayController instance;
    static volatile int panel; // 0 normal, 1 physical off, 2 touchpad

    private Handler h;
    private DisplayManager dm;
    private PowerManager pm;
    private IWindowManager wm;
    private InputManagerInternal input;
    private AudioManager audio;
    private AudioProductStrategy media;
    private List<AudioDeviceAttributes> previousAudio;
    private Display target;
    private Binder mouseToken;
    private Binder keyboardToken;
    private KirbyTouchpad activeTouchpad;
    private PowerManager.WakeLock keep;
    private int savedLight = -1;
    private long lastKey;
    private int presses;
    private int generation;
    private long emergencyUntil;
    private Display.Mode preview;
    private Display.Mode previousPreferredMode;
    private int previewId;
    private long deadline;
    private final Runnable rollback = () -> cancelPreview(false);

    public KirbyExternalDisplayController(Context context) { super(context); }
    @Override public void onStart() {}

    @Override public void onBootPhase(int phase) {
        if (phase != PHASE_BOOT_COMPLETED) return;
        HandlerThread thread = new HandlerThread(TAG);
        thread.start();
        h = new Handler(thread.getLooper());
        Context context = getContext();
        dm = context.getSystemService(DisplayManager.class);
        pm = context.getSystemService(PowerManager.class);
        wm = WindowManagerGlobal.getWindowManagerService();
        input = getLocalService(InputManagerInternal.class);
        audio = context.getSystemService(AudioManager.class);
        keep = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "Kirby:External");
        keep.setReferenceCounted(false);
        instance = this;
        h.post(() -> {
            restore(false);
            status("pending", 0);
            status("speaker", 0);
            dm.registerDisplayListener(this, h);
        });
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_SWITCHED);
        f.addAction(Intent.ACTION_SHUTDOWN);
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) { reset(false); }
        }, f, null, h, Context.RECEIVER_NOT_EXPORTED);
        context.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (getSentFromUid() != android.os.Process.SYSTEM_UID
                        || ActivityManager.getCurrentUser() != 0) return;
                try { command(i); }
                catch (Exception e) {
                    Slog.e(TAG, "Display request failed", e);
                    reset(false);
                    error();
                }
            }
        }, new IntentFilter(ACTION), android.Manifest.permission.WRITE_SECURE_SETTINGS,
                h, Context.RECEIVER_EXPORTED);
    }

    private void status(String key, long value) {
        Settings.Secure.putLong(getContext().getContentResolver(), "kirby_ext_" + key, value);
    }

    private void error() { status("error", SystemClock.elapsedRealtime()); }

    private boolean isInvertY() {
        return Settings.Secure.getInt(getContext().getContentResolver(), "kirby_ext_invert_y", 0) != 0;
    }

    private int getScrollSpeed() {
        return Settings.Secure.getInt(getContext().getContentResolver(), "kirby_ext_scroll_speed", 1);
    }

    // Shell owns the desk roots. Never reparent a display's root tasks from system_server.
    private void desktopCommand(int displayId, String command) {
        Intent intent = new Intent("com.lenovo.kirby.DESKTOP_COMMAND")
                .setPackage("com.android.systemui")
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY | Intent.FLAG_RECEIVER_FOREGROUND)
                .putExtra("display", displayId)
                .putExtra("command", command);
        getContext().sendBroadcastAsUser(intent, android.os.UserHandle.SYSTEM);
    }

    private static void setTouchpadProp(boolean active) {
        try { SystemProperties.set(PROP_TOUCHPAD, active ? "1" : "0"); }
        catch (RuntimeException ignored) {}
    }

    public static boolean shouldInterceptPowerKey() {
        return panel != 0;
    }

    public static void powerDown(long time) {
        KirbyExternalDisplayController c = instance;
        if (c != null) c.h.post(() -> {
            if (time - c.lastKey > 650) c.presses = 0;
            c.lastKey = time;
            Slog.i(TAG, "Power key intercepted in external-only mode presses=" + c.presses + " (+1)");
            if (++c.presses >= 3) {
                c.presses = 0;
                if (panel != 0 || c.preview != null || c.emergencyUntil > time) {
                    c.reset(true);
                }
            }
        });
    }

    private boolean safe() {
        return pm.isInteractive() && !getContext().getSystemService(KeyguardManager.class)
                .isKeyguardLocked() && ActivityManager.getCurrentUser() == 0
                && getContext().getSystemService(ActivityManager.class)
                        .getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE;
    }

    private boolean live() {
        if (target == null) return false;
        Display d = dm.getDisplay(target.getDisplayId());
        return d != null && d.isValid() && target.getUniqueId().equals(d.getUniqueId())
                && d.getState() == Display.STATE_ON;
    }

    @Override public void onDisplayAdded(int id) {}

    @Override public void onDisplayRemoved(int id) {
        if (target != null && id == target.getDisplayId()) reset(true);
    }

    @Override public void onDisplayChanged(int id) {
        if (target == null || id != target.getDisplayId() || panel == 0) return;
        Display cur = dm.getDisplay(id);
        if (cur == null || !live() || !cur.canHostTasks()) reset(false);
    }

    private static boolean sameMode(Display.Mode a, Display.Mode b) {
        if (a == null || b == null) return false;
        return a.getModeId() == b.getModeId()
                || (a.getPhysicalWidth() == b.getPhysicalWidth()
                && a.getPhysicalHeight() == b.getPhysicalHeight()
                && Math.abs(a.getRefreshRate() - b.getRefreshRate()) < 0.2f);
    }

    private void mirror(boolean enabled) {
        if (!Settings.Secure.putInt(getContext().getContentResolver(),
                Settings.Secure.MIRROR_BUILT_IN_DISPLAY, enabled ? 1 : 0)) {
            throw new IllegalStateException("mirror setting rejected");
        }
    }

    private void command(Intent i) throws Exception {
        String op = i.getStringExtra("op");
        int value = i.getIntExtra("value", -1);
        if ("cancel".equals(op) || "confirm".equals(op)) {
            if (preview != null && value == previewId) cancelPreview("confirm".equals(op)
                    && safe() && live() && SystemClock.elapsedRealtime() < deadline);
            return;
        }
        if ("exit".equals(op)) { reset(true); return; }
        if (!safe() || (preview != null && !"preview".equals(op))) return;
        Display d = dm.getDisplay(i.getIntExtra("id", -1));
        if (d == null || d.getType() != Display.TYPE_EXTERNAL || !d.isValid()
                || !d.getUniqueId().equals(i.getStringExtra("unique"))
                || d.getState() != Display.STATE_ON
                || (d.getFlags() & Display.FLAG_PRIVATE) != 0) return;
        if (target != null && d.getDisplayId() != target.getDisplayId()) reset(false);
        target = d;
        int id = d.getDisplayId();
        switch (op) {
            case "audio":
                try { route(value == 1); }
                catch (Exception e) { Slog.w(TAG, "Audio route failed", e); error(); }
                return;
            case "preview":
                for (Display.Mode mode : d.getSystemSupportedModes()) {
                    if (mode.getModeId() != value) continue;
                    if (preview == null) {
                        previousPreferredMode = d.getUserPreferredDisplayMode();
                    } else {
                        h.removeCallbacks(rollback);
                    }
                    preview = mode;
                    previewId = i.getIntExtra("token", 0);
                    deadline = SystemClock.elapsedRealtime() + 15000;
                    h.postDelayed(rollback, 15000);
                    d.setUserPreferredDisplayMode(mode, false);
                    status("pending", previewId);
                    return;
                }
                throw new IllegalArgumentException("Mode not advertised");
            case "dpi":
                if (value == 0) wm.clearForcedDisplayDensityForUser(id, 0);
                else if (value >= 96 && value <= 640) wm.setForcedDisplayDensityForUser(id, value, 0);
                return;
            case "rotation":
                if (value >= 0 && value <= 3) wm.freezeDisplayRotation(id, value, TAG);
                return;
            case "mode":
                if (value == 0 || value == 1) {
                    if (panel != 0) restore(true);
                    mirror(value == 1);
                    if (value == 0) {
                        Settings.Secure.putInt(getContext().getContentResolver(),
                                Settings.Secure.INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY, 1);
                    }
                } else if (value == 2) {
                    enterOrUpdateExternalOnly(i.getBooleanExtra("pad", false));
                }
                return;
            default:
                return;
        }
    }

    private void cancelPreview(boolean accept) {
        h.removeCallbacks(rollback);
        Display.Mode mode = preview;
        Display.Mode prev = previousPreferredMode;
        preview = null;
        previousPreferredMode = null;
        try {
            Display cur = target == null ? null : dm.getDisplay(target.getDisplayId());
            if (mode != null && cur != null && cur.isValid()) {
                if (accept && sameMode(cur.getMode(), mode)) {
                    cur.setUserPreferredDisplayMode(mode, true);
                } else {
                    if (prev != null) cur.setUserPreferredDisplayMode(prev, true);
                    else cur.resetUserPreferredDisplayMode();
                    if (accept) error();
                }
            }
        } catch (RuntimeException e) { Slog.w(TAG, "Mode recovery", e); error(); }
        status("pending", 0);
    }

    private void route(boolean speaker) {
        if (media == null) media = AudioProductStrategy.getAudioProductStrategyForAudioAttributes(
                new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build(), false);
        if (media == null) throw new IllegalStateException("No media strategy");
        AudioDeviceInfo selected = null;
        for (AudioDeviceInfo dev : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            int type = dev.getType();
            if (speaker ? type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    : type == AudioDeviceInfo.TYPE_HDMI || type == AudioDeviceInfo.TYPE_HDMI_ARC
                    || type == AudioDeviceInfo.TYPE_HDMI_EARC) {
                selected = dev;
                break;
            }
        }
        if (previousAudio == null) previousAudio = audio.getPreferredDevicesForStrategy(media);
        if (speaker) {
            if (selected == null || !audio.setPreferredDeviceForStrategy(
                    media, new AudioDeviceAttributes(selected))) {
                throw new IllegalStateException("Requested speaker output unavailable");
            }
            status("speaker", 1);
        } else {
            if (selected != null) {
                if (!audio.setPreferredDeviceForStrategy(
                        media, new AudioDeviceAttributes(selected))) {
                    throw new IllegalStateException("Requested external audio unavailable");
                }
            } else {
                audio.removePreferredDeviceForStrategy(media);
            }
            status("speaker", 0);
        }
    }

    private int light() {
        try { return Integer.parseInt(Files.readString(new File(LIGHT).toPath()).trim()); }
        catch (Exception e) { return -1; }
    }

    private void closeVirtualDevices() {
        if (activeTouchpad != null) {
            activeTouchpad.stop();
            activeTouchpad = null;
        }
        if (mouseToken != null) {
            recover(() -> input.closeVirtualInputDevice(mouseToken));
            mouseToken = null;
        }
        if (keyboardToken != null) {
            recover(() -> input.closeVirtualInputDevice(keyboardToken));
            keyboardToken = null;
        }
    }

    private void enterOrUpdateExternalOnly(boolean pad) throws Exception {
        if (!live() || !safe()) return;
        final int nextPanel = pad ? 2 : 1;
        if (panel == nextPanel) return;

        // Ensure we are on the unified native secondary-display desktop (never mirror).
        mirror(false);
        Settings.Secure.putInt(getContext().getContentResolver(),
                Settings.Secure.INCLUDE_DEFAULT_DISPLAY_IN_TOPOLOGY, 1);

        final boolean wasZeroPanel = (panel == 0);
        if (wasZeroPanel) {
            savedLight = light();
            keep.acquire();
        }
        closeVirtualDevices();
        final int seq = ++generation;
        final int externalId = target.getDisplayId();

        if (nextPanel == 2) {
            mouseToken = new Binder();
            IVirtualInputDevice mouse = input.createVirtualMouse(mouseToken,
                    new VirtualMouseConfig.Builder()
                            .setAssociatedDisplayId(externalId)
                            .setInputDeviceName("KirbyTouchpad").build());
            if (mouse == null) throw new IllegalStateException("No virtual mouse");
            keyboardToken = new Binder();
            IVirtualInputDevice keyboard = input.createVirtualKeyboard(keyboardToken,
                    new VirtualKeyboardConfig.Builder()
                            .setAssociatedDisplayId(externalId)
                            .setInputDeviceName("KirbyTouchpadKeys").build());
            KirbyTouchpad touchpad = new KirbyTouchpad(
                    mouse,
                    keyboard,
                    h,
                    this::isInvertY,
                    this::getScrollSpeed,
                    command -> desktopCommand(externalId, command),
                    () -> reset(true));
            activeTouchpad = touchpad;
            final boolean[] loggedFirst = {false};
            InputManagerService.setKirbyTouch(event -> {
                if (panel != 2) return;
                if (!loggedFirst[0]) {
                    loggedFirst[0] = true;
                    Slog.i(TAG, "First touchpad event received displayId=" + event.getDisplayId()
                            + " externalId=" + externalId + " action=" + event.getActionMasked());
                }
                android.view.MotionEvent copy = android.view.MotionEvent.obtainNoHistory(event);
                h.post(() -> {
                    try { if (generation == seq && panel == 2) touchpad.accept(copy); }
                    catch (Exception e) { Slog.e(TAG, "Touchpad stopped", e); reset(true); }
                    finally { copy.recycle(); }
                });
            });
            Slog.i(TAG, "Entered external-only touchpad mode externalId=" + externalId);
        } else {
            InputManagerService.setKirbyTouch(event -> {});
            Slog.i(TAG, "Entered external-only blank mode externalId=" + externalId);
        }

        if (!safe() || !live()) { reset(false); return; }
        panel = nextPanel;
        setTouchpadProp(panel == 2);
        DisplayManagerService.setKirbyDefaultDisplayInTopology(false);
        DisplayManagerService.refreshKirbyDefaultDisplay();
        status("panel", panel);
        if (wasZeroPanel) desktopCommand(externalId, "migrate");
        else if (panel != 2) desktopCommand(externalId, "dismiss");
        h.postDelayed(() -> watch(seq), 350);
    }

    private void watch(int seq) {
        if (generation != seq || panel == 0) return;
        try {
            if (!live() || !safe()) { reset(false); return; }
            Display cur = dm.getDisplay(target.getDisplayId());
            if (cur == null || !cur.canHostTasks()) { reset(false); return; }
            if (panel == 2 && light() != 0) {
                try (FileOutputStream out = new FileOutputStream(LIGHT)) { out.write('0'); }
                if (light() != 0) throw new IllegalStateException("Backlight still on");
            }
            h.postDelayed(() -> watch(seq), 500);
        } catch (Exception e) {
            Slog.e(TAG, "Panel watchdog", e);
            reset(true);
            error();
        }
    }

    private void reset(boolean wake) {
        restore(wake);
        cancelPreview(false);
        if (previousAudio != null) {
            try {
                if (previousAudio.isEmpty()) audio.removePreferredDeviceForStrategy(media);
                else audio.setPreferredDevicesForStrategy(media, previousAudio);
            } catch (RuntimeException e) { Slog.w(TAG, "Audio recovery", e); }
            previousAudio = null;
            status("speaker", 0);
        }
        target = null;
    }

    private interface Recovery { void run() throws Exception; }
    private boolean recover(Recovery r) {
        try { r.run(); return true; }
        catch (Exception e) { Slog.e(TAG, "Recovery step failed", e); return false; }
    }

    private void restore(boolean wake) {
        ++generation;
        int wasPanel = panel;
        panel = 0;
        setTouchpadProp(false);
        if (wasPanel != 0) {
            emergencyUntil = SystemClock.uptimeMillis() + 2500;
            recover(() -> InputManagerService.setKirbyTouch(null));
        }
        if (keep.isHeld()) keep.release();
        closeVirtualDevices();
        recover(() -> DisplayManagerService.setKirbyDefaultDisplayInTopology(true));
        if (wasPanel != 0) {
            recover(DisplayManagerService::refreshKirbyDefaultDisplay);
        }
        status("panel", 0);
        if (wasPanel != 0) recover(() -> desktopCommand(-1, "dismiss"));
        if (wake && !pm.isInteractive()) {
            recover(() -> pm.wakeUp(SystemClock.uptimeMillis(),
                    PowerManager.WAKE_REASON_PLUGGED_IN, "android:KirbyDisplay"));
        }
        // The display HAL applies the requested brightness asynchronously. A zero read
        // immediately after refresh does not mean that it failed.
        final int previous = savedLight;
        savedLight = -1;
        if (wasPanel != 0 && previous > 0) {
            final int seq = generation;
            h.postDelayed(() -> checkRestoredLight(seq, previous, false), 350);
        }
    }

    private void checkRestoredLight(int seq, int previous, boolean retry) {
        if (generation != seq || panel != 0 || !pm.isInteractive()) return;
        Display internal = dm.getDisplay(Display.DEFAULT_DISPLAY);
        if (internal == null || internal.getState() != Display.STATE_ON) return;
        int current = light();
        if (current != 0) {
            Slog.d(TAG, "Panel restore: system brightness=" + current);
            return;
        }
        if (!retry) {
            h.postDelayed(() -> checkRestoredLight(seq, previous, true), 150);
            return;
        }
        // Only rescue a panel that is still dark after two checks. Never write on sleep.
        if (recover(() -> {
            try (FileOutputStream out = new FileOutputStream(LIGHT)) {
                out.write(Integer.toString(previous).getBytes(StandardCharsets.US_ASCII));
            }
        })) Slog.w(TAG, "Panel restore: fallback brightness=" + previous);
    }
}
