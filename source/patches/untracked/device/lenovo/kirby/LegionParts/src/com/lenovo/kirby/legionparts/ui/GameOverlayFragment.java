package com.lenovo.kirby.legionparts.ui;

import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class GameOverlayFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    @Override
    public int getPageTitleRes() {
        return R.string.game_overlay_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_game_overlay_preferences, rootKey);
        bindBool("gs_show_fps", LegionSettingsStore.KEY_GS_SHOW_FPS, false);
        bindBool("gs_fps_graph", LegionSettingsStore.KEY_GS_FPS_GRAPH, true);
        bindBool("gs_brightness_bar", LegionSettingsStore.KEY_GS_BRIGHTNESS_BAR, true);

        ListPreference alpha = findPreference("gs_icon_idle_alpha");
        alpha.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        alpha.setValue(String.valueOf(LegionSettingsStore.getSecureInt(
                requireContext(), LegionSettingsStore.KEY_GS_ICON_IDLE_ALPHA, 25)));
        alpha.setOnPreferenceChangeListener((p, newVal) -> {
            String v = (String) newVal;
            LegionSettingsStore.putSecureInt(
                    requireContext(), LegionSettingsStore.KEY_GS_ICON_IDLE_ALPHA, Integer.parseInt(v));
            return true;
        });
    }

    private void bindBool(String prefKey, String settingKey, boolean def) {
        SwitchPreferenceCompat sw = findPreference(prefKey);
        sw.setChecked(LegionSettingsStore.getSecureBool(requireContext(), settingKey, def));
        sw.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(requireContext(), settingKey, (Boolean) newVal);
            return true;
        });
    }
}
