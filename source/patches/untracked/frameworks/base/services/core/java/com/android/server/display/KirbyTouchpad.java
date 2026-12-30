package com.android.server.display;

import android.hardware.input.IVirtualInputDevice;
import android.os.SystemClock;
import android.hardware.input.VirtualKeyEvent;
import android.hardware.input.VirtualMouseButtonEvent;
import android.hardware.input.VirtualMouseRelativeEvent;
import android.hardware.input.VirtualMouseScrollEvent;
import android.os.Handler;
import android.os.RemoteException;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * Windows Precision Touchpad style gestures running on the controller handler thread.
 * Features:
 * - Live scroll sensitivity option (0=Low, 1=Medium, 2=High, 3=Very High)
 * - 2D inertial momentum (fling) scrolling on 2-finger release, cancelled on any new touch
 * - 3-finger gestures: tap=middle click, swipe up=overview, swipe down=desktop, L/R=external task cycle
 * - 4-finger gestures intentionally disabled
 * - 5-finger swipe down=exit external-only mode
 */
final class KirbyTouchpad {
    private static final float[] SCROLL_DIVISORS = {180f, 115f, 75f, 50f};
    private static final float PINCH_STEP = 64f;
    private static final float SWIPE_TRIGGER = 190f;
    private static final float EXIT_TRIGGER = 260f;
    private static final long SWIPE_COOLDOWN_MS = 250L;
    private static final long FLING_FRAME_MS = 16L;
    private static final float FLING_DECAY = 0.95f;
    private static final float FLING_MIN_SPEED = 0.04f;
    private static final float FLING_START_THRESHOLD = 0.14f;

    private final IVirtualInputDevice mouse;
    private final IVirtualInputDevice keyboard;
    private final Handler handler;
    private final BooleanSupplier invertY;
    private final IntSupplier scrollSpeed;
    private final Consumer<String> keyGesture;
    private final Runnable exit;

    private int peak;
    private float x, y, distance, swipeStartX, swipeStartY, vertical;
    private float prevSpan, pinchAccum;
    private boolean pinching;
    private boolean scrolledTwoFingers;
    private boolean threeSwipeFired;
    private boolean cycling;
    private float cycleAnchor;

    private void finishCycle(boolean commit) {
        if (!cycling) return;
        cycling = false;
        keyGesture.accept(commit ? "commit" : "cancel");
    }
    private long lastThreeSwipeTime;
    private long lastScrollTime;
    private float velX, velY;
    private float flingX, flingY;
    private boolean flinging;
    private long down;
    private long lastTapTime;
    private float lastTapX, lastTapY;
    private boolean dragging;

    private long lastFlingTick;

    private void startFling(long now) {
        if (!scrolledTwoFingers || pinching || peak != 2 || flinging
                || now - lastScrollTime >= 120L
                || Math.hypot(velX, velY) < FLING_START_THRESHOLD) return;
        flingX = velX;
        flingY = velY;
        flinging = true;
        lastFlingTick = SystemClock.uptimeMillis();
        handler.postDelayed(flingTick, FLING_FRAME_MS);
    }

