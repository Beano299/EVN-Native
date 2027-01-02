package com.evnova.app;

import android.app.AlertDialog;
import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.ViewGroup;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.graphics.Color;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.SparseIntArray;
import android.os.Process;

import org.libsdl.app.SDLActivity;

/** Configurable touch overlay with persistent per-button placement and sizing. */
public final class EVNovaTouchControls extends View {
    private static final int NONE=0, UP=1, DOWN=2, LEFT=3, RIGHT=4, FIRE=5,
        SECONDARY=6, AFTERBURNER=7, MAP=8, LAND=9, TARGET=10, NEXT_TARGET=11, HYPER=12, ESC=13, SPEED=14, INFO=15, SYSTEM=16, BOARD=17, HAIL=18;
    private static final int MODE_DPAD=0, MODE_STICK=1;
    private static final int[] CONTROLS={UP,DOWN,LEFT,RIGHT,AFTERBURNER,FIRE,SECONDARY,TARGET,LAND,NEXT_TARGET,HYPER,ESC,SPEED,MAP,INFO,SYSTEM,BOARD,HAIL};
    private static volatile boolean routeModifierHeld=false;
    private static volatile boolean mapScreenVisible=false;
    private static boolean extendRouteEnabled=false;
    private static EVNovaTouchControls instance;
    private int mapControlPointer=-1,mapControlAction=0;
    private boolean mapPinchGesture=false,mapPinchActive=false;
    private float mapPinchDistance=0.0f;
    public static void releaseRouteModifier(){
        if(routeModifierHeld){SDLActivity.onNativeKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT);routeModifierHeld=false;}
    }
    private static void applyRouteModifier(){
        boolean shouldHold=mapScreenVisible&&extendRouteEnabled;
        if(shouldHold&&!routeModifierHeld){SDLActivity.onNativeKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT);routeModifierHeld=true;}
        else if(!shouldHold)releaseRouteModifier();
    }
    public static void toggleMapScreen(){setMapScreenVisible(!mapScreenVisible);}
    public static void closeMapScreen(){setMapScreenVisible(false);}
    /** Toggle the native 2X clock from either the touch overlay or a physical pad. */
    public static void toggleSpeedMode(){
        if(instance==null)return;
        instance.speedModeEnabled=!instance.speedModeEnabled;
        SDLActivity.onNativeSetSpeedMode(instance.speedModeEnabled);
        instance.invalidate();
    }
    public static void setMapScreenVisible(boolean visible){
        mapScreenVisible=visible;
        applyRouteModifier();
        if(instance!=null)instance.postInvalidate();
    }
    private void setExtendRouteEnabled(boolean enabled){
        extendRouteEnabled=enabled;
        prefs.edit().putBoolean("extend_route_enabled",enabled).apply();
        applyRouteModifier();
        invalidate();
    }

    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseIntArray heldKeys=new SparseIntArray();
    private final SharedPreferences prefs;
    private boolean controlsVisible,editMode,autoHideForGamepad,autoHiddenForGamepad,speedModeEnabled,snapToGrid;
    private int snapGridDp=24;
    private int opacity,mode,selectedControl=FIRE;
    private int togglePointer=-1,settingsPointer=-1,stickPointer=-1,dragPointer=-1,dragControl=NONE;
    private int stickMask=0;
    private final float[] px=new float[19],py=new float[19],scales=new float[19];

    public EVNovaTouchControls(Context context) {
        super(context);
        instance=this;
        prefs=context.getSharedPreferences("evnova_touch_controls",Context.MODE_PRIVATE);
        speedModeEnabled=false;
        snapToGrid=prefs.getBoolean("snap_to_grid",true);
        snapGridDp=prefs.getInt("snap_grid_dp",24);
        controlsVisible=prefs.getBoolean("visible",true);
        extendRouteEnabled=prefs.getBoolean("extend_route_enabled",false);
        autoHideForGamepad=prefs.getBoolean("auto_hide_gamepad",true);
        opacity=prefs.getInt("opacity",55);
        mode=prefs.getInt("mode",MODE_STICK);
        boolean migrateAnalogueDefault=prefs.getInt("analogue_default_version",0)<1;
        boolean migrateShortcutSizes=prefs.getInt("shortcut_size_version",0)<1;
        boolean migrateHudClearance=prefs.getInt("hud_clearance_version",0)<1;
        boolean migrateSecondaryLandSpacing=prefs.getInt("secondary_land_spacing_version",0)<1;
        boolean migrateLandBetweenSecondaryJump=prefs.getInt("land_between_secondary_jump_version",0)<1;
        boolean migrateLandscapeZones=prefs.getInt("landscape_zones_version",0)<1;
        boolean migrateReferenceLayout=prefs.getInt("reference_layout_version",0)<1;
        boolean migrateTopRowLayout=prefs.getInt("top_row_layout_version",0)<1;
        boolean migrateTopRowLayoutV2=prefs.getInt("top_row_layout_version",0)<2;
        boolean migrateSavedControlDefaults=prefs.getInt("saved_control_defaults_version",0)<1;
        for(int c=1;c<=18;c++){
            px[c]=prefs.getFloat("x_"+c,-1f);py[c]=prefs.getFloat("y_"+c,-1f);
            scales[c]=prefs.getFloat("scale_"+c,defaultScale(c));
        }
        if(migrateSavedControlDefaults){
            // Restore the established landscape layout and button sizes on existing installs.
            SharedPreferences.Editor e=prefs.edit();
            for(int c=1;c<=18;c++){
                px[c]=-1f;py[c]=-1f;scales[c]=defaultScale(c);
                e.remove("x_"+c).remove("y_"+c).putFloat("scale_"+c,scales[c]);
            }
            e.putInt("saved_control_defaults_version",1).apply();
        }
        if(migrateAnalogueDefault){
            mode=MODE_STICK;
            prefs.edit().putInt("mode",MODE_STICK).putInt("analogue_default_version",1).apply();
        }
        if(migrateShortcutSizes){
            int[] smallShortcuts={ESC,SPEED,MAP,INFO,SYSTEM,BOARD,HAIL};
            for(int c:smallShortcuts){scales[c]=.65f;prefs.edit().putFloat("scale_"+c,.65f).apply();}
            // BOARD was previously placed on the right side; move it into the new top row.
            px[BOARD]=-1f;py[BOARD]=-1f;
            prefs.edit().remove("x_"+BOARD).remove("y_"+BOARD).putInt("shortcut_size_version",1).apply();
        }
        if(migrateHudClearance){
            // Reapply the spaced D-pad defaults so the four directional buttons cannot overlap.
            int[] dpad={UP,DOWN,LEFT,RIGHT};
            for(int c:dpad){px[c]=-1f;py[c]=-1f;scales[c]=1f;prefs.edit().remove("x_"+c).remove("y_"+c).putFloat("scale_"+c,1f).apply();}
            int[] lowerRight={FIRE,SECONDARY,NEXT_TARGET,TARGET,LAND,HYPER};
            for(int c:lowerRight){px[c]=-1f;py[c]=-1f;prefs.edit().remove("x_"+c).remove("y_"+c).apply();}
            prefs.edit().putInt("hud_clearance_version",1).apply();
        }
        if(migrateSecondaryLandSpacing){
            // Separate the secondary-fire and land buttons and override any old saved overlap.
            px[SECONDARY]=-1f;py[SECONDARY]=-1f;
            px[LAND]=-1f;py[LAND]=-1f;
            prefs.edit().remove("x_"+SECONDARY).remove("y_"+SECONDARY)
                .remove("x_"+LAND).remove("y_"+LAND)
                .putInt("secondary_land_spacing_version",1).apply();
        }
        if(migrateLandBetweenSecondaryJump){
            // Arrange the three adjacent actions as a compact, non-overlapping row.
            int[] cluster={SECONDARY,LAND,HYPER};
            SharedPreferences.Editor e=prefs.edit();
            for(int c:cluster){
                px[c]=-1f;py[c]=-1f;scales[c]=.78f;
                e.remove("x_"+c).remove("y_"+c).putFloat("scale_"+c,.78f);
            }
            e.putInt("land_between_secondary_jump_version",1).apply();
        }
        if(migrateLandscapeZones){
            // Restore the four-zone landscape layout and discard positions from older
            // layouts that pushed controls over the right-side radar/status HUD.
            SharedPreferences.Editor e=prefs.edit();
            for(int c=1;c<=18;c++){
                px[c]=-1f;py[c]=-1f;
                e.remove("x_"+c).remove("y_"+c);
            }
            e.putInt("landscape_zones_version",1).apply();
        }
        if(migrateReferenceLayout){
            // Restore the user's supplied landscape reference layout on existing installs.
            SharedPreferences.Editor e=prefs.edit();
            for(int c=1;c<=18;c++){
                px[c]=-1f;py[c]=-1f;
                e.remove("x_"+c).remove("y_"+c);
            }
            e.putInt("reference_layout_version",1).apply();
        }
        if(migrateTopRowLayout){
            // Match the requested five-button navigation row on existing installs.
            int[] row={ESC,SPEED,MAP,INFO,BOARD};
            SharedPreferences.Editor e=prefs.edit();
            for(int c:row){
                px[c]=-1f;py[c]=-1f;scales[c]=.65f;
                e.remove("x_"+c).remove("y_"+c).putFloat("scale_"+c,.65f);
            }
            int[] secondary={SYSTEM,HAIL};
            for(int c:secondary){px[c]=-1f;py[c]=-1f;e.remove("x_"+c).remove("y_"+c);}
            e.putInt("top_row_layout_version",1).apply();
        }
        if(migrateTopRowLayoutV2){
            // Match the supplied reference: all seven shortcuts share one row.
            int[] row={ESC,SPEED,MAP,INFO,SYSTEM,BOARD,HAIL};
            SharedPreferences.Editor e=prefs.edit();
            for(int c:row){px[c]=-1f;py[c]=-1f;scales[c]=.65f;
                e.remove("x_"+c).remove("y_"+c).putFloat("scale_"+c,.65f);}
            e.putInt("top_row_layout_version",2).apply();
        }
        setFocusable(false);setClickable(true);setLayerType(View.LAYER_TYPE_HARDWARE,null);
    }

    public void onPhysicalGamepadActivity(){
        if(!autoHideForGamepad || !controlsVisible || autoHiddenForGamepad)return;
        autoHiddenForGamepad=true;
        postInvalidate();
    }

    /** Restore the flight overlay when the physical controller is no longer active. */
    public void onPhysicalGamepadDisconnected(){
        if(!autoHiddenForGamepad)return;
        autoHiddenForGamepad=false;
        postInvalidate();
    }

    private boolean isShortcut(int control){
        return control==ESC||control==SPEED||control==MAP||control==INFO
                ||control==SYSTEM||control==BOARD||control==HAIL;
    }

    private int hitShortcuts(float x,float y){
        int[] shortcuts={ESC,SPEED,MAP,INFO,SYSTEM,BOARD,HAIL};
        for(int i=shortcuts.length-1;i>=0;i--)if(hitControl(x,y,shortcuts[i]))return shortcuts[i];
        return NONE;
    }

    private float dp(float v){return v*getResources().getDisplayMetrics().density;}
    private int dpInt(int v){return (int)dp(v);}
    private boolean inside(float x,float y,float cx,float cy,float r){float dx=x-cx,dy=y-cy;return dx*dx+dy*dy<=r*r;}
    private float defaultX(int c){
        float w=getWidth();
        switch(c){
            // Bottom-left flight zone: joystick/D-pad and afterburner.
            case UP:case DOWN:return w*.15f;
            case LEFT:return w*.075f;
            case RIGHT:return w*.225f;
            case AFTERBURNER:return w*.32f;
            // Seven shortcuts use the available strip immediately left of the
            // settings/overlay controls, so they remain evenly spaced on phones too.
            case ESC:case SPEED:case MAP:case INFO:case SYSTEM:case BOARD:case HAIL:
                return shortcutCenterX(c);
            // Lower-right actions grouped inside the playable area, clear of the HUD.
            case LAND:return w*.78f;
            case SECONDARY:return w*.85f;
            case NEXT_TARGET:return w*.72f;
            case TARGET:return w*.83f;
            case HYPER:return w*.69f;
            case FIRE:return w*.77f;
            default:return w*.76f;
        }
    }
    private float stickCenterX(){return getWidth()*.19f;}
    private float stickCenterY(){return getHeight()*.70f;}
    private float defaultY(int c){
        float h=getHeight();
        switch(c){
            case UP:return h*.59f;
            case DOWN:return h*.81f;
            case LEFT:case RIGHT:return h*.70f;
            case AFTERBURNER:return h*.90f;
            case ESC:case SPEED:case MAP:case INFO:case SYSTEM:case BOARD:case HAIL:return h*.06f;
            // Match the supplied reference layout: LND/2ND upper, NEXT/TGT middle,
            // JMP/PRI along the bottom. Keep the HUD at the far right unobstructed.
            case LAND:return h*.69f;
            case SECONDARY:return h*.66f;
            case NEXT_TARGET:return h*.78f;
            case TARGET:return h*.82f;
            case HYPER:case FIRE:return h*.92f;
            default:return h*.085f;
        }
    }
    /**
     * Keep every control inside the actual overlay bounds. Positions remain
     * proportional to the current view size, while the edge clamp accounts
     * for devices with unusual aspect ratios, system insets and short displays.
     */
    private float clampToRange(float value,float min,float max){
        if(max<min)return (min+max)*.5f;
        return Math.max(min,Math.min(max,value));
    }
    private float controlHalfWidth(int c){
        float r=radius(c);
        return rectangular(c)?r*1.45f:r;
    }
    private float controlHalfHeight(int c){
        float r=radius(c);
        return rectangular(c)?r*.78f:r;
    }
    private float cx(int c){
        float half=controlHalfWidth(c)+dp(3);
        float raw=px[c]>=0?px[c]*getWidth():defaultX(c);
        return clampToRange(raw,half,getWidth()-half);
    }
    private float cy(int c){
        float half=controlHalfHeight(c)+dp(3);
        float raw=py[c]>=0?py[c]*getHeight():defaultY(c);
        return clampToRange(raw,half,getHeight()-half);
    }
    private float baseRadius(int c){
        switch(c){
            default:return dp(29);
        }
    }
    private float defaultScale(int c){
        if(c==ESC||c==SPEED||c==MAP||c==INFO||c==SYSTEM||c==BOARD||c==HAIL)return .65f;
        if(c==SECONDARY||c==LAND||c==HYPER)return .78f;
        return 1f;
    }
    private boolean rectangular(int c){return c==ESC||c==SPEED||c==MAP||c==INFO||c==SYSTEM||c==BOARD||c==HAIL;}
    private boolean hitControl(float x,float y,int c){
        float cx=cx(c),cy=cy(c),r=radius(c);
        if(rectangular(c))return Math.abs(x-cx)<=r*1.45f&&Math.abs(y-cy)<=r*.78f;
        return inside(x,y,cx,cy,r);
    }
    private int shortcutIndex(int c){
        switch(c){case ESC:return 0;case SPEED:return 1;case MAP:return 2;case INFO:return 3;
            case SYSTEM:return 4;case BOARD:return 5;case HAIL:return 6;default:return -1;}
    }
    private float shortcutRightEdge(){
        float toggleWidth=Math.max(dp(48),getWidth()*.12f);
        float cogWidth=Math.max(dp(18),getWidth()*.042f);
        float toggleLeft=getWidth()-dp(10)-toggleWidth;
        return toggleLeft-dp(8)-cogWidth-dp(22);
    }
    private float shortcutCenterX(int c){
        int index=shortcutIndex(c);
        float r=baseRadius(c)*Math.max(.30f,Math.min(2.0f,scales[c]));
        float left=getWidth()*.22f;
        float right=shortcutRightEdge();
        float step=Math.max(dp(8),(right-left)/6f)*.92f;
        float inset=((right-left)-step*6f)/2f;
        return left+inset+step*index;
    }
    private float radius(int c){
        float r=baseRadius(c)*Math.max(.30f,Math.min(2.0f,scales[c]));
        if(isShortcut(c)){
            float step=Math.max(dp(8),(shortcutRightEdge()-getWidth()*.22f)/6f);
            r=Math.min(r,step/2.9f*.92f);
        }
        return r;
    }
    private void saveControl(int c){prefs.edit().putFloat("x_"+c,px[c]).putFloat("y_"+c,py[c]).putFloat("scale_"+c,scales[c]).apply();}
    private void resetLayout(){
        SharedPreferences.Editor e=prefs.edit();
        for(int c=1;c<=18;c++){
            px[c]=-1f;py[c]=-1f;scales[c]=defaultScale(c);
            e.remove("x_"+c).remove("y_"+c).putFloat("scale_"+c,scales[c]);
        }
        e.apply();invalidate();
    }
    private int keyFor(int c){
        switch(c){
            case UP:return KeyEvent.KEYCODE_DPAD_UP;case DOWN:return KeyEvent.KEYCODE_DPAD_DOWN;
            case LEFT:return KeyEvent.KEYCODE_DPAD_LEFT;case RIGHT:return KeyEvent.KEYCODE_DPAD_RIGHT;
            case FIRE:return KeyEvent.KEYCODE_SPACE;case SECONDARY:return KeyEvent.KEYCODE_CTRL_LEFT;
            case AFTERBURNER:return KeyEvent.KEYCODE_Z;case MAP:return KeyEvent.KEYCODE_M;
            case LAND:return KeyEvent.KEYCODE_L;case TARGET:return KeyEvent.KEYCODE_GRAVE;
            case NEXT_TARGET:return KeyEvent.KEYCODE_R;case HYPER:return KeyEvent.KEYCODE_J;
            case ESC:return KeyEvent.KEYCODE_ESCAPE;case SPEED:return KeyEvent.KEYCODE_CAPS_LOCK;
            case INFO:return KeyEvent.KEYCODE_I;case SYSTEM:return KeyEvent.KEYCODE_P;
            case BOARD:return KeyEvent.KEYCODE_B;
            case HAIL:return KeyEvent.KEYCODE_Y;
            default:return 0;
        }
    }
    private String labelFor(int c){
        switch(c){case UP:return "↑";case DOWN:return "↓";case LEFT:return "←";case RIGHT:return "→";
            case FIRE:return "PRI";case SECONDARY:return "2ND";case AFTERBURNER:return "AFTER";
            case MAP:return "MAP";case LAND:return "LND";case TARGET:return "TGT";case NEXT_TARGET:return "NEXT";
            case HYPER:return "JMP";case ESC:return "ESC";case SPEED:return "2X";
            case INFO:return "INFO";case SYSTEM:return "SYS";case BOARD:return "BOARD";case HAIL:return "HAIL";default:return "";}
    }
    private void down(int pointer,int control){
        if(control==MAP)toggleMapScreen();
        else if(control==ESC)closeMapScreen();
        int key=keyFor(control);
        if(control==SPEED){toggleSpeedMode();return;}
        if(key!=0&&heldKeys.get(pointer,0)==0){heldKeys.put(pointer,key);SDLActivity.onNativeKeyDown(key);}
    }
    private void up(int pointer){int key=heldKeys.get(pointer,0);if(key!=0){SDLActivity.onNativeKeyUp(key);heldKeys.delete(pointer);}}
    private int hitButtons(float x,float y){
        for(int i=CONTROLS.length-1;i>=0;i--){int c=CONTROLS[i];if(mode==MODE_STICK&&!editMode&&(c==UP||c==DOWN||c==LEFT||c==RIGHT))continue;if(hitControl(x,y,c))return c;}
        return NONE;
    }
    private void setStickDirection(float x,float y){
        float dx=x-stickCenterX(),dy=y-stickCenterY(),distance=(float)Math.sqrt(dx*dx+dy*dy);int next=0;
        if(distance>dp(20)){if(Math.abs(dx)>dp(18))next|=dx<0?1:2;if(Math.abs(dy)>dp(18))next|=dy<0?4:8;}
        int[] bits={1,2,4,8},controls={LEFT,RIGHT,UP,DOWN};
        for(int i=0;i<bits.length;i++){boolean was=(stickMask&bits[i])!=0,now=(next&bits[i])!=0;if(was&&!now)SDLActivity.onNativeKeyUp(keyFor(controls[i]));if(!was&&now)SDLActivity.onNativeKeyDown(keyFor(controls[i]));}
        stickMask=next;invalidate();
    }
    private void releaseStick(){
        int[] bits={1,2,4,8},controls={LEFT,RIGHT,UP,DOWN};
        for(int i=0;i<bits.length;i++)if((stickMask&bits[i])!=0)SDLActivity.onNativeKeyUp(keyFor(controls[i]));
        stickMask=0;stickPointer=-1;
    }
    /** Shared command-deck frame for in-game Android settings.
     * The cyan frame and heading stay fixed; only the settings content scrolls. */
    static void styleSettingsDialog(AlertDialog dialog, LinearLayout panel, String heading) {
        Context context = panel.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int width = context.getResources().getDisplayMetrics().widthPixels;
        int height = context.getResources().getDisplayMetrics().heightPixels;
        int framePad = (int) (10 * density + 0.5f);
        int headerHeight = (int) (54 * density + 0.5f);

        android.view.ViewParent oldParent = panel.getParent();
        if (oldParent instanceof ViewGroup) ((ViewGroup) oldParent).removeView(panel);

        // Keep the familiar EVN command-deck palette: deep space-blue surfaces,
        // restrained cyan outlines and clear separation between the frame/content.
        GradientDrawable contentSurface = new GradientDrawable();
        contentSurface.setColor(0xFF081F33);
        contentSurface.setCornerRadius(7 * density);
        contentSurface.setStroke((int) (1 * density + 0.5f), 0xFF174968);
        panel.setBackground(contentSurface);
        styleSettingsViews(panel, density);

        LinearLayout frame = new LinearLayout(context);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setPadding(framePad, framePad, framePad, framePad);
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(0xFF061629);
        surface.setCornerRadius(12 * density);
        surface.setStroke((int) (2 * density + 0.5f), 0xFF20C9F5);
        frame.setBackground(surface);

        TextView header = new TextView(context);
        header.setText(heading);
        header.setTextColor(0xFF8BE4FF);
        header.setTextSize(19);
        header.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        header.setLetterSpacing(0.07f);
        header.setGravity(Gravity.CENTER);
        header.setSingleLine(true);
        header.setIncludeFontPadding(false);
        GradientDrawable headerSurface = new GradientDrawable();
        headerSurface.setColor(0xFF103653);
        headerSurface.setCornerRadius(7 * density);
        headerSurface.setStroke((int) (1 * density + 0.5f), 0xFF23799A);
        header.setBackground(headerSurface);
        frame.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, headerHeight));

        int maxFrameHeight = Math.min((int) (height * 0.92f), (int) (1100 * density));
        int maxScrollHeight = Math.max((int) (20 * density),
                maxFrameHeight - framePad * 2 - headerHeight - (int) (48 * density));
        int contentWidth = Math.max(1, Math.min(width - (int) (56 * density),
                (int) (680 * density)) - framePad * 2);
        panel.measure(View.MeasureSpec.makeMeasureSpec(contentWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int contentHeight = Math.max((int) (48 * density), panel.getMeasuredHeight());

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
        scroll.setPadding((int) (3 * density), (int) (5 * density),
                (int) (3 * density), (int) (3 * density));
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.addView(panel, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int scrollHeight = Math.min(contentHeight + (int) (8 * density), maxScrollHeight);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, scrollHeight);
        scrollParams.topMargin = (int) (7 * density);
        frame.addView(scroll, scrollParams);

        dialog.setView(frame);
        final int dialogWidth = Math.min(width - (int) (28 * density), (int) (680 * density));
        final int dialogHeight = Math.min(height - (int) (8 * density),
                framePad * 2 + headerHeight + scrollHeight + (int) (55 * density));
        dialog.setOnShowListener(visible -> {
            if (dialog.getWindow() != null) {
                dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                dialog.getWindow().setLayout(dialogWidth, dialogHeight);
            }
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
            if (save != null) {
                save.setTextColor(0xFFEAF8FF);
                save.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
                save.setAllCaps(false);
                GradientDrawable action = new GradientDrawable();
                action.setColor(0xFF126A98);
                action.setCornerRadius(8 * density);
                action.setStroke((int) (1.5f * density + 0.5f), 0xFF20C9F5);
                save.setBackground(action);
                save.setTextSize(13);
                save.setPadding((int) (10 * density), 0, (int) (10 * density), 0);
                save.setMinWidth(0);
                save.setMinimumWidth(0);
                save.setMinHeight((int) (34 * density + 0.5f));
                save.setMinimumHeight((int) (34 * density + 0.5f));
                ViewGroup.LayoutParams saveParams = save.getLayoutParams();
                if (saveParams != null) {
                    saveParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    saveParams.height = (int) (34 * density + 0.5f);
                    if (saveParams instanceof LinearLayout.LayoutParams) {
                        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) saveParams;
                        lp.weight = 0;
                        lp.setMargins((int) (4 * density), 0, (int) (4 * density), 0);
                    }
                    save.setLayoutParams(saveParams);
                }
            }
            if (cancel != null) {
                cancel.setTextColor(0xFFDCECF7);
                cancel.setAllCaps(false);
                GradientDrawable action = new GradientDrawable();
                action.setColor(0xFF103653);
                action.setCornerRadius(8 * density);
                action.setStroke((int) (1.5f * density + 0.5f), 0xFF20C9F5);
                cancel.setBackground(action);
                cancel.setTextSize(13);
                cancel.setPadding((int) (10 * density), 0, (int) (10 * density), 0);
                cancel.setMinWidth(0);
                cancel.setMinimumWidth(0);
                cancel.setMinHeight((int) (34 * density + 0.5f));
                cancel.setMinimumHeight((int) (34 * density + 0.5f));
                ViewGroup.LayoutParams cancelParams = cancel.getLayoutParams();
                if (cancelParams != null) {
                    cancelParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
                    cancelParams.height = (int) (34 * density + 0.5f);
                    if (cancelParams instanceof LinearLayout.LayoutParams) {
                        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) cancelParams;
                        lp.weight = 0;
                        lp.setMargins((int) (4 * density), 0, (int) (4 * density), 0);
                    }
                    cancel.setLayoutParams(cancelParams);
                }
            }
        });
    }

    private static void styleSettingsViews(View view, float density) {
        if (view instanceof android.widget.CompoundButton) {
            android.widget.CompoundButton choice = (android.widget.CompoundButton) view;
            choice.setTextColor(0xFFE0EFF8);
            choice.setTextSize(18);
            choice.setMinHeight((int) (54 * density + 0.5f));
            choice.setPadding((int) (7 * density), 0, (int) (7 * density), 0);
            choice.setButtonTintList(ColorStateList.valueOf(0xFF42CFFF));
        } else if (view instanceof Button) {
            Button button = (Button) view;
            button.setAllCaps(false);
            button.setTextColor(0xFFEAF8FF);
            button.setTextSize(17);
            button.setMinHeight((int) (52 * density + 0.5f));
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xFF103653);
            background.setCornerRadius(7 * density);
            background.setStroke((int) (1.25f * density + 0.5f), 0xFF20BCE8);
            android.graphics.drawable.RippleDrawable ripple =
                    new android.graphics.drawable.RippleDrawable(
                            ColorStateList.valueOf(0x5539D8FF), background, null);
            button.setBackground(ripple);
            button.setPadding((int) (12 * density), 0, (int) (9 * density), 0);
            ViewGroup.LayoutParams params = button.getLayoutParams();
            if (params instanceof ViewGroup.MarginLayoutParams) {
                int horizontalGap = (int) (3 * density + 0.5f);
                int verticalGap = (int) (5 * density + 0.5f);
                ((ViewGroup.MarginLayoutParams) params).setMargins(
                        horizontalGap, verticalGap, horizontalGap, verticalGap);
                button.setLayoutParams(params);
            }
        } else if (view instanceof TextView) {
            TextView label = (TextView) view;
            label.setTextColor(0xFFDCECF7);
            label.setTextSize(17);
        }
        if (view instanceof SeekBar) {
            SeekBar seek = (SeekBar) view;
            seek.setMinimumHeight((int) (44 * density + 0.5f));
            seek.setProgressTintList(ColorStateList.valueOf(0xFF20C9F5));
            seek.setThumbTintList(ColorStateList.valueOf(0xFF75DDFB));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                styleSettingsViews(group.getChildAt(i), density);
            }
        }
    }

    /** Confirmation for closing the current game session and reopening the same edition. */
    private void showRestartConfirmation(){
        LinearLayout confirmPanel=new LinearLayout(getContext());
        confirmPanel.setOrientation(LinearLayout.VERTICAL);
        confirmPanel.setPadding(dpInt(18),dpInt(14),dpInt(18),dpInt(14));
        TextView message=new TextView(getContext());
        message.setText("Save the menu size, close this game session and automatically reopen the same edition?");
        message.setTextColor(0xFFDCECF7);
        message.setTextSize(15);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dpInt(8),dpInt(8),dpInt(8),dpInt(18));
        confirmPanel.addView(message,new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog confirm=new AlertDialog.Builder(getContext())
            .setView(confirmPanel)
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("SAVE & RESTART", (d,w)->restartCurrentGame())
            .create();
        styleSettingsDialog(confirm,confirmPanel,"RESTART GAME?");
        confirm.show();
    }

    /** Hand off restart through the launcher process so SDL is recreated only
     * after the previous :game process has fully exited. */
    private void restartCurrentGame(){
        if(!(getContext() instanceof Activity))return;
        Activity activity=(Activity)getContext();
        String edition=activity.getIntent()!=null
            ?activity.getIntent().getStringExtra("evnova.edition"):null;
        if(edition==null||edition.trim().isEmpty())edition="EV Nova";

        // RestartActivity runs in the app's main process, not SDL's :game process.
        // It waits for this process to disappear before starting a fresh SDL activity.
        Intent handoff=new Intent(activity,RestartActivity.class);
        handoff.putExtra("evnova.edition",edition);
        handoff.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION);
        try{
            activity.startActivity(handoff);
            activity.finish();
            new Handler(Looper.getMainLooper()).postDelayed(
                ()->Process.killProcess(Process.myPid()),900L);
        }catch(RuntimeException error){
            android.util.Log.e("EVNova","Could not hand off game restart",error);
            new AlertDialog.Builder(activity)
                .setTitle("RESTART UNAVAILABLE")
                .setMessage("Android could not start the restart handoff. The current game has been left running.")
                .setPositiveButton("OK",null).show();
        }
    }

    /** Launcher-styled confirmation shown before returning to the game launcher. */
    private void showLauncherConfirmation(){
        LinearLayout confirmPanel=new LinearLayout(getContext());
        confirmPanel.setOrientation(LinearLayout.VERTICAL);
        confirmPanel.setPadding(dpInt(18),dpInt(14),dpInt(18),dpInt(14));
        TextView message=new TextView(getContext());
        message.setText("Leave the current game and return to the Escape Velocity launcher?");
        message.setTextColor(0xFFDCECF7);
        message.setTextSize(15);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dpInt(8),dpInt(8),dpInt(8),dpInt(18));
        confirmPanel.addView(message,new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog confirm=new AlertDialog.Builder(getContext())
            .setView(confirmPanel)
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("RETURN TO LAUNCHER", (d,w)->{
                if(getContext() instanceof Activity)
                    ((Activity)getContext()).finish();
            }).create();
        styleSettingsDialog(confirm,confirmPanel,"RETURN TO LAUNCHER?");
        confirm.show();
    }

    /** Launcher-styled confirmation shown before closing the game. */
    private void showQuitConfirmation(){
        LinearLayout confirmPanel=new LinearLayout(getContext());
        confirmPanel.setOrientation(LinearLayout.VERTICAL);
        confirmPanel.setPadding(dpInt(18),dpInt(14),dpInt(18),dpInt(14));
        TextView message=new TextView(getContext());
        message.setText("Close Escape Velocity and return to Android?");
        message.setTextColor(0xFFDCECF7);
        message.setTextSize(15);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dpInt(8),dpInt(8),dpInt(8),dpInt(18));
        confirmPanel.addView(message,new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog confirm=new AlertDialog.Builder(getContext())
            .setView(confirmPanel)
            .setNegativeButton("CANCEL",null)
            .setPositiveButton("QUIT", (d,w)->{
                if(getContext() instanceof android.app.Activity)
                    ((android.app.Activity)getContext()).finishAffinity();
            }).create();
        styleSettingsDialog(confirm,confirmPanel,"QUIT GAME?");
        confirm.show();
    }

    /** The native shell and its Settings panel use this shared launcher settings file. */
    private java.io.File gameMenuSettingsFile(){
        return new java.io.File(new java.io.File(getContext().getFilesDir(),"evn-user"),"settings.json");
    }

    private int readGameMenuScale(){
        java.io.File file=gameMenuSettingsFile();
        try(java.io.FileReader reader=new java.io.FileReader(file)){
            char[] data=new char[(int)Math.min(file.length()+1,65536)];
            int count=reader.read(data);
            if(count>0){
                org.json.JSONObject json=new org.json.JSONObject(new String(data,0,count));
                return Math.max(100,Math.min(300,json.optInt("game_menu_scale",150)));
            }
        }catch(Exception ignored){}
        return 150;
    }

    private void writeGameMenuScale(int value){
        int clamped=Math.max(100,Math.min(300,value));
        try{
            // Updates the live native Settings value and persists through the shell's
            // own settings writer, so both zoom controls stay in lockstep.
            EVNovaActivity.nativeSetGameMenuScale(clamped);
        }catch(Exception error){
            android.util.Log.e("EVNovaTouchControls","Could not update gameplay menu size",error);
        }
    }

    /** Separate submenu for the original game-menu scale; changes apply on the next game start. */
    private void showGameMenuSizeSettings(){
        LinearLayout menuPanel=new LinearLayout(getContext());
        menuPanel.setOrientation(LinearLayout.VERTICAL);
        menuPanel.setPadding(dpInt(18),dpInt(12),dpInt(18),dpInt(12));
        GradientDrawable menuPanelBg=new GradientDrawable();
        menuPanelBg.setColor(0xFF071A2D);
        menuPanelBg.setCornerRadius(dpInt(9));
        menuPanelBg.setStroke(dpInt(2),0xFF20C9F5);
        menuPanel.setBackground(menuPanelBg);

        TextView explanation=new TextView(getContext());
        explanation.setText("Changes the size of the original gameplay menus, dialogs, lists and menu artwork. It does not resize the HUD, minimap or bottom action bar.");
        explanation.setTextColor(0xFFDCECF7);
        explanation.setTextSize(13);
        explanation.setPadding(dpInt(4),dpInt(2),dpInt(4),dpInt(12));
        menuPanel.addView(explanation);

        TextView percentage=new TextView(getContext());
        percentage.setTextSize(25);
        percentage.setTypeface(null,Typeface.BOLD);
        percentage.setTextColor(0xFF75DDFB);
        percentage.setGravity(Gravity.CENTER);
        percentage.setPadding(0,dpInt(4),0,dpInt(10));
        menuPanel.addView(percentage,new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dpInt(48)));

        LinearLayout zoomRow=new LinearLayout(getContext());
        zoomRow.setOrientation(LinearLayout.HORIZONTAL);
        zoomRow.setGravity(Gravity.CENTER);
        Button minus=new Button(getContext());
        minus.setText("−  Smaller");
        minus.setTextSize(14);
        minus.setAllCaps(false);
        Button plus=new Button(getContext());
        plus.setText("+  Larger");
        plus.setTextSize(14);
        plus.setAllCaps(false);
        LinearLayout.LayoutParams scaleButtonParams=new LinearLayout.LayoutParams(0,dpInt(52),1f);
        scaleButtonParams.setMargins(dpInt(4),0,dpInt(6),dpInt(8));
        zoomRow.addView(minus,scaleButtonParams);
        LinearLayout.LayoutParams scalePlusParams=new LinearLayout.LayoutParams(0,dpInt(52),1f);
        scalePlusParams.setMargins(dpInt(6),0,dpInt(4),dpInt(8));
        zoomRow.addView(plus,scalePlusParams);
        menuPanel.addView(zoomRow);

        TextView instructions=new TextView(getContext());
        instructions.setText("Use + to increase the percentage and make menus larger. Use − to reduce it. The selected size is saved and applied when you restart the current game.");
        instructions.setTextColor(0xFFDCECF7);
        instructions.setTextSize(12);
        instructions.setPadding(dpInt(4),dpInt(6),dpInt(4),dpInt(4));
        menuPanel.addView(instructions);

        final int[] scale={readGameMenuScale()};
        Runnable refresh=()->percentage.setText(scale[0]+"%");
        refresh.run();
        minus.setOnClickListener(v->{
            scale[0]=Math.max(100,scale[0]-10);
            writeGameMenuScale(scale[0]);
            refresh.run();
        });
        plus.setOnClickListener(v->{
            scale[0]=Math.min(300,scale[0]+10);
            writeGameMenuScale(scale[0]);
            refresh.run();
        });

        AlertDialog dialog=new AlertDialog.Builder(getContext())
            .setView(menuPanel)
            .setNegativeButton("BACK",null)
            .setPositiveButton("SAVE & RESTART", (d,w)->{
                writeGameMenuScale(scale[0]);
                showRestartConfirmation();
            })
            .create();
        styleSettingsDialog(dialog,menuPanel,"GAMEPLAY MENU SIZE");
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width=getResources().getDisplayMetrics().widthPixels;
            dialog.getWindow().setLayout(Math.min(width-dpInt(32),dpInt(520)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private void showSettings(){
        LinearLayout panel=new LinearLayout(getContext());panel.setPadding(dpInt(20),dpInt(8),dpInt(20),dpInt(4));panel.setOrientation(LinearLayout.VERTICAL);
        // Dedicated blue option card for the original in-game menu scaling.
        LinearLayout menuSizeCard=new LinearLayout(getContext());
        menuSizeCard.setOrientation(LinearLayout.VERTICAL);
        menuSizeCard.setPadding(dpInt(12),dpInt(8),dpInt(12),dpInt(8));
        GradientDrawable menuSizeBackground=new GradientDrawable();
        menuSizeBackground.setColor(0xFF08243A);
        menuSizeBackground.setCornerRadius(dpInt(8));
        menuSizeBackground.setStroke(dpInt(2),0xFF20C9F5);
        menuSizeCard.setBackground(menuSizeBackground);
        Button menuSizeButton=new Button(getContext());
        menuSizeButton.setText("GAMEPLAY MENU SIZE  ›");
        menuSizeButton.setTextSize(15);
        menuSizeButton.setTypeface(null,Typeface.BOLD);
        menuSizeButton.setTextColor(0xFF75DDFB);
        menuSizeButton.setAllCaps(false);
        menuSizeButton.setBackgroundColor(Color.TRANSPARENT);
        menuSizeButton.setGravity(Gravity.CENTER_VERTICAL);
        menuSizeCard.addView(menuSizeButton,new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,dpInt(42)));
        TextView menuSizeDescription=new TextView(getContext());
        menuSizeDescription.setText("Resize the original in-game menus, dialogs and artwork.");
        menuSizeDescription.setTextSize(12);
        menuSizeDescription.setTextColor(0xFFDCECF7);
        menuSizeDescription.setPadding(dpInt(4),0,dpInt(4),dpInt(3));
        menuSizeCard.addView(menuSizeDescription);
        panel.addView(menuSizeCard,new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams menuSizeCardParams=(LinearLayout.LayoutParams)menuSizeCard.getLayoutParams();
        menuSizeCardParams.bottomMargin=dpInt(10);
        menuSizeCard.setLayoutParams(menuSizeCardParams);
        menuSizeButton.setOnClickListener(v->showGameMenuSizeSettings());
        TextView modeLabel=new TextView(getContext());modeLabel.setText("Movement control");modeLabel.setTextSize(16);panel.addView(modeLabel);
        RadioGroup group=new RadioGroup(getContext());group.setOrientation(RadioGroup.VERTICAL);
        RadioButton dpad=new RadioButton(getContext());dpad.setText("D-pad");dpad.setId(1001);
        RadioButton stick=new RadioButton(getContext());stick.setText("Analogue joystick");stick.setId(1002);
        group.addView(dpad);group.addView(stick);group.check(mode==MODE_STICK?1002:1001);panel.addView(group);
        CheckBox autoHideBox=new CheckBox(getContext());autoHideBox.setText("Automatically hide touch controls when using a physical gamepad");autoHideBox.setChecked(autoHideForGamepad);panel.addView(autoHideBox);
        TextView opacityLabel=new TextView(getContext());opacityLabel.setPadding(0,dpInt(12),0,0);opacityLabel.setText("Button visibility: "+opacity+"%");panel.addView(opacityLabel);
        SeekBar opacitySlider=new SeekBar(getContext());opacitySlider.setMax(100);opacitySlider.setProgress(opacity);
        opacitySlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int v,boolean u){opacityLabel.setText("Button visibility: "+v+"%");}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        panel.addView(opacitySlider);
        TextView editNote=new TextView(getContext());editNote.setText("Layout editor: "+(editMode?"ON":"OFF")+" — when on, drag any button to move it.");editNote.setPadding(0,dpInt(12),0,0);panel.addView(editNote);
        Button editButton=new Button(getContext());editButton.setText(editMode?"Turn layout editing off":"Turn layout editing on");editButton.setAllCaps(false);panel.addView(editButton);
        editButton.setOnClickListener(v->{editMode=!editMode;editNote.setText("Layout editor: "+(editMode?"ON":"OFF")+" — when on, drag any button to move it.");editButton.setText(editMode?"Turn layout editing off":"Turn layout editing on");});
        Button snapButton=new Button(getContext());snapButton.setAllCaps(false);
        Runnable refreshSnapButton=()->snapButton.setText("Snap to grid: "+(snapToGrid?"ON":"OFF")+"  ›");
        refreshSnapButton.run();panel.addView(snapButton);
        snapButton.setOnClickListener(v->showSnapGridSettings(refreshSnapButton));
        Button editLayoutButton=new Button(getContext());
        editLayoutButton.setText("Position and resize buttons  ›");
        editLayoutButton.setAllCaps(false);
        panel.addView(editLayoutButton);
        editLayoutButton.setOnClickListener(v->showButtonLayoutEditor());
        Button reset=new Button(getContext());reset.setText("Reset touch layout");reset.setAllCaps(false);panel.addView(reset);
        reset.setOnClickListener(v->showResetLayoutConfirmation());
        Button gamepadButton=new Button(getContext());gamepadButton.setText("Gamepad settings");gamepadButton.setAllCaps(false);panel.addView(gamepadButton);
        gamepadButton.setOnClickListener(v->{EVNovaGamepad g=EVNovaGamepad.get();if(g!=null)g.showSettings(getContext());});
        Button diagnosticsButton=new Button(getContext());diagnosticsButton.setText("Controller diagnostics");diagnosticsButton.setAllCaps(false);panel.addView(diagnosticsButton);
        diagnosticsButton.setOnClickListener(v->EVNovaActivity.showControllerDiagnostics(getContext()));
        Button keyboardButton=new Button(getContext());keyboardButton.setText("Show keyboard");keyboardButton.setAllCaps(false);panel.addView(keyboardButton);
        final AlertDialog[] settingsDialogRef=new AlertDialog[1];
        keyboardButton.setOnClickListener(v->{
            if(settingsDialogRef[0]!=null)settingsDialogRef[0].dismiss();
            SDLActivity.onNativeStartTextInput();
        });
        Button launcherButton=new Button(getContext());launcherButton.setText("Return to Launcher");launcherButton.setAllCaps(false);panel.addView(launcherButton);
        launcherButton.setOnClickListener(v->showLauncherConfirmation());
        Button quitButton=new Button(getContext());quitButton.setText("Quit Application");quitButton.setAllCaps(false);panel.addView(quitButton);
        quitButton.setOnClickListener(v->showQuitConfirmation());
        TextView note=new TextView(getContext());note.setText("At 0%, controls are invisible but remain active for the Odin 2 button mapper.");note.setTextSize(12);note.setPadding(0,dpInt(8),0,0);panel.addView(note);
        ScrollView settingsScroll=new ScrollView(getContext());settingsScroll.setFillViewport(true);
        settingsScroll.setVerticalScrollBarEnabled(true);settingsScroll.addView(panel);
        AlertDialog dialog = new AlertDialog.Builder(getContext())
                .setView(settingsScroll)
                .setNegativeButton("CLOSE", null)
                .setPositiveButton("SAVE", (d, which) -> {
                    mode=group.getCheckedRadioButtonId()==1002?MODE_STICK:MODE_DPAD;
                    opacity=opacitySlider.getProgress();
                    autoHideForGamepad=autoHideBox.isChecked();
                    prefs.edit().putInt("mode",mode).putInt("opacity",opacity)
                            .putBoolean("auto_hide_gamepad",autoHideForGamepad).apply();
                    for(int c=1;c<=18;c++)saveControl(c);
                    invalidate();
                }).create();
        settingsDialogRef[0]=dialog;
        styleSettingsDialog(dialog, panel, "ANDROID CONTROL SETTINGS");
        dialog.show();
    }
    private void showButtonLayoutEditor(){
        LinearLayout panel=new LinearLayout(getContext());panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dpInt(20),dpInt(8),dpInt(20),dpInt(8));
        final int[] editableControls={UP,DOWN,LEFT,RIGHT,AFTERBURNER,FIRE,SECONDARY,TARGET,LAND,NEXT_TARGET,HYPER,ESC,SPEED,MAP,INFO,SYSTEM,BOARD,HAIL};
        final String[] editableNames={"D-pad Up","D-pad Down","D-pad Left","D-pad Right","Afterburner","Primary fire","Secondary fire","Target","Land","Next target","Hyper jump","Escape","2X speed","Map","Info","System","Board ship","Hail ship"};
        Button controlPicker=new Button(getContext());controlPicker.setAllCaps(false);panel.addView(controlPicker);
        TextView sizeLabel=new TextView(getContext());sizeLabel.setPadding(0,dpInt(12),0,0);panel.addView(sizeLabel);
        SeekBar sizeSlider=new SeekBar(getContext());sizeSlider.setMax(135);panel.addView(sizeSlider);
        Runnable refreshPicker=()->{String name="Choose a control";for(int i=0;i<editableControls.length;i++)if(editableControls[i]==selectedControl){name=editableNames[i];break;}controlPicker.setText(name+"  ›");};
        Runnable refreshSize=()->{String name="button";for(int i=0;i<editableControls.length;i++)if(editableControls[i]==selectedControl){name=editableNames[i];break;}
            sizeLabel.setText("Size of "+name+": "+Math.round(scales[selectedControl]*100)+"%");
            sizeSlider.setProgress(Math.round((scales[selectedControl]-.65f)*100));};
        controlPicker.setOnClickListener(v->{
            LinearLayout choicesPanel=new LinearLayout(getContext());choicesPanel.setOrientation(LinearLayout.VERTICAL);
            ScrollView choicesScroll=new ScrollView(getContext());choicesScroll.setFillViewport(false);
            RadioGroup choices=new RadioGroup(getContext());choices.setOrientation(RadioGroup.VERTICAL);
            for(int i=0;i<editableNames.length;i++){RadioButton choice=new RadioButton(getContext());choice.setId(3000+i);choice.setText(editableNames[i]);choices.addView(choice);}
            int current=0;for(int i=0;i<editableControls.length;i++)if(editableControls[i]==selectedControl)current=i;
            choices.check(3000+current);choicesScroll.addView(choices);choicesPanel.addView(choicesScroll);
            AlertDialog pickerDialog=new AlertDialog.Builder(getContext()).setView(choicesPanel)
                .setNegativeButton("CANCEL",null)
                .setPositiveButton("SELECT",(d,w)->{int index=choices.getCheckedRadioButtonId()-3000;if(index>=0&&index<editableControls.length){selectedControl=editableControls[index];refreshPicker.run();refreshSize.run();invalidate();}})
                .create();
            styleSettingsDialog(pickerDialog,choicesPanel,"CHOOSE A CONTROL");pickerDialog.show();
        });
        refreshPicker.run();
        sizeSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int v,boolean u){scales[selectedControl]=.65f+v/100f;refreshSize.run();invalidate();}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        Button bring=new Button(getContext());bring.setText("Bring selected button into view");bring.setAllCaps(false);panel.addView(bring);
        bring.setOnClickListener(v->{px[selectedControl]=.5f;py[selectedControl]=.72f;invalidate();});
        TextView hint=new TextView(getContext());hint.setText("Turn layout editing on, then drag the selected control to reposition it. Bring an off-screen control into view first.");hint.setTextSize(12);hint.setPadding(0,dpInt(8),0,0);panel.addView(hint);
        refreshSize.run();
        AlertDialog dialog=new AlertDialog.Builder(getContext()).setView(panel).setNegativeButton("CLOSE",null)
            .setPositiveButton("SAVE",(d,w)->{for(int c=1;c<=18;c++)saveControl(c);invalidate();}).create();
        styleSettingsDialog(dialog,panel,"POSITION / RESIZE CONTROLS");dialog.show();
    }

    private void showResetLayoutConfirmation(){
        LinearLayout panel=new LinearLayout(getContext());panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dpInt(18),dpInt(14),dpInt(18),dpInt(14));
        TextView message=new TextView(getContext());message.setText("Restore every touch control to its recommended position and size? This cannot be undone.");
        message.setTextColor(0xFFDCECF7);message.setTextSize(15);message.setGravity(Gravity.CENTER);
        message.setPadding(dpInt(8),dpInt(8),dpInt(8),dpInt(18));
        panel.addView(message,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        AlertDialog dialog=new AlertDialog.Builder(getContext()).setView(panel).setNegativeButton("CANCEL",null)
            .setPositiveButton("RESET",(d,w)->resetLayout()).create();
        styleSettingsDialog(dialog,panel,"RESET TOUCH LAYOUT?");dialog.show();
    }

    private void showSnapGridSettings(Runnable refreshMainButton){
        LinearLayout panel=new LinearLayout(getContext());panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dpInt(20),dpInt(8),dpInt(20),dpInt(8));
        TextView enabledLabel=new TextView(getContext());enabledLabel.setText("Enable snap-to-grid");enabledLabel.setTextSize(15);panel.addView(enabledLabel);
        RadioGroup enabledGroup=new RadioGroup(getContext());enabledGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton off=new RadioButton(getContext());off.setText("Off");off.setId(2001);
        RadioButton on=new RadioButton(getContext());on.setText("On");on.setId(2002);
        enabledGroup.addView(off);enabledGroup.addView(on);enabledGroup.check(snapToGrid?2002:2001);panel.addView(enabledGroup);
        TextView spacingLabel=new TextView(getContext());spacingLabel.setPadding(0,dpInt(12),0,dpInt(3));spacingLabel.setText("Grid spacing");panel.addView(spacingLabel);
        RadioGroup spacingGroup=new RadioGroup(getContext());spacingGroup.setOrientation(RadioGroup.VERTICAL);
        RadioButton fine=new RadioButton(getContext());fine.setText("Fine — 12 dp");fine.setId(2012);
        RadioButton medium=new RadioButton(getContext());medium.setText("Medium — 24 dp");medium.setId(2024);
        RadioButton coarse=new RadioButton(getContext());coarse.setText("Coarse — 40 dp");coarse.setId(2040);
        spacingGroup.addView(fine);spacingGroup.addView(medium);spacingGroup.addView(coarse);
        spacingGroup.check(snapGridDp==12?2012:snapGridDp==40?2040:2024);panel.addView(spacingGroup);
        Runnable update=()->{boolean enabled=enabledGroup.getCheckedRadioButtonId()==2002;
            spacingLabel.setEnabled(enabled);spacingLabel.setAlpha(enabled?1f:.45f);
            for(int i=0;i<spacingGroup.getChildCount();i++){View choice=spacingGroup.getChildAt(i);choice.setEnabled(enabled);choice.setAlpha(enabled?1f:.45f);}};
        enabledGroup.setOnCheckedChangeListener((g,id)->update.run());update.run();
        AlertDialog dialog=new AlertDialog.Builder(getContext()).setView(panel).setNegativeButton("CANCEL",null)
            .setPositiveButton("SAVE",(d,w)->{snapToGrid=enabledGroup.getCheckedRadioButtonId()==2002;
                int id=spacingGroup.getCheckedRadioButtonId();snapGridDp=id==2012?12:id==2040?40:24;
                prefs.edit().putBoolean("snap_to_grid",snapToGrid).putInt("snap_grid_dp",snapGridDp).apply();refreshMainButton.run();invalidate();}).create();
        styleSettingsDialog(dialog,panel,"TOUCH LAYOUT GRID");dialog.show();
    }

    private float mapToolsRight(){return getWidth()-dp(16);}
    private float mapToolsTop(){return dp(58);}
    private void drawMapTools(Canvas canvas){
        if(!mapScreenVisible)return;
        float right=mapToolsRight(),top=mapToolsTop(),button=dp(42),gap=dp(8);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xDD182535);
        canvas.drawRoundRect(right-button*2-gap,top,right,top+button,dp(10),dp(10),paint);
        paint.setColor(0xFFEAF2FA);paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(dp(28));
        canvas.drawText("+",right-button*1.5f-gap/2,top+dp(30),paint);
        canvas.drawText("−",right-button/2,top+dp(29),paint);
        float rowTop=top+button+dp(8),left=right-dp(168);
        paint.setColor(0xDD182535);canvas.drawRoundRect(left,rowTop,right,rowTop+dp(42),dp(9),dp(9),paint);
        paint.setColor(0xFFEAF2FA);paint.setTextAlign(Paint.Align.LEFT);paint.setTextSize(dp(14));
        canvas.drawText(extendRouteEnabled?"Extend route: ON":"Extend route: OFF",left+dp(12),rowTop+dp(26),paint);
    }
    /** Send one map zoom notch through the same native wheel path as pinch-to-zoom. */
    private void triggerMapZoom(boolean zoomIn){
        // Wheel input is handled by the original Windows map UI. Position it over
        // the centre of the map so the button and pinch controls use one mechanism.
        SDLActivity.onNativeMouse(0,MotionEvent.ACTION_MOVE,0.5f,0.5f,false);
        SDLActivity.onNativePinchStart();
        SDLActivity.onNativePinchUpdate(zoomIn?1.08f:(1.0f/1.08f));
        SDLActivity.onNativePinchEnd();
    }
    /** The map's original Done button closes the guest UI without an Android callback.
     * EV Nova, EV Classic and EV Override share this lower-right Done-button region.
     * Observe the tap while our map overlay is active, close the Android extras, then
     * return false so the same pointer event still reaches SDL and the game's own button.
     */
    private boolean isMapDoneTap(float x,float y){
        if(!(getContext() instanceof EVNovaActivity))return false;
        String edition=((EVNovaActivity)getContext()).getIntent().getStringExtra("evnova.edition");
        if(edition!=null&&!edition.isEmpty()
                &&!"EV Nova".equals(edition)
                &&!"EV Classic for Nova".equals(edition)
                &&!"EV Override for Nova".equals(edition))return false;
        float nx=x/Math.max(1,getWidth()),ny=y/Math.max(1,getHeight());
        // Shared lower-right Done position confirmed across Nova, Classic and Override.
        // Allow for the map dialog's scaled layout while keeping the hit target in its lower-right Done area.
        return nx>=0.64f&&nx<=0.83f&&ny>=0.82f&&ny<=0.97f;
    }
    /** Return the map tool under a finger without activating it until release. */
    private int mapToolAt(float x,float y){
        if(!mapScreenVisible)return 0;
        float right=mapToolsRight(),top=mapToolsTop(),button=dp(42),gap=dp(8);
        // Keep the visible map zoom controls compact, but give each one a
        // larger invisible touch target for handheld screens and thumbs.
        float zoomInCenter=right-button*1.5f-gap/2f;
        float zoomOutCenter=right-button/2f;
        float hitHalfWidth=dp(24),hitTop=top-dp(7),hitBottom=top+button+dp(7);
        if(y>=hitTop&&y<=hitBottom){
            if(Math.abs(x-zoomInCenter)<=hitHalfWidth)return 1;
            if(Math.abs(x-zoomOutCenter)<=hitHalfWidth)return 2;
        }
        float rowTop=top+button+dp(8),left=right-dp(168);
        if(x>=left&&x<=right&&y>=rowTop&&y<=rowTop+dp(42))return 3;
        return 0;
    }
    private void performMapTool(int action){
        if(action==1)triggerMapZoom(true);
        else if(action==2)triggerMapZoom(false);
        else if(action==3)setExtendRouteEnabled(!extendRouteEnabled);
    }
    private void moveNativeMouseToPinchCenter(MotionEvent event){
        if(event.getPointerCount()<2)return;
        float centerX=(event.getX(0)+event.getX(1))*0.5f;
        float centerY=(event.getY(0)+event.getY(1))*0.5f;
        // The original Windows map handles WM_MOUSEWHEEL at the current cursor
        // position. Keep that position under the pinch midpoint before queuing
        // each native pinch update.
        SDLActivity.onNativeMouse(0,MotionEvent.ACTION_MOVE,
                centerX/Math.max(1.0f,getWidth()),centerY/Math.max(1.0f,getHeight()),false);
    }
    private void beginMapPinch(MotionEvent event){
        if(!mapScreenVisible||event.getPointerCount()<2)return;
        float dx=event.getX(0)-event.getX(1),dy=event.getY(0)-event.getY(1);
        mapPinchDistance=(float)Math.sqrt(dx*dx+dy*dy);
        mapPinchGesture=true;
        mapPinchActive=mapPinchDistance>0.0f;
        mapControlAction=0; // A pinch must never also activate the button it began on.
        if(mapPinchActive){
            moveNativeMouseToPinchCenter(event);
            SDLActivity.onNativePinchStart();
        }
    }
    private boolean updateMapPinch(MotionEvent event){
        if(!mapPinchGesture)return false;
        if(event.getPointerCount()>=2&&mapPinchActive){
            float dx=event.getX(0)-event.getX(1),dy=event.getY(0)-event.getY(1);
            float distance=(float)Math.sqrt(dx*dx+dy*dy);
            if(distance>0.0f&&mapPinchDistance>0.0f){
                float scale=distance/mapPinchDistance;
                if(Math.abs(distance-mapPinchDistance)>=1.0f&&scale>0.0f){
                    moveNativeMouseToPinchCenter(event);
                    SDLActivity.onNativePinchUpdate(scale);
                    mapPinchDistance=distance;
                }
            }
        }
        return true;
    }
    private void endMapPinch(){
        if(mapPinchActive)SDLActivity.onNativePinchEnd();
        mapPinchActive=false;
        mapPinchDistance=0.0f;
    }
    private void circle(Canvas c,int control){
        float x=cx(control),y=cy(control),r=radius(control);int alpha=(int)(opacity*2.55f);
        boolean rect=rectangular(control);float left=x-r*1.45f,right=x+r*1.45f,top=y-r*.78f,bottom=y+r*.78f;
        boolean active=control==SPEED&&speedModeEnabled;
        paint.setStyle(Paint.Style.FILL);paint.setColor(active?0xFF0E684F:0xFF071A2D);paint.setAlpha(active?Math.max(190,alpha):(int)(alpha*.78f));
        if(rect)c.drawRoundRect(left,top,right,bottom,dp(9),dp(9),paint);else c.drawCircle(x,y,r,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(active?dp(2.5f):dp(2));paint.setColor(active?0xFF70F0A0:0xFF20C9F5);paint.setAlpha(active?255:alpha);
        if(rect)c.drawRoundRect(left,top,right,bottom,dp(9),dp(9),paint);else c.drawCircle(x,y,r,paint);
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);
        float labelSize=rect?Math.min(dp(labelFor(control).length()>4?13:21),Math.max(dp(8),r*1.08f)):dp(21);
        paint.setTextSize(labelSize);paint.setColor(active?0xFFE9FFF2:0xFFEAF8FF);paint.setAlpha(active?255:alpha);
        // Centre shortcut labels vertically using the active font metrics, not
        // a fixed baseline offset (which made BOARD appear low in its blue box).
        Paint.FontMetrics fm=paint.getFontMetrics();
        float textBaseline=y-(fm.ascent+fm.descent)/2f;
        c.drawText(labelFor(control),x,textBaseline,paint);
        if(editMode&&selectedControl==control){paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(3));paint.setColor(0xFFFFC857);paint.setAlpha(255);if(rect)c.drawRoundRect(left-dp(5),top-dp(5),right+dp(5),bottom+dp(5),dp(9),dp(9),paint);else c.drawCircle(x,y,r+dp(5),paint);}
    }
    private void drawSettingsCog(Canvas canvas,float cx,float cy,float radius){
        Path gear=new Path();
        for(int i=0;i<24;i++){
            double angle=-Math.PI/2.0+i*Math.PI/12.0;
            float r=(i%3==0)?radius*1.28f:((i%3==1)?radius*1.28f:radius*.92f);
            float x=cx+(float)Math.cos(angle)*r,y=cy+(float)Math.sin(angle)*r;
            if(i==0)gear.moveTo(x,y);else gear.lineTo(x,y);
        }
        gear.close();
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xFF20C9F5);paint.setAlpha(245);
        canvas.drawPath(gear,paint);
        paint.setColor(0xFF071A2D);canvas.drawCircle(cx,cy,radius*.36f,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));paint.setColor(0xFF75DDFB);
        canvas.drawCircle(cx,cy,radius*.36f,paint);
    }

    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        // Keep settings and overlay controls to the right of the seven-button row.
        float top=dp(8), margin=dp(10), gap=dp(5);
        float toggleWidth=Math.max(dp(48),getWidth()*.12f), toggleHeight=dp(27);
        float cogWidth=Math.max(dp(18),getWidth()*.042f);
        float toggleLeft=getWidth()-margin-toggleWidth;
        float cogLeft=toggleLeft-gap-cogWidth;
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xAA182535);
        canvas.drawRoundRect(toggleLeft,top,toggleLeft+toggleWidth,top+toggleHeight,dp(11),dp(11),paint);
        paint.setColor(0xFFEAF2FA);paint.setTextSize(Math.min(dp(13),toggleWidth*.105f));paint.setTextAlign(Paint.Align.CENTER);
        String toggleLabel=autoHiddenForGamepad?"Show flight":(controlsVisible?"Hide overlay":"Show overlay");
        canvas.drawText(toggleLabel,toggleLeft+toggleWidth/2,top+dp(18),paint);
        float cogCx=cogLeft+cogWidth/2,cogCy=top+toggleHeight/2,cogR=Math.min(dp(5),cogWidth*.22f);
        paint.setColor(0xAA182535);canvas.drawRoundRect(cogLeft,top,cogLeft+cogWidth,top+toggleHeight,dp(11),dp(11),paint);
        drawSettingsCog(canvas,cogCx,cogCy,cogR);
        drawMapTools(canvas);
        // Navigation shortcuts are permanent: hiding the flight overlay must
        // never hide ESC, 2X, MAP, INFO, SYS, BOARD or HAIL.
        for(int c:CONTROLS)if(isShortcut(c))circle(canvas,c);
        // The visibility toggle and opacity setting apply only to flight controls.
        if(!controlsVisible||opacity==0||autoHiddenForGamepad)return;
        if(mode==MODE_STICK&&!editMode){
            float x=stickCenterX(),y=stickCenterY(),r=dp(83),a=opacity/100f;
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xFF071A2D);paint.setAlpha((int)(a*190));canvas.drawCircle(x,y,r,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(0xFF20C9F5);paint.setAlpha((int)(a*220));canvas.drawCircle(x,y,r,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xFF1679A6);paint.setAlpha((int)(a*230));canvas.drawCircle(x,y,dp(28),paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1.5f));paint.setColor(0xFF75DDFB);paint.setAlpha((int)(a*245));canvas.drawCircle(x,y,dp(28),paint);
        }else if(mode==MODE_DPAD||editMode){circle(canvas,UP);circle(canvas,DOWN);circle(canvas,LEFT);circle(canvas,RIGHT);}
        for(int c:CONTROLS){if(isShortcut(c)||c==UP||c==DOWN||c==LEFT||c==RIGHT)continue;circle(canvas,c);}
    }
    @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();}

    @Override public boolean onTouchEvent(MotionEvent e){
        int action=e.getActionMasked(),index=e.getActionIndex(),id=e.getPointerId(index);float x=e.getX(index),y=e.getY(index),w=getWidth();
        float top=dp(8),bottom=top+dp(27),margin=dp(10),gap=dp(8);
        float toggleWidth=Math.max(dp(48),getWidth()*.12f);
        float toggleLeft=getWidth()-margin-toggleWidth;
        float cogWidth=Math.max(dp(18),getWidth()*.042f);
        float cogLeft=toggleLeft-gap-cogWidth;
        boolean toggle=x>=toggleLeft&&x<=toggleLeft+toggleWidth&&y>=top&&y<=bottom;
        boolean settings=x>=cogLeft&&x<=cogLeft+cogWidth&&y>=top&&y<=bottom;
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN){
            // Clear the Android map extras on the guest map's Done tap. Return false
            // so this touch is still delivered to the underlying SDL game surface.
            if(action==MotionEvent.ACTION_DOWN&&mapScreenVisible&&isMapDoneTap(x,y)){
                closeMapScreen();
                return false;
            }
            // The Android overlay owns a map-button touch sequence. If a second
            // finger joins it, convert the sequence to the same native SDL pinch
            // events used by the underlying game surface and cancel the button tap.
            if(action==MotionEvent.ACTION_POINTER_DOWN&&mapScreenVisible&&mapControlPointer!=-1){
                beginMapPinch(e);
                return true;
            }
            if(action==MotionEvent.ACTION_DOWN&&mapScreenVisible){
                int mapAction=mapToolAt(x,y);
                if(mapAction!=0){mapControlPointer=id;mapControlAction=mapAction;return true;}
            }
            if(toggle){togglePointer=id;if(autoHiddenForGamepad){autoHiddenForGamepad=false;}else{controlsVisible=!controlsVisible;}prefs.edit().putBoolean("visible",controlsVisible).apply();invalidate();return true;}
            if(settings){settingsPointer=id;showSettings();return true;}
            // Keep the permanent navigation row active even when the flight
            // overlay is hidden manually or automatically for a physical pad.
            int shortcut=hitShortcuts(x,y);
            if(shortcut!=NONE){down(id,shortcut);return true;}
            if(!controlsVisible||autoHiddenForGamepad)return false;
            if(mode==MODE_STICK&&!editMode&&inside(x,y,stickCenterX(),stickCenterY(),dp(95))&&stickPointer==-1){stickPointer=id;setStickDirection(x,y);return true;}
            int c=hitButtons(x,y);
            if(editMode&&c!=NONE){selectedControl=c;dragControl=c;dragPointer=id;invalidate();return true;}
            if(c!=NONE){down(id,c);return true;}
            return false;
        }
        if(action==MotionEvent.ACTION_MOVE){
            if(updateMapPinch(e))return true;
            if(dragPointer!=-1){for(int i=0;i<e.getPointerCount();i++)if(e.getPointerId(i)==dragPointer){float dragX=e.getX(i),dragY=e.getY(i);
                if(snapToGrid){float grid=dp(snapGridDp);dragX=Math.round(dragX/grid)*grid;dragY=Math.round(dragY/grid)*grid;}
                px[dragControl]=Math.max(.02f,Math.min(.98f,dragX/Math.max(1,getWidth())));py[dragControl]=Math.max(.04f,Math.min(.96f,dragY/Math.max(1,getHeight())));invalidate();}return true;}
            if(stickPointer!=-1){for(int i=0;i<e.getPointerCount();i++)if(e.getPointerId(i)==stickPointer)setStickDirection(e.getX(i),e.getY(i));return true;}
            return heldKeys.size()>0||stickPointer!=-1||dragPointer!=-1;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP||action==MotionEvent.ACTION_CANCEL){
            if(mapPinchGesture){
                if(action==MotionEvent.ACTION_POINTER_UP&&mapPinchActive)endMapPinch();
                if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                    endMapPinch();mapPinchGesture=false;mapControlPointer=-1;mapControlAction=0;
                }
                return true;
            }
            boolean handled=heldKeys.get(id,0)!=0||id==dragPointer||id==stickPointer||id==togglePointer||id==settingsPointer||id==mapControlPointer;
            if(id==mapControlPointer){
                int actionToPerform=mapControlAction;mapControlPointer=-1;mapControlAction=0;
                if(action==MotionEvent.ACTION_UP)performMapTool(actionToPerform);
                return true;
            }
            if(id==dragPointer){saveControl(dragControl);dragPointer=-1;dragControl=NONE;}
            if(id==stickPointer)releaseStick();if(id==togglePointer)togglePointer=-1;if(id==settingsPointer)settingsPointer=-1;if(id==mapControlPointer)mapControlPointer=-1;up(id);return handled;
        }
        return true;
    }
}
