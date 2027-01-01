package com.evnova.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.os.Bundle;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Gravity;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.ImageView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.Base64;

import java.io.File;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.io.FileOutputStream;
import java.io.InputStream;

import org.libsdl.app.SDLActivity;

import java.util.List;

/** SDL activity plus an in-app Android controller event inspector. */
public final class EVNovaActivity extends SDLActivity {
    private static final String DEFAULT_EDITION = "EV Nova";
    private static final StringBuilder controllerEvents = new StringBuilder();
    private static final int MAX_EVENT_CHARS = 10000;
    private EVNovaGamepad gamepad;
    private EVNovaTouchControls touchControls;
    private Button titleKeyboardButton;
    private ImageView titleProjectLogo;
    // Native title-screen state can arrive before the overlay is created.
    private boolean titleKeyboardVisible;
    private boolean titleProjectLogoVisible;

    @Override
    protected String[] getArguments() {
        String edition = getIntent() != null
                ? getIntent().getStringExtra("evnova.edition") : null;
        if (edition == null || edition.trim().isEmpty()) edition = DEFAULT_EDITION;
        return new String[] { edition };
    }

    /** Configure the native edition manager to use the same private folder as the ZIP importer. */
    private static native boolean nativeConfigurePaths(String userFolder, String edition);
    /** Keep the cog submenu and native Settings panel on the same live menu-size value. */
    static native void nativeSetGameMenuScale(int value);

    private AlertDialog pilotDialog;

    /**
     * Lists the installed pilots and waits for a choice. Called from the native game thread.
     * Returns the file name, "" to browse for a file, or null if cancelled.
     */
    public String choosePilot(String directory) {
        File[] files = new File(directory).listFiles(
                f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(".plt"));
        if (files == null || files.length == 0) return "";
        String[] names = new String[files.length];
        for (int i = 0; i < files.length; i++) names[i] = files[i].getName();
        Arrays.sort(names, String.CASE_INSENSITIVE_ORDER);

        final String[] choice = { null };
        final CountDownLatch done = new CountDownLatch(1);
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) {
                done.countDown();
                return;
            }

            // Escape Velocity-styled command panel instead of a stock Android list.
            LinearLayout panel = new LinearLayout(this);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setPadding(diagDp(this, 18), diagDp(this, 14),
                    diagDp(this, 18), diagDp(this, 14));
            GradientDrawable panelBg = new GradientDrawable();
            panelBg.setColor(0xFF071A2D);
            panelBg.setCornerRadius(diagDp(this, 8));
            panelBg.setStroke(diagDp(this, 2), 0xFF20C9F5);
            panel.setBackground(panelBg);

