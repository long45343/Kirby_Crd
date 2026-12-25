package com.lenovo.kirby.legionparts.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceViewHolder;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.lenovo.kirby.legionparts.R;

/**
 * Material You two-target row: tapping the content opens the subpage,
 * toggling the right MaterialSwitch immediately flips manual bypass.
 */
public class BypassPrimarySwitchPreference extends Preference {
    private boolean mChecked;
    private OnToggleListener mOnToggleListener;
    private Runnable mOnBodyClickListener;

    public interface OnToggleListener {
        void onToggled(boolean checked);
    }

    public BypassPrimarySwitchPreference(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setLayoutResource(R.layout.layout_two_target_switch);
    }

    public void setChecked(boolean checked) {
        if (mChecked != checked) {
            mChecked = checked;
            notifyChanged();
        }
    }

    public void setOnToggleListener(OnToggleListener listener) {
        mOnToggleListener = listener;
    }

    public void setOnBodyClickListener(Runnable listener) {
        mOnBodyClickListener = listener;
    }

    @Override
    public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
        super.onBindViewHolder(holder);
        View contentArea = holder.findViewById(R.id.content_area);
        if (contentArea != null) {
            contentArea.setOnClickListener(v -> {
                if (mOnBodyClickListener != null) mOnBodyClickListener.run();
            });
        }
        MaterialSwitch sw = (MaterialSwitch) holder.findViewById(R.id.primary_switch);
        if (sw != null) {
            sw.setOnCheckedChangeListener(null);
            sw.setChecked(mChecked);
            sw.setOnCheckedChangeListener((btn, isChecked) -> {
                mChecked = isChecked;
                if (mOnToggleListener != null) mOnToggleListener.onToggled(isChecked);
            });
        }
    }
}
