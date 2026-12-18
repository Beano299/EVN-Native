package com.evnova.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.animation.ValueAnimator;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.*;
import java.util.Random;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.*;

public final class ImportActivity extends Activity {
    private static final int PICK_NOVA=4107, PICK_CLASSIC=4108, PICK_OVERRIDE=4109, PICK_REV=4110, PICK_REV_XDATA=4111, PICK_REV_XL=4112, PICK_PILOT_IMPORT=4113, PICK_PILOT_EXPORT=4114;
    private static final String NOVA="EV Nova";
    private static final String CLASSIC="EV Classic for Nova";
    private static final String OVERRIDE="EV Override for Nova";
    private String statusMessage="Import your legally obtained game ZIPs to get started.";
    private String pilotEdition=NOVA;
    private String selectedEdition=NOVA;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        showScreen();
    }

    private File gameFolder(){return new File(getExternalFilesDir(null),"EV Nova");}
    private File userFolder(){return new File(getFilesDir(),"evn-user");}
    private File editionFolder(String name){return new File(userFolder(),name);}
    private boolean hasGameFiles(){return new File(gameFolder(),"EV Nova.exe").isFile();}
    private boolean contains(File dir,String wanted){
        File[] entries=dir==null?null:dir.listFiles();
        if(entries==null)return false;
        for(File f:entries){
            if(f.isFile()&&f.getName().equalsIgnoreCase(wanted))return true;
            if(f.isDirectory()&&contains(f,wanted))return true;
        }
        return false;
    }
    private boolean hasEdition(String name){File d=editionFolder(name);return contains(d,".nplay")||containsSuffix(d,".nplay");}
    private boolean containsSuffix(File dir,String suffix){
        File[] entries=dir==null?null:dir.listFiles();
        if(entries==null)return false;
        for(File f:entries){
            if(f.isFile()&&f.getName().toLowerCase().endsWith(suffix))return true;
            if(f.isDirectory()&&containsSuffix(f,suffix))return true;
        }
        return false;
    }
    private boolean hasRev(){return new File(editionFolder(CLASSIC),"Plugins/rEV 1.1/rEV Base.rez").isFile();}
    private boolean hasRevXData(){return new File(editionFolder(CLASSIC),"Plugins/rEV 1.1/rEV xData.rez").isFile();}
    private boolean hasRevXL(){File p=new File(editionFolder(CLASSIC),"Plugins/rEV 1.1");return new File(p,"rEV XL Ships 1.rez").isFile()&&new File(p,"rEV XL Ships 2.rez").isFile();}

    private GradientDrawable panelBackground(int color) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(24);d.setStroke(1,0xFF34516C);return d;
    }
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}

    private void showScreen() {
        // Widescreen command deck: cinematic artwork, universe selector, and command panel.
        StarfieldLayout root=new StarfieldLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22),dp(10),dp(22),dp(10));
        root.setBackgroundColor(0xFF030B18);

        LinearLayout header=new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(this);
        title.setText("GALACTIC NETWORK");
        title.setTextColor(0xFF75DDFB);
        title.setTextSize(11);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        title.setLetterSpacing(0.08f);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(40),1));
        TextView online=new TextView(this);
        online.setText("●  SYSTEM ONLINE");
        online.setTextColor(0xFF61E88A);
        online.setTextSize(11);
        online.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(online);
        root.addView(header,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(28)));

        LinearLayout titleBlock=new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.setGravity(Gravity.CENTER);
        TextView mainTitle=new TextView(this);
        mainTitle.setText("ESCAPE VELOCITY");
        mainTitle.setTextColor(0xFFEAF8FF);
        mainTitle.setTextSize(25);
        mainTitle.setLetterSpacing(0.14f);
        mainTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        mainTitle.setGravity(Gravity.CENTER);
        titleBlock.addView(mainTitle);
        TextView subTitle=new TextView(this);
        subTitle.setText("GALACTIC COMMAND SYSTEM");
        subTitle.setTextColor(0xFF75DDFB);
        subTitle.setTextSize(9);
        subTitle.setLetterSpacing(0.22f);
        subTitle.setGravity(Gravity.CENTER);
        titleBlock.addView(subTitle);
        root.addView(titleBlock,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(48)));

        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams contentParams=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f);
        contentParams.topMargin=dp(7);
        contentParams.bottomMargin=dp(7);
        root.addView(content,contentParams);

        SpaceArt art=new SpaceArt(this);
        art.setBackground(panelBackground(0xFF06182B));
        LinearLayout.LayoutParams artParams=new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.MATCH_PARENT,0.92f);
        artParams.rightMargin=dp(10);
        content.addView(art,artParams);

        LinearLayout universePanel=new LinearLayout(this);
        universePanel.setOrientation(LinearLayout.VERTICAL);
        universePanel.setPadding(dp(12),dp(10),dp(12),dp(10));
        universePanel.setBackground(panelBackground(0xFF0A1D32));
        LinearLayout.LayoutParams universeParams=new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.MATCH_PARENT,1.12f);
        universeParams.rightMargin=dp(10);
        content.addView(universePanel,universeParams);

        TextView universeTitle=new TextView(this);
        universeTitle.setText("SELECT YOUR UNIVERSE");
        universeTitle.setTextColor(0xFF75DDFB);
        universeTitle.setTextSize(15);
        universeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        universeTitle.setGravity(Gravity.CENTER);
        universePanel.addView(universeTitle,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(35)));
        LinearLayout modesRow=new LinearLayout(this);
        modesRow.setOrientation(LinearLayout.HORIZONTAL);
        modesRow.setGravity(Gravity.CENTER);
        universePanel.addView(modesRow,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f));
        addMode(modesRow,"NOVA","EV Nova Community Edition",NOVA,hasGameFiles(),PICK_NOVA);
        addMode(modesRow,"CLASSIC","Original Escape Velocity",CLASSIC,hasEdition(CLASSIC),PICK_CLASSIC);
        addMode(modesRow,"OVERRIDE","The second EV universe",OVERRIDE,hasEdition(OVERRIDE),PICK_OVERRIDE);
        TextView universeHint=new TextView(this);
        universeHint.setText("Choose a universe, then PLAY. Use IMPORT ZIP to add its game files.");
        universeHint.setTextColor(0xFF9EB6C9);
        universeHint.setTextSize(10);
        universeHint.setGravity(Gravity.CENTER);
        universeHint.setPadding(0,dp(8),0,0);
        universePanel.addView(universeHint);

        LinearLayout commandPanel=new LinearLayout(this);
        commandPanel.setOrientation(LinearLayout.VERTICAL);
        commandPanel.setPadding(dp(11),dp(10),dp(11),dp(10));
        commandPanel.setBackground(panelBackground(0xFF0A1D32));
        LinearLayout.LayoutParams commandParams=new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.MATCH_PARENT,0.96f);
        content.addView(commandPanel,commandParams);

        TextView commandTitle=new TextView(this);
        commandTitle.setText("COMMAND OPTIONS   ⚙");
        commandTitle.setTextColor(Color.WHITE);
        commandTitle.setTextSize(17);
        commandTitle.setTypeface(Typeface.DEFAULT_BOLD);
        commandPanel.addView(commandTitle,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(38)));

        addCommand(commandPanel,"▶   Continue / Launch Game",0xFF126A98,()->{
            if(hasGameFiles()) launchGame(NOVA);
            else if(hasEdition(CLASSIC)) launchGame(CLASSIC);
            else if(hasEdition(OVERRIDE)) launchGame(OVERRIDE);
            else chooseZip(PICK_NOVA);
        });
        addCommand(commandPanel,"▣   Import Game Files",0xFF174D72,()->{
            new AlertDialog.Builder(this).setTitle("Import which universe?")
                .setItems(new String[]{"EV Nova","EV Classic","EV Override"},(d,which)->{
                    chooseZip(which==0?PICK_NOVA:which==1?PICK_CLASSIC:PICK_OVERRIDE);
                }).show();
        });
        addCommand(commandPanel,"♙   Import Pilots",0xFF174D72,()->choosePilotEdition(false));
        addCommand(commandPanel,"⇧   Export Pilots",0xFF174D72,()->choosePilotEdition(true));
        addCommand(commandPanel,"⚙   Controller Diagnostics",0xFF174D72,
            ()->EVNovaActivity.showControllerDiagnostics(this));
        addCommand(commandPanel,"⚙   Android Settings",0xFF174D72,()->{
            try{startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));}
            catch(Exception e){statusMessage="Android Settings could not be opened: "+e.getMessage();showScreen();}
        });
        addCommand(commandPanel,"⏻   Quit Application",0xFF6B2935,()->finishAffinity());

        LinearLayout footer=new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        TextView status=new TextView(this);
        status.setText("◉  GAMEPAD CONNECTED" + (statusMessage.startsWith("Import your") ? "" : "   •   " + statusMessage));
        status.setTextColor(0xFF79DDB4);
        status.setTextSize(9);
        status.setGravity(Gravity.CENTER_VERTICAL);
        footer.addView(status,new LinearLayout.LayoutParams(0,dp(23),1f));
        TextView version=new TextView(this);
        version.setText("ESCAPE VELOCITY ANDROID EDITION  v0.1.0");
        version.setTextColor(0xFF9CC6DF);
        version.setTextSize(8);
        version.setGravity(Gravity.CENTER_VERTICAL|Gravity.RIGHT);
        footer.addView(version);
        root.addView(footer,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(23)));
        setContentView(root);
    }

    private void addCommand(LinearLayout panel,String label,int color,Runnable action){
        Button button=new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(12);
        button.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        button.setTextColor(Color.WHITE);
        button.setPadding(dp(10),0,dp(5),0);
        button.setBackground(panelBackground(color));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f);
        params.topMargin=dp(5);
        panel.addView(button,params);
        button.setOnClickListener(v->action.run());
    }

    private void addMode(LinearLayout card,String title,String subtitle,String edition,boolean ready,int requestCode){
        LinearLayout tile=new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(9),dp(5),dp(9),dp(5));
        tile.setBackground(panelBackground(edition.equals(selectedEdition)?0xFF174766:0xFF112B43));
        tile.setFocusable(true);
        tile.setClickable(true);
        View.OnClickListener selectTile=v->{selectedEdition=edition;showScreen();};
        tile.setOnClickListener(selectTile);
        LinearLayout.LayoutParams tileParams=new LinearLayout.LayoutParams(
            0,LinearLayout.LayoutParams.MATCH_PARENT,1f);
        tileParams.leftMargin=dp(4);
        tileParams.rightMargin=dp(4);
        card.addView(tile,tileParams);

        UniverseArt cover=new UniverseArt(this,title);
        LinearLayout.LayoutParams coverParams=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(42));
        coverParams.bottomMargin=dp(3);
        tile.addView(cover,coverParams);
        cover.setOnClickListener(selectTile);

        TextView label=new TextView(this);
        label.setText(title+(ready?"   •  READY":""));
        label.setTextColor(ready?0xFF8DE0B4:Color.WHITE);
        label.setTextSize(15);
        label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        tile.addView(label);
        label.setOnClickListener(selectTile);
        TextView desc=new TextView(this);
        desc.setText(subtitle);
        desc.setTextColor(0xFF9EB6C9);
        desc.setTextSize(10);
        tile.addView(desc);
        desc.setOnClickListener(selectTile);

        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(34));
        rowParams.topMargin=dp(3);
        tile.addView(row,rowParams);
        Button launch=new Button(this);
        launch.setText(edition.equals(selectedEdition)?"PLAY  ✓":"SELECT");
        launch.setAllCaps(false);
        launch.setTextSize(11);
        launch.setTextColor(Color.WHITE);
        launch.setEnabled(ready);
        launch.setBackground(panelBackground(ready?0xFF176A9A:0xFF34485A));
        row.addView(launch,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,0.8f));
        launch.setOnClickListener(v->{if(!edition.equals(selectedEdition)){selectedEdition=edition;showScreen();}else launchGame(edition);});
        Button add=new Button(this);
        add.setText(ready?"REPLACE ZIP":"IMPORT ZIP");
        add.setAllCaps(false);
        add.setTextSize(10);
        add.setTextColor(Color.WHITE);
        add.setBackground(panelBackground(0xFF263F57));
        LinearLayout.LayoutParams addParams=new LinearLayout.LayoutParams(
            0,LinearLayout.LayoutParams.MATCH_PARENT,1.2f);
        addParams.leftMargin=dp(5);
        row.addView(add,addParams);
        add.setOnClickListener(v->chooseZip(requestCode));
    }


    /** Animated starfield painted behind the launcher panels. */
    private final class StarfieldLayout extends LinearLayout {
        private final Paint starPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] starPoints=new float[360];
        private final ValueAnimator animator;
        private float offset;
        StarfieldLayout(android.content.Context c){
            super(c);
            setWillNotDraw(false);
            Random random=new Random(299);
            for(int i=0;i<starPoints.length;i++)starPoints[i]=random.nextFloat();
            animator=ValueAnimator.ofFloat(0f,1f);
            animator.setDuration(18000L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.addUpdateListener(a->{offset=(Float)a.getAnimatedValue();invalidate();});
            animator.start();
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float w=getWidth(),h=getHeight();
            for(int i=0;i<starPoints.length;i+=2){
                float x=starPoints[i]*w;
                float y=((starPoints[i+1]+offset*.18f)%1f)*h;
                starPaint.setColor(i%10==0?0xFFBDEBFF:0xFF527A9B);
                starPaint.setAlpha(i%10==0?210:125);
                canvas.drawCircle(x,y,dp(i%10==0?1.5f:.8f),starPaint);
            }
        }
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();if(!animator.isStarted())animator.start();}
        @Override protected void onDetachedFromWindow(){if(animator.isRunning())animator.cancel();super.onDetachedFromWindow();}
    }

    /** Illustrated universe cover tiles matching the launcher's sci-fi artwork style. */
    private final class UniverseArt extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String universe;
        UniverseArt(android.content.Context c,String name){super(c);universe=name;}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float w=getWidth(),h=getHeight();
            int top=universe.equals("NOVA")?0xFF123C68:universe.equals("CLASSIC")?0xFF3B294F:0xFF174B4C;
            int bottom=universe.equals("NOVA")?0xFF071629:universe.equals("CLASSIC")?0xFF160F27:0xFF071D27;
            p.setShader(new android.graphics.LinearGradient(0,0,w,h,top,bottom,android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(0,0,w,h,dp(7),dp(7),p);p.setShader(null);
            p.setColor(0xFFBCEBFF);
            for(int i=0;i<24;i++){
                float x=((i*37)%101)/101f*w, y=((i*19)%97)/97f*h;
                c.drawCircle(x,y,dp(i%6==0?1.1f:.55f),p);
            }
            p.setColor(universe.equals("CLASSIC")?0xFFB28BD4:universe.equals("OVERRIDE")?0xFF67D6B5:0xFF4FC8F5);
            float cx=w*.72f,cy=h*.45f,r=h*.31f;
            c.drawCircle(cx,cy,r,p);
            p.setColor(0xFF091827);c.drawCircle(cx-r*.28f,cy-r*.12f,r*.82f,p);
            p.setColor(0xFFDDEEFF);
            Path ship=new Path();ship.moveTo(w*.24f,h*.16f);ship.lineTo(w*.47f,h*.51f);ship.lineTo(w*.22f,h*.67f);ship.lineTo(w*.28f,h*.48f);ship.close();
            c.drawPath(ship,p);
            p.setColor(0xFFFFB46D);c.drawCircle(w*.19f,h*.49f,dp(2),p);
            p.setColor(0xFFEAF8FF);p.setTextSize(dp(7));p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText(universe,w*.08f,h*.91f,p);
        }
    }

    /** Offline space illustration used on the launcher. */
    private final class SpaceArt extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random random=new Random(42);
        private final float[] stars=new float[180];
        private float drift=0f;
        private final ValueAnimator starAnimator;
        SpaceArt(android.content.Context c){
            super(c);
            for(int i=0;i<stars.length;i++)stars[i]=random.nextFloat();
            starAnimator=ValueAnimator.ofFloat(0f,1f);
            starAnimator.setDuration(42000L);
            starAnimator.setRepeatCount(ValueAnimator.INFINITE);
            starAnimator.addUpdateListener(a->{drift=(Float)a.getAnimatedValue();invalidate();});
            starAnimator.start();
        }
        @Override protected void onAttachedToWindow(){
            super.onAttachedToWindow();
            if(!starAnimator.isStarted())starAnimator.start();
        }
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);float w=getWidth(),h=getHeight();
            p.setShader(new android.graphics.LinearGradient(0,0,w,h,0xFF102C4A,0xFF030A14,android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(0,0,w,h,dp(24),dp(24),p);p.setShader(null);
            for(int i=0;i<stars.length;i+=2){
                p.setColor(i%8==0?0xFFB9E9FF:0xFF587D9B);
                float x=stars[i]*w;
                float y=((stars[i+1]+drift*.42f)%1f)*h;
                float twinkle=(float)(0.48+0.52*Math.sin((drift*6.28318)+(i*1.7))*0.5+0.26);
                p.setAlpha((int)(255*twinkle));
                c.drawCircle(x,y,dp(i%8==0?1.7f:1f),p);
            }
            p.setAlpha(255);
            p.setColor(0xFF173B5B);c.drawCircle(w*.72f,h*.27f,Math.min(w,h)*.19f,p);
            p.setColor(0xFF245477);c.drawCircle(w*.72f,h*.27f,Math.min(w,h)*.16f,p);
            p.setColor(0xFF3B7897);c.drawArc(w*.56f,h*.11f,w*.88f,h*.43f,205,115,false,p);
            c.save();c.translate(w*.43f,h*.52f);c.rotate(-18);
            Path ship=new Path();ship.moveTo(0,-h*.19f);ship.lineTo(w*.065f,h*.10f);ship.lineTo(0,h*.065f);ship.lineTo(-w*.065f,h*.10f);ship.close();
            p.setColor(0xFFD7E8F4);c.drawPath(ship,p);
            p.setColor(0xFF4CC6F0);c.drawCircle(0,-h*.015f,dp(7),p);
            p.setColor(0xFFFFB45C);Path flame=new Path();flame.moveTo(-dp(7),h*.075f);flame.lineTo(0,h*.16f);flame.lineTo(dp(7),h*.075f);flame.close();c.drawPath(flame,p);
            c.restore();
            p.setColor(0xFFE8F4FF);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(dp(18));
            c.drawText("THE FRONTIER AWAITS",w*.5f,h*.88f,p);
            p.setColor(0xFF69C9F2);p.setTextSize(dp(11));p.setTypeface(Typeface.DEFAULT);
            c.drawText("A NEW JOURNEY BEGINS",w*.5f,h*.92f,p);

            // Developer credit and repository address beneath the launcher tagline.
            p.setColor(0xFFE8F4FF);p.setTextSize(dp(9));p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("Developed by Beano299",w*.5f,h*.955f,p);
            p.setColor(0xFF65C8F2);p.setTextSize(dp(8));p.setTypeface(Typeface.DEFAULT);
            c.drawText("github.com/Beano299/EVN-Native",w*.5f,h*.985f,p);
        }
        @Override protected void onDetachedFromWindow(){
            if(starAnimator.isRunning())starAnimator.cancel();
            super.onDetachedFromWindow();
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() == MotionEvent.ACTION_UP
                    && event.getY() >= getHeight() * .965f) {
                try {
                    getContext().startActivity(new Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/Beano299/EVN-Native")));
                    return true;
                } catch (Exception ignored) { }
            }
            return true;
        }
    }

    private void chooseZip(int requestCode){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");startActivityForResult(intent,requestCode);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(requestCode==PICK_PILOT_EXPORT){
            statusMessage="Exporting pilot saves…";showScreen();
            new Thread(()->{try{exportPilots(uri);statusMessage="Pilot backup exported successfully.";}
                catch(Exception e){statusMessage="Pilot export failed: "+e.getMessage();}
                runOnUiThread(this::showScreen);
            },"EVNova-Pilot-Export").start();
            return;
        }
        if(requestCode==PICK_PILOT_IMPORT){
            statusMessage="Importing pilot saves…";showScreen();
            new Thread(()->{try{importPilots(data);statusMessage="Pilot import completed. Existing saves were backed up before replacement.";}
                catch(Exception e){statusMessage="Pilot import failed: "+e.getMessage();}
                runOnUiThread(this::showScreen);
            },"EVNova-Pilot-Import").start();
            return;
        }
        statusMessage="Importing files… Please keep EV Nova open.";showScreen();
        new Thread(()->{
            try{
                if(requestCode==PICK_NOVA){
                    File base=getExternalFilesDir(null);if(base==null)throw new Exception("Android storage is unavailable.");
                    extractZip(uri,base);
                    if(!hasGameFiles())throw new Exception("EV Nova.exe was not found. Choose the EV Nova Community Edition ZIP.");
                    statusMessage="EV Nova Community Edition imported. You can now play it or install the other games.";
                }else if(requestCode==PICK_CLASSIC||requestCode==PICK_OVERRIDE){
                    String edition=requestCode==PICK_CLASSIC?CLASSIC:OVERRIDE;
                    File dest=editionFolder(edition);if(!dest.exists()&&!dest.mkdirs())throw new Exception("Cannot create the game folder.");
                    extractZip(uri,dest);
                    if(!hasEdition(edition))throw new Exception("The ZIP does not contain a valid .nplay or Nova Files folder.");
                    statusMessage=edition+" imported successfully.";
                }else if(requestCode==PICK_REV){
                    if(!hasEdition(CLASSIC))throw new Exception("Import EV Classic first.");
                    installRev(uri);
                    statusMessage="rEV 1.1 installed and enabled for EV Classic, with recommended rEV Data.";
                }else if(requestCode==PICK_REV_XDATA){
                    installRevOptional(uri,new String[]{"rEV xData.rez"});
                    statusMessage="Optional rEV xData installed. You can now add the XL ship packs if wanted.";
                }else if(requestCode==PICK_REV_XL){
                    if(!hasRevXData())throw new Exception("Install rEV xData before the XL Ships packs.");
                    installRevOptional(uri,new String[]{"rEV XL Ships 1.rez","rEV XL Ships 2.rez"});
                    statusMessage="Optional rEV XL Ships packs installed.";
                }
                runOnUiThread(this::showScreen);
            }catch(Exception e){
                statusMessage="Import failed: "+e.getMessage();runOnUiThread(this::showScreen);
            }
        },"EVNova-Game-Import").start();
    }

    private void choosePilotEdition(boolean exporting){
        String[] editions={NOVA,CLASSIC,OVERRIDE};
        new AlertDialog.Builder(this).setTitle(exporting?"Export which game's pilots?":"Import pilots into which game?")
            .setItems(editions,(dialog,which)->{
                pilotEdition=editions[which];
                if(exporting){
                    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                    startActivityForResult(intent,PICK_PILOT_EXPORT);
                }else{
                    Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true);
                    startActivityForResult(intent,PICK_PILOT_IMPORT);
                }
            }).show();
    }

    private void exportPilots(Uri treeUri)throws Exception{
        File pilots=new File(editionFolder(pilotEdition),"Pilots");
        File[] files=pilots.listFiles((dir,name)->name.toLowerCase(Locale.ROOT).endsWith(".plt"));
        if(files==null||files.length==0)throw new Exception("No .plt pilot files were found for "+pilotEdition+".");
        int flags=Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION;
        try{getContentResolver().takePersistableUriPermission(treeUri,flags);}catch(Exception ignored){}
        Uri treeDoc=DocumentsContract.buildDocumentUriUsingTree(treeUri,DocumentsContract.getTreeDocumentId(treeUri));
        String stamp=new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date());
        Uri backupFolder=DocumentsContract.createDocument(getContentResolver(),treeDoc,DocumentsContract.Document.MIME_TYPE_DIR,
            "EV Nova "+pilotEdition+" Pilots "+stamp);
        if(backupFolder==null)throw new Exception("Android could not create a backup folder in the selected location.");
        int copied=0;
        for(File pilot:files){
            Uri target=DocumentsContract.createDocument(getContentResolver(),backupFolder,"application/octet-stream",pilot.getName());
            if(target==null)throw new Exception("Could not create "+pilot.getName()+" in the backup folder.");
            try(InputStream in=new BufferedInputStream(new FileInputStream(pilot));
                OutputStream out=new BufferedOutputStream(getContentResolver().openOutputStream(target,"w"))){
                if(out==null)throw new Exception("Could not write "+pilot.getName()+".");
                copyStream(in,out);
            }
            copied++;
        }
        if(copied==0)throw new Exception("No pilot files were exported.");
    }

    private void importPilots(Intent data)throws Exception{
        java.util.ArrayList<Uri> selected=new java.util.ArrayList<>();
        if(data.getClipData()!=null){
            android.content.ClipData clip=data.getClipData();
            for(int i=0;i<clip.getItemCount();i++)if(clip.getItemAt(i).getUri()!=null)selected.add(clip.getItemAt(i).getUri());
        }else if(data.getData()!=null)selected.add(data.getData());
        if(selected.isEmpty())throw new Exception("No files were selected.");
        File pilots=new File(editionFolder(pilotEdition),"Pilots");
        if(!pilots.exists()&&!pilots.mkdirs())throw new Exception("Cannot create the pilot folder for "+pilotEdition+".");
        File backups=new File(editionFolder(pilotEdition),"Pilot Backups");
        int imported=0;StringBuilder rejected=new StringBuilder();
        for(Uri source:selected){
            String name=displayName(source);
            if(name==null||!name.toLowerCase(Locale.ROOT).endsWith(".plt")){
                if(rejected.length()>0)rejected.append(", ");
                rejected.append(name==null?"unnamed file":name);
                continue;
            }
            if(name.contains("/")||name.contains("\\")||name.equals(".")||name.equals(".."))
                throw new Exception("Unsafe pilot filename: "+name);
            File destination=new File(pilots,name);
            if(destination.exists()){
                if(!backups.exists()&&!backups.mkdirs())throw new Exception("Cannot create a safety backup folder.");
                File backup=new File(backups,name+"."+System.currentTimeMillis()+".bak");
                copyFile(destination,backup);
            }
            try(InputStream in=new BufferedInputStream(getContentResolver().openInputStream(source));
                OutputStream out=new BufferedOutputStream(new FileOutputStream(destination))){
                if(in==null)throw new Exception("Cannot read "+name+".");
                copyStream(in,out);
            }
            imported++;
        }
        if(imported==0)throw new Exception("No .plt files were imported. Select one or more pilot files.");
        if(rejected.length()>0)statusMessage="Imported "+imported+" pilot(s). Skipped non-.plt files: "+rejected+".";
        else statusMessage="Imported "+imported+" pilot(s) into "+pilotEdition+".";
    }

    private String displayName(Uri uri){
        String name=null;
        try(android.database.Cursor c=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(c!=null&&c.moveToFirst())name=c.getString(0);
        }catch(Exception ignored){}
        if(name==null){String last=uri.getLastPathSegment();if(last!=null)name=last;}
        return name;
    }

    private void copyStream(InputStream in,OutputStream out)throws Exception{
        byte[] buffer=new byte[65536];int n;
        while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
        out.flush();
    }

    private void extractZip(Uri uri,File destination)throws Exception{
        if(!destination.exists()&&!destination.mkdirs())throw new Exception("Cannot create the destination folder.");
        File root=destination.getCanonicalFile();byte[] buffer=new byte[65536];int entries=0;
        InputStream raw=getContentResolver().openInputStream(uri);if(raw==null)throw new Exception("Cannot open selected ZIP.");
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
            ZipEntry entry;while((entry=zip.getNextEntry())!=null){
                String name=entry.getName().replace('\\','/');
                if(name.startsWith("/")||name.equals("..")||name.contains("../"))throw new Exception("Unsafe path in ZIP.");
                File out=new File(root,name).getCanonicalFile();
                if(!out.toPath().startsWith(root.toPath()))throw new Exception("Unsafe path in ZIP.");
                if(entry.isDirectory()){if(!out.exists()&&!out.mkdirs())throw new Exception("Cannot create game folder.");}
                else{File parent=out.getParentFile();if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create game folder.");
                    try(BufferedOutputStream file=new BufferedOutputStream(new FileOutputStream(out))){int n;while((n=zip.read(buffer))!=-1)file.write(buffer,0,n);}}
                entries++;zip.closeEntry();
            }
        }
        if(entries==0)throw new Exception("The ZIP appears to be empty.");
    }

    private void installRev(Uri uri)throws Exception{
        File temp=new File(getCacheDir(),"rev-import");deleteTree(temp);
        if(!temp.mkdirs())throw new Exception("Cannot prepare the rEV import folder.");
        extractZip(uri,temp);
        File source=new File(temp,"rEV 1.1");
        if(!source.isDirectory())throw new Exception("The ZIP does not contain the rEV 1.1 folder.");
        File plugin=new File(editionFolder(CLASSIC),"Plugins/rEV 1.1");
        if(!plugin.exists()&&!plugin.mkdirs())throw new Exception("Cannot create the EV Classic plug-ins folder.");
        String[] base={"rEV Base.rez","rEV Ships.rez","rEV Universe.rez","rEV Yards.rez","rEV License.rtf"};
        for(String name:base){File f=new File(source,name);if(!f.isFile())throw new Exception("Missing "+name+" in rEV ZIP.");copyFile(f,new File(plugin,name));}
        File recommended=new File(source,"Optionals/rEV Data.rez");
        if(!recommended.isFile())throw new Exception("Missing recommended rEV Data.rez.");
        copyFile(recommended,new File(plugin,"rEV Data.rez"));
        enableRevPlugin();
        deleteTree(temp);
    }
    private void installRevOptional(Uri uri,String[] names)throws Exception{
        if(!hasRev())throw new Exception("Install rEV 1.1 for EV Classic first.");
        File temp=new File(getCacheDir(),"rev-optional-import");deleteTree(temp);
        if(!temp.mkdirs())throw new Exception("Cannot prepare the rEV optional import folder.");
        try{
            extractZip(uri,temp);
            File optionalDir=new File(temp,"rEV 1.1/Optionals");
            File plugin=new File(editionFolder(CLASSIC),"Plugins/rEV 1.1");
            for(String name:names){
                File source=new File(optionalDir,name);
                if(!source.isFile())throw new Exception("Missing "+name+" in rEV ZIP.");
                copyFile(source,new File(plugin,name));
            }
        }finally{deleteTree(temp);}
    }
    private void enableRevPlugin()throws Exception{
        File config=new File(editionFolder(CLASSIC),"edition.json");
        java.util.LinkedHashSet<String> selected=new java.util.LinkedHashSet<>();
        if(config.isFile()){
            String old;
            try(InputStream in=new FileInputStream(config);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);
                old=bytes.toString("UTF-8");
            }
            org.json.JSONObject previous=new org.json.JSONObject(old);
            org.json.JSONArray existing=previous.optJSONArray("plugins");
            if(existing!=null)for(int i=0;i<existing.length();i++){
                String value=existing.optString(i,null);if(value!=null)selected.add(value);
            }
        }else{
            selected.add("EV AI Rocket Hack.rez");
            selected.add("EV Manual Flares.rez");
        }
        selected.add("rEV 1.1");
        org.json.JSONArray plugins=new org.json.JSONArray();
        for(String name:selected)plugins.put(name);
        org.json.JSONObject json=new org.json.JSONObject();json.put("plugins",plugins);
        try(Writer out=new OutputStreamWriter(new FileOutputStream(config),java.nio.charset.StandardCharsets.UTF_8)){
            out.write(json.toString(2));out.write("\n");
        }
    }
    private void copyFile(File from,File to)throws Exception{
        File parent=to.getParentFile();if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create plug-in folder.");
        try(InputStream in=new BufferedInputStream(new FileInputStream(from));OutputStream out=new BufferedOutputStream(new FileOutputStream(to))){
            byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
        }
    }
    private void deleteTree(File f){
        if(f==null||!f.exists())return;
        File[] children=f.listFiles();if(children!=null)for(File child:children)deleteTree(child);
        f.delete();
    }

    private void launchGame(String edition){
        Intent intent=new Intent(this,EVNovaActivity.class);
        intent.putExtra("evnova.edition",edition);
        startActivity(intent);
        // Keep this launcher underneath the game so Return to Launcher can come back here.
    }
}
