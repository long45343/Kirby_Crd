/*
 * Copyright (C) 2026 crDroid Android Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.server.usb;

import android.app.ActivityThread;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.UEventObserver;
import android.util.DisplayMetrics;
import android.util.Slog;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.android.internal.R;
import com.android.server.UiThread;

/**
 * Listens for the kernel douusb virtual device uevent and displays a single
 * Material You alert dialog with a 16:10 Y700 dual-port schematic when both
 * USB-C ports have data devices connected simultaneously.
 */
final class DualUsbConflictNotifier {
    private static final String TAG = "DualUsbConflictNotifier";
    private static final String DOU_USB_UEVENT_MATCH =
            "DEVPATH=/devices/virtual/douusb/usbc1c2";
    private static final String DOU_USB_KEY = "DOU_USB";
    private static final String DOU_USB_TWO_PORTS = "usb2port";
    private static final String DOU_USB_ONE_OR_ZERO_PORTS = "usb1or0port";
    private static final long CLEAR_DEBOUNCE_MS = 500L;
    private static final int DIALOG_WIDTH_DP = 440;
    private static final int SCHEMATIC_MAX_WIDTH_DP = 312;

    private final Context mContext;
    private final Handler mUiHandler;

    private boolean mStarted;
    private boolean mConflictActive;
    private AlertDialog mDialog;
    private BroadcastReceiver mCloseDialogsReceiver;

    private final Runnable mClearConflictRunnable = this::clearConflictOnUiThread;

    private final UEventObserver mUEventObserver = new UEventObserver() {
        @Override
        public void onUEvent(UEventObserver.UEvent event) {
            final String state = event.get(DOU_USB_KEY);
            if (DOU_USB_TWO_PORTS.equals(state)) {
                mUiHandler.post(DualUsbConflictNotifier.this::handleConflictDetectedOnUiThread);
            } else if (DOU_USB_ONE_OR_ZERO_PORTS.equals(state)) {
                mUiHandler.post(DualUsbConflictNotifier.this::scheduleConflictClearedOnUiThread);
            }
        }
    };

    DualUsbConflictNotifier(Context context) {
        mContext = context;
        mUiHandler = UiThread.getHandler();
    }

    void systemReady() {
        if (mStarted) {
            return;
        }
        mStarted = true;
        try {
            mUEventObserver.startObserving(DOU_USB_UEVENT_MATCH);
            Slog.i(TAG, "Observing " + DOU_USB_UEVENT_MATCH);
        } catch (Exception e) {
            Slog.e(TAG, "Failed to start UEventObserver for dual USB conflict", e);
        }
    }

    private void handleConflictDetectedOnUiThread() {
        mUiHandler.removeCallbacks(mClearConflictRunnable);
        if (mConflictActive) {
            return;
        }
        mConflictActive = true;
        showDialogOnUiThread();
    }

    private void scheduleConflictClearedOnUiThread() {
        mUiHandler.removeCallbacks(mClearConflictRunnable);
        mUiHandler.postDelayed(mClearConflictRunnable, CLEAR_DEBOUNCE_MS);
    }

    private void clearConflictOnUiThread() {
        mConflictActive = false;
        dismissDialogOnUiThread();
    }

    private void showDialogOnUiThread() {
        dismissDialogOnUiThread();
        try {
            final ActivityThread at = ActivityThread.currentActivityThread();
            Context uiContext = (at != null) ? at.getSystemUiContext() : null;
            if (uiContext == null) {
                uiContext = mContext;
            }
            final boolean isNightMode = (uiContext.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            final int themeResId = isNightMode
                    ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                    : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
            final Palette palette = isNightMode ? Palette.DARK : Palette.LIGHT;

            final AlertDialog dialog = new AlertDialog.Builder(uiContext, themeResId)
                    .setCancelable(true)
                    .create();
            dialog.setCanceledOnTouchOutside(true);

            final View contentView = buildDialogContentView(uiContext, palette, dialog);
            dialog.setView(contentView);

            final Window window = dialog.getWindow();
            if (window != null) {
                window.setType(WindowManager.LayoutParams.TYPE_SYSTEM_ERROR);
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setDimAmount(isNightMode ? 0.56f : 0.40f);
                window.getAttributes().setTitle("DualUsbConflictDialog");
            }

            final Context receiverContext = uiContext;
            final BroadcastReceiver closeReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(intent.getAction())) {
                        dialog.dismiss();
                    }
                }
            };
            dialog.setOnDismissListener(d -> {
                if (mCloseDialogsReceiver == closeReceiver) {
                    try {
                        receiverContext.unregisterReceiver(closeReceiver);
                    } catch (IllegalArgumentException e) {
                        Slog.w(TAG, "closeReceiver already unregistered", e);
                    }
                    mCloseDialogsReceiver = null;
                }
                if (mDialog == dialog) {
                    mDialog = null;
                }
            });

