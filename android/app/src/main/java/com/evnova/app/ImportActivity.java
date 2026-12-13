package com.evnova.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.util.Random;
import java.util.zip.*;

public final class ImportActivity extends Activity {
    private static final int PICK_ZIP=4107;
    private TextView status;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        showScreen();
    }
    private File gameFolder(){return new File(getExternalFilesDir(null),"EV Nova");}
    private boolean hasGameFiles(){return new File(gameFolder(),"EV Nova.exe").isFile();}

    private GradientDrawable panelBackground(int color) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(28);d.setStroke(1,0xFF34516C);return d;
    }
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}

    private void showScreen() {
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);root.setGravity(Gravity.CENTER);
        root.setPadding(dp(28),dp(20),dp(28),dp(20));root.setBackgroundColor(0xFF071321);

        SpaceArt art=new SpaceArt(this);
        LinearLayout.LayoutParams artParams=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1.05f);
        artParams.setMargins(0,0,dp(20),0);root.addView(art,artParams);

        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(28),dp(24),dp(28),dp(24));card.setBackground(panelBackground(0xFF10243A));
        LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1f);
        root.addView(card,cardParams);

        TextView eyebrow=new TextView(this);eyebrow.setText("ESCAPE VELOCITY  •  NOVA");
        eyebrow.setTextColor(0xFF65C8F2);eyebrow.setTextSize(12);eyebrow.setLetterSpacing(0.12f);
        card.addView(eyebrow);
        TextView heading=new TextView(this);heading.setText("Prepare for launch");
        heading.setTextColor(Color.WHITE);heading.setTextSize(29);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        heading.setPadding(0,dp(8),0,dp(8));card.addView(heading);
        TextView instructions=new TextView(this);
        instructions.setText("Choose your original EV Nova Community Edition ZIP. We’ll unpack the game data into this app’s private folder. Your ZIP is not included in the app.");
        instructions.setTextColor(0xFFB9CADD);instructions.setTextSize(15);instructions.setLineSpacing(dp(3),1f);
        card.addView(instructions);
        if(hasGameFiles()){
            Button launch=new Button(this);launch.setText("LAUNCH EV NOVA");launch.setAllCaps(false);
            launch.setTextSize(16);launch.setTextColor(Color.WHITE);launch.setBackground(panelBackground(0xFF176A9A));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(54));
            lp.topMargin=dp(22);card.addView(launch,lp);launch.setOnClickListener(v->launchGame());
        }
        Button choose=new Button(this);choose.setText("SELECT GAME ZIP");choose.setAllCaps(false);
        choose.setTextSize(16);choose.setTextColor(Color.WHITE);choose.setBackground(panelBackground(0xFF176A9A));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(54));
        bp.topMargin=dp(22);card.addView(choose,bp);choose.setOnClickListener(v->chooseZip());
        status=new TextView(this);status.setText("No game files imported yet.");
        status.setTextColor(0xFF8FAFC7);status.setTextSize(13);status.setPadding(0,dp(16),0,0);card.addView(status);
        setContentView(root);
    }

    /** Original in-app space illustration, drawn locally so it works offline. */
    private final class SpaceArt extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random random=new Random(42);
        private final float[] stars=new float[180];
        SpaceArt(android.content.Context c){super(c);for(int i=0;i<stars.length;i++)stars[i]=random.nextFloat();}
        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);float w=getWidth(),h=getHeight();
            p.setShader(new android.graphics.LinearGradient(0,0,w,h,0xFF102C4A,0xFF030A14,android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(0,0,w,h,dp(24),dp(24),p);p.setShader(null);
            for(int i=0;i<stars.length;i+=2){p.setColor(i%8==0?0xFF9DDFFF:0xFF587D9B);float x=stars[i]*w,y=stars[i+1]*h;c.drawCircle(x,y,dp(i%8==0?1.7f:1f),p);}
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
        }
    }

    private void chooseZip(){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");startActivityForResult(intent,PICK_ZIP);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(requestCode!=PICK_ZIP||resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        status.setText("Importing game files… Please keep EV Nova open.");Uri uri=data.getData();
        new Thread(()->{try{extractZip(uri);runOnUiThread(()->{if(hasGameFiles())launchGame();else status.setText("EV Nova.exe was not found. Choose the ZIP containing the EV Nova folder.");});}
            catch(Exception e){runOnUiThread(()->status.setText("Import failed: "+e.getMessage()));}},"EVNova-Game-Import").start();
    }
    private void extractZip(Uri uri)throws Exception{
        File base=getExternalFilesDir(null);if(base==null)throw new Exception("Android storage is unavailable.");
        File root=base.getCanonicalFile();byte[] buffer=new byte[65536];int entries=0;
        InputStream raw=getContentResolver().openInputStream(uri);if(raw==null)throw new Exception("Cannot open selected ZIP.");
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
            ZipEntry entry;while((entry=zip.getNextEntry())!=null){
                String name=entry.getName().replace('\\','/');
                if(name.startsWith("/")||name.equals("..")||name.contains("../"))throw new Exception("Unsafe path in ZIP.");
                File out=new File(root,name).getCanonicalFile();if(!out.toPath().startsWith(root.toPath()))throw new Exception("Unsafe path in ZIP.");
                if(entry.isDirectory()){if(!out.exists()&&!out.mkdirs())throw new Exception("Cannot create game folder.");}
                else{File parent=out.getParentFile();if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create game folder.");
                    try(BufferedOutputStream file=new BufferedOutputStream(new FileOutputStream(out))){int n;while((n=zip.read(buffer))!=-1)file.write(buffer,0,n);}}
                entries++;zip.closeEntry();
            }
        }
        if(entries==0)throw new Exception("The ZIP appears to be empty.");
    }
    private void launchGame(){startActivity(new Intent(this,EVNovaActivity.class));finish();}
}