    private final Runnable flingTick = new Runnable() {
        @Override
        public void run() {
            if (!flinging) return;
            long now = SystemClock.uptimeMillis();
            long elapsed = now - lastFlingTick;
            lastFlingTick = now;
            if (elapsed > 100 || Math.hypot(flingX, flingY) < FLING_MIN_SPEED) {
                stopFling();
                return;
            }
            // Integrate geometric decay over actual elapsed time. Each scroll axis is [-1, 1].
            float decay = (float) Math.pow(FLING_DECAY, (double) elapsed / FLING_FRAME_MS);
            float scale = (1f - decay) / (1f - FLING_DECAY);
            int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(flingX), Math.abs(flingY)) * scale));
            try {
                for (int i = 0; i < steps; ++i) {
                    if (!mouse.sendMouseScrollEvent(new VirtualMouseScrollEvent.Builder()
                            .setXAxisMovement(clamp(flingX * scale / steps))
                            .setYAxisMovement(clamp(flingY * scale / steps))
                            .build())) {
                        stopFling();
                        return;
                    }
                }
            } catch (RemoteException | RuntimeException e) {
                stopFling();
                return;
            }
            flingX *= decay;
            flingY *= decay;
            handler.postDelayed(this, FLING_FRAME_MS);
        }
    };

    KirbyTouchpad(
            IVirtualInputDevice mouse,
            IVirtualInputDevice keyboard,
            Handler handler,
            BooleanSupplier invertY,
            IntSupplier scrollSpeed,
            Consumer<String> keyGesture,
            Runnable exit) {
        this.mouse = mouse;
        this.keyboard = keyboard;
        this.handler = handler;
        this.invertY = invertY;
        this.scrollSpeed = scrollSpeed;
        this.keyGesture = keyGesture;
        this.exit = exit;
    }

    void stop() {
        stopFling();
        try { releaseCtrlIfPinching(); } catch (RemoteException ignored) {}
    }

    private void stopFling() {
        flinging = false;
        flingX = 0f;
        flingY = 0f;
        handler.removeCallbacks(flingTick);
    }

    private float getScrollDivisor() {
        int idx = scrollSpeed.getAsInt();
        if (idx < 0 || idx >= SCROLL_DIVISORS.length) idx = 1;
        return SCROLL_DIVISORS[idx];
    }

    private void sendButton(int button, int action) throws RemoteException {
        mouse.sendMouseButtonEvent(new VirtualMouseButtonEvent.Builder()
                .setButtonCode(button).setAction(action).build());
    }

    private void sendKey(int keyCode, int action) throws RemoteException {
        if (keyboard == null) return;
        keyboard.sendKeyEvent(new VirtualKeyEvent.Builder()
                .setKeyCode(keyCode).setAction(action).build());
    }

    private void releaseCtrlIfPinching() throws RemoteException {
        if (pinching) {
            pinching = false;
            sendKey(KeyEvent.KEYCODE_CTRL_LEFT, VirtualKeyEvent.ACTION_UP);
        }
    }

    private static float span(MotionEvent e) {
        if (e.getPointerCount() < 2) return 0f;
        return (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
    }

    private void triggerThreeFingerSwipe(float dx, float dy) throws RemoteException {
        threeSwipeFired = true;
        cycling = Math.abs(dx) > Math.abs(dy);
        cycleAnchor = dx;
        keyGesture.accept(Math.abs(dy) >= Math.abs(dx)
                ? (dy < 0 ? "overview" : "home")
                : (dx < 0 ? "previous" : "next"));
    }

    void accept(MotionEvent e) throws RemoteException {
        int action = e.getActionMasked();
        int n = e.getPointerCount();
        float cx = 0, cy = 0;
        for (int i = 0; i < n; i++) {
            cx += e.getX(i) / n;
            cy += e.getY(i) / n;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            finishCycle(false);
            stopFling();
            if (dragging) {
                sendButton(MotionEvent.BUTTON_PRIMARY, MotionEvent.ACTION_BUTTON_RELEASE);
                dragging = false;
            }
            releaseCtrlIfPinching();
            peak = 0;
            return;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            finishCycle(false);
            stopFling();
            down = e.getEventTime();
            distance = swipeStartX = swipeStartY = vertical = pinchAccum = prevSpan = 0;
            velX = velY = 0;
            lastScrollTime = 0;
            scrolledTwoFingers = false;
            threeSwipeFired = false;
            peak = 1;
            x = cx;
            y = cy;
            if (lastTapTime > 0 && down - lastTapTime < 260
                    && Math.hypot(cx - lastTapX, cy - lastTapY) < 36f) {
                dragging = true;
                lastTapTime = 0;
                sendButton(MotionEvent.BUTTON_PRIMARY, MotionEvent.ACTION_BUTTON_PRESS);
            }
            return;
        }
        if (peak == 0) return;

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            finishCycle(false);
            stopFling();
            if (n > 1 && dragging) {
                sendButton(MotionEvent.BUTTON_PRIMARY, MotionEvent.ACTION_BUTTON_RELEASE);
                dragging = false;
                peak = 0;
                return;
            }
            if (n == 2) {
                prevSpan = span(e);
                pinchAccum = 0;
                velX = velY = 0;
                lastScrollTime = 0;
                scrolledTwoFingers = false;
            } else if (n == 3 && peak < 3) {
                releaseCtrlIfPinching();
                swipeStartX = cx;
                swipeStartY = cy;
                threeSwipeFired = false;
            } else if (n >= 5 && peak < 5) {
                releaseCtrlIfPinching();
                vertical = 0;
            } else if (n == 4) {
                releaseCtrlIfPinching();
            }
            peak = Math.max(peak, n);
            x = cx;
            y = cy;
            return;
        }

        if (action == MotionEvent.ACTION_POINTER_UP) {
            finishCycle(n == 3 && peak == 3);
            if (n == 2) {
                startFling(e.getEventTime());
                releaseCtrlIfPinching();
            }
            return;
        }

        float dx = cx - x, dy = cy - y;
        x = cx;
        y = cy;

        if (action == MotionEvent.ACTION_MOVE && (n == peak || (n >= 5 && peak >= 5))) {
            float speed = (float) Math.hypot(dx, dy);
            distance += speed;
            if (n == 1) {
                float gain = speed > 28f ? 1.30f : (speed > 10f ? 1.00f : 0.75f);
                if (!mouse.sendMouseRelativeEvent(new VirtualMouseRelativeEvent.Builder()
                        .setRelativeX(dx * gain).setRelativeY(dy * gain).build())) {
                    throw new IllegalStateException("Mouse unavailable");
                }
            } else if (n == 2) {
                float curSpan = span(e);
                float dSpan = prevSpan > 0 ? curSpan - prevSpan : 0;
                prevSpan = curSpan;
                if (pinching || (Math.abs(dSpan) > 4f && Math.abs(dSpan) > speed * 1.15f)) {
                    pinchAccum += dSpan;
                    if (!pinching && Math.abs(pinchAccum) >= PINCH_STEP) {
                        pinching = true;
                        sendKey(KeyEvent.KEYCODE_CTRL_LEFT, VirtualKeyEvent.ACTION_DOWN);
                    }
                    if (pinching && Math.abs(pinchAccum) >= PINCH_STEP) {
                        float step = clamp(pinchAccum / 48f);
                        pinchAccum = 0;
                        mouse.sendMouseScrollEvent(new VirtualMouseScrollEvent.Builder()
                                .setYAxisMovement(step).build());
                    }
                } else {
                    float div = getScrollDivisor();
                    float sx = clamp(dx / div);
                    float yScroll = invertY.getAsBoolean() ? dy : -dy;
                    float sy = clamp(yScroll / div);
                    long dt = lastScrollTime == 0 ? FLING_FRAME_MS
                            : Math.max(4L, e.getEventTime() - lastScrollTime);
                    if (dt > 80) velX = velY = 0;
                    float rate = (float) FLING_FRAME_MS / dt;
                    scrolledTwoFingers = true;
                    lastScrollTime = e.getEventTime();
                    velX = velX * 0.45f + clamp(sx * rate) * 0.55f;
                    velY = velY * 0.45f + clamp(sy * rate) * 0.55f;
                    mouse.sendMouseScrollEvent(new VirtualMouseScrollEvent.Builder()
                            .setXAxisMovement(sx)
                            .setYAxisMovement(sy)
                            .build());
                }
            } else if (n == 3 && cycling) {
                float pos = cx - swipeStartX;
                float delta = pos - cycleAnchor;
                if (Math.abs(delta) >= SWIPE_TRIGGER) {
                    cycleAnchor = pos;
                    keyGesture.accept(delta < 0 ? "previous" : "next");
                }
            } else if (n == 3 && !threeSwipeFired
                    && (e.getEventTime() - lastThreeSwipeTime) >= SWIPE_COOLDOWN_MS) {
                float sdx = cx - swipeStartX;
                float sdy = cy - swipeStartY;
                float ax = Math.abs(sdx);
                float ay = Math.abs(sdy);
                if ((ay >= SWIPE_TRIGGER && ay >= ax * 1.25f)
                        || (ax >= SWIPE_TRIGGER && ax >= ay * 1.25f)) {
                    lastThreeSwipeTime = e.getEventTime();
                    triggerThreeFingerSwipe(sdx, sdy);
                }
            } else if (n >= 5) {
                vertical += dy;
                if (vertical > EXIT_TRIGGER) {
                    peak = 0;
                    stopFling();
                    exit.run();
                }
            }
        } else if (action == MotionEvent.ACTION_UP) {
            releaseCtrlIfPinching();
            if (dragging) {
                sendButton(MotionEvent.BUTTON_PRIMARY, MotionEvent.ACTION_BUTTON_RELEASE);
                dragging = false;
                peak = 0;
                return;
            }
            if (!threeSwipeFired && distance < 22 && e.getEventTime() - down < 300 && peak <= 3) {
                int button = peak == 1 ? MotionEvent.BUTTON_PRIMARY
                        : (peak == 2 ? MotionEvent.BUTTON_SECONDARY : MotionEvent.BUTTON_TERTIARY);
                sendButton(button, MotionEvent.ACTION_BUTTON_PRESS);
                sendButton(button, MotionEvent.ACTION_BUTTON_RELEASE);
                if (peak == 1) {
                    lastTapTime = e.getEventTime();
                    lastTapX = cx;
                    lastTapY = cy;
                }
            }
            peak = 0;
        }
    }

    private static float clamp(float value) {
        return Math.max(-1f, Math.min(1f, value));
    }
}
