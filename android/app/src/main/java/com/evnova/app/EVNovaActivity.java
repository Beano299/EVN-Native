package com.evnova.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;\nimport android.widget.Button;
import android.view.ViewGroup;
import android.widget.LinearLayout;\nimport android.graphics.Color;\nimport android.graphics.drawable.GradientDrawable;\nimport android.view.Gravity;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.libsdl.app.SDLActivity;

import java.util.List;

/** SDL activity plus an in-app Android controller event inspector. */
public final class EVNovaActivity extends SDLActivity {
    private static final String DEFAULT_EDITION = "EV Nova";
    private static final StringBuilder controllerEvents = new StringBuilder();
    private static final int MAX_EVENT_CHARS = 10000;
    private EVNovaGamepad gamepad;
    private EVNovaTouchControls touchControls;

    @Override
    protected String[] getArguments() {
        String edition = getIntent() != null
                ? getIntent().getStringExtra("evnova.edition") : null;
        if (edition == null || edition.trim().isEmpty()) edition = DEFAULT_EDITION;
        return new String[] { edition };
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        gamepad = new EVNovaGamepad(this);
        if (!mBrokenLibraries && mLayout != null) {
            touchControls = new EVNovaTouchControls(this);
            mLayout.addView(touchControls, new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            touchControls.bringToFront();
        }
    }

    private static synchronized void addControllerEvent(String line) {
        controllerEvents.append(line).append('\n');
        if (controllerEvents.length() > MAX_EVENT_CHARS) {
            controllerEvents.delete(0, controllerEvents.length() - MAX_EVENT_CHARS);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_M) EVNovaTouchControls.toggleMapScreen();
            else if (event.getKeyCode() == KeyEvent.KEYCODE_ESCAPE) EVNovaTouchControls.closeMapScreen();
        }
        InputDevice device = event.getDevice();
        // Odin 2 built-in controls can be exposed by Android as keyboard-class
        // gpio keys rather than SOURCE_GAMEPAD. Record every physical device so
        // the diagnostics panel does not silently miss those key events.
        if (device != null && event.getDeviceId() >= 0) {
            addControllerEvent("KEY " + device.getName() + " id=" + event.getDeviceId()
                    + " deviceSources=0x" + Integer.toHexString(device.getSources())
                    + " eventSource=0x" + Integer.toHexString(event.getSource())
                    + " action=" + String.valueOf(event.getAction())
                    + " code=" + event.getKeyCode() + "("
                    + KeyEvent.keyCodeToString(event.getKeyCode()) + ")"
                    + " scanCode=" + event.getScanCode()
                    + " meta=0x" + Integer.toHexString(event.getMetaState())
                    + " repeat=" + event.getRepeatCount());
        }
        // Translate pad buttons/D-pad into the game's keys and mouse (EVNovaGamepad).
        if (gamepad != null && gamepad.handleKey(event)) {
            if (touchControls != null) touchControls.onPhysicalGamepadActivity();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (isControllerSource(event.getSource())) {
            StringBuilder line = new StringBuilder("MOTION ");
            InputDevice device = event.getDevice();
            line.append(device != null ? device.getName() : "unknown")
                    .append(" id=").append(event.getDeviceId())
                    .append(" source=0x").append(Integer.toHexString(event.getSource()))
                    .append(" action=").append(MotionEvent.actionToString(event.getAction()));
            int[] axes = { MotionEvent.AXIS_X, MotionEvent.AXIS_Y,
                    MotionEvent.AXIS_Z, MotionEvent.AXIS_RX, MotionEvent.AXIS_RY,
                    MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
                    MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
                    MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS };
            for (int axis : axes) {
                float value = event.getAxisValue(axis);
                if (Math.abs(value) > 0.01f) {
                    line.append(' ').append(MotionEvent.axisToString(axis))
                            .append('=').append(String.format(java.util.Locale.US, "%.2f", value));
                }
            }
            addControllerEvent(line.toString());
        }
        // Sticks, triggers and hat D-pads (EVNovaGamepad).
        if (gamepad != null && gamepad.handleMotion(event)) {
            if (touchControls != null) touchControls.onPhysicalGamepadActivity();
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    @Override
    protected void onPause() {
        // Never leave a key held when the app is backgrounded.
        if (gamepad != null) gamepad.releaseAll();
        EVNovaTouchControls.closeMapScreen();
        EVNovaTouchControls.releaseRouteModifier();
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        if (!hasFocus) {
            if (gamepad != null) gamepad.releaseAll();
            EVNovaTouchControls.closeMapScreen();
            EVNovaTouchControls.releaseRouteModifier();
        }
        super.onWindowFocusChanged(hasFocus);
    }

    @Override
    protected void onDestroy() {
        if (gamepad != null) gamepad.detach();
        EVNovaTouchControls.closeMapScreen();
        EVNovaTouchControls.releaseRouteModifier();
        super.onDestroy();
    }

    private static boolean isControllerSource(int source) {
        return (source & InputDevice.SOURCE_CLASS_JOYSTICK) == InputDevice.SOURCE_CLASS_JOYSTICK
                || (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD;
    }

    public static void showControllerDiagnostics(Context context) {
        StringBuilder report = new StringBuilder();
        report.append("ANDROID INPUT DEVICES\\n");
        int[] ids = InputDevice.getDeviceIds();
        if (ids.length == 0) report.append("No Android input devices reported.\\n");
        for (int id : ids) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null) continue;
            report.append("\\n").append(device.getName())
                    .append("\\n id=").append(id)
                    .append(" sources=0x").append(Integer.toHexString(device.getSources()))
                    .append(" vendor=").append(device.getVendorId())
                    .append(" product=").append(device.getProductId())
                    .append(" external=").append(device.isExternal());
            List<InputDevice.MotionRange> ranges = device.getMotionRanges();
            for (InputDevice.MotionRange range : ranges) {
                report.append("\\n  ").append(MotionEvent.axisToString(range.getAxis()))
                        .append(" min=").append(range.getMin())
                        .append(" max=").append(range.getMax())
                        .append(" flat=").append(range.getFlat());
            }
            report.append('\\n');
        }
        report.append("\\nRECENT CONTROLLER EVENTS\\n");
        synchronized (EVNovaActivity.class) {
            report.append(controllerEvents.length() == 0
                    ? "No controller key or joystick motion events captured yet.\\n"
                    : controllerEvents.toString());
        }

        float density = context.getResources().getDisplayMetrics().density;
        int pad = (int) (16 * density + 0.5f);
        java.util.function.IntFunction<Integer> dp = value -> (int) (value * density + 0.5f);

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp.apply(16), dp.apply(14), dp.apply(16), dp.apply(14));
        android.graphics.drawable.GradientDrawable panelBg =
                new android.graphics.drawable.GradientDrawable();
        panelBg.setColor(0xFF071A2D);
        panelBg.setCornerRadius(dp.apply(10));
        panelBg.setStroke(dp.apply(2), 0xFF20C9F5);
        panel.setBackground(panelBg);

        TextView heading = new TextView(context);
        heading.setText("CONTROLLER DIAGNOSTICS");
        heading.setTextColor(0xFF75DDFB);
        heading.setTextSize(17);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setGravity(android.view.Gravity.CENTER);
        panel.addView(heading, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp.apply(38)));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setBackgroundColor(0xFF04111F);
        TextView output = new TextView(context);
        output.setText(report.toString());
        output.setTextColor(0xFFD7EAF7);
        output.setTextIsSelectable(true);
        output.setTextSize(12);
        output.setTypeface(android.graphics.Typeface.MONOSPACE);
        output.setPadding(dp.apply(12), dp.apply(12), dp.apply(12), dp.apply(12));
        scroll.addView(output, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollParams.topMargin = dp.apply(8);
        scrollParams.bottomMargin = dp.apply(8);
        panel.addView(scroll, scrollParams);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(android.view.Gravity.CENTER);
        Button copy = new Button(context);
        copy.setText("Copy Report");
        copy.setAllCaps(false);
        copy.setTextColor(android.graphics.Color.WHITE);
        copy.setTextSize(13);
        android.graphics.drawable.GradientDrawable actionBg =
                new android.graphics.drawable.GradientDrawable();
        actionBg.setColor(0xFF103653);
        actionBg.setCornerRadius(dp.apply(7));
        actionBg.setStroke(dp.apply(1), 0xFF20C9F5);
        copy.setBackground(actionBg);
        Button close = new Button(context);
        close.setText("Close");
        close.setAllCaps(false);
        close.setTextColor(android.graphics.Color.WHITE);
        close.setTextSize(13);
        android.graphics.drawable.GradientDrawable closeBg =
                new android.graphics.drawable.GradientDrawable();
        closeBg.setColor(0xFF263F57);
        closeBg.setCornerRadius(dp.apply(7));
        closeBg.setStroke(dp.apply(1), 0xFF20C9F5);
        close.setBackground(closeBg);
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                0, dp.apply(46), 1f);
        actionParams.leftMargin = dp.apply(4);
        actionParams.rightMargin = dp.apply(4);
        actions.addView(copy, actionParams);
        actions.addView(close, new LinearLayout.LayoutParams(
                0, dp.apply(46), 1f));
        panel.addView(actions);

        AlertDialog dialog = new AlertDialog.Builder(context).create();
        copy.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager)
                    context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(
                        "EV Nova controller diagnostics", output.getText()));
                copy.setText("Copied");
            }
        });
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.setView(panel);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int width = context.getResources().getDisplayMetrics().widthPixels;
            int height = context.getResources().getDisplayMetrics().heightPixels;
            dialog.getWindow().setLayout(Math.min(width - dp.apply(32), dp.apply(620)),
                    Math.min((int) (height * 0.82f), dp.apply(680)));
        }
    }
}

// Rebuild trigger: corrected Classic launcher cover asset.
