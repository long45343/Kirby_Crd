package com.lenovo.kirby.legionparts.ui;

import android.app.AlertDialog;
import android.content.ContentResolver;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class MainFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    private Preference mHbmPref;
    private ListPreference mCabcPref;

    private final ContentObserver mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            refreshSummaries();
        }
    };

    @Override
    public int getPageTitleRes() {
        return R.string.legion_pad_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_main_preferences, rootKey);

        findPreference("entry_gamespace").setOnPreferenceClickListener(p -> {
            navigate(new GameSpaceFragment());
            return true;
        });
        findPreference("entry_battery_care").setOnPreferenceClickListener(p -> {
            navigate(new BatteryCareFragment());
            return true;
        });
        findPreference("entry_accessories").setOnPreferenceClickListener(p -> {
            navigate(new AccessoriesFragment());
            return true;
        });

        mHbmPref = findPreference("entry_hbm");
        mHbmPref.setOnPreferenceClickListener(p -> {
            showHbmDialog();
            return true;
        });

        mCabcPref = findPreference("pref_cabc_mode");
        mCabcPref.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        mCabcPref.setOnPreferenceChangeListener((p, newVal) -> {
            int mode = Integer.parseInt((String) newVal);
            LegionSettingsStore.putSecureInt(requireContext(), LegionSettingsStore.KEY_CABC_MODE, mode);
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        ContentResolver cr = requireContext().getContentResolver();
        cr.registerContentObserver(
                Settings.Secure.getUriFor(LegionSettingsStore.KEY_HBM_MODE),
                false, mObserver, UserHandle.USER_ALL);
        cr.registerContentObserver(
                Settings.Secure.getUriFor(LegionSettingsStore.KEY_CABC_MODE),
                false, mObserver, UserHandle.USER_ALL);
        refreshSummaries();
    }

    @Override
    public void onPause() {
        super.onPause();
        requireContext().getContentResolver().unregisterContentObserver(mObserver);
    }

    private void refreshSummaries() {
        if (!isAdded()) return;
        int hbm = LegionSettingsStore.getSecureInt(requireContext(), LegionSettingsStore.KEY_HBM_MODE, 0);
        mHbmPref.setSummary(getHbmLabel(hbm));
        int cabc = LegionSettingsStore.getSecureInt(requireContext(), LegionSettingsStore.KEY_CABC_MODE, 0);
        mCabcPref.setValue(String.valueOf(cabc));
    }

    private int getHbmLabel(int mode) {
        if (mode == 1) return R.string.hbm_level_1;
        if (mode == 2) return R.string.hbm_level_2;
        return R.string.hbm_level_0;
    }

    private void showHbmDialog() {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_hbm_picker, null, false);
        RadioGroup group = view.findViewById(R.id.hbm_radio_group);
        MaterialSwitch autoOff = view.findViewById(R.id.hbm_auto_off_switch);

        int current = LegionSettingsStore.getSecureInt(
                requireContext(), LegionSettingsStore.KEY_HBM_MODE, 0);
        ((RadioButton) view.findViewById(
                current == 2 ? R.id.hbm_level_2
                        : current == 1 ? R.id.hbm_level_1
                        : R.id.hbm_off)).setChecked(true);
        autoOff.setChecked(LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_HBM_AUTO_OFF, true));

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.hbm_title)
                .setView(view)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    int checkedId = group.getCheckedRadioButtonId();
                    int mode = checkedId == R.id.hbm_level_2 ? 2
                            : checkedId == R.id.hbm_level_1 ? 1 : 0;
                    LegionSettingsStore.putSecureInt(
                            requireContext(), LegionSettingsStore.KEY_HBM_MODE, mode);
                    LegionSettingsStore.putSecureBool(
                            requireContext(), LegionSettingsStore.KEY_HBM_AUTO_OFF, autoOff.isChecked());
                    mHbmPref.setSummary(getHbmLabel(mode));
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void navigate(androidx.fragment.app.Fragment fragment) {
        if (getActivity() instanceof LegionPartsActivity) {
            ((LegionPartsActivity) getActivity()).navigateTo(fragment);
        }
    }
}
