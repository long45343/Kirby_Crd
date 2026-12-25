package com.lenovo.kirby.legionparts.ui;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class AccessoriesFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    private static final String ACTION_STYLUS_BUTTONS = "com.crdroid.settings.STYLUS_BUTTON_SETTINGS";

    private SwitchPreferenceCompat mPenScan;
    private SwitchPreferenceCompat mPenPalm;
    private SwitchPreferenceCompat mFolio;
    private SwitchPreferenceCompat mDt2w;

    @Override
    public int getPageTitleRes() {
        return R.string.accessories_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_accessories_preferences, rootKey);

        findPreference("stylus_buttons").setOnPreferenceClickListener(p -> {
            try {
                startActivity(new Intent(ACTION_STYLUS_BUTTONS));
            } catch (Exception e) {
                Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_SHORT).show();
            }
            return true;
        });

        mPenScan = findPreference("pen_scan_mode");
        mPenScan.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureInt(
                    requireContext(), LegionSettingsStore.KEY_PEN_SCAN_MODE,
                    ((Boolean) newVal) ? 1 : 0);
            return true;
        });

        mPenPalm = findPreference("pen_palm_reject");
        mPenPalm.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_PEN_PALM_REJECT, (Boolean) newVal);
            return true;
        });

        mFolio = findPreference("folio_lid_enabled");
        mFolio.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.setFolioLidEnabled((Boolean) newVal);
            return true;
        });

        mDt2w = findPreference("touch_dt2w");
        mDt2w.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_TOUCH_DT2W, (Boolean) newVal);
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mPenScan != null) {
            mPenScan.setChecked(LegionSettingsStore.getSecureInt(
                    requireContext(), LegionSettingsStore.KEY_PEN_SCAN_MODE, 1) != 0);
        }
        if (mPenPalm != null) {
            mPenPalm.setChecked(LegionSettingsStore.getSecureBool(
                    requireContext(), LegionSettingsStore.KEY_PEN_PALM_REJECT, false));
        }
        if (mFolio != null) {
            mFolio.setChecked(LegionSettingsStore.isFolioLidEnabled());
        }
        if (mDt2w != null) {
            mDt2w.setChecked(LegionSettingsStore.getSecureBool(
                    requireContext(), LegionSettingsStore.KEY_TOUCH_DT2W, true));
        }
    }
}