            TextView heading = new TextView(this);
            heading.setText("OPEN PILOT");
            heading.setTextColor(0xFF75DDFB);
            heading.setTextSize(19);
            heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            heading.setGravity(Gravity.CENTER);
            heading.setLetterSpacing(0.12f);
            panel.addView(heading, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, diagDp(this, 38)));

            TextView subtitle = new TextView(this);
            subtitle.setText("SELECT A PILOT");
            subtitle.setTextColor(0xFFB8D7E9);
            subtitle.setTextSize(12);
            subtitle.setGravity(Gravity.CENTER);
            subtitle.setLetterSpacing(0.08f);
            panel.addView(subtitle, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, diagDp(this, 26)));

            View topRule = new View(this);
            topRule.setBackgroundColor(0xFF20C9F5);
            LinearLayout.LayoutParams ruleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, diagDp(this, 2));
            ruleParams.topMargin = diagDp(this, 5);
            ruleParams.bottomMargin = diagDp(this, 9);
            panel.addView(topRule, ruleParams);

            ScrollView pilotScroll = new ScrollView(this);
            pilotScroll.setFillViewport(false);
            pilotScroll.setVerticalScrollBarEnabled(true);
            LinearLayout pilotRows = new LinearLayout(this);
            pilotRows.setOrientation(LinearLayout.VERTICAL);
            for (int i = 0; i < names.length; i++) {
                final String pilotName = names[i];
                TextView row = new TextView(this);
                row.setText(pilotName);
                row.setTextColor(0xFFEAF8FF);
                row.setTextSize(16);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setSingleLine(true);
                row.setEllipsize(android.text.TextUtils.TruncateAt.END);
                row.setPadding(diagDp(this, 14), 0, diagDp(this, 12), 0);
                GradientDrawable rowBg = new GradientDrawable();
                rowBg.setColor(i % 2 == 0 ? 0xFF0A263D : 0xFF0D3049);
                rowBg.setCornerRadius(diagDp(this, 3));
                rowBg.setStroke(diagDp(this, 1), 0xFF24536D);
                row.setBackground(rowBg);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, diagDp(this, 46));
                rowParams.bottomMargin = diagDp(this, 4);
                pilotRows.addView(row, rowParams);
                row.setOnClickListener(v -> {
                    choice[0] = pilotName;
                    pilotDialog.dismiss();
                });
            }
            pilotScroll.addView(pilotRows);
            panel.addView(pilotScroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            View bottomRule = new View(this);
            bottomRule.setBackgroundColor(0xFF20C9F5);
            LinearLayout.LayoutParams bottomRuleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, diagDp(this, 2));
            bottomRuleParams.topMargin = diagDp(this, 8);
            bottomRuleParams.bottomMargin = diagDp(this, 9);
            panel.addView(bottomRule, bottomRuleParams);

            LinearLayout actions = new LinearLayout(this);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER);
            Button browse = pilotActionButton("BROWSE FILES…", true);
            Button cancel = pilotActionButton("CANCEL", false);
            LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                    0, diagDp(this, 46), 1f);
            actionParams.leftMargin = diagDp(this, 4);
            actionParams.rightMargin = diagDp(this, 4);
            actions.addView(browse, actionParams);
            actions.addView(cancel, new LinearLayout.LayoutParams(actionParams));
            panel.addView(actions);

            pilotDialog = new AlertDialog.Builder(this).setView(panel).create();
            pilotDialog.setOnDismissListener(dialog -> done.countDown());
            browse.setOnClickListener(v -> {
                choice[0] = "";
                pilotDialog.dismiss();
            });
            cancel.setOnClickListener(v -> pilotDialog.dismiss());
            pilotDialog.show();
            int screenWidth = getResources().getDisplayMetrics().widthPixels;
            int dialogWidth = Math.min(diagDp(this, 720), screenWidth - diagDp(this, 40));
            pilotDialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            pilotDialog.getWindow().setLayout(dialogWidth, diagDp(this, 440));
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
        return choice[0];
    }

    private Button pilotActionButton(String label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        button.setTextColor(primary ? 0xFF071A2D : 0xFF75DDFB);
        button.setPadding(diagDp(this, 6), 0, diagDp(this, 6), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(primary ? 0xFF75DDFB : 0xFF0A263D);
        background.setCornerRadius(diagDp(this, 4));
        background.setStroke(diagDp(this, 1), 0xFF20C9F5);
        button.setBackground(background);
        return button;
    }

    /** Resolve a SAF document URI to its provider-supplied filename for the native pilot loader. */
    public String getOpenableDisplayName(String uriString) {
        if (uriString == null || uriString.isEmpty()) return null;
        Uri uri = Uri.parse(uriString);
        try (Cursor cursor = getContentResolver().query(
                uri, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) return cursor.getString(column);
            }
        } catch (RuntimeException e) {
            android.util.Log.e("EVNova", "Could not resolve selected pilot filename", e);
        }
        return null;
    }

    /** Copy a SAF content URI to a private temporary file for the native pilot loader. */
    public boolean copyOpenableToPath(String uriString, String destinationPath) {
        if (uriString == null || uriString.isEmpty()
                || destinationPath == null || destinationPath.isEmpty()) return false;
        Uri uri = Uri.parse(uriString);
        try (InputStream input = getContentResolver().openInputStream(uri);
             FileOutputStream output = new FileOutputStream(destinationPath, false)) {
            if (input == null) return false;
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (count > 0) output.write(buffer, 0, count);
            }
            output.flush();
            return true;
        } catch (Exception e) {
            android.util.Log.e("EVNova", "Could not copy selected pilot document", e);
            return false;
        }
    }

    @Override
    protected void main() {
        String edition = getIntent() != null
                ? getIntent().getStringExtra("evnova.edition") : null;
        if (edition == null || edition.trim().isEmpty()) edition = DEFAULT_EDITION;
        String userFolder = getFilesDir().getAbsolutePath() + "/evn-user";
        if (!nativeConfigurePaths(userFolder, edition)) {
            android.util.Log.e("EVNova", "Could not configure native game edition paths");
        }
        super.main();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // The game activity is always landscape/full-screen. Request immersive mode
        // before adding the touch overlay so its coordinates use the final viewport.
        setWindowStyle(true);
        gamepad = new EVNovaGamepad(this);
        if (!mBrokenLibraries && mLayout != null) {
            touchControls = new EVNovaTouchControls(this);
            mLayout.addView(touchControls, new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            touchControls.bringToFront();

            // The native runtime controls this shortcut's lifetime: show it on
            // the title screen and hide it as soon as gameplay begins.
            titleKeyboardButton = new Button(this);
            titleKeyboardButton.setVisibility(titleKeyboardVisible ? View.VISIBLE : View.GONE);
            titleKeyboardButton.setText("TOGGLE KEYBOARD");
            titleKeyboardButton.setAllCaps(false);
            titleKeyboardButton.setTextSize(12);
            titleKeyboardButton.setTextColor(0xFF75DDFB);
            titleKeyboardButton.setTypeface(android.graphics.Typeface.DEFAULT,
                    android.graphics.Typeface.BOLD);
            titleKeyboardButton.setPadding(diagDp(this, 12), 0, diagDp(this, 12), 0);
            GradientDrawable keyboardBg = new GradientDrawable();
            keyboardBg.setColor(0xFF071A2D);
            keyboardBg.setCornerRadius(diagDp(this, 7));
            keyboardBg.setStroke(diagDp(this, 2), 0xFF20C9F5);
            titleKeyboardButton.setBackground(keyboardBg);
            RelativeLayout.LayoutParams keyboardParams = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, diagDp(this, 42));
            keyboardParams.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            keyboardParams.addRule(RelativeLayout.ALIGN_PARENT_LEFT);
            keyboardParams.leftMargin = diagDp(this, 12);
            keyboardParams.topMargin = diagDp(this, 12);
            mLayout.addView(titleKeyboardButton, keyboardParams);
            titleKeyboardButton.bringToFront();
            titleKeyboardButton.setOnClickListener(v -> toggleTitleKeyboard());

            // The supplied wide EVN-NATIVE PROJECT artwork is shown only on
            // the Enhanced title screen. The square launcher icon remains separate.
            titleProjectLogo = new ImageView(this);
            try (InputStream logoStream = getAssets().open(
                    "launcher/evn_native_project_logo_overlay.webp.b64");
                 ByteArrayOutputStream encoded = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = logoStream.read(buffer)) != -1) {
                    if (count > 0) encoded.write(buffer, 0, count);
                }
                byte[] imageBytes = Base64.decode(encoded.toByteArray(), Base64.DEFAULT);
                Bitmap logo = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.length);
                if (logo != null) titleProjectLogo.setImageBitmap(logo);
            } catch (Exception error) {
                android.util.Log.w("EVNova", "Could not load EVN-Native project title artwork", error);
            }
            titleProjectLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            titleProjectLogo.setClickable(false);
            titleProjectLogo.setFocusable(false);
            titleProjectLogo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            titleProjectLogo.setVisibility(titleProjectLogoVisible ? View.VISIBLE : View.GONE);
            int logoWidth = Math.round(getResources().getDisplayMetrics().widthPixels * 0.58f);
            int logoHeight = Math.max(diagDp(this, 24), Math.round(logoWidth / 6.12f));
            RelativeLayout.LayoutParams logoParams = new RelativeLayout.LayoutParams(
                    logoWidth, logoHeight);
            logoParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
            // Align the wide mark with the title artwork's original subtitle position.
            logoParams.topMargin = Math.max(0,
                    Math.round(getResources().getDisplayMetrics().heightPixels * 0.456f)
                            - logoHeight / 2);
            mLayout.addView(titleProjectLogo, logoParams);
        }
    }

    /** Open the Android IME when hidden, or dismiss it when already visible. */
    private void toggleTitleKeyboard() {
        boolean imeVisible = false;
        if (android.os.Build.VERSION.SDK_INT >= 30 && mLayout != null) {
            android.view.WindowInsets insets = mLayout.getRootWindowInsets();
            imeVisible = insets != null && insets.isVisible(
                    android.view.WindowInsets.Type.ime());
        } else {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            imeVisible = imm != null && imm.isAcceptingText();
        }

        if (imeVisible) {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && mLayout != null)
                imm.hideSoftInputFromWindow(mLayout.getWindowToken(), 0);
        } else {
            onNativeStartTextInput();
        }
    }

    @Override
    protected boolean onUnhandledMessage(int command, Object param) {
        // Must match SDL_SendAndroidMessage(0x8001u, ...) in shell.c.
        if (command == 0x8001) {
            titleKeyboardVisible = param instanceof Integer && ((Integer) param) != 0;
            if (titleKeyboardButton != null) {
                titleKeyboardButton.setVisibility(titleKeyboardVisible ? View.VISIBLE : View.GONE);
                if (titleKeyboardVisible) titleKeyboardButton.bringToFront();
            }
            return true;
        }
        if (command == 0x8002) {
            titleProjectLogoVisible = param instanceof Integer && ((Integer) param) != 0;
            if (titleProjectLogo != null)
                titleProjectLogo.setVisibility(titleProjectLogoVisible ? View.VISIBLE : View.GONE);
            return true;
        }
        return super.onUnhandledMessage(command, param);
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
        // Releases the game thread if it is waiting on the pilot list.
        if (pilotDialog != null) pilotDialog.dismiss();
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

    private static int diagDp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }

    public static void showControllerDiagnostics(Context context) {
        StringBuilder report = new StringBuilder();
        report.append("ANDROID INPUT DEVICES\n");
        int[] ids = InputDevice.getDeviceIds();
        if (ids.length == 0) report.append("No Android input devices reported.\n");
        for (int id : ids) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null) continue;
            report.append("\n").append(device.getName())
                    .append("\n id=").append(id)
                    .append(" sources=0x").append(Integer.toHexString(device.getSources()))
                    .append(" vendor=").append(device.getVendorId())
                    .append(" product=").append(device.getProductId())
                    .append(" external=").append(device.isExternal());
            List<InputDevice.MotionRange> ranges = device.getMotionRanges();
            for (InputDevice.MotionRange range : ranges) {
                report.append("\n  ").append(MotionEvent.axisToString(range.getAxis()))
                        .append(" min=").append(range.getMin())
                        .append(" max=").append(range.getMax())
                        .append(" flat=").append(range.getFlat());
            }
            report.append('\n');
        }
        report.append("\nRECENT CONTROLLER EVENTS\n");
        synchronized (EVNovaActivity.class) {
            report.append(controllerEvents.length() == 0
                    ? "No controller key or joystick motion events captured yet.\n"
                    : controllerEvents.toString());
        }

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(diagDp(context, 16), diagDp(context, 14),
                diagDp(context, 16), diagDp(context, 14));
        android.graphics.drawable.GradientDrawable panelBg =
                new android.graphics.drawable.GradientDrawable();
        panelBg.setColor(0xFF071A2D);
        panelBg.setCornerRadius(diagDp(context, 10));
        panelBg.setStroke(diagDp(context, 2), 0xFF20C9F5);
        panel.setBackground(panelBg);

        TextView heading = new TextView(context);
        heading.setText("CONTROLLER DIAGNOSTICS");
        heading.setTextColor(0xFF75DDFB);
        heading.setTextSize(17);
        heading.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        heading.setGravity(android.view.Gravity.CENTER);
        panel.addView(heading, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, diagDp(context, 38)));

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
        output.setPadding(diagDp(context, 12), diagDp(context, 12),
                diagDp(context, 12), diagDp(context, 12));
        scroll.addView(output, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollParams.topMargin = diagDp(context, 8);
        scrollParams.bottomMargin = diagDp(context, 8);
        panel.addView(scroll, scrollParams);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(android.view.Gravity.CENTER);
        Button copy = new Button(context);
        copy.setText("Copy Report");
        copy.setAllCaps(false);
        copy.setTextColor(0xFFEAF8FF);
        copy.setTextSize(13);
        android.graphics.drawable.GradientDrawable actionBg =
                new android.graphics.drawable.GradientDrawable();
        actionBg.setColor(0xFF103653);
        actionBg.setCornerRadius(diagDp(context, 7));
        actionBg.setStroke(diagDp(context, 1), 0xFF20C9F5);
        copy.setBackground(actionBg);

        Button close = new Button(context);
        close.setText("Close");
        close.setAllCaps(false);
        close.setTextColor(0xFFDCECF7);
        close.setTextSize(13);
        android.graphics.drawable.GradientDrawable closeBg =
                new android.graphics.drawable.GradientDrawable();
        closeBg.setColor(0xFF0B263D);
        closeBg.setCornerRadius(diagDp(context, 7));
        closeBg.setStroke(diagDp(context, 1), 0xFF20C9F5);
        close.setBackground(closeBg);

        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                0, diagDp(context, 46), 1f);
        actionParams.leftMargin = diagDp(context, 4);
        actionParams.rightMargin = diagDp(context, 4);
        actions.addView(copy, actionParams);
        actions.addView(close, new LinearLayout.LayoutParams(
                0, diagDp(context, 46), 1f));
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
        float density = context.getResources().getDisplayMetrics().density;
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int screenHeight = context.getResources().getDisplayMetrics().heightPixels;
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            dialog.getWindow().setLayout(
                    Math.min(screenWidth - (int)(28 * density), (int)(680 * density)),
                    Math.min(screenHeight - (int)(32 * density), (int)(900 * density)));
        }
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int width = context.getResources().getDisplayMetrics().widthPixels;
            int height = context.getResources().getDisplayMetrics().heightPixels;
            dialog.getWindow().setLayout(Math.min(width - diagDp(context, 32),
                    diagDp(context, 620)),
                    Math.min((int) (height * 0.82f), diagDp(context, 680)));
        }
    }
}

// Rebuild trigger: corrected Classic launcher cover asset.
