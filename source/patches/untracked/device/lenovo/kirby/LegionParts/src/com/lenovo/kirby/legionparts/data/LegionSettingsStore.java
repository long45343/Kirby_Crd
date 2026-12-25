package com.lenovo.kirby.legionparts.data;

import android.content.ContentResolver;
import android.content.Context;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.provider.Settings;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single typed access layer for all LegionParts / GameSpace / KirbyChargingController keys.
 * Never writes directly to /sys or /proc.
 */
public final class LegionSettingsStore {
    public static final String KEY_BYPASS_MANUAL = "kirby_bypass_manual";
    public static final String KEY_BYPASS_GAME_AUTO = "kirby_bypass_game_auto";
    public static final String KEY_BYPASS_GAME_OVERRIDE = "kirby_bypass_game_override";
    public static final String KEY_BYPASS_GAME_ACTIVE = "kirby_bypass_game_active";
    public static final String KEY_BYPASS_UNPLUG_AUTO_OFF = "kirby_bypass_unplug_auto_off";
    public static final String KEY_BYPASS_RESUME_LEVEL = "kirby_bypass_resume_level";
    public static final String KEY_CHARGE_LIMIT_ENABLED = "kirby_charge_limit_enabled";
    public static final String KEY_CHARGE_LIMIT_LEVEL = "kirby_charge_limit_level";
    public static final String KEY_CHARGING_EFFECTIVE = "kirby_charging_effective";
    public static final String KEY_CHARGING_REASON = "kirby_charging_reason";

    public static final String KEY_HBM_MODE = "kirby_hbm_mode";
    public static final String KEY_HBM_AUTO_OFF = "kirby_hbm_auto_off";
    public static final String KEY_CABC_MODE = "kirby_cabc_mode";
    public static final String KEY_TOUCH_DT2W = "kirby_touch_dt2w";
    public static final String KEY_PEN_SCAN_MODE = "kirby_pen_scan_mode";
    public static final String KEY_PEN_PALM_REJECT = "kirby_pen_palm_reject";

    public static final String KEY_GAME_DEFAULT_PERF = "kirby_game_default_perf";
    public static final String KEY_GAME_DEFAULT_TOUCH = "kirby_game_default_touch";
    public static final String KEY_GAME_DEFAULT_EDGE = "kirby_game_default_edge";
    public static final String KEY_GAME_PER_APP_CONFIG = "kirby_game_per_app_config";

    public static final String KEY_GS_AUTO_DND = "kirby_gs_auto_dnd";
    public static final String KEY_GS_DANMAKU = "kirby_gs_danmaku";
    public static final String KEY_GS_NO_AUTO_BRIGHTNESS = "kirby_gs_no_auto_brightness";
    public static final String KEY_GS_NO_THREE_SCREENSHOT = "kirby_gs_no_three_screenshot";
    public static final String KEY_GS_STAY_AWAKE = "kirby_gs_stay_awake";
    public static final String KEY_GS_SHOW_FPS = "kirby_gs_show_fps";
    public static final String KEY_GS_BRIGHTNESS_BAR = "kirby_gs_brightness_bar";
    public static final String KEY_GS_FPS_GRAPH = "kirby_gs_fps_graph";
    public static final String KEY_GS_CALLS_MODE = "kirby_gs_calls_mode";
    public static final String KEY_GS_RINGER_MODE = "kirby_gs_ringer_mode";
    public static final String KEY_GS_ICON_IDLE_ALPHA = "kirby_gs_icon_idle_alpha";

    public static final String KEY_GAME_LIST = "gamespace_game_list";
    public static final String KEY_DENIED_LIST = "gamespace_denied_list";

    public static final String PROP_GAME_MODE = "sys.kirby.game_mode";
    public static final String PROP_FOLIO_LID = "persist.sys.kirby.folio_lid_enabled";

    private LegionSettingsStore() {}

    public static int getSecureInt(Context ctx, String key, int def) {
        return Settings.Secure.getIntForUser(
                ctx.getContentResolver(), key, def, UserHandle.USER_CURRENT);
    }

    public static void putSecureInt(Context ctx, String key, int value) {
        Settings.Secure.putIntForUser(
                ctx.getContentResolver(), key, value, UserHandle.USER_CURRENT);
    }

    public static boolean getSecureBool(Context ctx, String key, boolean def) {
        return getSecureInt(ctx, key, def ? 1 : 0) != 0;
    }

    public static void putSecureBool(Context ctx, String key, boolean value) {
        putSecureInt(ctx, key, value ? 1 : 0);
    }

    public static String getSecureString(Context ctx, String key, String def) {
        String v = Settings.Secure.getStringForUser(
                ctx.getContentResolver(), key, UserHandle.USER_CURRENT);
        return v != null ? v : def;
    }

    public static int getGameModeProp() {
        return SystemProperties.getInt(PROP_GAME_MODE, 0);
    }

    public static void setGameModeProp(int mode) {
        SystemProperties.set(PROP_GAME_MODE, String.valueOf(mode));
    }

    public static boolean isFolioLidEnabled() {
        return !"0".equals(SystemProperties.get(PROP_FOLIO_LID, "1"));
    }

