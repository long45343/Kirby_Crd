package com.lenovo.kirby.legionparts.ui;

import android.content.ContentResolver;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class BypassChargingFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    private MainSwitchPreference mMainSwitch;
    private Preference mStatusPref;
    private SwitchPreferenceCompat mGameAuto;
    private SwitchPreferenceCompat mUnplugOff;
    private ListPreference mResumeLevel;
    private boolean mUpdating;

    private final ContentObserver mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            refreshState();
        }
    };

    @Override
    public int getPageTitleRes() {
        return R.string.bypass_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_bypass_preferences, rootKey);
        mMainSwitch = findPreference("bypass_main_switch");
        mStatusPref = findPreference("bypass_live_status");
        mGameAuto = findPreference("bypass_game_auto");
        mUnplugOff = findPreference("bypass_unplug_auto_off");
        mResumeLevel = findPreference("bypass_resume_level");

        mMainSwitch.addOnSwitchChangeListener((btn, isChecked) -> {
            if (mUpdating) return;
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_BYPASS_MANUAL, isChecked);
            refreshState();
        });

        mGameAuto.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_BYPASS_GAME_AUTO, (Boolean) newVal);
            return true;
        });

        mUnplugOff.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_BYPASS_UNPLUG_AUTO_OFF, (Boolean) newVal);
            return true;
        });

        mResumeLevel.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        mResumeLevel.setOnPreferenceChangeListener((p, newVal) -> {
            String v = (String) newVal;
            LegionSettingsStore.putSecureInt(
                    requireContext(), LegionSettingsStore.KEY_BYPASS_RESUME_LEVEL, Integer.parseInt(v));
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        ContentResolver cr = requireContext().getContentResolver();
        for (String key : new String[]{
                LegionSettingsStore.KEY_BYPASS_MANUAL,
                LegionSettingsStore.KEY_CHARGING_REASON,
                LegionSettingsStore.KEY_CHARGING_EFFECTIVE}) {
            cr.registerContentObserver(
                    Settings.Secure.getUriFor(key), false, mObserver, UserHandle.USER_ALL);
        }
        refreshState();
    }

    @Override
    public void onPause() {
        super.onPause();
        requireContext().getContentResolver().unregisterContentObserver(mObserver);
    }

    private void refreshState() {
        if (!isAdded()) return;
        mUpdating = true;
        boolean manual = LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_BYPASS_MANUAL, false);
        mMainSwitch.setChecked(manual);
        mUpdating = false;

        mGameAuto.setChecked(LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_BYPASS_GAME_AUTO, true));
        mUnplugOff.setChecked(LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_BYPASS_UNPLUG_AUTO_OFF, true));
        mResumeLevel.setValue(String.valueOf(LegionSettingsStore.getSecureInt(
                requireContext(), LegionSettingsStore.KEY_BYPASS_RESUME_LEVEL, 20)));

        String reason = LegionSettingsStore.getSecureString(
                requireContext(), LegionSettingsStore.KEY_CHARGING_REASON, "normal");
        mStatusPref.setSummary(reasonToLabel(reason));
    }

    private int reasonToLabel(String reason) {
        switch (reason) {
            case "bypass_manual":
                return R.string.bypass_state_manual;
            case "bypass_game":
                return R.string.bypass_state_game;
            case "low_battery_resume":
                return R.string.bypass_state_low_batt;
            case "unplugged":
                return R.string.bypass_state_unplugged;
            case "charge_limit":
                return R.string.bypass_state_limit;
            default:
                return R.string.bypass_state_off;
        }
    }
}
