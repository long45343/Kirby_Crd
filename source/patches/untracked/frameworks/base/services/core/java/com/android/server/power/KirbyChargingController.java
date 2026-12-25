/*
 * Copyright (C) 2026 crDroid Android Project (kirby hardware arbiter)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.android.server.power;

import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Process;
import android.os.UserHandle;
import android.provider.Settings;
import android.util.Slog;
import android.view.Display;
import android.view.Surface;

import com.android.internal.annotations.GuardedBy;
import com.android.server.ServiceThread;
import com.android.server.SystemService;

import org.json.JSONObject;

import java.io.FileWriter;
import java.io.IOException;

/**
 * Single arbiter in system_server for Lenovo Legion Y700 (TB321FU / kirby)
 * charging/bypass control, display HBM/CABC, and Novatek touch controls.
 *
 * All UI entry points (LegionParts, GameSpace, Quick Settings tiles, and
 * Settings -> Battery) read/write only Settings.Secure keys; this controller is
 * the sole writer to the underlying kernel sysfs/proc nodes.
 */
public final class KirbyChargingController extends SystemService {
    private static final String TAG = "KirbyChargingController";

    // Kernel hardware nodes (proven real paths on TB321FU / kirby).
    private static final String CHARGING_ENABLE_PATH =
            "/sys/class/power_supply/battery/charging_enable";
    private static final String HBM_PATH =
            "/sys/class/backlight/panel0-backlight/hbm";
    private static final String CABC_PATH =
            "/sys/class/backlight/panel0-backlight/cabc_mode";
    private static final String GAME_MODE_PROC = "/proc/game_mode";
    private static final String PANEL_DIRECTION_PROC = "/proc/panel_direction";
    private static final String EDGE_GRID_ZONE_PROC = "/proc/edge_grid_zone";
    private static final String GESTURE_CONTROL_PROC = "/proc/gesture_control";
    private static final String SUPPORT_PEN_PROC = "/proc/support_pen";

    // Input Settings.Secure keys (observed).
    public static final String KEY_BYPASS_MANUAL = "kirby_bypass_manual";
    public static final String KEY_BYPASS_GAME_AUTO = "kirby_bypass_game_auto";
    public static final String KEY_BYPASS_GAME_OVERRIDE = "kirby_bypass_game_override";
    public static final String KEY_BYPASS_UNPLUG_AUTO_OFF = "kirby_bypass_unplug_auto_off";
    public static final String KEY_BYPASS_RESUME_LEVEL = "kirby_bypass_resume_level";
    public static final String KEY_CHARGE_LIMIT_ENABLED = "kirby_charge_limit_enabled";
    public static final String KEY_CHARGE_LIMIT_LEVEL = "kirby_charge_limit_level";

    public static final String KEY_HBM_MODE = "kirby_hbm_mode";
    public static final String KEY_HBM_AUTO_OFF = "kirby_hbm_auto_off";
    public static final String KEY_CABC_MODE = "kirby_cabc_mode";
    public static final String KEY_TOUCH_DT2W = "kirby_touch_dt2w";
    public static final String KEY_PEN_SCAN_MODE = "kirby_pen_scan_mode";
    public static final String KEY_PEN_PALM_REJECT = "kirby_pen_palm_reject";

    public static final String KEY_GAME_DEFAULT_TOUCH = "kirby_game_default_touch";
    public static final String KEY_GAME_DEFAULT_EDGE = "kirby_game_default_edge";
    public static final String KEY_GAME_IN_SESSION_TOUCH = "kirby_game_in_session_touch";
    public static final String KEY_GAME_PER_APP_CONFIG = "kirby_game_per_app_config";

    // Output Settings.Secure keys (NOT observed to prevent feedback loops).
    public static final String KEY_BYPASS_GAME_ACTIVE = "kirby_bypass_game_active";
    public static final String KEY_CHARGING_EFFECTIVE = "kirby_charging_effective";
    public static final String KEY_CHARGING_REASON = "kirby_charging_reason";

