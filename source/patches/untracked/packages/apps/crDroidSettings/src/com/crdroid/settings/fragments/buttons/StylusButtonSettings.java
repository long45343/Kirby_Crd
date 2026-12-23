/*
 * Copyright (C) 2026 crDroid Android Project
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

package com.crdroid.settings.fragments.buttons;

import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.internal.logging.nano.MetricsProto;
import com.android.settings.R;
import com.android.settings.SettingsPreferenceFragment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class StylusButtonSettings extends SettingsPreferenceFragment implements
        Preference.OnPreferenceChangeListener, Preference.OnPreferenceClickListener {

    private static final String KEY_CUSTOM_ENABLED = "stylus_btn_custom_enabled";
    private static final String KEY_HAPTIC_FEEDBACK = "stylus_btn_haptic_feedback";

    private static final int ACTION_BACK = 6;
    private static final int ACTION_UNDO = 2;
    private static final int ACTION_SCREENSHOT = 10;
    private static final int ACTION_PARTIAL_SCREENSHOT = 11;
    private static final int ACTION_OPEN_NOTES = 12;
    private static final int ACTION_LAUNCH_APP = 26;
    private static final int ACTION_CUSTOM_KEY = 27;

    private static final String[] ACTION_KEYS = {
            "stylus_btn_single_action",
            "stylus_btn_double_action",
            "stylus_btn_triple_action",
            "stylus_btn_long_action",
            "stylus_btn_press_action",
    };

    private static final String[] EXTRA_PREF_KEYS = {
            "stylus_btn_single_extra",
            "stylus_btn_double_extra",
            "stylus_btn_triple_extra",
            "stylus_btn_long_extra",
            "stylus_btn_press_extra",
    };

    private static final String[] APP_SETTING_KEYS = {
            "stylus_btn_single_app",
            "stylus_btn_double_app",
            "stylus_btn_triple_app",
            "stylus_btn_long_app",
            "stylus_btn_press_app",
    };

    private static final String[] KEY_SETTING_KEYS = {
            "stylus_btn_single_key",
            "stylus_btn_double_key",
            "stylus_btn_triple_key",
            "stylus_btn_long_key",
            "stylus_btn_press_key",
    };

    private static final int[] DEFAULT_ACTIONS = {
            ACTION_BACK,               // Single click (0x0c0600 -> F17)
            ACTION_UNDO,               // Double click (0x0c0601 -> F18)
            ACTION_SCREENSHOT,         // Triple click (0x0c0602 -> F19)
            ACTION_PARTIAL_SCREENSHOT, // Long press   (0x0c0603 -> F20)
            ACTION_OPEN_NOTES,         // Hold + tap   (0x0c0604 -> F21)
    };

    private static final int[] CUSTOM_KEY_CODES = {
            KeyEvent.KEYCODE_E,
            KeyEvent.KEYCODE_B,
            KeyEvent.KEYCODE_P,
            KeyEvent.KEYCODE_L,
            KeyEvent.KEYCODE_S,
            KeyEvent.KEYCODE_Z,
            KeyEvent.KEYCODE_Y,
            KeyEvent.KEYCODE_C,
            KeyEvent.KEYCODE_V,
            KeyEvent.KEYCODE_X,
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_D,
            KeyEvent.KEYCODE_F,
            KeyEvent.KEYCODE_G,
            KeyEvent.KEYCODE_H,
            KeyEvent.KEYCODE_I,
            KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_N,
            KeyEvent.KEYCODE_R,
            KeyEvent.KEYCODE_T,
            KeyEvent.KEYCODE_W,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_TAB,
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_FORWARD_DEL,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_MOVE_HOME,
            KeyEvent.KEYCODE_MOVE_END,
            KeyEvent.KEYCODE_LEFT_BRACKET,
            KeyEvent.KEYCODE_RIGHT_BRACKET,
            KeyEvent.KEYCODE_F1,
            KeyEvent.KEYCODE_F2,
            KeyEvent.KEYCODE_F3,
            KeyEvent.KEYCODE_F4,
            KeyEvent.KEYCODE_F5,
            KeyEvent.KEYCODE_F6,
            KeyEvent.KEYCODE_F7,
            KeyEvent.KEYCODE_F8,
            KeyEvent.KEYCODE_F9,
            KeyEvent.KEYCODE_F10,
            KeyEvent.KEYCODE_F11,
            KeyEvent.KEYCODE_F12,
    };

    private static final String[] CUSTOM_KEY_LABELS = {
            "E (Eraser)",
            "B (Brush)",
            "P (Pen)",
            "L (Lasso / Line)",
            "S (Select / Save)",
            "Z",
            "Y",
            "C",
            "V",
            "X",
            "A",
            "D",
            "F",
            "G",
            "H",
            "I",
            "M",
            "N",
            "R",
            "T",
            "W",
            "Space",
            "Enter",
            "Escape",
            "Tab",
            "Backspace",
            "Delete",
            "Arrow Up",
            "Arrow Down",
            "Arrow Left",
            "Arrow Right",
            "Page Up",
            "Page Down",
            "Home",
            "End",
            "[ (Brush size -)",
            "] (Brush size +)",
            "F1",
            "F2",
            "F3",
            "F4",
            "F5",
            "F6",
            "F7",
            "F8",
            "F9",
            "F10",
            "F11",
            "F12",
    };

    private final ListPreference[] mActionPrefs = new ListPreference[ACTION_KEYS.length];
    private final Preference[] mExtraPrefs = new Preference[EXTRA_PREF_KEYS.length];

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        addPreferencesFromResource(R.xml.stylus_button_settings);

        final ContentResolver resolver = getActivity().getContentResolver();
        for (int i = 0; i < ACTION_KEYS.length; i++) {
            mActionPrefs[i] = findPreference(ACTION_KEYS[i]);
            mExtraPrefs[i] = findPreference(EXTRA_PREF_KEYS[i]);

            int action = Settings.System.getIntForUser(resolver,
                    ACTION_KEYS[i], DEFAULT_ACTIONS[i], UserHandle.USER_CURRENT);
            if (mActionPrefs[i] != null) {
                mActionPrefs[i].setValue(Integer.toString(action));
                mActionPrefs[i].setSummary(mActionPrefs[i].getEntry());
                mActionPrefs[i].setOnPreferenceChangeListener(this);
            }
            if (mExtraPrefs[i] != null) {
                mExtraPrefs[i].setOnPreferenceClickListener(this);
                updateExtraPreference(i, action);
            }
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        final String key = preference.getKey();
        for (int i = 0; i < ACTION_KEYS.length; i++) {
            if (ACTION_KEYS[i].equals(key)) {
                int action = Integer.parseInt((String) newValue);
                Settings.System.putIntForUser(getActivity().getContentResolver(),
                        ACTION_KEYS[i], action, UserHandle.USER_CURRENT);
                int idx = mActionPrefs[i].findIndexOfValue((String) newValue);
                if (idx >= 0) {
                    mActionPrefs[i].setSummary(mActionPrefs[i].getEntries()[idx]);
                }
                updateExtraPreference(i, action);
                if (action == ACTION_LAUNCH_APP) {
                    showAppPickerDialog(i);
                } else if (action == ACTION_CUSTOM_KEY) {
                    showCustomKeyDialog(i);
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        final String key = preference.getKey();
        for (int i = 0; i < EXTRA_PREF_KEYS.length; i++) {
            if (EXTRA_PREF_KEYS[i].equals(key)) {
                int action = Settings.System.getIntForUser(getActivity().getContentResolver(),
                        ACTION_KEYS[i], DEFAULT_ACTIONS[i], UserHandle.USER_CURRENT);
                if (action == ACTION_LAUNCH_APP) {
                    showAppPickerDialog(i);
                    return true;
                } else if (action == ACTION_CUSTOM_KEY) {
                    showCustomKeyDialog(i);
                    return true;
                }
            }
        }
        return false;
    }

    private void updateExtraPreference(int slot, int action) {
        final Preference extra = mExtraPrefs[slot];
        if (extra == null) {
            return;
        }
        final ContentResolver resolver = getActivity().getContentResolver();
        if (action == ACTION_LAUNCH_APP) {
            extra.setVisible(true);
            extra.setTitle(R.string.stylus_select_app_title);
            String pkg = Settings.System.getStringForUser(resolver,
                    APP_SETTING_KEYS[slot], UserHandle.USER_CURRENT);
            extra.setSummary(resolveAppLabel(pkg));
        } else if (action == ACTION_CUSTOM_KEY) {
            extra.setVisible(true);
            extra.setTitle(R.string.stylus_select_key_title);
            int keyCode = Settings.System.getIntForUser(resolver,
                    KEY_SETTING_KEYS[slot], KeyEvent.KEYCODE_E, UserHandle.USER_CURRENT);
            extra.setSummary(resolveKeyLabel(keyCode));
        } else {
            extra.setVisible(false);
        }
    }

    private CharSequence resolveAppLabel(String pkg) {
        if (TextUtils.isEmpty(pkg)) {
            return getString(R.string.stylus_app_not_selected);
        }
        try {
            PackageManager pm = getActivity().getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai);
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private String resolveKeyLabel(int keyCode) {
        for (int i = 0; i < CUSTOM_KEY_CODES.length; i++) {
            if (CUSTOM_KEY_CODES[i] == keyCode) {
                return CUSTOM_KEY_LABELS[i];
            }
        }
        String raw = KeyEvent.keyCodeToString(keyCode);
        if (raw != null && raw.startsWith("KEYCODE_")) {
            return raw.substring("KEYCODE_".length());
        }
        return Integer.toString(keyCode);
    }

    private void showCustomKeyDialog(final int slot) {
        final ContentResolver resolver = getActivity().getContentResolver();
        int curKey = Settings.System.getIntForUser(resolver,
                KEY_SETTING_KEYS[slot], KeyEvent.KEYCODE_E, UserHandle.USER_CURRENT);
        int checked = 0;
        for (int i = 0; i < CUSTOM_KEY_CODES.length; i++) {
            if (CUSTOM_KEY_CODES[i] == curKey) {
                checked = i;
                break;
            }
        }
        new AlertDialog.Builder(getActivity())
                .setTitle(R.string.stylus_select_key_title)
                .setSingleChoiceItems(CUSTOM_KEY_LABELS, checked, (dialog, which) -> {
                    int selectedCode = CUSTOM_KEY_CODES[which];
                    Settings.System.putIntForUser(resolver,
                            KEY_SETTING_KEYS[slot], selectedCode, UserHandle.USER_CURRENT);
                    updateExtraPreference(slot, ACTION_CUSTOM_KEY);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static class AppEntry implements Comparable<AppEntry> {
        final String packageName;
        final String label;
        final Drawable icon;

        AppEntry(String packageName, String label, Drawable icon) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
        }

        @Override
        public int compareTo(AppEntry other) {
            int cmp = label.compareToIgnoreCase(other.label);
            return cmp != 0 ? cmp : packageName.compareTo(other.packageName);
        }
    }

    private void showAppPickerDialog(final int slot) {
        final Context context = getActivity();
        if (context == null) {
            return;
        }
        final PackageManager pm = context.getPackageManager();
        final Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        final List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);

        final List<AppEntry> entries = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : resolveInfos) {
            if (ri.activityInfo == null) {
                continue;
            }
            String pkg = ri.activityInfo.packageName;
            if (!seen.add(pkg)) {
                continue;
            }
            CharSequence label = ri.loadLabel(pm);
            Drawable icon = ri.loadIcon(pm);
            entries.add(new AppEntry(pkg, label != null ? label.toString() : pkg, icon));
        }
        Collections.sort(entries);

        final ArrayAdapter<AppEntry> adapter = new ArrayAdapter<AppEntry>(
                context, android.R.layout.select_dialog_item, android.R.id.text1, entries) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View view = super.getView(position, convertView, parent);
                TextView tv = view.findViewById(android.R.id.text1);
                AppEntry item = getItem(position);
                if (item != null && tv != null) {
                    tv.setText(item.label);
                    if (item.icon != null) {
                        int size = (int) (32 * context.getResources().getDisplayMetrics().density);
                        item.icon.setBounds(0, 0, size, size);
                        tv.setCompoundDrawablesRelative(item.icon, null, null, null);
                        tv.setCompoundDrawablePadding(
                                (int) (12 * context.getResources().getDisplayMetrics().density));
                    }
                }
                return view;
            }
        };

        new AlertDialog.Builder(context)
                .setTitle(R.string.stylus_select_app_title)
                .setAdapter(adapter, (dialog, which) -> {
                    AppEntry selected = entries.get(which);
                    Settings.System.putStringForUser(context.getContentResolver(),
                            APP_SETTING_KEYS[slot], selected.packageName, UserHandle.USER_CURRENT);
                    updateExtraPreference(slot, ACTION_LAUNCH_APP);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    public static void reset(Context mContext) {
        ContentResolver resolver = mContext.getContentResolver();
        Settings.System.putIntForUser(resolver, KEY_CUSTOM_ENABLED, 1, UserHandle.USER_CURRENT);
        Settings.System.putIntForUser(resolver, KEY_HAPTIC_FEEDBACK, 1, UserHandle.USER_CURRENT);
        for (int i = 0; i < ACTION_KEYS.length; i++) {
            Settings.System.putIntForUser(resolver,
                    ACTION_KEYS[i], DEFAULT_ACTIONS[i], UserHandle.USER_CURRENT);
            Settings.System.putStringForUser(resolver,
                    APP_SETTING_KEYS[i], "", UserHandle.USER_CURRENT);
            Settings.System.putIntForUser(resolver,
                    KEY_SETTING_KEYS[i], KeyEvent.KEYCODE_E, UserHandle.USER_CURRENT);
        }
    }

    @Override
    public int getMetricsCategory() {
        return MetricsProto.MetricsEvent.CRDROID_SETTINGS;
    }
}
