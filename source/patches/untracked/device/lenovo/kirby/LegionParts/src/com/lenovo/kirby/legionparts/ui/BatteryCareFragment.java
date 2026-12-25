package com.lenovo.kirby.legionparts.ui;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import androidx.preference.ListPreference;

import com.android.settingslib.widget.LayoutPreference;
import com.android.settingslib.widget.MainSwitchPreference;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.BatteryTelemetryReader;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class BatteryCareFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    private static final long POLL_INTERVAL_MS = 2000L;

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private LayoutPreference mDualCellCard;
    private MainSwitchPreference mLimitSwitch;
    private ListPreference mLimitLevel;
    private boolean mUpdating;

    private final Runnable mPollRunnable = new Runnable() {
        @Override
        public void run() {
            refreshTelemetry();
            mHandler.postDelayed(this, POLL_INTERVAL_MS);
        }
    };

    @Override
    public int getPageTitleRes() {
        return R.string.battery_care_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_battery_preferences, rootKey);
        mDualCellCard = findPreference("dual_cell_card");
        mLimitSwitch = findPreference("charge_limit_switch");
        mLimitLevel = findPreference("charge_limit_level");

        mLimitSwitch.addOnSwitchChangeListener((btn, isChecked) -> {
            if (mUpdating) return;
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_CHARGE_LIMIT_ENABLED, isChecked);
            mLimitLevel.setEnabled(isChecked);
        });

        mLimitLevel.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        mLimitLevel.setOnPreferenceChangeListener((p, newVal) -> {
            String v = (String) newVal;
            LegionSettingsStore.putSecureInt(
                    requireContext(), LegionSettingsStore.KEY_CHARGE_LIMIT_LEVEL, Integer.parseInt(v));
            return true;
        });

        findPreference("jump_to_bypass").setOnPreferenceClickListener(p -> {
            if (getActivity() instanceof LegionPartsActivity) {
                ((LegionPartsActivity) getActivity()).navigateTo(new BypassChargingFragment());
            }
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        mUpdating = true;
        boolean enabled = LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_CHARGE_LIMIT_ENABLED, false);
        mLimitSwitch.setChecked(enabled);
        mLimitLevel.setEnabled(enabled);
        mLimitLevel.setValue(String.valueOf(LegionSettingsStore.getSecureInt(
                requireContext(), LegionSettingsStore.KEY_CHARGE_LIMIT_LEVEL, 80)));
        mUpdating = false;

        refreshTelemetry();
        mHandler.postDelayed(mPollRunnable, POLL_INTERVAL_MS);
    }

    @Override
    public void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mPollRunnable);
    }

    private void refreshTelemetry() {
        if (!isAdded() || mDualCellCard == null) return;
        BatteryTelemetryReader.Snapshot snap = BatteryTelemetryReader.read();
        bindCell(snap.fg1, R.id.fg1_soh, R.id.fg1_cycles, R.id.fg1_vt);
        bindCell(snap.fg2, R.id.fg2_soh, R.id.fg2_cycles, R.id.fg2_vt);

        TextView statusTv = mDualCellCard.findViewById(R.id.charging_status_text);
        TextView powerTv = mDualCellCard.findViewById(R.id.charging_power_text);
        String reason = LegionSettingsStore.getSecureString(
                requireContext(), LegionSettingsStore.KEY_CHARGING_REASON, "normal");
        if (statusTv != null) {
            statusTv.setText(reasonToText(reason));
        }
        if (powerTv != null) {
            if (!Float.isNaN(snap.usbWatts) && snap.usbWatts > 0.1f) {
                powerTv.setText(getString(R.string.power_watts_fmt, snap.usbWatts));
            } else {
                powerTv.setText("--");
            }
        }
    }

    private void bindCell(BatteryTelemetryReader.CellData cell, int sohId, int cycId, int vtId) {
        TextView sohTv = mDualCellCard.findViewById(sohId);
        TextView cycTv = mDualCellCard.findViewById(cycId);
        TextView vtTv = mDualCellCard.findViewById(vtId);
        if (sohTv != null) {
            sohTv.setText(cell.soh >= 0 ? cell.soh + "%" : "--%");
        }
        if (cycTv != null) {
            cycTv.setText(cell.cycles >= 0
                    ? getString(R.string.cycles_fmt, cell.cycles)
                    : getString(R.string.cycles_na));
        }
        if (vtTv != null) {
            if (!Float.isNaN(cell.voltageV) && !Float.isNaN(cell.tempC)) {
                vtTv.setText(getString(R.string.vt_fmt, cell.voltageV, cell.tempC));
            } else {
                vtTv.setText("--");
            }
        }
    }

    private int reasonToText(String reason) {
        switch (reason) {
            case "bypass_manual":
            case "bypass_game":
                return R.string.charging_state_bypass;
            case "charge_limit":
                return R.string.charging_state_limit;
            case "unplugged":
                return R.string.charging_state_unplugged;
            case "low_battery_resume":
                return R.string.charging_state_low_batt;
            default:
                return R.string.charging_state_normal;
        }
    }
}
