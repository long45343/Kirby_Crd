package com.android.launcher3.taskbar;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.Region;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.BatteryManager;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import com.android.launcher3.R;
import com.android.launcher3.Utilities;
import com.android.launcher3.views.BaseDragLayer;
import com.android.quickstep.SystemUiProxy;

/**
 * Bottom-right system tray (Wi-Fi, battery, clock) embedded into external-display taskbars
 * where Android does not draw a top StatusBar.
 */
final class KirbySystemTrayController {
    private final TaskbarActivityContext mActivity;
    private final TaskbarDragLayer mDragLayer;
    private final SystemUiProxy mSystemUiProxy;
    private final LinearLayout mTray;
    private final ImageView mWifiIcon;
    private final ImageView mBatteryIcon;
    private final TextView mBatteryText;
    private final TextClock mClockTime;
    private final TextClock mClockDate;
    private final ConnectivityManager mConnectivityManager;
    private final BroadcastReceiver mBatteryReceiver;
    private ConnectivityManager.NetworkCallback mNetworkCallback;
    private boolean mDestroyed;
    private final int[] mLocation = new int[2];
    private final Rect mRect = new Rect();

    KirbySystemTrayController(
            TaskbarActivityContext activity,
            TaskbarDragLayer dragLayer,
            SystemUiProxy systemUiProxy) {
        mActivity = activity;
        mDragLayer = dragLayer;
        mSystemUiProxy = systemUiProxy;

        final boolean dark = Utilities.isDarkTheme(activity);
        final int fg = dark ? 0xF2FFFFFF : 0xE6111111;
        final int fgSub = dark ? 0xCCFFFFFF : 0xB3111111;
        final int rippleColor = dark ? 0x33FFFFFF : 0x22000000;
        final int pillBg = dark ? 0x22FFFFFF : 0x12000000;

        mTray = new LinearLayout(activity);
        mTray.setOrientation(LinearLayout.HORIZONTAL);
        mTray.setGravity(Gravity.CENTER_VERTICAL);
        mTray.setClickable(true);
        mTray.setFocusable(true);
        mTray.setPadding(dp(10), dp(4), dp(10), dp(4));

        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(dp(10));
        shape.setColor(pillBg);
        mTray.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), shape, shape));
        mTray.setOnClickListener(v -> mSystemUiProxy.toggleNotificationPanel());

        mWifiIcon = new ImageView(activity);
        mWifiIcon.setImageResource(R.drawable.ic_kirby_tray_wifi_off);
        mWifiIcon.setImageTintList(ColorStateList.valueOf(fg));
        LinearLayout.LayoutParams wifiLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        wifiLp.setMarginEnd(dp(8));
        mTray.addView(mWifiIcon, wifiLp);

        mBatteryIcon = new ImageView(activity);
        mBatteryIcon.setImageResource(R.drawable.ic_kirby_tray_battery);
        mBatteryIcon.setImageTintList(ColorStateList.valueOf(fg));
        LinearLayout.LayoutParams battIconLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        battIconLp.setMarginEnd(dp(2));
        mTray.addView(mBatteryIcon, battIconLp);

        mBatteryText = new TextView(activity);
        mBatteryText.setTextColor(fg);
        mBatteryText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mBatteryText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mBatteryText.setSingleLine(true);
        LinearLayout.LayoutParams battTextLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        battTextLp.setMarginEnd(dp(10));
        mTray.addView(mBatteryText, battTextLp);

        LinearLayout clockBox = new LinearLayout(activity);
        clockBox.setOrientation(LinearLayout.VERTICAL);
        clockBox.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);

        mClockTime = new TextClock(activity);
        mClockTime.setFormat24Hour("HH:mm");
        mClockTime.setFormat12Hour("HH:mm");
        mClockTime.setTextColor(fg);
        mClockTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mClockTime.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        mClockTime.setGravity(Gravity.END);
        mClockTime.setIncludeFontPadding(false);
        clockBox.addView(mClockTime);

        mClockDate = new TextClock(activity);
        mClockDate.setFormat24Hour("M/d");
        mClockDate.setFormat12Hour("M/d");
        mClockDate.setTextColor(fgSub);
        mClockDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        mClockDate.setGravity(Gravity.END);
        mClockDate.setIncludeFontPadding(false);
        clockBox.addView(mClockDate);

        mTray.addView(clockBox, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));

        final int barH = activity.getDeviceProfile().getTaskbarProfile().getHeight();
        final int trayH = Math.max(dp(36), Math.min(barH - dp(8), dp(48)));
        BaseDragLayer.LayoutParams lp = new BaseDragLayer.LayoutParams(
                BaseDragLayer.LayoutParams.WRAP_CONTENT,
                trayH);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.ignoreInsets = true;
        lp.bottomMargin = Math.max(dp(4), (barH - trayH) / 2);
        lp.setMarginEnd(dp(12));
        // Keep the tray cleanly to the left of the external display's 3-button nav container.
        final View endNav = dragLayer.findViewById(R.id.end_nav_buttons);
        final int baseGap = dp(8);
        if (activity.isThreeButtonNav()) {
            final int w = endNav != null ? endNav.getWidth() : 0;
            lp.setMarginEnd(baseGap + (w > 0 ? w : dp(156)));
            if (endNav != null) {
                endNav.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                    if (mDestroyed) return;
                    final int nextMargin = baseGap + Math.max(dp(132), v.getWidth());
                    BaseDragLayer.LayoutParams cur =
                            (BaseDragLayer.LayoutParams) mTray.getLayoutParams();
                    if (cur != null && cur.getMarginEnd() != nextMargin) {
                        cur.setMarginEnd(nextMargin);
                        mTray.setLayoutParams(cur);
                    }
                });
            }
        } else {
            lp.setMarginEnd(dp(12));
        }
        dragLayer.addView(mTray, lp);
        mTray.bringToFront();

        mBatteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateBattery(intent);
            }
        };
        try {
            Intent sticky = activity.registerReceiver(
                    mBatteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (sticky != null) {
                updateBattery(sticky);
            }
        } catch (RuntimeException ignored) {
        }

        mConnectivityManager = activity.getSystemService(ConnectivityManager.class);
        if (mConnectivityManager != null) {
            updateWifi(mConnectivityManager.getNetworkCapabilities(
                    mConnectivityManager.getActiveNetwork()));
            mNetworkCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    mTray.post(() -> { if (!mDestroyed) updateWifi(caps); });
                }

                @Override
                public void onLost(Network network) {
                    mTray.post(() -> {
                        if (!mDestroyed && mConnectivityManager != null) {
                            updateWifi(mConnectivityManager.getNetworkCapabilities(
                                    mConnectivityManager.getActiveNetwork()));
                        }
                    });
                }
            };
            try {
                mConnectivityManager.registerDefaultNetworkCallback(mNetworkCallback);
            } catch (RuntimeException ignored) {
                mNetworkCallback = null;
            }
        }
    }

    private void updateWifi(NetworkCapabilities caps) {
        final boolean wifi = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        mWifiIcon.setImageResource(
                wifi ? R.drawable.ic_kirby_tray_wifi : R.drawable.ic_kirby_tray_wifi_off);
        mWifiIcon.setAlpha(wifi ? 1f : 0.45f);
    }

    private void updateBattery(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        int pct = (level >= 0 && scale > 0) ? Math.round((level * 100f) / scale) : -1;
        mBatteryIcon.setImageResource(
                charging ? R.drawable.ic_kirby_tray_battery_charging
                        : R.drawable.ic_kirby_tray_battery);
        mBatteryIcon.clearColorFilter();
        mBatteryText.setText(pct >= 0 ? (pct + "%") : "--%");
    }

    void addTouchableRegion(Region outRegion) {
        if (mDestroyed || mTray.getVisibility() != View.VISIBLE || mTray.getWidth() == 0) {
            return;
        }
        mTray.getLocationInWindow(mLocation);
        mRect.set(
                mLocation[0],
                mLocation[1],
                mLocation[0] + mTray.getWidth(),
                mLocation[1] + mTray.getHeight());
        outRegion.op(mRect, Region.Op.UNION);
    }

    void destroy() {
        if (mDestroyed) return;
        mDestroyed = true;
        try {
            mActivity.unregisterReceiver(mBatteryReceiver);
        } catch (RuntimeException ignored) {
        }
        if (mConnectivityManager != null && mNetworkCallback != null) {
            try {
                mConnectivityManager.unregisterNetworkCallback(mNetworkCallback);
            } catch (RuntimeException ignored) {
            }
            mNetworkCallback = null;
        }
        mDragLayer.removeView(mTray);
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, mActivity.getResources().getDisplayMetrics()));
    }
}
