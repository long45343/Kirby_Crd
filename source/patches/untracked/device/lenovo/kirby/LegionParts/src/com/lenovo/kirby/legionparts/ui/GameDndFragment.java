package com.lenovo.kirby.legionparts.ui;

import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class GameDndFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    @Override
    public int getPageTitleRes() {
        return R.string.game_dnd_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_game_dnd_preferences, rootKey);
        bindBool("gs_auto_dnd", LegionSettingsStore.KEY_GS_AUTO_DND, false);
        bindBool("gs_danmaku", LegionSettingsStore.KEY_GS_DANMAKU, true);
        bindBool("gs_no_auto_brightness", LegionSettingsStore.KEY_GS_NO_AUTO_BRIGHTNESS, true);
        bindBool("gs_no_three_screenshot", LegionSettingsStore.KEY_GS_NO_THREE_SCREENSHOT, false);
        bindBool("gs_stay_awake", LegionSettingsStore.KEY_GS_STAY_AWAKE, false);

        bindIntList("gs_calls_mode", LegionSettingsStore.KEY_GS_CALLS_MODE, 0);
        bindIntList("gs_ringer_mode", LegionSettingsStore.KEY_GS_RINGER_MODE, 3);
    }

    private void bindBool(String prefKey, String settingKey, boolean def) {
        SwitchPreferenceCompat sw = findPreference(prefKey);
        sw.setChecked(LegionSettingsStore.getSecureBool(requireContext(), settingKey, def));
        sw.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(requireContext(), settingKey, (Boolean) newVal);
            return true;
        });
    }

    private void bindIntList(String prefKey, String settingKey, int def) {
        ListPreference lp = findPreference(prefKey);
        lp.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        lp.setValue(String.valueOf(LegionSettingsStore.getSecureInt(requireContext(), settingKey, def)));
        lp.setOnPreferenceChangeListener((p, newVal) -> {
            String v = (String) newVal;
            LegionSettingsStore.putSecureInt(requireContext(), settingKey, Integer.parseInt(v));
            return true;
        });
    }
}
