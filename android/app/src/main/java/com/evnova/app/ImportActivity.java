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
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);root.setGravity(Gravity.CENTER);
        root.setPadding(dp(24),dp(16),dp(24),dp(16));root.setBackgroundColor(0xFF071321);

        SpaceArt art=new SpaceArt(this);
        LinearLayout.LayoutParams artParams=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,0.9f);
        artParams.setMargins(0,0,dp(18),0);root.addView(art,artParams);

        LinearLayout card=new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(12),dp(8),dp(12),dp(8));card.setBackground(panelBackground(0xFF10243A));
        ScrollView menuScroll=new ScrollView(this);menuScroll.setFillViewport(true);
        menuScroll.setVerticalScrollBarEnabled(true);
        LinearLayout menuContent=new LinearLayout(this);menuContent.setOrientation(LinearLayout.VERTICAL);
        menuContent.setPadding(dp(10),dp(8),dp(10),dp(12));menuScroll.addView(menuContent);
        card.addView(menuScroll,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,0,1f));
        LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1.1f);
        root.addView(card,cardParams);

        TextView eyebrow=new TextView(this);eyebrow.setText("ESCAPE VELOCITY  •  NOVA");
        eyebrow.setTextColor(0xFF65C8F2);eyebrow.setTextSize(11);eyebrow.setLetterSpacing(0.12f);menuContent.addView(eyebrow);
        TextView heading=new TextView(this);heading.setText("Choose your game");
        heading.setTextColor(Color.WHITE);heading.setTextSize(27);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        heading.setPadding(0,dp(3),0,dp(8));menuContent.addView(heading);

        addMode(menuContent,"EV Nova","Original Community Edition game",NOVA,hasGameFiles(),PICK_NOVA);
        addMode(menuContent,"EV Classic","Original Escape Velocity",CLASSIC,hasEdition(CLASSIC),PICK_CLASSIC);
        addMode(menuContent,"EV Override","The second EV game",OVERRIDE,hasEdition(OVERRIDE),PICK_OVERRIDE);

        TextView savesHeading=new TextView(this);savesHeading.setText("PILOT SAVE BACKUP");
        savesHeading.setTextColor(0xFF65C8F2);savesHeading.setTextSize(12);
        savesHeading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);savesHeading.setPadding(0,dp(12),0,dp(3));
        menuContent.addView(savesHeading);
        LinearLayout saveRow=new LinearLayout(this);saveRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams saveRowParams=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(42));
        menuContent.addView(saveRow,saveRowParams);
        Button exportPilots=new Button(this);exportPilots.setText("EXPORT PILOTS");exportPilots.setAllCaps(false);
        exportPilots.setTextSize(11);exportPilots.setTextColor(Color.WHITE);exportPilots.setBackground(panelBackground(0xFF176A9A));
        saveRow.addView(exportPilots,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1));
        exportPilots.setOnClickListener(v->choosePilotEdition(true));
        Button importPilots=new Button(this);importPilots.setText("IMPORT PILOTS");importPilots.setAllCaps(false);
        importPilots.setTextSize(11);importPilots.setTextColor(Color.WHITE);importPilots.setBackground(panelBackground(0xFF176A9A));
        LinearLayout.LayoutParams importParams=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1);
        importParams.leftMargin=dp(6);saveRow.addView(importPilots,importParams);
        importPilots.setOnClickListener(v->choosePilotEdition(false));

        Button rev=new Button(this);rev.setText(hasRev()?"rEV 1.1 installed":"Install rEV 1.1 for EV Classic");
        rev.setAllCaps(false);rev.setTextSize(13);rev.setTextColor(Color.WHITE);
        rev.setEnabled(hasEdition(CLASSIC)&&!hasRev());rev.setBackground(panelBackground(rev.isEnabled()?0xFF176A9A:0xFF34485A));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(42));
        rp.topMargin=dp(5);menuContent.addView(rev,rp);rev.setOnClickListener(v->chooseZip(PICK_REV));

        Button xdata=new Button(this);xdata.setText(hasRevXData()?"rEV xData installed":"Install optional rEV xData");
        xdata.setAllCaps(false);xdata.setTextSize(11);xdata.setTextColor(Color.WHITE);
        xdata.setEnabled(hasRev()&&!hasRevXData());xdata.setBackground(panelBackground(xdata.isEnabled()?0xFF176A9A:0xFF34485A));
        LinearLayout.LayoutParams xp=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(34));
        xp.topMargin=dp(3);menuContent.addView(xdata,xp);xdata.setOnClickListener(v->chooseZip(PICK_REV_XDATA));

        Button xl=new Button(this);xl.setText(hasRevXL()?"rEV XL Ships installed":"Install optional rEV XL Ships (requires xData)");
        xl.setAllCaps(false);xl.setTextSize(11);xl.setTextColor(Color.WHITE);
        xl.setEnabled(hasRevXData()&&!hasRevXL());xl.setBackground(panelBackground(xl.isEnabled()?0xFF176A9A:0xFF34485A));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(34));
        lp.topMargin=dp(3);menuContent.addView(xl,lp);xl.setOnClickListener(v->chooseZip(PICK_REV_XL));

        TextView status=new TextView(this);status.setText(statusMessage);
        status.setTextColor(0xFFB9CADD);status.setTextSize(11);status.setPadding(0,dp(8),0,0);
        menuContent.addView(status);
        setContentView(root);
    }

    private void addMode(LinearLayout card,String title,String subtitle,String edition,boolean ready,int requestCode){
        TextView label=new TextView(this);label.setText(title+(ready?"  •  READY":""));
        label.setTextColor(ready?0xFF8DE0B4:Color.WHITE);label.setTextSize(15);
        label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);label.setPadding(0,dp(5),0,0);card.addView(label);
        TextView desc=new TextView(this);desc.setText(subtitle);
        desc.setTextColor(0xFF9EB6C9);desc.setTextSize(10);card.addView(desc);
        LinearLayout row=new LinearLayout(this);row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(38));
        rowParams.topMargin=dp(3);card.addView(row,rowParams);
        Button launch=new Button(this);launch.setText("PLAY");launch.setAllCaps(false);launch.setTextSize(12);
        launch.setTextColor(Color.WHITE);launch.setEnabled(ready);
        launch.setBackground(panelBackground(ready?0xFF176A9A:0xFF34485A));
        row.addView(launch,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,0.8f));
        launch.setOnClickListener(v->launchGame(edition));
        Button add=new Button(this);add.setText(ready?"REPLACE ZIP":"IMPORT ZIP");add.setAllCaps(false);add.setTextSize(11);
        add.setTextColor(Color.WHITE);add.setBackground(panelBackground(0xFF263F57));
        LinearLayout.LayoutParams addParams=new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1.2f);
        addParams.leftMargin=dp(6);row.addView(add,addParams);add.setOnClickListener(v->chooseZip(requestCode));
    }

    /** Offline space illustration used on the launcher. */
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

            // Developer credit and repository address beneath the launcher tagline.
            p.setColor(0xFFE8F4FF);p.setTextSize(dp(9));p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("Developed by Beano299",w*.5f,h*.955f,p);
            p.setColor(0xFF65C8F2);p.setTextSize(dp(8));p.setTypeface(Typeface.DEFAULT);
            c.drawText("github.com/Beano299/EVN-Native",w*.5f,h*.985f,p);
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
