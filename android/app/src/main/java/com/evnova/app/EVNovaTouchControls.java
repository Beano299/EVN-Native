package com.evnova.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.SparseIntArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import org.libsdl.app.SDLActivity;

/**
 * Optional touch controls for devices without a physical gamepad.
 * Controls are hidden initially so the title screen and menus remain unobstructed.
 */
public final class EVNovaTouchControls extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseIntArray heldKeys = new SparseIntArray();
    private boolean shown = false;
    private int activeToggle = -1;

    private static final int NONE = 0;
    private static final int UP = 1, DOWN = 2, LEFT = 3, RIGHT = 4;
    private static final int FIRE = 5, SECONDARY = 6, AFTERBURNER = 7;
    private static final int MAP = 8, LAND = 9, TARGET = 10, NEXT_TARGET = 11, HYPER = 12;

    public EVNovaTouchControls(Context context) {
        super(context);
        setFocusable(false);
        setClickable(true);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private boolean hasPhysicalController() {
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null) continue;
            int sources = device.getSources();
            if ((sources & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD ||
                (sources & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
                return true;
            }
        }
        return false;
    }

    private int hit(float x, float y) {
        float w = getWidth(), h = getHeight();
        float radius = dp(31);
        float cx = w * 0.17f, cy = h * 0.78f, step = dp(58);
        if (inside(x, y, cx, cy - step, radius)) return UP;
        if (inside(x, y, cx, cy + step, radius)) return DOWN;
        if (inside(x, y, cx - step, cy, radius)) return LEFT;
        if (inside(x, y, cx + step, cy, radius)) return RIGHT;

        float rx = w * 0.84f, ry = h * 0.78f;
        if (inside(x, y, rx, ry - dp(42), dp(44))) return FIRE;
        if (inside(x, y, rx + dp(82), ry, dp(48))) return SECONDARY;
        if (inside(x, y, rx - dp(82), ry + dp(4), dp(44))) return AFTERBURNER;

        float menuY = h - dp(58), menuStart = w / 2f - 2 * dp(68), menuStep = dp(68);
        if (inside(x, y, menuStart, menuY, dp(29))) return MAP;
        if (inside(x, y, menuStart + menuStep, menuY, dp(29))) return LAND;
        if (inside(x, y, menuStart + 2 * menuStep, menuY, dp(29))) return TARGET;
        if (inside(x, y, menuStart + 3 * menuStep, menuY, dp(29))) return NEXT_TARGET;
        if (inside(x, y, menuStart + 4 * menuStep, menuY, dp(29))) return HYPER;
        return NONE;
    }

    private boolean inside(float x, float y, float cx, float cy, float r) {
        float dx = x - cx, dy = y - cy;
        return dx * dx + dy * dy <= r * r;
    }

    private int keyFor(int control) {
        switch (control) {
            case UP: return KeyEvent.KEYCODE_DPAD_UP;
            case DOWN: return KeyEvent.KEYCODE_DPAD_DOWN;
            case LEFT: return KeyEvent.KEYCODE_DPAD_LEFT;
            case RIGHT: return KeyEvent.KEYCODE_DPAD_RIGHT;
            case FIRE: return KeyEvent.KEYCODE_SPACE;
            case SECONDARY: return KeyEvent.KEYCODE_CTRL_LEFT;
            case AFTERBURNER: return KeyEvent.KEYCODE_Z;
            case MAP: return KeyEvent.KEYCODE_M;
            case LAND: return KeyEvent.KEYCODE_L;
            case TARGET: return KeyEvent.KEYCODE_T;
            case NEXT_TARGET: return KeyEvent.KEYCODE_R;
            case HYPER: return KeyEvent.KEYCODE_J;
            default: return 0;
        }
    }

    private void sendDown(int pointerId, int control) {
        int key = keyFor(control);
        if (key != 0) {
            heldKeys.put(pointerId, key);
            SDLActivity.onNativeKeyDown(key);
        }
    }

    private void sendUp(int pointerId) {
        int key = heldKeys.get(pointerId, 0);
        if (key != 0) {
            SDLActivity.onNativeKeyUp(key);
            heldKeys.delete(pointerId);
        }
    }

    private void circle(Canvas c, float x, float y, float r, String label) {
        paint.setColor(0x665B7895);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, r, paint);
        paint.setColor(0xDDEAF3FF);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(2));
        c.drawCircle(x, y, r, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(22));
        c.drawText(label, x, y + dp(8), paint);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float toggleW = dp(104), toggleH = dp(38);
        float tx = w - toggleW - dp(12), ty = dp(12);

        paint.setColor(0xAA182535);
        canvas.drawRoundRect(tx, ty, tx + toggleW, ty + toggleH, dp(12), dp(12), paint);
        paint.setColor(0xFFEAF2FA);
        paint.setTextSize(dp(14));
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(shown ? "Hide controls" : "Controls", tx + toggleW / 2, ty + dp(24), paint);

        if (!shown) return;

        float cx = w * 0.17f, cy = h * 0.78f, step = dp(58), r = dp(31);
        circle(canvas, cx, cy - step, r, "↑");
        circle(canvas, cx, cy + step, r, "↓");
        circle(canvas, cx - step, cy, r, "←");
        circle(canvas, cx + step, cy, r, "→");

        float rx = w * 0.84f, ry = h * 0.78f;
        circle(canvas, rx, ry - dp(42), dp(44), "FIRE");
        circle(canvas, rx + dp(82), ry, dp(48), "2ND");
        circle(canvas, rx - dp(82), ry + dp(4), dp(44), "Z");

        float menuY = h - dp(58), menuStart = w / 2f - 2 * dp(68), menuStep = dp(68);
        circle(canvas, menuStart, menuY, dp(29), "MAP");
        circle(canvas, menuStart + menuStep, menuY, dp(29), "LAND");
        circle(canvas, menuStart + 2 * menuStep, menuY, dp(29), "TGT");
        circle(canvas, menuStart + 3 * menuStep, menuY, dp(29), "NEXT");
        circle(canvas, menuStart + 4 * menuStep, menuY, dp(29), "HYPER");
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int index = event.getActionIndex();
        int pointerId = event.getPointerId(index);
        float x = event.getX(index), y = event.getY(index);
        float w = getWidth(), h = getHeight();
        float toggleW = dp(104), toggleH = dp(38);
        boolean onToggle = x >= w - toggleW - dp(12) && y <= toggleH + dp(12);

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (onToggle) {
                activeToggle = pointerId;
                shown = !shown;
                invalidate();
                return true;
            }
            if (shown) {
                int control = hit(x, y);
                if (control != NONE) {
                    sendDown(pointerId, control);
                    invalidate();
                    return true;
                }
            }
            return false;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP ||
            action == MotionEvent.ACTION_CANCEL) {
            if (activeToggle == pointerId) activeToggle = -1;
            sendUp(pointerId);
            invalidate();
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            boolean handled = false;
            for (int i = 0; i < event.getPointerCount(); i++) {
                int id = event.getPointerId(i);
                if (heldKeys.get(id, 0) != 0) handled = true;
            }
            return handled;
        }
        return true;
    }
}
