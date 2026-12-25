package com.lenovo.kirby.legionparts.ui;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.lenovo.kirby.legionparts.LegionPartsActivity;
import com.lenovo.kirby.legionparts.R;
import com.lenovo.kirby.legionparts.data.LegionSettingsStore;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class AppPickerFragment extends Fragment implements LegionPartsActivity.TitledFragment {

    private static final class Entry {
        final String packageName;
        final String label;
        final Drawable icon;
        final boolean isGame;
        boolean selected;

        Entry(String packageName, String label, Drawable icon, boolean isGame, boolean selected) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.isGame = isGame;
            this.selected = selected;
        }
    }

    private final List<Entry> mAllEntries = new ArrayList<>();
    private final List<Entry> mFiltered = new ArrayList<>();
    private Adapter mAdapter;

    @Override
    public int getPageTitleRes() {
        return R.string.app_picker_title;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_app_picker, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        RecyclerView recycler = view.findViewById(R.id.app_recycler);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        mAdapter = new Adapter();
        recycler.setAdapter(mAdapter);

        EditText search = view.findViewById(R.id.search_input);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filter(s != null ? s.toString() : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        loadApps();
    }

    private void loadApps() {
        PackageManager pm = requireContext().getPackageManager();
        Set<String> selectedPkgs = new HashSet<>(
                LegionSettingsStore.getUserGames(requireContext()).keySet());
        Set<String> seen = new HashSet<>();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(mainIntent, 0);
        String selfPkg = requireContext().getPackageName();

        mAllEntries.clear();
        for (ResolveInfo ri : resolved) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(selfPkg) || !seen.add(pkg)) continue;
            ApplicationInfo appInfo = ri.activityInfo.applicationInfo;
            if (appInfo == null) continue;
            boolean isGame = appInfo.category == ApplicationInfo.CATEGORY_GAME
                    || (appInfo.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
            String label = String.valueOf(pm.getApplicationLabel(appInfo));
            Drawable icon = pm.getApplicationIcon(appInfo);
            mAllEntries.add(new Entry(pkg, label, icon, isGame, selectedPkgs.contains(pkg)));
        }

        Collator collator = Collator.getInstance(Locale.getDefault());
        mAllEntries.sort((a, b) -> {
            if (a.selected != b.selected) return a.selected ? -1 : 1;
            if (a.isGame != b.isGame) return a.isGame ? -1 : 1;
            return collator.compare(a.label, b.label);
        });
        filter("");
    }

    private void filter(String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        mFiltered.clear();
        for (Entry e : mAllEntries) {
            if (q.isEmpty()
                    || e.label.toLowerCase(Locale.ROOT).contains(q)
                    || e.packageName.toLowerCase(Locale.ROOT).contains(q)) {
                mFiltered.add(e);
            }
        }
        mAdapter.notifyDataSetChanged();
    }

    private final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_app_picker, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            Entry e = mFiltered.get(position);
            holder.icon.setImageDrawable(e.icon);
            holder.name.setText(e.label);
            holder.pkg.setText(e.packageName);
            holder.check.setChecked(e.selected);
            holder.itemView.setOnClickListener(v -> {
                e.selected = !e.selected;
                holder.check.setChecked(e.selected);
                if (e.selected) {
                    LegionSettingsStore.addGame(requireContext(), e.packageName);
                } else {
                    LegionSettingsStore.removeGame(requireContext(), e.packageName);
                }
            });
        }

        @Override
        public int getItemCount() {
            return mFiltered.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView name;
            final TextView pkg;
            final CheckBox check;

            Holder(@NonNull View itemView) {
                super(itemView);
                icon = itemView.findViewById(R.id.app_icon);
                name = itemView.findViewById(R.id.app_name);
                pkg = itemView.findViewById(R.id.app_pkg);
                check = itemView.findViewById(R.id.app_check);
            }
        }
    }
}
