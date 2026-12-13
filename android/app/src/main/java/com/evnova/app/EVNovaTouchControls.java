package com.evnova.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.util.SparseIntArray;

import org.libsdl.app.SDLActivity;

/** Configurable touch overlay. Transparency never disables its touch hit areas. */
public final class EVNovaTouchControls extends View {
    private static final int NONE=0, UP=1, DOWN=2, LEFT=3, RIGHT=4, FIRE=5,
        SECONDARY=6, AFTERBURNER=7, MAP=8, LAND=9, TARGET=10, NEXT_TARGET=11, HYPER=12, ESC=13, SPEED=14, INFO=15, SYSTEM=16;
    private static final int MODE_DPAD=0, MODE_STICK=1;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseIntArray heldKeys = new SparseIntArray();
    private final SharedPreferences prefs;
    private boolean controlsVisible;
    private int opacity;
    private int mode;
    private int togglePointer=-1, settingsPointer=-1, stickPointer=-1;
    private int stickMask=0;
    private boolean speedLatched=false;

    public EVNovaTouchControls(Context context) {
        super(context);
        prefs=context.getSharedPreferences("evnova_touch_controls", Context.MODE_PRIVATE);
        controlsVisible=prefs.getBoolean("visible", true);
        opacity=prefs.getInt("opacity", 55);
        mode=prefs.getInt("mode", MODE_DPAD);
        setFocusable(false);
        setClickable(true);
        setLayerType(View.LAYER_TYPE_HARDWARE, null);
    }