    public static void setFolioLidEnabled(boolean enabled) {
        SystemProperties.set(PROP_FOLIO_LID, enabled ? "1" : "0");
    }

    public static Map<String, Integer> getUserGames(Context ctx) {
        Map<String, Integer> map = new LinkedHashMap<>();
        String raw = Settings.System.getStringForUser(
                ctx.getContentResolver(), KEY_GAME_LIST, UserHandle.USER_CURRENT);
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        for (String entry : raw.split(";")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) continue;
            String[] parts = trimmed.split("=", 2);
            String pkg = parts[0].trim();
            if (pkg.isEmpty()) continue;
            int mode = 2;
            if (parts.length == 2) {
                try {
                    mode = Integer.parseInt(parts[1].trim());
                } catch (NumberFormatException ignored) {}
            }
            map.put(pkg, mode);
        }
        return map;
    }

    public static void saveUserGames(Context ctx, Map<String, Integer> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            if (sb.length() > 0) sb.append(';');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        Settings.System.putStringForUser(
                ctx.getContentResolver(), KEY_GAME_LIST, sb.toString(), UserHandle.USER_CURRENT);
    }

    public static void addGame(Context ctx, String packageName) {
        Map<String, Integer> games = getUserGames(ctx);
        if (!games.containsKey(packageName)) {
            int defaultPerf = getSecureInt(ctx, KEY_GAME_DEFAULT_PERF, 2);
            games.put(packageName, defaultPerf);
            saveUserGames(ctx, games);
        }
        Set<String> denied = getDeniedList(ctx);
        if (denied.remove(packageName)) {
            saveDeniedList(ctx, denied);
        }
    }

    public static void removeGame(Context ctx, String packageName) {
        Map<String, Integer> games = getUserGames(ctx);
        if (games.remove(packageName) != null) {
            saveUserGames(ctx, games);
        }
        Set<String> denied = getDeniedList(ctx);
        if (denied.add(packageName)) {
            saveDeniedList(ctx, denied);
        }
        removePerGameConfig(ctx, packageName);
    }

    public static void setGameModeInList(Context ctx, String packageName, int mode) {
        Map<String, Integer> games = getUserGames(ctx);
        if (games.containsKey(packageName)) {
            games.put(packageName, mode);
            saveUserGames(ctx, games);
        }
    }

    private static Set<String> getDeniedList(Context ctx) {
        Set<String> set = new LinkedHashSet<>();
        String raw = Settings.System.getStringForUser(
                ctx.getContentResolver(), KEY_DENIED_LIST, UserHandle.USER_CURRENT);
        if (raw == null || raw.isEmpty()) return set;
        for (String s : raw.split(";")) {
            String t = s.trim();
            if (!t.isEmpty()) set.add(t);
        }
        return set;
    }

    private static void saveDeniedList(Context ctx, Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) {
            if (sb.length() > 0) sb.append(';');
            sb.append(s);
        }
        Settings.System.putStringForUser(
                ctx.getContentResolver(), KEY_DENIED_LIST, sb.toString(), UserHandle.USER_CURRENT);
    }

    public static String getPerGameValue(Context ctx, String packageName, String field) {
        JSONObject root = readPerAppRoot(ctx);
        JSONObject obj = root.optJSONObject(packageName);
        if (obj == null) return "follow";
        return obj.optString(field, "follow");
    }

    public static void setPerGameValue(
            Context ctx, String packageName, String field, String value) {
        JSONObject root = readPerAppRoot(ctx);
        try {
            JSONObject obj = root.optJSONObject(packageName);
            if (obj == null) {
                obj = new JSONObject();
            }
            if (value == null || "follow".equals(value)) {
                obj.remove(field);
            } else {
                obj.put(field, value);
            }
            if (obj.length() == 0) {
                root.remove(packageName);
            } else {
                root.put(packageName, obj);
            }
            writePerAppRoot(ctx, root);
        } catch (Exception ignored) {}
    }

    public static int countPerGameOverrides(Context ctx, String packageName) {
        JSONObject root = readPerAppRoot(ctx);
        JSONObject obj = root.optJSONObject(packageName);
        if (obj == null) return 0;
        int count = 0;
        for (String field : new String[]{"bypass", "perf", "touch", "edge", "dnd"}) {
            String v = obj.optString(field, "follow");
            if (!"follow".equals(v)) count++;
        }
        return count;
    }

    private static void removePerGameConfig(Context ctx, String packageName) {
        JSONObject root = readPerAppRoot(ctx);
        if (root.remove(packageName) != null) {
            writePerAppRoot(ctx, root);
        }
    }

    private static JSONObject readPerAppRoot(Context ctx) {
        String raw = getSecureString(ctx, KEY_GAME_PER_APP_CONFIG, "");
        if (raw.isEmpty()) return new JSONObject();
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void writePerAppRoot(Context ctx, JSONObject root) {
        ContentResolver resolver = ctx.getContentResolver();
        Settings.Secure.putStringForUser(
                resolver, KEY_GAME_PER_APP_CONFIG,
                root.length() == 0 ? "" : root.toString(),
                UserHandle.USER_CURRENT);
    }

    public static List<String> getSortedGamePackages(Context ctx) {
        return new ArrayList<>(getUserGames(ctx).keySet());
    }
}