            receiverContext.registerReceiver(closeReceiver,
                    new IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS),
                    Context.RECEIVER_EXPORTED);
            mCloseDialogsReceiver = closeReceiver;
            mDialog = dialog;
            dialog.show();

            if (window != null) {
                final DisplayMetrics dm = uiContext.getResources().getDisplayMetrics();
                final int widthPx = Math.min(dpToPx(dm, DIALOG_WIDTH_DP),
                        Math.max(dpToPx(dm, 280), dm.widthPixels - dpToPx(dm, 32)));
                window.setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT);
            }
            Slog.i(TAG, "Displayed dual USB conflict dialog");
        } catch (Exception e) {
            Slog.e(TAG, "Failed to display dual USB conflict dialog", e);
            if (mCloseDialogsReceiver != null) {
                try {
                    final ActivityThread at = ActivityThread.currentActivityThread();
                    final Context uiContext = (at != null && at.getSystemUiContext() != null)
                            ? at.getSystemUiContext() : mContext;
                    uiContext.unregisterReceiver(mCloseDialogsReceiver);
                } catch (IllegalArgumentException ignored) {
                }
                mCloseDialogsReceiver = null;
            }
            mDialog = null;
        }
    }

    private View buildDialogContentView(Context context, Palette p, AlertDialog dialog) {
        final DisplayMetrics dm = context.getResources().getDisplayMetrics();

        final LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        final GradientDrawable rootBg = new GradientDrawable();
        rootBg.setColor(p.surface);
        rootBg.setCornerRadius(dpToPx(dm, 28));
        root.setBackground(rootBg);
        root.setPadding(dpToPx(dm, 26), dpToPx(dm, 22), dpToPx(dm, 26), dpToPx(dm, 16));

        // 1. Centered M3 USB header icon (40dp circle with 20dp USB glyph)
        final UsbHeaderIconView iconView = new UsbHeaderIconView(context, p);
        final LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                dpToPx(dm, 40), dpToPx(dm, 40));
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(iconView, iconLp);

        // 2. Centered title
        final TextView titleView = new TextView(context);
        titleView.setText(R.string.dual_usb_conflict_title);
        titleView.setTextColor(p.title);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        titleView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleView.setGravity(Gravity.CENTER_HORIZONTAL);
        final LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dpToPx(dm, 10);
        root.addView(titleView, titleLp);

        // 3. Minimal 16:10 Y700 dual-port schematic card
        final FrameLayout card = new FrameLayout(context);
        final GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(p.cardBg);
        cardBg.setCornerRadius(dpToPx(dm, 18));
        card.setBackground(cardBg);
        card.setPadding(dpToPx(dm, 24), dpToPx(dm, 16), dpToPx(dm, 24), dpToPx(dm, 16));
        final LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dpToPx(dm, 14);

        final DualUsbSchematicView schematic = new DualUsbSchematicView(context, dm, p);
        final FrameLayout.LayoutParams schematicLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        card.addView(schematic, schematicLp);
        root.addView(card, cardLp);

        // 4. Concise body text
        final TextView bodyView = new TextView(context);
        bodyView.setText(R.string.dual_usb_conflict_message);
        bodyView.setTextColor(p.body);
        bodyView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        bodyView.setLineSpacing(0f, 1.35f);
        final LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dpToPx(dm, 14);
        root.addView(bodyView, bodyLp);

        // 5. Right-aligned pill confirm button
        final TextView okBtn = new TextView(context);
        okBtn.setText(R.string.dual_usb_conflict_ok);
        okBtn.setTextColor(p.accent);
        okBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        okBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        okBtn.setGravity(Gravity.CENTER);
        okBtn.setPadding(dpToPx(dm, 18), dpToPx(dm, 9), dpToPx(dm, 18), dpToPx(dm, 9));
        okBtn.setClickable(true);
        okBtn.setFocusable(true);

        final GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dpToPx(dm, 999));
        okBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(p.ripple), null, mask));
        okBtn.setOnClickListener(v -> dialog.dismiss());

        final LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.gravity = Gravity.END;
        btnLp.topMargin = dpToPx(dm, 14);
        root.addView(okBtn, btnLp);

        return root;
    }

    private void dismissDialogOnUiThread() {
        if (mDialog != null) {
            try {
                mDialog.dismiss();
            } catch (Exception e) {
                Slog.w(TAG, "Failed to dismiss dual USB conflict dialog", e);
            }
            mDialog = null;
        }
    }

    private static int dpToPx(DisplayMetrics dm, float dp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, dp, dm));
    }

    private static final class Palette {
        static final Palette DARK = new Palette(
                0xFF2B2D30, 0xFF384359, 0xFFA8C7FA, 0x24A8C7FA,
                0xFFE3E3E3, 0xFF202225, 0xFFC4C7C5,
                0xFF2F333A, 0xFF8E918F, 0xFF1B1E24, 0xFF4A4E57, 0xFF6B7280,
                0xFF34D399, 0xFF062E1F, 0xFFFBBF24, 0xFF3B2500);

        static final Palette LIGHT = new Palette(
                0xFFE9EEF6, 0xFFD3E3FD, 0xFF0B57D0, 0x180B57D0,
                0xFF1F1F1F, 0xFFDDE5F2, 0xFF444746,
                0xFFF8FAFD, 0xFF5F6368, 0xFFFFFFFF, 0xFFCBD5E1, 0xFF94A3B8,
                0xFF137333, 0xFFFFFFFF, 0xFFB06000, 0xFFFFFFFF);

        final int surface;
        final int iconBg;
        final int accent;
        final int ripple;
        final int title;
        final int cardBg;
        final int body;
        final int tabBodyFill;
        final int tabBodyStroke;
        final int tabScreenFill;
        final int tabScreenStroke;
        final int tabCam;
        final int c1Color;
        final int c1Glyph;
        final int c2Color;
        final int c2Glyph;

        private Palette(int surface, int iconBg, int accent, int ripple,
                int title, int cardBg, int body,
                int tabBodyFill, int tabBodyStroke, int tabScreenFill, int tabScreenStroke,
                int tabCam, int c1Color, int c1Glyph, int c2Color, int c2Glyph) {
            this.surface = surface;
            this.iconBg = iconBg;
            this.accent = accent;
            this.ripple = ripple;
            this.title = title;
            this.cardBg = cardBg;
            this.body = body;
            this.tabBodyFill = tabBodyFill;
            this.tabBodyStroke = tabBodyStroke;
            this.tabScreenFill = tabScreenFill;
            this.tabScreenStroke = tabScreenStroke;
            this.tabCam = tabCam;
            this.c1Color = c1Color;
            this.c1Glyph = c1Glyph;
            this.c2Color = c2Color;
            this.c2Glyph = c2Glyph;
        }
    }

    /** Draws the circular tonal badge with a crisp Material USB glyph. */
    private static final class UsbHeaderIconView extends View {
        private final Palette mPalette;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mArrow = new Path();
        private final RectF mSquare = new RectF();

        UsbHeaderIconView(Context context, Palette palette) {
            super(context);
            mPalette = palette;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            final float w = getWidth();
            final float h = getHeight();
            final float cx = w / 2f;
            final float cy = h / 2f;

            // Tonal circular badge
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mPalette.iconBg);
            canvas.drawCircle(cx, cy, Math.min(w, h) / 2f, mPaint);

            // 20/40 = 0.5 of badge size mapped onto a 24x24 virtual grid
            final float iconSize = Math.min(w, h) * 0.52f;
            final float s = iconSize / 24f;
            canvas.save();
            canvas.translate(cx - iconSize / 2f, cy - iconSize / 2f);
            canvas.scale(s, s);

            mPaint.setColor(mPalette.accent);
            mPaint.setStrokeWidth(2.0f);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setStrokeJoin(Paint.Join.ROUND);

            // Main vertical stem
            mPaint.setStyle(Paint.Style.STROKE);
            canvas.drawLine(12f, 5f, 12f, 18.2f, mPaint);

            // Top arrowhead triangle
            mPaint.setStyle(Paint.Style.FILL);
            mArrow.reset();
            mArrow.moveTo(12f, 1.4f);
            mArrow.lineTo(15.2f, 5.4f);
            mArrow.lineTo(8.8f, 5.4f);
            mArrow.close();
            canvas.drawPath(mArrow, mPaint);

            // Bottom circle
            canvas.drawCircle(12f, 20.0f, 2.2f, mPaint);

            // Left branch + circle
            mPaint.setStyle(Paint.Style.STROKE);
            final Path leftBranch = new Path();
            leftBranch.moveTo(12f, 14.5f);
            leftBranch.lineTo(7.4f, 14.5f);
            leftBranch.quadTo(6.2f, 14.5f, 6.2f, 13.3f);
            leftBranch.lineTo(6.2f, 10.6f);
            canvas.drawPath(leftBranch, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(6.2f, 9.2f, 2.0f, mPaint);

            // Right branch + rounded square
            mPaint.setStyle(Paint.Style.STROKE);
            final Path rightBranch = new Path();
            rightBranch.moveTo(12f, 13.8f);
            rightBranch.lineTo(16.6f, 13.8f);
            rightBranch.quadTo(17.8f, 13.8f, 17.8f, 12.6f);
            rightBranch.lineTo(17.8f, 10.2f);
            canvas.drawPath(rightBranch, mPaint);
            mPaint.setStyle(Paint.Style.FILL);
            mSquare.set(16.0f, 6.8f, 19.6f, 10.4f);
            canvas.drawRoundRect(mSquare, 0.7f, 0.7f, mPaint);

            canvas.restore();
        }
    }

    /** Exact 16:10 Y700 landscape dual-port schematic (viewBox 0 0 248 134). */
    private static final class DualUsbSchematicView extends View {
        private static final float VB_W = 248f;
        private static final float VB_H = 134f;

        private final Palette mPalette;
        private final int mMaxWidthPx;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mRect = new RectF();
        private final Path mPath = new Path();
        private final DashPathEffect mDash = new DashPathEffect(new float[]{3.5f, 3.5f}, 0f);

        DualUsbSchematicView(Context context, DisplayMetrics dm, Palette palette) {
            super(context);
            mPalette = palette;
            mMaxWidthPx = dpToPx(dm, SCHEMATIC_MAX_WIDTH_DP);
            setContentDescription(context.getString(R.string.dual_usb_conflict_title));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int availW = MeasureSpec.getSize(widthMeasureSpec);
            if (availW <= 0) {
                availW = mMaxWidthPx;
            }
            final int w = Math.min(availW, mMaxWidthPx);
            final int h = Math.round(w * VB_H / VB_W);
            setMeasuredDimension(resolveSize(w, widthMeasureSpec),
                    resolveSize(h, heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            final float s = getWidth() / VB_W;
            if (s <= 0f) {
                return;
            }
            canvas.save();
            canvas.scale(s, s);

            // Exact 16:10 outer tablet body (152 x 95)
            mRect.set(24f, 4f, 176f, 99f);
            mPaint.setPathEffect(null);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mPalette.tabBodyFill);
            canvas.drawRoundRect(mRect, 11f, 11f, mPaint);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(2f);
            mPaint.setColor(mPalette.tabBodyStroke);
            canvas.drawRoundRect(mRect, 11f, 11f, mPaint);

            // Clean inner screen (uniform 6px bezel)
            mRect.set(30f, 10f, 170f, 93f);
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mPalette.tabScreenFill);
            canvas.drawRoundRect(mRect, 6f, 6f, mPaint);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(1f);
            mPaint.setColor(mPalette.tabScreenStroke);
            canvas.drawRoundRect(mRect, 6f, 6f, mPaint);

            // Landscape front camera dot
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mPalette.tabCam);
            canvas.drawCircle(100f, 7f, 1.5f, mPaint);

            // Bottom long-edge USB-C (C1, active checkmark)
            mPaint.setColor(mPalette.c1Color);
            mRect.set(92f, 97f, 108f, 104f);
            canvas.drawRoundRect(mRect, 2f, 2f, mPaint);

            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(2.6f);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setStrokeJoin(Paint.Join.ROUND);
            canvas.drawLine(100f, 104f, 100f, 112f, mPaint);

            mPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(100f, 121f, 10f, mPaint);

            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setColor(mPalette.c1Glyph);
            mPaint.setStrokeWidth(2.3f);
            mPath.reset();
            mPath.moveTo(95.8f, 121.2f);
            mPath.lineTo(98.6f, 124.0f);
            mPath.lineTo(104.2f, 118.4f);
            canvas.drawPath(mPath, mPaint);

            // Right short-edge USB-C (C2, paused bars)
            mPaint.setStyle(Paint.Style.FILL);
            mPaint.setColor(mPalette.c2Color);
            mRect.set(174f, 43.5f, 181f, 59.5f);
            canvas.drawRoundRect(mRect, 2f, 2f, mPaint);

            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(2.6f);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setPathEffect(mDash);
            mPath.reset();
            mPath.moveTo(181f, 51.5f);
            mPath.lineTo(201f, 51.5f);
            canvas.drawPath(mPath, mPaint);
            mPaint.setPathEffect(null);

            mPaint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(213f, 51.5f, 10f, mPaint);

            mPaint.setColor(mPalette.c2Glyph);
            mRect.set(209.6f, 46.8f, 212.0f, 56.2f);
            canvas.drawRoundRect(mRect, 1.2f, 1.2f, mPaint);
            mRect.set(214.0f, 46.8f, 216.4f, 56.2f);
            canvas.drawRoundRect(mRect, 1.2f, 1.2f, mPaint);

            canvas.restore();
        }
    }
}