    private float dp(float value) { return value*getResources().getDisplayMetrics().density; }
    private boolean inside(float x,float y,float cx,float cy,float r) {
        float dx=x-cx,dy=y-cy; return dx*dx+dy*dy<=r*r;
    }
    private float leftX(){return getWidth()*0.17f;}
    private float leftY(){return getHeight()*0.78f;}
    private int keyFor(int c) {
        switch(c) {
            case UP:return KeyEvent.KEYCODE_DPAD_UP; case DOWN:return KeyEvent.KEYCODE_DPAD_DOWN;
            case LEFT:return KeyEvent.KEYCODE_DPAD_LEFT; case RIGHT:return KeyEvent.KEYCODE_DPAD_RIGHT;
            case FIRE:return KeyEvent.KEYCODE_SPACE; case SECONDARY:return KeyEvent.KEYCODE_CTRL_LEFT;
            case AFTERBURNER:return KeyEvent.KEYCODE_Z; case MAP:return KeyEvent.KEYCODE_M;
            case LAND:return KeyEvent.KEYCODE_L; case TARGET:return KeyEvent.KEYCODE_GRAVE;
            case NEXT_TARGET:return KeyEvent.KEYCODE_R; case HYPER:return KeyEvent.KEYCODE_J;
            case ESC:return KeyEvent.KEYCODE_ESCAPE; case SPEED:return KeyEvent.KEYCODE_CAPS_LOCK;
            case INFO:return KeyEvent.KEYCODE_I; case SYSTEM:return KeyEvent.KEYCODE_P;
            default:return 0;
        }
    }
    private void down(int pointer,int control) {
        int key=keyFor(control);
        if(control==SPEED && key!=0) {
            // 2X mode is polled as a held key by EV Nova; keep it down until tapped again.
            if(speedLatched) SDLActivity.onNativeKeyUp(key);
            else SDLActivity.onNativeKeyDown(key);
            speedLatched=!speedLatched;
            invalidate();
            return;
        }
        if(key!=0 && heldKeys.get(pointer,0)==0) {
            heldKeys.put(pointer,key); SDLActivity.onNativeKeyDown(key);
        }
    }
    private void up(int pointer) {
        int key=heldKeys.get(pointer,0);
        if(key!=0){SDLActivity.onNativeKeyUp(key);heldKeys.delete(pointer);}
    }
    private int hitButtons(float x,float y) {
        float r=dp(31),cx=leftX(),cy=leftY(),step=dp(58);
        if(mode==MODE_DPAD) {
            if(inside(x,y,cx,cy-step,r))return UP;
            if(inside(x,y,cx,cy+step,r))return DOWN;
            if(inside(x,y,cx-step,cy,r))return LEFT;
            if(inside(x,y,cx+step,cy,r))return RIGHT;
        }
        if(inside(x,y,cx,cy-dp(132),dp(27)))return AFTERBURNER;
        float rx=getWidth()*0.76f,ry=getHeight()*0.78f,br=dp(29);
        if(inside(x,y,rx-dp(40),ry+dp(48),br))return FIRE;
        if(inside(x,y,rx-dp(40),ry-dp(36),br))return SECONDARY;
        if(inside(x,y,rx-dp(112),ry-dp(106),br))return TARGET;
        if(inside(x,y,rx+dp(36),ry-dp(36),br))return LAND;
        if(inside(x,y,rx+dp(36),ry+dp(48),br))return HYPER;
        float top=dp(66),left=dp(18),gap=dp(66);
        if(inside(x,y,left,top,br))return ESC;
        if(inside(x,y,left+gap,top,br))return SPEED;
        float mx=getWidth()*0.54f;
        if(inside(x,y,mx,top,br))return MAP;
        if(inside(x,y,mx+gap,top,br))return INFO;
        if(inside(x,y,mx+2*gap,top,br))return SYSTEM;
        return NONE;
    }
    private void setStickDirection(float x,float y) {
        float dx=x-leftX(),dy=y-leftY(),distance=(float)Math.sqrt(dx*dx+dy*dy);
        int next=0;
        if(distance>dp(20)) {
            if(Math.abs(dx)>dp(18))next|=dx<0?1:2;
            if(Math.abs(dy)>dp(18))next|=dy<0?4:8;
        }
        int[] bits={1,2,4,8},controls={LEFT,RIGHT,UP,DOWN};
        for(int i=0;i<bits.length;i++) {
            boolean was=(stickMask&bits[i])!=0,now=(next&bits[i])!=0;
            if(was&&!now)SDLActivity.onNativeKeyUp(keyFor(controls[i]));
            if(!was&&now)SDLActivity.onNativeKeyDown(keyFor(controls[i]));
        }
        stickMask=next;
        invalidate();
    }
    private void releaseStick() {
        int[] bits={1,2,4,8},controls={LEFT,RIGHT,UP,DOWN};
        for(int i=0;i<bits.length;i++)if((stickMask&bits[i])!=0)
            SDLActivity.onNativeKeyUp(keyFor(controls[i]));
        stickMask=0;stickPointer=-1;
    }
    private void showSettings() {
        LinearLayout panel=new LinearLayout(getContext());
        panel.setPadding(dpInt(20),dpInt(8),dpInt(20),dpInt(4));
        panel.setOrientation(LinearLayout.VERTICAL);
        TextView modeLabel=new TextView(getContext());modeLabel.setText("Movement control");modeLabel.setTextSize(16);
        panel.addView(modeLabel);
        RadioGroup group=new RadioGroup(getContext());group.setOrientation(RadioGroup.VERTICAL);
        RadioButton dpad=new RadioButton(getContext());dpad.setText("D-pad");dpad.setId(1001);
        RadioButton stick=new RadioButton(getContext());stick.setText("Analogue joystick");stick.setId(1002);
        group.addView(dpad);group.addView(stick);group.check(mode==MODE_STICK?1002:1001);
        panel.addView(group);
        TextView opacityLabel=new TextView(getContext());opacityLabel.setPadding(0,dpInt(16),0,0);
        opacityLabel.setText("Button visibility: "+opacity+"%");
        panel.addView(opacityLabel);
        SeekBar slider=new SeekBar(getContext());slider.setMax(100);slider.setProgress(opacity);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int value,boolean user){opacityLabel.setText("Button visibility: "+value+"%");}
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
        });
        panel.addView(slider);
        Button titleButton=new Button(getContext());titleButton.setText("Return to launcher");titleButton.setAllCaps(false);
        panel.addView(titleButton);
        titleButton.setOnClickListener(v->new AlertDialog.Builder(getContext())
            .setTitle("Return to title?")
            .setMessage("Leave the current flight and return to the game launcher?")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Return",(d,w)->{
                // Explicitly bring the existing game selector back to the foreground.
                if(getContext() instanceof android.app.Activity) {
                    android.app.Activity activity=(android.app.Activity)getContext();
                    Intent launcher=new Intent(activity,ImportActivity.class);
                    launcher.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    activity.startActivity(launcher);
                    activity.finish();
                }
            }).show());
        Button quitButton=new Button(getContext());quitButton.setText("Quit game");quitButton.setAllCaps(false);
        panel.addView(quitButton);
        quitButton.setOnClickListener(v->new AlertDialog.Builder(getContext())
            .setTitle("Quit EV Nova?")
            .setMessage("Close the game and return to Android?")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Quit",(d,w)->{
                if(getContext() instanceof android.app.Activity)((android.app.Activity)getContext()).finishAffinity();
            }).show());
        TextView note=new TextView(getContext());note.setText("At 0%, controls are invisible but remain active for the Odin 2 button mapper.");
        note.setTextSize(12);note.setPadding(0,dpInt(8),0,0);panel.addView(note);
        new AlertDialog.Builder(getContext()).setTitle("Touch control settings").setView(panel)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",(dialog,which)->{
                mode=group.getCheckedRadioButtonId()==1002?MODE_STICK:MODE_DPAD;
                opacity=slider.getProgress();
                prefs.edit().putInt("mode",mode).putInt("opacity",opacity).apply();
                invalidate();
            }).show();
    }
    private int dpInt(int v){return (int)dp(v);}
    private void circle(Canvas c,float x,float y,float r,String label) {
        int alpha=(int)(opacity*2.55f);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0x005B7895);paint.setAlpha((int)(alpha*0.38f));
        c.drawCircle(x,y,r,paint);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));
        paint.setColor(0xFFEAF3FF);paint.setAlpha(alpha);c.drawCircle(x,y,r,paint);
        paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(dp(label.length()>4?13:21));paint.setColor(0xFFEAF3FF);paint.setAlpha(alpha);
        c.drawText(label,x,y+dp(7),paint);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w=getWidth(),h=getHeight(),a=opacity/100f;
        float bw=dp(106),bh=dp(38),right=w-dp(12),top=dp(12);
        paint.setStyle(Paint.Style.FILL);paint.setColor(0xAA182535);canvas.drawRoundRect(right-bw,top,right,top+bh,dp(11),dp(11),paint);
        paint.setColor(0xFFEAF2FA);paint.setTextSize(dp(13));paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(controlsVisible?"Hide overlay":"Show overlay",right-bw/2,top+dp(24),paint);
        paint.setColor(0xAA182535);canvas.drawRoundRect(right-bw-dp(48),top,right-bw-dp(8),top+bh,dp(11),dp(11),paint);
        canvas.drawText("⚙",right-bw-dp(28),top+dp(25),paint);
        if(!controlsVisible||opacity==0)return;
        if(mode==MODE_DPAD) {
            float x=leftX(),y=leftY(),s=dp(58),r=dp(31);
            circle(canvas,x,y-s,r,"↑");circle(canvas,x,y+s,r,"↓");
            circle(canvas,x-s,y,r,"←");circle(canvas,x+s,y,r,"→");
        } else {
            float x=leftX(),y=leftY(),r=dp(83);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0x665B7895);paint.setAlpha((int)(a*95));canvas.drawCircle(x,y,r,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setColor(0xFFEAF3FF);paint.setAlpha((int)(a*210));canvas.drawCircle(x,y,r,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xFFDDEEFF);paint.setAlpha((int)(a*230));
            canvas.drawCircle(x,y,dp(28),paint);
        }
        float lx=leftX(),ly=leftY();
        circle(canvas,lx,ly-dp(132),dp(27),"AFTER");
        float rx=w*0.76f,ry=h*0.78f,br=dp(29);
        circle(canvas,rx-dp(40),ry+dp(48),br,"PRI");
        circle(canvas,rx-dp(40),ry-dp(36),br,"2ND");
        circle(canvas,rx-dp(112),ry-dp(106),br,"TGT");
        circle(canvas,rx+dp(36),ry-dp(36),br,"LND");
        circle(canvas,rx+dp(36),ry+dp(48),br,"JMP");
        float zoneTop=dp(66),left=dp(18),gap=dp(66);
        circle(canvas,left,zoneTop,br,"ESC");circle(canvas,left+gap,zoneTop,br,speedLatched?"2X ON":"2X");
        float mx=w*0.54f;
        circle(canvas,mx,zoneTop,br,"MAP");circle(canvas,mx+gap,zoneTop,br,"INFO");
        circle(canvas,mx+2*gap,zoneTop,br,"SYS");
    }
    @Override protected void onDetachedFromWindow() {
        if(speedLatched) {
            SDLActivity.onNativeKeyUp(keyFor(SPEED));
            speedLatched=false;
        }
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action=e.getActionMasked(),index=e.getActionIndex(),id=e.getPointerId(index);
        float x=e.getX(index),y=e.getY(index),w=getWidth();
        float top=dp(12),bottom=top+dp(38),right=w-dp(12),bw=dp(106);
        boolean toggle=x>=right-bw&&x<=right&&y>=top&&y<=bottom;
        boolean settings=x>=right-bw-dp(48)&&x<right-bw-dp(8)&&y>=top&&y<=bottom;
        if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_POINTER_DOWN) {
            if(toggle){togglePointer=id;controlsVisible=!controlsVisible;prefs.edit().putBoolean("visible",controlsVisible).apply();invalidate();return true;}
            if(settings){settingsPointer=id;showSettings();return true;}
            if(mode==MODE_STICK&&inside(x,y,leftX(),leftY(),dp(95))&&stickPointer==-1){stickPointer=id;setStickDirection(x,y);return true;}
            int c=hitButtons(x,y);if(c!=NONE){down(id,c);return true;}
            return false;
        }
        if(action==MotionEvent.ACTION_MOVE) {
            if(stickPointer!=-1) {
                for(int i=0;i<e.getPointerCount();i++)if(e.getPointerId(i)==stickPointer)setStickDirection(e.getX(i),e.getY(i));
                return true;
            }
            return heldKeys.size()>0;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_POINTER_UP||action==MotionEvent.ACTION_CANCEL) {
            if(id==stickPointer)releaseStick();
            if(id==togglePointer)togglePointer=-1;
            if(id==settingsPointer)settingsPointer=-1;
            up(id);return true;
        }
        return true;
    }
}