    private static final String[] OBSERVED_KEYS = {
            KEY_BYPASS_MANUAL,
            KEY_BYPASS_GAME_AUTO,
            KEY_BYPASS_GAME_OVERRIDE,
            KEY_BYPASS_UNPLUG_AUTO_OFF,
            KEY_BYPASS_RESUME_LEVEL,
            KEY_CHARGE_LIMIT_ENABLED,
            KEY_CHARGE_LIMIT_LEVEL,
            KEY_HBM_MODE,
            KEY_HBM_AUTO_OFF,
            KEY_CABC_MODE,
            KEY_TOUCH_DT2W,
            KEY_PEN_SCAN_MODE,
            KEY_PEN_PALM_REJECT,
            KEY_GAME_DEFAULT_TOUCH,
            KEY_GAME_DEFAULT_EDGE,
            KEY_GAME_IN_SESSION_TOUCH,
            KEY_GAME_PER_APP_CONFIG,
    };

    private static final String REASON_NORMAL = "normal";
    private static final String REASON_BYPASS_MANUAL = "bypass_manual";
    private static final String REASON_BYPASS_GAME = "bypass_game";
    private static final String REASON_CHARGE_LIMIT = "charge_limit";
    private static final String REASON_LOW_BATT_RESUME = "low_battery_resume";
    private static final String REASON_UNPLUGGED = "unplugged";

    private static volatile KirbyChargingController sInstance;

    private final Context mContext;
    private final ContentResolver mResolver;
    private final Object mLock = new Object();

    private ServiceThread mThread;
    private Handler mHandler;
    private DisplayManager mDisplayManager;

    private volatile boolean mShuttingDown = false;

    @GuardedBy("mLock")
    private boolean mBootCompleted = false;
    @GuardedBy("mLock")
    private boolean mPlugged = false;
    @GuardedBy("mLock")
    private boolean mWasPlugged = false;
    @GuardedBy("mLock")
    private int mBatteryLevel = 50;
    @GuardedBy("mLock")
    private boolean mLowBattResume = false;
    @GuardedBy("mLock")
    private boolean mLimitTripped = false;
    @GuardedBy("mLock")
    private String mActiveGamePackage = null;
    @GuardedBy("mLock")
    private int mLastChargingEnable = -1;
    @GuardedBy("mLock")
    private int mLastEffectiveSetting = -1;
    @GuardedBy("mLock")
    private String mLastReasonSetting = null;
    @GuardedBy("mLock")
    private int mLastGameBypassActive = -1;
    @GuardedBy("mLock")
    private int mLastHbm = -1;
    @GuardedBy("mLock")
    private int mLastCabc = -1;
    @GuardedBy("mLock")
    private int mLastDt2w = -1;
    @GuardedBy("mLock")
    private int mLastPenScan = -1;
    @GuardedBy("mLock")
    private int mLastGameTouch = -1;
    @GuardedBy("mLock")
    private int mLastPanelDir = -1;
    @GuardedBy("mLock")
    private String mLastEdgeGrid = null;

