package com.evnova.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.SparseIntArray;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import org.libsdl.app.SDLActivity;

/**
 * Gamepad support for handhelds (AYN Odin, Retroid, ...) and Bluetooth pads.
 *
 * EV Nova itself only reads the keyboard and mouse, so this class translates physical
 * gamepad input into the same Android key codes the touch overlay already sends
 * (SDLActivity.onNativeKeyDown/Up), and the right stick into a mouse pointer for the
 * game's mouse-driven menus. Bindings are remappable from a native Android dialog.
 *
 * Call handleKey() / handleMotion() from the activity's dispatch methods; both return
 * true when the event was consumed.
 */
public final class EVNovaGamepad {
    // ---- actions the game understands -------------------------------------------------
    static final int A_NONE = 0, A_THRUST = 1, A_REVERSE = 2, A_LEFT = 3, A_RIGHT = 4,
            A_FIRE = 5, A_SECONDARY = 6, A_AFTERBURNER = 7, A_TARGET = 8, A_NEXT_TARGET = 9,
            A_LAND = 10, A_HYPER = 11, A_ESCAPE = 12, A_SPEED = 13, A_MAP = 14, A_INFO = 15,
            A_SYSTEM = 16, A_BOARD = 17, A_ENTER = 18, A_CLICK = 19;

    private static final String[] ACTION_NAMES = {
            "None", "Thrust (up)", "Reverse / slow (down)", "Turn left", "Turn right",
            "Primary fire", "Secondary fire", "Afterburner", "Target", "Next target",
            "Land", "Hyper jump", "Escape", "2X speed", "Map", "Info", "System",
            "Board ship", "Enter / Return", "Mouse click"
    };
    // Same keys as the touch overlay (EVNovaTouchControls.keyFor).
    private static final int[] ACTION_KEYS = {
            0, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_Z,
            KeyEvent.KEYCODE_GRAVE, KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_J,
            KeyEvent.KEYCODE_ESCAPE, 0, KeyEvent.KEYCODE_M,
            KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_P, KeyEvent.KEYCODE_B,
            KeyEvent.KEYCODE_ENTER, 0
    };

    // ---- physical inputs that can be bound ("slots") ----------------------------------
    private static final int LS_UP = 1001, LS_DOWN = 1002, LS_LEFT = 1003, LS_RIGHT = 1004,
            RS_UP = 1005, RS_DOWN = 1006, RS_LEFT = 1007, RS_RIGHT = 1008;
    /** Axis-derived inputs get their own id so a key and an axis for the same slot don't cancel. */
    private static final int AXIS_ID = 10000;

    private static final int[] SLOTS = {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2, KeyEvent.KEYCODE_BUTTON_THUMBL,
            KeyEvent.KEYCODE_BUTTON_THUMBR, KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            LS_UP, LS_DOWN, LS_LEFT, LS_RIGHT, RS_UP, RS_DOWN, RS_LEFT, RS_RIGHT
    };
    private static final String[] SLOT_NAMES = {
            "A button", "B button", "X button", "Y button", "L1 (left bumper)",
            "R1 (right bumper)", "L2 (left trigger)", "R2 (right trigger)",
            "L3 (left stick click)", "R3 (right stick click)", "Start", "Select / Back", "Mode / Home",
            "D-pad up", "D-pad down", "D-pad left", "D-pad right",
            "Left stick up", "Left stick down", "Left stick left", "Left stick right",
            "Right stick up", "Right stick down", "Right stick left", "Right stick right"
    };

