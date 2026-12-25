package com.lenovo.kirby.legionparts.ui;

import android.app.AlertDialog;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.settingslib.widget.LayoutPreference;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

public class PerGameConfigFragment extends SettingsBasePreferenceFragment
        implements LegionPartsActivity.TitledFragment {

    private static final String ARG_PACKAGE = "package_name";
    private String mPackageName;
    private CharSequence mAppLabel;

    public static PerGameConfigFragment newInstance(String packageName) {
        PerGameConfigFragment f = new PerGameConfigFragment();
        Bundle args = new Bundle();
        args.putString(ARG_PACKAGE, packageName);
        f.setArguments(args);
        return f;
    }

    @Override
    public int getPageTitleRes() {
        return R.string.cat_per_game_rules;
    }

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        mPackageName = getArguments() != null ? getArguments().getString(ARG_PACKAGE) : "";
        setPreferencesFromResource(R.xml.legion_per_game_preferences, rootKey);

        PackageManager pm = requireContext().getPackageManager();
        LayoutPreference header = findPreference("per_game_header");
        mAppLabel = mPackageName;
        if (header != null) {
            ImageView icon = header.findViewById(android.R.id.icon);
            TextView title = header.findViewById(android.R.id.title);
            TextView summary = header.findViewById(android.R.id.summary);
            try {
                ApplicationInfo info = pm.getApplicationInfo(mPackageName, 0);
                mAppLabel = pm.getApplicationLabel(info);
                if (icon != null) icon.setImageDrawable(pm.getApplicationIcon(info));
            } catch (PackageManager.NameNotFoundException ignored) {}
            if (title != null) title.setText(mAppLabel);
            if (summary != null) summary.setText(mPackageName);
        }

        bindOverride("per_game_bypass", "bypass", false);
        bindOverride("per_game_perf", "perf", true);
        bindOverride("per_game_touch", "touch", false);
        bindOverride("per_game_edge", "edge", false);
        bindOverride("per_game_dnd", "dnd", false);

        Preference removePref = findPreference("per_game_remove");
        if (removePref != null) {
            SpannableString danger = new SpannableString(getString(R.string.per_game_remove_title));
            int errorColor = requireContext().getColor(android.R.color.holo_red_dark);
            danger.setSpan(new ForegroundColorSpan(errorColor), 0, danger.length(), 0);
            removePref.setTitle(danger);
            removePref.setOnPreferenceClickListener(p -> {
                new AlertDialog.Builder(requireContext())
                        .setTitle(getString(R.string.per_game_remove_confirm_title, mAppLabel))
                        .setMessage(R.string.per_game_remove_confirm_msg)
                        .setPositiveButton(android.R.string.ok, (d, w) -> {
                            LegionSettingsStore.removeGame(requireContext(), mPackageName);
                            getParentFragmentManager().popBackStack();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .show();
                return true;
            });
        }
    }

    private void bindOverride(String prefKey, String field, boolean syncListPerf) {
        ListPreference pref = findPreference(prefKey);
        if (pref == null) return;
        pref.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
        String current = LegionSettingsStore.getPerGameValue(requireContext(), mPackageName, field);
        if ("touch".equals(field)) {
            if ("0".equals(current)) {
                current = "off";
            } else if ("1".equals(current) || "2".equals(current) || "3".equals(current)) {
                current = "on";
            } else if (!"on".equals(current) && !"off".equals(current)) {
                current = "follow";
            }
        }
        pref.setValue(current);
        pref.setOnPreferenceChangeListener((p, newVal) -> {
            String v = (String) newVal;
            LegionSettingsStore.setPerGameValue(requireContext(), mPackageName, field, v);
            if (syncListPerf) {
                int mode = "follow".equals(v)
                        ? LegionSettingsStore.getSecureInt(
                                requireContext(), LegionSettingsStore.KEY_GAME_DEFAULT_PERF, 2)
                        : Integer.parseInt(v);
                LegionSettingsStore.setGameModeInList(requireContext(), mPackageName, mode);
            }
            return true;
        });
    }
}
