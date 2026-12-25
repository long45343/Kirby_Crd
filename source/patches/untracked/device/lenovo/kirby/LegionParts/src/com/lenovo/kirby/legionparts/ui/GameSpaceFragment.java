package com.lenovo.kirby.legionparts.ui;

import android.content.ContentResolver;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.provider.Settings;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

import java.util.List;

public class GameSpaceFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    private PreferenceCategory mLibraryCategory;
    private BypassPrimarySwitchPreference mBypassPref;
    private ListPreference mDefaultPerf;
    private SwitchPreferenceCompat mDefaultTouch;
    private ListPreference mDefaultEdge;

    private final ContentObserver mObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override
        public void onChange(boolean selfChange) {
            refreshBypassState();
        }
    };

    @Override
    public int getPageTitleRes() {
        return R.string.gamespace_title;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.legion_gamespace_preferences, rootKey);
        mLibraryCategory = findPreference("cat_game_library");
        mBypassPref = findPreference("entry_bypass_primary");
        mDefaultPerf = findPreference("pref_default_perf");
        mDefaultTouch = findPreference("pref_default_touch");
        mDefaultEdge = findPreference("pref_default_edge");

        mBypassPref.setOnBodyClickListener(() -> navigate(new BypassChargingFragment()));
        mBypassPref.setOnToggleListener(checked -> {
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_BYPASS_MANUAL, checked);
            refreshBypassState();
        });

        bindList(mDefaultPerf, LegionSettingsStore.KEY_GAME_DEFAULT_PERF);
        mDefaultTouch.setOnPreferenceChangeListener((p, newVal) -> {
            LegionSettingsStore.putSecureBool(
                    requireContext(), LegionSettingsStore.KEY_GAME_DEFAULT_TOUCH, (Boolean) newVal);
            return true;
        });
        bindList(mDefaultEdge, LegionSettingsStore.KEY_GAME_DEFAULT_EDGE);

        findPreference("entry_game_overlay").setOnPreferenceClickListener(p -> {
            navigate(new GameOverlayFragment());
            return true;
        });
        findPreference("entry_game_dnd").setOnPreferenceClickListener(p -> {
            navigate(new GameDndFragment());
            return true;
        });

        rebuildLibrary();
        refreshBypassState();
        refreshDefaults();
    }

    private void bindList(ListPreference pref, String key) {
        pref.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        pref.setOnPreferenceChangeListener((p, newVal) -> {
            int v = Integer.parseInt((String) newVal);
            LegionSettingsStore.putSecureInt(requireContext(), key, v);
            return true;
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        ContentResolver cr = requireContext().getContentResolver();
        for (String key : new String[]{
                LegionSettingsStore.KEY_BYPASS_MANUAL,
                LegionSettingsStore.KEY_BYPASS_GAME_AUTO,
                LegionSettingsStore.KEY_CHARGING_REASON}) {
            cr.registerContentObserver(
                    Settings.Secure.getUriFor(key), false, mObserver, UserHandle.USER_ALL);
        }
        rebuildLibrary();
        refreshBypassState();
        refreshDefaults();
    }

    @Override
    public void onPause() {
        super.onPause();
        requireContext().getContentResolver().unregisterContentObserver(mObserver);
    }

    private void refreshDefaults() {
        mDefaultPerf.setValue(String.valueOf(LegionSettingsStore.getSecureInt(
                requireContext(), LegionSettingsStore.KEY_GAME_DEFAULT_PERF, 2)));
        mDefaultTouch.setChecked(LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_GAME_DEFAULT_TOUCH, true));
        mDefaultEdge.setValue(String.valueOf(LegionSettingsStore.getSecureInt(
                requireContext(), LegionSettingsStore.KEY_GAME_DEFAULT_EDGE, 1)));
    }

    private void refreshBypassState() {
        if (!isAdded()) return;
        boolean manual = LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_BYPASS_MANUAL, false);
        boolean autoGame = LegionSettingsStore.getSecureBool(
                requireContext(), LegionSettingsStore.KEY_BYPASS_GAME_AUTO, true);
        String reason = LegionSettingsStore.getSecureString(
                requireContext(), LegionSettingsStore.KEY_CHARGING_REASON, "normal");
        mBypassPref.setChecked(manual);
        if ("bypass_game".equals(reason)) {
            mBypassPref.setSummary(R.string.bypass_state_game);
        } else if ("bypass_manual".equals(reason) || manual) {
            mBypassPref.setSummary(R.string.bypass_state_manual);
        } else if (autoGame) {
            mBypassPref.setSummary(R.string.bypass_state_auto_ready);
        } else {
            mBypassPref.setSummary(R.string.bypass_state_off);
        }
    }

    private void rebuildLibrary() {
        if (!isAdded()) return;
        mLibraryCategory.removeAll();
        PackageManager pm = requireContext().getPackageManager();
        List<String> pkgs = LegionSettingsStore.getSortedGamePackages(requireContext());
        for (String pkg : pkgs) {
            Preference pref = new Preference(requireContext());
            pref.setKey("game_" + pkg);
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                pref.setTitle(pm.getApplicationLabel(info));
                pref.setIcon(pm.getApplicationIcon(info));
            } catch (PackageManager.NameNotFoundException e) {
                pref.setTitle(pkg);
            }
            int customCount = LegionSettingsStore.countPerGameOverrides(requireContext(), pkg);
            pref.setSummary(customCount > 0
                    ? getString(R.string.summary_custom_count, customCount)
                    : getString(R.string.follow_default));
            pref.setOnPreferenceClickListener(p -> {
                navigate(PerGameConfigFragment.newInstance(pkg));
                return true;
            });
            mLibraryCategory.addPreference(pref);
        }

        Preference addPref = new Preference(requireContext());
        addPref.setKey("add_game_btn");
        addPref.setIcon(R.drawable.ic_add_game);
        addPref.setTitle(R.string.add_game_title);
        addPref.setSummary(R.string.add_game_summary);
        addPref.setOnPreferenceClickListener(p -> {
            navigate(new AppPickerFragment());
            return true;
        });
        mLibraryCategory.addPreference(addPref);
    }

    private void navigate(androidx.fragment.app.Fragment fragment) {
        if (getActivity() instanceof LegionPartsActivity) {
            ((LegionPartsActivity) getActivity()).navigateTo(fragment);
        }
    }
}