    private final DisplayManager.DisplayListener mDisplayListener =
            new DisplayManager.DisplayListener() {
                @Override
                public void onDisplayAdded(int displayId) {}

                @Override
                public void onDisplayRemoved(int displayId) {}

                @Override
                public void onDisplayChanged(int displayId) {
                    if (displayId != Display.DEFAULT_DISPLAY || mHandler == null) {
                        return;
                    }
                    mHandler.post(() -> {
                        synchronized (mLock) {
                            if (mActiveGamePackage != null && mBootCompleted && !mShuttingDown) {
                                applyGameTouchLocked(false);
                            }
                        }
                    });
                }
            };

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            final String action = intent.getAction();
            if (action == null) {
                return;
            }
            if (Intent.ACTION_SHUTDOWN.equals(action) || Intent.ACTION_REBOOT.equals(action)) {
                mShuttingDown = true;
                // Safety guarantee: restore normal charging synchronously on shutdown/reboot.
                writeNode(CHARGING_ENABLE_PATH, "1");
                Slog.i(TAG, "Shutdown/reboot received: restored charging_enable=1");
                return;
            }
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                final int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                final int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                final int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                final int pct = (level >= 0 && scale > 0) ? (level * 100 / scale) : -1;
                synchronized (mLock) {
                    mPlugged = plugged != 0;
                    if (pct >= 0) {
                        mBatteryLevel = pct;
                    }
                    if (mBootCompleted) {
                        evaluateChargingLocked(false);
                    }
                }
                return;
            }
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                synchronized (mLock) {
                    if (mBootCompleted && getSecureInt(KEY_HBM_AUTO_OFF, 1) == 1) {
                        final int curHbm = getSecureInt(KEY_HBM_MODE, 0);
                        if (curHbm != 0 || mLastHbm != 0) {
                            putSecureInt(KEY_HBM_MODE, 0);
                            writeHbmLocked(0, true);
                        }
                    }
                }
                return;
            }
            if (Intent.ACTION_SCREEN_ON.equals(action)) {
                synchronized (mLock) {
                    if (mBootCompleted && !mShuttingDown) {
                        applyDisplayLocked(true);
                        applyGlobalTouchLocked(true);
                        applyGameTouchLocked(true);
                    }
                }
                return;
            }
            if (Intent.ACTION_USER_SWITCHED.equals(action)) {
                synchronized (mLock) {
                    if (mBootCompleted && !mShuttingDown) {
                        evaluateChargingLocked(true);
                        applyDisplayLocked(true);
                        applyGlobalTouchLocked(true);
                        applyGameTouchLocked(true);
                    }
                }
            }
        }
    };

    public KirbyChargingController(Context context) {
        super(context);
        mContext = context;
        mResolver = context.getContentResolver();
    }

    @Override
    public void onStart() {
        sInstance = this;
        mThread = new ServiceThread(TAG, Process.THREAD_PRIORITY_BACKGROUND, true);
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        Slog.i(TAG, "KirbyChargingController started");
    }

    @Override
    public void onBootPhase(int phase) {
        if (phase != PHASE_BOOT_COMPLETED) {
            return;
        }
        mHandler.post(this::initOnBootCompleted);
    }

    /**
     * Called from GameStateDispatcher whenever the foreground game session changes.
     * Posts immediately onto the controller thread so WindowManager locks are never held.
     */
    public static void notifyGameStateChanged(boolean active, String packageName) {
        final KirbyChargingController instance = sInstance;
        if (instance == null || instance.mHandler == null) {
            return;
        }
        final String resolvedPkg = (active && packageName != null && !packageName.isEmpty())
                ? packageName : null;
        instance.mHandler.post(() -> instance.handleGameStateChanged(resolvedPkg));
    }

    private void initOnBootCompleted() {
        // Reset transient per-session keys on boot.
        putSecureInt(KEY_BYPASS_GAME_ACTIVE, 0);
        putSecureInt(KEY_BYPASS_GAME_OVERRIDE, -1);
        putSecureInt(KEY_GAME_IN_SESSION_TOUCH, -1);

        mDisplayManager = mContext.getSystemService(DisplayManager.class);
        if (mDisplayManager != null) {
            mDisplayManager.registerDisplayListener(mDisplayListener, mHandler);
        }

        final ContentObserver observer = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange, Uri uri) {
                if (mShuttingDown) {
                    return;
                }
                final String key = (uri != null) ? uri.getLastPathSegment() : null;
                synchronized (mLock) {
                    if (!mBootCompleted) {
                        return;
                    }
                    if (key == null
                            || KEY_BYPASS_MANUAL.equals(key)
                            || KEY_BYPASS_GAME_AUTO.equals(key)
                            || KEY_BYPASS_GAME_OVERRIDE.equals(key)
                            || KEY_BYPASS_UNPLUG_AUTO_OFF.equals(key)
                            || KEY_BYPASS_RESUME_LEVEL.equals(key)
                            || KEY_CHARGE_LIMIT_ENABLED.equals(key)
                            || KEY_CHARGE_LIMIT_LEVEL.equals(key)
                            || KEY_GAME_PER_APP_CONFIG.equals(key)) {
                        evaluateChargingLocked(false);
                    }
                    if (key == null
                            || KEY_HBM_MODE.equals(key)
                            || KEY_CABC_MODE.equals(key)) {
                        applyDisplayLocked(false);
                    }
                    if (key == null
                            || KEY_TOUCH_DT2W.equals(key)
                            || KEY_PEN_SCAN_MODE.equals(key)) {
                        applyGlobalTouchLocked(false);
                    }
                    if (key == null
                            || KEY_PEN_PALM_REJECT.equals(key)
                            || KEY_GAME_DEFAULT_TOUCH.equals(key)
                            || KEY_GAME_DEFAULT_EDGE.equals(key)
                            || KEY_GAME_IN_SESSION_TOUCH.equals(key)
                            || KEY_GAME_PER_APP_CONFIG.equals(key)) {
                        applyGameTouchLocked(false);
                    }
                }
            }
        };

        for (String key : OBSERVED_KEYS) {
            mResolver.registerContentObserver(
                    Settings.Secure.getUriFor(key), false, observer, UserHandle.USER_ALL);
        }

        final IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(Intent.ACTION_SHUTDOWN);
        filter.addAction(Intent.ACTION_REBOOT);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_SWITCHED);
        final Intent sticky = mContext.registerReceiverAsUser(
                mReceiver, UserHandle.ALL, filter, null, mHandler);

        synchronized (mLock) {
            if (sticky != null) {
                final int plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                final int level = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                final int scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                mPlugged = plugged != 0;
                if (level >= 0 && scale > 0) {
                    mBatteryLevel = level * 100 / scale;
                }
            }
            mWasPlugged = mPlugged;
            // Boot safety check: if unplugged and auto-off is enabled, clear manual bypass.
            if (!mPlugged && getSecureInt(KEY_BYPASS_UNPLUG_AUTO_OFF, 1) == 1
                    && getSecureInt(KEY_BYPASS_MANUAL, 0) == 1) {
                putSecureInt(KEY_BYPASS_MANUAL, 0);
            }
            mBootCompleted = true;
            evaluateChargingLocked(true);
            applyDisplayLocked(true);
            applyGlobalTouchLocked(true);
            applyGameTouchLocked(true);
        }
        Slog.i(TAG, "Initialized: plugged=" + mPlugged + " level=" + mBatteryLevel);
    }

    private void handleGameStateChanged(String activePkg) {
        synchronized (mLock) {
            final boolean changed = (mActiveGamePackage == null)
                    ? (activePkg != null)
                    : !mActiveGamePackage.equals(activePkg);
            if (!changed) {
                return;
            }
            mActiveGamePackage = activePkg;
            // Always reset transient per-session overrides on game switch or exit.
            putSecureInt(KEY_BYPASS_GAME_OVERRIDE, -1);
            putSecureInt(KEY_GAME_IN_SESSION_TOUCH, -1);
            if (mBootCompleted && !mShuttingDown) {
                evaluateChargingLocked(false);
                applyGameTouchLocked(true);
            }
        }
    }

    @GuardedBy("mLock")
    private void evaluateChargingLocked(boolean forceWrite) {
        if (mShuttingDown) {
            writeChargingEnableLocked(1, true);
            updateChargingOutputsLocked(1, REASON_NORMAL, 0);
            return;
        }

        // Tier 1a: Unplugged -> always allow charging (1) and optionally clear manual bypass.
        if (!mPlugged) {
            if (mWasPlugged && getSecureInt(KEY_BYPASS_UNPLUG_AUTO_OFF, 1) == 1
                    && getSecureInt(KEY_BYPASS_MANUAL, 0) == 1) {
                putSecureInt(KEY_BYPASS_MANUAL, 0);
            }
            mWasPlugged = false;
            mLowBattResume = false;
            mLimitTripped = false;
            writeChargingEnableLocked(1, forceWrite);
            updateChargingOutputsLocked(1, REASON_UNPLUGGED, 0);
            return;
        }
        mWasPlugged = true;

        final boolean manualBypass = getSecureInt(KEY_BYPASS_MANUAL, 0) == 1;
        final boolean gameBypass = computeGameBypassLocked();

        // Tier 1b: Low-battery floor suspends bypass with +5% hysteresis.
        final int floor = getSecureInt(KEY_BYPASS_RESUME_LEVEL, 20);
        if (floor > 0) {
            if (mBatteryLevel <= floor) {
                mLowBattResume = true;
            } else if (mBatteryLevel >= floor + 5) {
                mLowBattResume = false;
            }
        } else {
            mLowBattResume = false;
        }

        if (mLowBattResume && (manualBypass || gameBypass)) {
            mLimitTripped = false;
            writeChargingEnableLocked(1, forceWrite);
            updateChargingOutputsLocked(1, REASON_LOW_BATT_RESUME, gameBypass ? 1 : 0);
            return;
        }

        // Tier 2: Bypass charging (manual or active game).
        if (manualBypass || gameBypass) {
            mLimitTripped = false;
            final String reason = gameBypass ? REASON_BYPASS_GAME : REASON_BYPASS_MANUAL;
            writeChargingEnableLocked(0, forceWrite);
            updateChargingOutputsLocked(0, reason, gameBypass ? 1 : 0);
            return;
        }

        // Tier 3: Charge limit protection with -5% hysteresis.
        if (getSecureInt(KEY_CHARGE_LIMIT_ENABLED, 0) == 1) {
            final int rawLimit = getSecureInt(KEY_CHARGE_LIMIT_LEVEL, 80);
            final int limit = Math.max(60, Math.min(95, rawLimit));
            if (mBatteryLevel >= limit) {
                mLimitTripped = true;
            } else if (mBatteryLevel <= limit - 5) {
                mLimitTripped = false;
            }
            final int enable = mLimitTripped ? 0 : 1;
            final String reason = mLimitTripped ? REASON_CHARGE_LIMIT : REASON_NORMAL;
            writeChargingEnableLocked(enable, forceWrite);
            updateChargingOutputsLocked(enable, reason, 0);
            return;
        }
        mLimitTripped = false;

        // Tier 4: Normal charging.
        writeChargingEnableLocked(1, forceWrite);
        updateChargingOutputsLocked(1, REASON_NORMAL, 0);
    }

    @GuardedBy("mLock")
    private boolean computeGameBypassLocked() {
        if (mActiveGamePackage == null) {
            return false;
        }
        final int sessionOverride = getSecureInt(KEY_BYPASS_GAME_OVERRIDE, -1);
        if (sessionOverride == 1) {
            return true;
        }
        if (sessionOverride == 0) {
            return false;
        }
        final String perGame = getPerGameValue(mActiveGamePackage, "bypass");
        if ("on".equals(perGame)) {
            return true;
        }
        if ("off".equals(perGame)) {
            return false;
        }
        return getSecureInt(KEY_BYPASS_GAME_AUTO, 1) == 1;
    }

    @GuardedBy("mLock")
    private void writeChargingEnableLocked(int value, boolean force) {
        if (!force && mLastChargingEnable == value) {
            return;
        }
        if (writeNode(CHARGING_ENABLE_PATH, value == 0 ? "0" : "1")) {
            mLastChargingEnable = value;
            Slog.i(TAG, "charging_enable=" + value + " level=" + mBatteryLevel
                    + " plugged=" + mPlugged + " game=" + mActiveGamePackage);
        }
    }

    @GuardedBy("mLock")
    private void updateChargingOutputsLocked(int effective, String reason, int gameBypassActive) {
        if (mLastEffectiveSetting != effective) {
            putSecureInt(KEY_CHARGING_EFFECTIVE, effective);
            mLastEffectiveSetting = effective;
        }
        if (!reason.equals(mLastReasonSetting)) {
            putSecureString(KEY_CHARGING_REASON, reason);
            mLastReasonSetting = reason;
        }
        if (mLastGameBypassActive != gameBypassActive) {
            putSecureInt(KEY_BYPASS_GAME_ACTIVE, gameBypassActive);
            mLastGameBypassActive = gameBypassActive;
        }
    }

    @GuardedBy("mLock")
    private void applyDisplayLocked(boolean force) {
        final int hbm = clamp(getSecureInt(KEY_HBM_MODE, 0), 0, 2);
        writeHbmLocked(hbm, force);
        final int cabc = clamp(getSecureInt(KEY_CABC_MODE, 0), 0, 3);
        if (force || mLastCabc != cabc) {
            if (writeNode(CABC_PATH, String.valueOf(cabc))) {
                mLastCabc = cabc;
            }
        }
    }

    @GuardedBy("mLock")
    private void writeHbmLocked(int hbm, boolean force) {
        if (force || mLastHbm != hbm) {
            if (writeNode(HBM_PATH, String.valueOf(hbm))) {
                mLastHbm = hbm;
            }
        }
    }

    @GuardedBy("mLock")
    private void applyGlobalTouchLocked(boolean force) {
        final int dt2w = getSecureInt(KEY_TOUCH_DT2W, 1) != 0 ? 1 : 0;
        if (force || mLastDt2w != dt2w) {
            if (writeNode(GESTURE_CONTROL_PROC, String.valueOf(dt2w))) {
                mLastDt2w = dt2w;
            }
        }
        final int penScan = clamp(getSecureInt(KEY_PEN_SCAN_MODE, 1), 0, 3);
        if (force || mLastPenScan != penScan) {
            if (writeNode(SUPPORT_PEN_PROC, String.valueOf(penScan))) {
                mLastPenScan = penScan;
            }
        }
    }

    @GuardedBy("mLock")
    private void applyGameTouchLocked(boolean force) {
        // Novatek /proc/game_mode is a 2-bit flag (verified in nvt_36xxx.ko + stock ZUXOS):
        // bit 0 (1) = BIGPALM_PEN (stylus palm rejection), bit 1 (2) = BIGPALM_GAME (gaming touch).
        final boolean penPalmActive = getSecureInt(KEY_PEN_PALM_REJECT, 0) != 0;
        final boolean gameTouchActive;
        if (mActiveGamePackage == null) {
            gameTouchActive = false;
        } else {
            final int inSessionTouch = getSecureInt(KEY_GAME_IN_SESSION_TOUCH, -1);
            if (inSessionTouch >= 0) {
                gameTouchActive = inSessionTouch > 0;
            } else {
                final String perTouch = getPerGameValue(mActiveGamePackage, "touch");
                if ("on".equals(perTouch) || "1".equals(perTouch)
                        || "2".equals(perTouch) || "3".equals(perTouch)) {
                    gameTouchActive = true;
                } else if ("off".equals(perTouch) || "0".equals(perTouch)) {
                    gameTouchActive = false;
                } else {
                    // Default ON (matches stock ZUXOS BIGPALM_GAME in full-screen games).
                    gameTouchActive = getSecureInt(KEY_GAME_DEFAULT_TOUCH, 1) != 0;
                }
            }
        }
        final int gameModeVal = (gameTouchActive ? 2 : 0) | (penPalmActive ? 1 : 0);
        if (force || mLastGameTouch != gameModeVal) {
            if (writeNode(GAME_MODE_PROC, String.valueOf(gameModeVal))) {
                mLastGameTouch = gameModeVal;
                Slog.i(TAG, "game_mode=" + gameModeVal
                        + " (gameTouch=" + gameTouchActive
                        + ", penPalm=" + penPalmActive + ")");
            }
        }

        if (mActiveGamePackage == null) {
            if (force || mLastPanelDir != 0) {
                if (writeNode(PANEL_DIRECTION_PROC, "0")) {
                    mLastPanelDir = 0;
                }
            }
            if (force || !"0,0,0,0".equals(mLastEdgeGrid)) {
                if (writeNode(EDGE_GRID_ZONE_PROC, "0,0,0,0")) {
                    mLastEdgeGrid = "0,0,0,0";
                }
            }
            return;
        }

        // Resolve edge rejection: per-game config > default.
        final String perEdge = getPerGameValue(mActiveGamePackage, "edge");
        final int parsedEdge = parseIntOrDefault(perEdge, -1);
        final int edgeMode = clamp(
                parsedEdge >= 0 ? parsedEdge : getSecureInt(KEY_GAME_DEFAULT_EDGE, 1), 0, 2);
        final int rot = getPanelRotationCode();
        final int panelDir;
        final String edgeGrid;
        if (edgeMode == 0) {
            panelDir = 0;
            edgeGrid = "0,0,0,0";
        } else if (edgeMode == 1) {
            panelDir = rot;
            edgeGrid = "0,0,0,0";
        } else {
            panelDir = rot;
            edgeGrid = "1," + rot + ",32,32";
        }
        if (force || mLastPanelDir != panelDir) {
            if (writeNode(PANEL_DIRECTION_PROC, String.valueOf(panelDir))) {
                mLastPanelDir = panelDir;
            }
        }
        if (force || !edgeGrid.equals(mLastEdgeGrid)) {
            if (writeNode(EDGE_GRID_ZONE_PROC, edgeGrid)) {
                mLastEdgeGrid = edgeGrid;
            }
        }
    }

    private int getPanelRotationCode() {
        if (mDisplayManager == null) {
            return 0;
        }
        final Display display = mDisplayManager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) {
            return 0;
        }
        switch (display.getRotation()) {
            case Surface.ROTATION_90:
                return 1;
            case Surface.ROTATION_180:
                return 3;
            case Surface.ROTATION_270:
                return 2;
            case Surface.ROTATION_0:
            default:
                return 0;
        }
    }

    private String getPerGameValue(String packageName, String field) {
        if (packageName == null || field == null) {
            return "follow";
        }
        final String raw = Settings.Secure.getStringForUser(
                mResolver, KEY_GAME_PER_APP_CONFIG, UserHandle.USER_CURRENT);
        if (raw == null || raw.isEmpty()) {
            return "follow";
        }
        try {
            final JSONObject root = new JSONObject(raw);
            final JSONObject obj = root.optJSONObject(packageName);
            if (obj == null) {
                return "follow";
            }
            return obj.optString(field, "follow");
        } catch (Exception e) {
            Slog.w(TAG, "Failed to parse " + KEY_GAME_PER_APP_CONFIG, e);
            return "follow";
        }
    }

    private int getSecureInt(String key, int def) {
        return Settings.Secure.getIntForUser(mResolver, key, def, UserHandle.USER_CURRENT);
    }

    private void putSecureInt(String key, int value) {
        Settings.Secure.putIntForUser(mResolver, key, value, UserHandle.USER_CURRENT);
    }

    private void putSecureString(String key, String value) {
        Settings.Secure.putStringForUser(mResolver, key, value, UserHandle.USER_CURRENT);
    }

    private static int parseIntOrDefault(String s, int def) {
        if (s == null || s.isEmpty() || "follow".equals(s)) {
            return def;
        }
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static boolean writeNode(String path, String value) {
        try (FileWriter fw = new FileWriter(path)) {
            fw.write(value);
            return true;
        } catch (IOException e) {
            Slog.w(TAG, "Failed to write " + value + " to " + path + ": " + e.getMessage());
            return false;
        }
    }
}