    private static int defaultAction(int slot) {
        switch (slot) {
            case KeyEvent.KEYCODE_BUTTON_A: return A_FIRE;
            case KeyEvent.KEYCODE_BUTTON_B: return A_SECONDARY;
            case KeyEvent.KEYCODE_BUTTON_X: return A_TARGET;
            case KeyEvent.KEYCODE_BUTTON_Y: return A_NEXT_TARGET;
            case KeyEvent.KEYCODE_BUTTON_L1: return A_AFTERBURNER;
            case KeyEvent.KEYCODE_BUTTON_R1: return A_HYPER;
            case KeyEvent.KEYCODE_BUTTON_L2: return A_SECONDARY;
            case KeyEvent.KEYCODE_BUTTON_R2: return A_FIRE;
            case KeyEvent.KEYCODE_BUTTON_THUMBL: return A_LAND;
            case KeyEvent.KEYCODE_BUTTON_THUMBR: return A_CLICK;
            case KeyEvent.KEYCODE_BUTTON_START: return A_ESCAPE;
            case KeyEvent.KEYCODE_BUTTON_SELECT: return A_MAP;
            case KeyEvent.KEYCODE_BUTTON_MODE: return A_INFO;
            case KeyEvent.KEYCODE_DPAD_UP: case LS_UP: return A_THRUST;
            case KeyEvent.KEYCODE_DPAD_DOWN: case LS_DOWN: return A_REVERSE;
            case KeyEvent.KEYCODE_DPAD_LEFT: case LS_LEFT: return A_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: case LS_RIGHT: return A_RIGHT;
            default: return A_NONE;
        }
    }

    // ---- state -------------------------------------------------------------------------
    private static EVNovaGamepad instance;

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SparseIntArray bindings = new SparseIntArray();   // slot -> action
    private final SparseIntArray inputAction = new SparseIntArray(); // pressed input id -> action
    private final SparseIntArray keyRefs = new SparseIntArray();     // game key -> press count

    private static final String[] PROFILE_NAMES = {
            "AYN Odin 2", "Bluetooth Controller", "Generic Gamepad", "Custom 1"
    };
    private String activeProfile = PROFILE_NAMES[0];
    private boolean enabled, pointerMode;
    private float deadzone, pointerSpeed;

    private String profileKey(String suffix) {
        return "profile_" + PROFILE_NAMES[profileIndex(activeProfile)].replace(' ', '_') + "_" + suffix;
    }

    private static int profileIndex(String name) {
        for (int i = 0; i < PROFILE_NAMES.length; i++)
            if (PROFILE_NAMES[i].equals(name)) return i;
        return 0;
    }

    private void loadProfile(String profile) {
        activeProfile = PROFILE_NAMES[profileIndex(profile)];
        String prefix = "profile_" + activeProfile.replace(' ', '_') + "_";
        boolean configured = prefs.getBoolean(prefix + "configured", false);
        enabled = prefs.getBoolean(prefix + "enabled", configured ? true : prefs.getBoolean("enabled", true));
        pointerMode = prefs.getBoolean(prefix + "pointer", configured ? true : prefs.getBoolean("pointer", true));
        deadzone = prefs.getFloat(prefix + "deadzone", configured ? 0.15f : prefs.getFloat("deadzone", 0.15f));
        pointerSpeed = prefs.getFloat(prefix + "pointer_speed", configured ? 1.0f : prefs.getFloat("pointer_speed", 1.0f));
        bindings.clear();
        for (int slot : SLOTS) {
            int fallback = configured ? defaultAction(slot) : prefs.getInt("bind_" + slot, defaultAction(slot));
            bindings.put(slot, prefs.getInt(prefix + "bind_" + slot, fallback));
        }
    }

    // pointer (right stick as mouse)
    private float pointerX = -1, pointerY = -1, pvx, pvy;
    private boolean mouseHeld, tickerOn;
    private long lastTick;

    public EVNovaGamepad(Activity activity) {
        this.activity = activity;
        this.prefs = activity.getSharedPreferences("evnova_gamepad", Context.MODE_PRIVATE);
        load();
        instance = this;
    }

    /** The active instance, for the settings button in the touch overlay. */
    public static EVNovaGamepad get() { return instance; }

    public void detach() {
        releaseAll();
        if (instance == this) instance = null;
    }

    private void load() {
        activeProfile = prefs.getString("active_profile", PROFILE_NAMES[0]);
        loadProfile(activeProfile);
    }

    // ---- event entry points ------------------------------------------------------------
    /** Gamepad buttons and pad D-pads. Returns true if the event was consumed. */
    public boolean handleKey(KeyEvent e) {
        if (!enabled) return false;
        int code = e.getKeyCode();
        if (!isPadKey(e, code)) return false;
        int act = e.getAction();
        if (act == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) {
                setInput(code, code, true);
                // Start + Select together opens the gamepad settings.
                if (inputAction.indexOfKey(KeyEvent.KEYCODE_BUTTON_START) >= 0
                        && inputAction.indexOfKey(KeyEvent.KEYCODE_BUTTON_SELECT) >= 0) {
                    releaseAll();
                    showSettings(activity);
                }
            }
        } else if (act == KeyEvent.ACTION_UP) {
            setInput(code, code, false);
        }
        return true;
    }

    /** Joystick axes: sticks, triggers and hat D-pads. Returns true if consumed. */
    public boolean handleMotion(MotionEvent e) {
        if (!enabled) return false;
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || e.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        InputDevice dev = e.getDevice();

        float press = Math.max(0.3f, Math.min(0.8f, deadzone + 0.25f));

        // left stick -> digital directions (the game takes keys, like the touch stick)
        float lx = e.getAxisValue(MotionEvent.AXIS_X), ly = e.getAxisValue(MotionEvent.AXIS_Y);
        axisDigital(LS_LEFT, -lx, press);
        axisDigital(LS_RIGHT, lx, press);
        axisDigital(LS_UP, -ly, press);
        axisDigital(LS_DOWN, ly, press);

        // hat D-pad
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        axisDigital(KeyEvent.KEYCODE_DPAD_LEFT, -hx, 0.5f);
        axisDigital(KeyEvent.KEYCODE_DPAD_RIGHT, hx, 0.5f);
        axisDigital(KeyEvent.KEYCODE_DPAD_UP, -hy, 0.5f);
        axisDigital(KeyEvent.KEYCODE_DPAD_DOWN, hy, 0.5f);

        // triggers (some pads report them as BRAKE/GAS)
        float lt = Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE));
        float rt = Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS));
        axisDigital(KeyEvent.KEYCODE_BUTTON_L2, lt, 0.5f);
        axisDigital(KeyEvent.KEYCODE_BUTTON_R2, rt, 0.5f);

        // right stick: Android reports it as Z/RZ on most pads, RX/RY on others
        float rx, ry;
        if (hasAxis(dev, MotionEvent.AXIS_Z) && hasAxis(dev, MotionEvent.AXIS_RZ)) {
            rx = e.getAxisValue(MotionEvent.AXIS_Z);
            ry = e.getAxisValue(MotionEvent.AXIS_RZ);
        } else {
            rx = e.getAxisValue(MotionEvent.AXIS_RX);
            ry = e.getAxisValue(MotionEvent.AXIS_RY);
        }
        if (pointerMode) {
            axisDigital(RS_LEFT, 0, press); axisDigital(RS_RIGHT, 0, press);
            axisDigital(RS_UP, 0, press); axisDigital(RS_DOWN, 0, press);
            setPointerVelocity(rx, ry);
        } else {
            setPointerVelocity(0, 0);
            axisDigital(RS_LEFT, -rx, press);
            axisDigital(RS_RIGHT, rx, press);
            axisDigital(RS_UP, -ry, press);
            axisDigital(RS_DOWN, ry, press);
        }
        return true;
    }

    private static boolean hasAxis(InputDevice dev, int axis) {
        return dev != null && dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) != null;
    }

    private static boolean isPadKey(KeyEvent e, int code) {
        if (code >= KeyEvent.KEYCODE_BUTTON_A && code <= KeyEvent.KEYCODE_BUTTON_MODE) return true;
        if (code >= KeyEvent.KEYCODE_DPAD_UP && code <= KeyEvent.KEYCODE_DPAD_RIGHT) {
            // A real keyboard's arrow keys are left alone; only pad D-pads are taken.
            int s = e.getSource();
            InputDevice d = e.getDevice();
            if (d != null) s |= d.getSources();
            return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                    || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
        }
        return false;
    }

    // ---- press / release bookkeeping ---------------------------------------------------
    private void axisDigital(int slot, float value, float press) {
        int id = AXIS_ID + slot;
        boolean was = inputAction.indexOfKey(id) >= 0;
        boolean now = was ? value > press - 0.1f : value > press;
        setInput(id, slot, now);
    }

    private void setInput(int inputId, int slot, boolean down) {
        boolean was = inputAction.indexOfKey(inputId) >= 0;
        if (down && !was) {
            int action = bindings.get(slot, A_NONE);
            inputAction.put(inputId, action);
            press(action);
        } else if (!down && was) {
            int action = inputAction.get(inputId);
            inputAction.delete(inputId);
            release(action);
        }
    }

    private void press(int action) {
        if (action == A_NONE) return;
        if (action == A_MAP) EVNovaTouchControls.toggleMapScreen();
        else if (action == A_ESCAPE) EVNovaTouchControls.closeMapScreen();
        if (action == A_CLICK) { mouseDown(); return; }
        int key = ACTION_KEYS[action];
        if (key == 0) return;
        if (action == A_SPEED) {
            EVNovaTouchControls.toggleSpeedMode();
            return;
        }
        int n = keyRefs.get(key, 0);
        keyRefs.put(key, n + 1);
        if (n == 0) SDLActivity.onNativeKeyDown(key);
    }

    private void release(int action) {
        if (action == A_NONE || action == A_SPEED) return;
        if (action == A_CLICK) { mouseUp(); return; }
        int key = ACTION_KEYS[action];
        if (key == 0) return;
        int n = keyRefs.get(key, 0);
        if (n <= 0) return;
        if (n == 1) { keyRefs.delete(key); SDLActivity.onNativeKeyUp(key); }
        else keyRefs.put(key, n - 1);
    }

    /** Lift everything: focus loss, pause, controller removed, settings opened. */
    public void releaseAll() {
        for (int i = inputAction.size() - 1; i >= 0; i--) release(inputAction.valueAt(i));
        inputAction.clear();
        for (int i = keyRefs.size() - 1; i >= 0; i--) SDLActivity.onNativeKeyUp(keyRefs.keyAt(i));
        keyRefs.clear();
        mouseUp();
        pvx = 0;
        pvy = 0;
    }

    // ---- right stick as a mouse pointer ------------------------------------------------
    private void setPointerVelocity(float x, float y) {
        float mag = (float) Math.sqrt(x * x + y * y);
        if (mag < deadzone) { pvx = 0; pvy = 0; return; }
        float s = (mag - deadzone) / (1f - deadzone);
        s = Math.min(1f, s) * Math.min(1f, s); // gentle curve: fine control near the centre
        View v = activity.getWindow().getDecorView();
        float perSecond = Math.max(1, v.getWidth()) * 0.8f * pointerSpeed;
        pvx = x / mag * s * perSecond;
        pvy = y / mag * s * perSecond;
        if (!tickerOn) {
            tickerOn = true;
            lastTick = SystemClock.uptimeMillis();
            handler.post(ticker);
        }
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (pvx == 0 && pvy == 0) { tickerOn = false; return; }
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, (now - lastTick) / 1000f);
            lastTick = now;
            movePointer(pvx * dt, pvy * dt);
            handler.postDelayed(this, 8);
        }
    };

    private void ensurePointer() {
        View v = activity.getWindow().getDecorView();
        if (pointerX < 0) { pointerX = v.getWidth() / 2f; pointerY = v.getHeight() / 2f; }
    }

    private void movePointer(float dx, float dy) {
        ensurePointer();
        View v = activity.getWindow().getDecorView();
        pointerX = Math.max(0, Math.min(v.getWidth() - 1, pointerX + dx));
        pointerY = Math.max(0, Math.min(v.getHeight() - 1, pointerY + dy));
        SDLActivity.onNativeMouse(mouseHeld ? MotionEvent.BUTTON_PRIMARY : 0,
                mouseHeld ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_HOVER_MOVE,
                pointerX, pointerY, false);
    }

    private void mouseDown() {
        if (mouseHeld) return;
        ensurePointer();
        mouseHeld = true;
        SDLActivity.onNativeMouse(MotionEvent.BUTTON_PRIMARY, MotionEvent.ACTION_DOWN, pointerX, pointerY, false);
    }

    private void mouseUp() {
        if (!mouseHeld) return;
        mouseHeld = false;
        SDLActivity.onNativeMouse(0, MotionEvent.ACTION_UP, pointerX, pointerY, false);
    }

    /** Open the same saved gamepad configuration from the launcher. */
    public static void showLauncherSettings(Activity host) {
        if (host == null) return;
        EVNovaGamepad editor = new EVNovaGamepad(host);
        editor.showSettings(host);
    }

    // ---- native Android settings dialog ------------------------------------------------
    public void showSettings(Context ctx) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        final int pad = (int) (16 * d);
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(pad, (int) (8 * d), pad, (int) (4 * d));

        TextView profileLabel = new TextView(ctx);
        profileLabel.setText("Controller profile");
        profileLabel.setTextSize(15);
        panel.addView(profileLabel);
        final Spinner profilePicker = new Spinner(ctx);
        ArrayAdapter<String> profileAdapter = styledSpinnerAdapter(ctx, PROFILE_NAMES);
        styleSpinner(profilePicker, ctx);
        profilePicker.setAdapter(profileAdapter);
        profilePicker.setSelection(profileIndex(activeProfile));
        panel.addView(profilePicker);

        final Switch enable = new Switch(ctx);
        enable.setText("Enable gamepad");
        enable.setChecked(enabled);
        panel.addView(enable);

        final TextView dzLabel = new TextView(ctx);
        dzLabel.setPadding(0, (int) (12 * d), 0, 0);
        panel.addView(dzLabel);
        final SeekBar dz = new SeekBar(ctx);
        dz.setMax(45); // 5%..50%
        dz.setProgress(Math.round(deadzone * 100) - 5);
        dzLabel.setText("Stick dead zone: " + (dz.getProgress() + 5) + "%");
        dz.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean u) {
                dzLabel.setText("Stick dead zone: " + (v + 5) + "%");
            }
        });
        panel.addView(dz);

        final CheckBox pointer = new CheckBox(ctx);
        pointer.setText("Right stick moves the mouse pointer (menus)");
        pointer.setChecked(pointerMode);
        panel.addView(pointer);

        final TextView spLabel = new TextView(ctx);
        panel.addView(spLabel);
        final SeekBar sp = new SeekBar(ctx);
        sp.setMax(150); // 50%..200%
        sp.setProgress(Math.round(pointerSpeed * 100) - 50);
        spLabel.setText("Pointer speed: " + (sp.getProgress() + 50) + "%");
        sp.setOnSeekBarChangeListener(new SimpleSeek() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean u) {
                spLabel.setText("Pointer speed: " + (v + 50) + "%");
            }
        });
        panel.addView(sp);

        TextView head = new TextView(ctx);
        head.setText("Button bindings");
        head.setTextSize(16);
        head.setPadding(0, (int) (14 * d), 0, (int) (4 * d));
        panel.addView(head);

        final Spinner[] spinners = new Spinner[SLOTS.length];
        for (int i = 0; i < SLOTS.length; i++) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = new TextView(ctx);
            name.setText(SLOT_NAMES[i]);
            row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            Spinner s = new Spinner(ctx);
            ArrayAdapter<String> ad = styledSpinnerAdapter(ctx, ACTION_NAMES);
            s.setAdapter(ad);
            styleSpinner(s, ctx);
            s.setSelection(bindings.get(SLOTS[i], A_NONE));
            row.addView(s, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            panel.addView(row);
            spinners[i] = s;
        }

        profilePicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            private boolean initial = true;
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view,
                                                 int position, long id) {
                if (initial) { initial = false; return; }
                loadProfile(PROFILE_NAMES[position]);
                enable.setChecked(enabled);
                pointer.setChecked(pointerMode);
                dz.setProgress(Math.max(0, Math.min(45, Math.round(deadzone * 100) - 5)));
                sp.setProgress(Math.max(0, Math.min(150, Math.round(pointerSpeed * 100) - 50)));
                for (int j = 0; j < SLOTS.length; j++)
                    spinners[j].setSelection(bindings.get(SLOTS[j], defaultAction(SLOTS[j])));
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });

        Button reset = new Button(ctx);
        reset.setText("Reset bindings to defaults");
        reset.setAllCaps(false);
        reset.setOnClickListener(v -> {
            for (int i = 0; i < SLOTS.length; i++) spinners[i].setSelection(defaultAction(SLOTS[i]));
            pointer.setChecked(true);
            dz.setProgress(10);
            sp.setProgress(50);
        });
        panel.addView(reset);

        Button help = new Button(ctx);
        help.setText("Help & controls guide");
        help.setAllCaps(false);
        help.setOnClickListener(v -> showControlsHelp(ctx));
        panel.addView(help);

        Button diag = new Button(ctx);
        diag.setText("Controller diagnostics");
        diag.setAllCaps(false);
        diag.setOnClickListener(v -> EVNovaActivity.showControllerDiagnostics(ctx));
        panel.addView(diag);

        TextView note = new TextView(ctx);
        note.setText("Tip: hold Start + Select together at any time to open this screen. "
                + "Left stick and D-pad fly the ship.");
        note.setTextSize(12);
        note.setPadding(0, (int) (8 * d), 0, 0);
        panel.addView(note);

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setView(panel)
                .setNegativeButton("CLOSE", null)
                .setPositiveButton("SAVE", (whichDialog, which) -> {
                    releaseAll();
                    activeProfile = PROFILE_NAMES[profilePicker.getSelectedItemPosition()];
                    String prefix = "profile_" + activeProfile.replace(' ', '_') + "_";
                    SharedPreferences.Editor ed = prefs.edit();
                    ed.putString("active_profile", activeProfile);
                    ed.putBoolean(prefix + "configured", true);
                    ed.putBoolean(prefix + "enabled", enable.isChecked());
                    ed.putBoolean(prefix + "pointer", pointer.isChecked());
                    ed.putFloat(prefix + "deadzone", (dz.getProgress() + 5) / 100f);
                    ed.putFloat(prefix + "pointer_speed", (sp.getProgress() + 50) / 100f);
                    for (int i = 0; i < SLOTS.length; i++)
                        ed.putInt(prefix + "bind_" + SLOTS[i], spinners[i].getSelectedItemPosition());
                    // Keep legacy values in sync for compatibility with older app builds.
                    ed.putBoolean("enabled", enable.isChecked());
                    ed.putBoolean("pointer", pointer.isChecked());
                    ed.putFloat("deadzone", (dz.getProgress() + 5) / 100f);
                    ed.putFloat("pointer_speed", (sp.getProgress() + 50) / 100f);
                    for (int i = 0; i < SLOTS.length; i++)
                        ed.putInt("bind_" + SLOTS[i], spinners[i].getSelectedItemPosition());
                    ed.apply();
                    load();
                })
                .create();
        EVNovaTouchControls.styleSettingsDialog(dialog, panel, "GAMEPAD CONFIGURATION");
        dialog.show();
    }

    /** Escape Velocity blue/cyan spinner rows, shared by profile and binding pickers. */
    private static ArrayAdapter<String> styledSpinnerAdapter(Context ctx, String[] values) {
        return new ArrayAdapter<String>(ctx, android.R.layout.simple_spinner_item, values) {
            private TextView row(Context context, int position, android.view.ViewGroup parent, boolean dropdown) {
                TextView text = new TextView(context);
                float density = context.getResources().getDisplayMetrics().density;
                text.setText(getItem(position));
                text.setTextColor(0xFFEAF8FF);
                text.setTextSize(15);
                text.setGravity(android.view.Gravity.CENTER_VERTICAL);
                text.setPadding((int)(14*density), (int)(8*density),
                        (int)(12*density), (int)(8*density));
                text.setMinHeight((int)((dropdown ? 46 : 44)*density));
                if (dropdown) {
                    android.graphics.drawable.GradientDrawable bg =
                            new android.graphics.drawable.GradientDrawable();
                    bg.setColor(0xFF103653);
                    bg.setCornerRadius(6*density);
                    bg.setStroke((int)(1*density), 0xFF20C9F5);
                    text.setBackground(bg);
                }
                return text;
            }
            @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
                return row(ctx, position, parent, false);
            }
            @Override public View getDropDownView(int position, View convertView, android.view.ViewGroup parent) {
                return row(ctx, position, parent, true);
            }
        };
    }

    private static void styleSpinner(Spinner spinner, Context ctx) {
        float density = ctx.getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xFF0B263D);
        bg.setCornerRadius(7*density);
        bg.setStroke((int)(1.5f*density), 0xFF20C9F5);
        spinner.setBackground(bg);
        spinner.setPopupBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xFF071A2D));
        spinner.setPadding((int)(8*density), 0, (int)(8*density), 0);
    }

    /** A concise guide to the actions and the factory AYN Odin 2 profile. */
    private static void showControlsHelp(Context ctx) {
        final float d = ctx.getResources().getDisplayMetrics().density;
        LinearLayout guide = new LinearLayout(ctx);
        guide.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * d);
        guide.setPadding(pad, (int) (10 * d), pad, (int) (10 * d));

        addHelpSection(ctx, guide, "FLIGHT",
                "Left stick or D-pad: thrust, reverse and turn.\n"
                + "Right stick: move the mouse pointer in menus when pointer mode is enabled.");
        addHelpSection(ctx, guide, "COMBAT",
                "Primary fire: fire your main weapon.\n"
                + "Secondary fire: use your secondary weapon.\n"
                + "Afterburner: engage afterburners.\n"
                + "Target: select a target.  Next target: cycle to the next target.");
        addHelpSection(ctx, guide, "NAVIGATION",
                "Land: attempt to land when a suitable planet or station is targeted.\n"
                + "Hyper jump: initiate a jump when the system and destination allow it.\n"
                + "Map: open or close the map.");
        addHelpSection(ctx, guide, "OTHER ACTIONS",
                "Escape: close the map or back out of a screen.\n"
                + "2X speed: toggle the game clock speed.\n"
                + "Info, System, Board and Hail: access the corresponding in-game actions.");
        addHelpSection(ctx, guide, "DEFAULT AYN ODIN 2 BUTTONS",
                "A / R2: Primary fire\n"
                + "B / L2: Secondary fire\n"
                + "X: Target   •   Y: Next target\n"
                + "L1: Afterburner   •   R1: Hyper jump\n"
                + "L3: Land   •   R3: Mouse click\n"
                + "Start: Escape   •   Select: Map   •   Mode: Info\n"
                + "D-pad and left stick: fly the ship");
        addHelpSection(ctx, guide, "SETTINGS",
                "Hold Start + Select together to open controller settings. "
                + "Choose a controller profile and change any button binding there. "
                + "The guide shows the factory Odin 2 defaults; your saved profile may differ.");

        ScrollView scroll = new ScrollView(ctx);
        scroll.addView(guide);
        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setView(scroll)
                .setPositiveButton("CLOSE", null)
                .create();
        EVNovaTouchControls.styleSettingsDialog(dialog, guide, "HELP & CONTROLS");
        dialog.show();
    }

    private static void addHelpSection(Context ctx, LinearLayout parent, String heading, String body) {
        TextView title = new TextView(ctx);
        title.setText(heading);
        title.setTextSize(14);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(0, (int) (10 * ctx.getResources().getDisplayMetrics().density), 0, 0);
        parent.addView(title);
        TextView text = new TextView(ctx);
        text.setText(body);
        text.setTextSize(13);
        text.setLineSpacing(2f, 1f);
        text.setPadding(0, (int) (4 * ctx.getResources().getDisplayMetrics().density), 0, 0);
        parent.addView(text);
    }

    /** SeekBar listener with the two unused callbacks stubbed out. */
    private abstract static class SimpleSeek implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar b) { }
        @Override public void onStopTrackingTouch(SeekBar b) { }
    }
}
