package com.evnova.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.*;
import java.util.Random;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.zip.*;

public final class ImportActivity extends Activity {
    private static final boolean PLUGIN_ART_NATIVE_AVAILABLE;
    static {
        boolean available;
        try { System.loadLibrary("evn_plugin_art"); available=true; }
        catch (UnsatisfiedLinkError error) { available=false; }
        PLUGIN_ART_NATIVE_AVAILABLE=available;
    }
    private native boolean decodePluginPictNative(String rezPath,String outputPath);
    private static final int PICK_NOVA=4107, PICK_CLASSIC=4108, PICK_OVERRIDE=4109, PICK_REV=4110, PICK_REV_XDATA=4111, PICK_REV_XL=4112, PICK_PILOT_IMPORT=4113, PICK_PILOT_EXPORT=4114, PICK_MAP=4115, PICK_OVERRIDE_MAP=4116, PICK_CLASSIC_MAP=4117, PICK_TRADERS_MAP=4118, PICK_PLUGIN=4119;
    private static final String NOVA="EV Nova";
    private static final String CLASSIC="EV Classic for Nova";
    private static final String OVERRIDE="EV Override for Nova";
    private String statusMessage="Import your legally obtained game ZIPs to get started.";
    private String pilotEdition=NOVA;
    private String selectedEdition=NOVA;
    private boolean reopenMapMenuOnReturn=false;
    private boolean introFinished=false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // Android may recreate this activity while the document picker is open;
        // the result must still go to the game the player chose.
        if(state!=null)pilotEdition=state.getString("pilotEdition",NOVA);
        installBundledMaps();
        // Earlier importer builds extracted the ZIP's named top-level folder
        // inside another folder with the same name. Merge those files into the
        // edition root expected by the native edition manager.
        try {
            normalizeEditionFolder(CLASSIC);
            normalizeEditionFolder(OVERRIDE);
        } catch (Exception e) {
            statusMessage = "Edition folder repair needs attention: " + e.getMessage();
        }
        showIntroScreen();
    }

    private void showIntroScreen(){
        introFinished=false;
        IntroSplashView intro=new IntroSplashView(this);
        setContentView(intro);
        intro.postDelayed(this::finishIntroScreen,2800);
    }

    private void finishIntroScreen(){
        if(introFinished || isFinishing())return;
        introFinished=true;
        showScreen();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("pilotEdition",pilotEdition);
    }

    private void normalizeEditionFolder(String edition) throws Exception {
        File root = editionFolder(edition);
        File nested = new File(root, edition);
        if (!nested.isDirectory()) return;
        mergeEditionContents(nested, root);
        deleteTree(nested);
    }

    private void mergeEditionContents(File source, File destination) throws Exception {
        File[] entries = source.listFiles();
        if (entries == null) throw new Exception("Cannot read " + source.getName());
        if (!destination.exists() && !destination.mkdirs())
            throw new Exception("Cannot create " + destination.getName());
        for (File entry : entries) {
            File target = new File(destination, entry.getName());
            if (entry.isDirectory()) {
                mergeEditionContents(entry, target);
            } else if (!target.exists()) {
                copyFile(entry, target);
            }
            // Keep any already-installed top-level file when names conflict.
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if(reopenMapMenuOnReturn) {
            reopenMapMenuOnReturn=false;
            showMapMenu();
        }
    }



    /** Copy read-only map assets into private app storage on first launch/update. */
    private void installBundledMaps(){
        final String[] maps={
            "EV Nova Map.pdf",
            "EV Map.pdf",
            "EV map overdrive.png",
            "EVN_Galactic_Trader's_Map.webp.png"
        };
        File folder=new File(userFolder(),"Maps");
        if(!folder.exists()&&!folder.mkdirs())return;
        for(String name:maps){
            File target=new File(folder,name);
            if(target.isFile()&&target.length()>0)continue;
            try(InputStream in=new BufferedInputStream(getAssets().open("maps/"+name));
                OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){
                byte[] buffer=new byte[32768];int n;
                while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
            }catch(Exception ignored){
                // Assets not bundled in this development build yet; manual import remains available.
            }
        }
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
    private File revConfigFile(){return new File(editionFolder(CLASSIC),"edition.json");}
    private boolean isRevEnabled(){
        File config=revConfigFile();
        if(!config.isFile())return false;
        try(InputStream in=new FileInputStream(config);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);
            org.json.JSONArray plugins=new org.json.JSONObject(bytes.toString("UTF-8")).optJSONArray("plugins");
            if(plugins==null)return false;
            for(int i=0;i<plugins.length();i++)if("rEV 1.1".equals(plugins.optString(i)))return true;
        }catch(Exception ignored){}
        return false;
    }
    private void setRevEnabled(boolean enabled)throws Exception{
        File config=revConfigFile();
        java.util.LinkedHashSet<String> selected=new java.util.LinkedHashSet<>();
        if(config.isFile()){
            try(InputStream in=new FileInputStream(config);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int n;while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);
                org.json.JSONArray existing=new org.json.JSONObject(bytes.toString("UTF-8")).optJSONArray("plugins");
                if(existing!=null)for(int i=0;i<existing.length();i++){
                    String value=existing.optString(i,null);
                    if(value!=null&&!"rEV 1.1".equals(value))selected.add(value);
                }
            }
        }else{
            selected.add("EV AI Rocket Hack.rez");
            selected.add("EV Manual Flares.rez");
        }
        if(enabled)selected.add("rEV 1.1");
        org.json.JSONArray plugins=new org.json.JSONArray();
        for(String name:selected)plugins.put(name);
        org.json.JSONObject json=new org.json.JSONObject();json.put("plugins",plugins);
        File parent=config.getParentFile();
        if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create EV Classic settings folder.");
        try(Writer out=new OutputStreamWriter(new FileOutputStream(config),java.nio.charset.StandardCharsets.UTF_8)){
            out.write(json.toString(2));out.write("\n");
        }
    }
    private void toggleRevPlugin(){
        if(!hasRev()){statusMessage="Install rEV 1.1 before enabling it.";showScreen();return;}
        try{
            boolean enable=!isRevEnabled();
            setRevEnabled(enable);
            statusMessage=enable
                ?"rEV 1.1 enabled. The rEV cover and game edition are now active."
                :"rEV 1.1 disabled. Its files remain installed; standard EV Classic will load.";
        }catch(Exception e){statusMessage="Could not change rEV setting: "+e.getMessage();}
        showScreen();
    }
    private boolean hasRevXData(){return new File(editionFolder(CLASSIC),"Plugins/rEV 1.1/rEV xData.rez").isFile();}
    private boolean hasRevXL(){File p=new File(editionFolder(CLASSIC),"Plugins/rEV 1.1");return new File(p,"rEV XL Ships 1.rez").isFile()&&new File(p,"rEV XL Ships 2.rez").isFile();}

    private GradientDrawable panelBackground(int color) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(10));d.setStroke(dp(2),0xFF20C9F5);return d;
    }
    private int dp(float v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}

    private Bitmap loadLauncherBitmap(String name){
        try(InputStream in=getAssets().open("launcher/"+name)){
            return BitmapFactory.decodeStream(in);
        }catch(Exception e){return null;}
    }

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
        title.setGravity(Gravity.CENTER_VERTICAL|Gravity.LEFT);
        title.setTranslationY(dp(7));
        header.addView(title,new LinearLayout.LayoutParams(0,dp(40),1));
        TextView online=new TextView(this);
        online.setText("●  SYSTEM ONLINE");
        online.setTextColor(0xFF61E88A);
        online.setTextSize(11);
        online.setTypeface(Typeface.DEFAULT_BOLD);
        online.setGravity(Gravity.CENTER_VERTICAL|Gravity.RIGHT);
        online.setTranslationY(dp(3));
        header.addView(online);
        root.addView(header,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(28)));
        root.addView(new NeonRule(this),new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(3)));

        LinearLayout titleBlock=new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.setGravity(Gravity.CENTER);
        TextView mainTitle=new TextView(this);
        mainTitle.setText("ESCAPE VELOCITY");
        mainTitle.setTextColor(0xFFEAF8FF);
        mainTitle.setTextSize(40);
        mainTitle.setLetterSpacing(0.055f);
        mainTitle.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD_ITALIC));
        mainTitle.setShadowLayer(dp(10),0,0,0xFF42CFFF);
        mainTitle.setGravity(Gravity.CENTER);
        titleBlock.addView(mainTitle);
        LinearLayout subtitleRow=new LinearLayout(this);
        subtitleRow.setOrientation(LinearLayout.HORIZONTAL);
        subtitleRow.setGravity(Gravity.CENTER);
        View subtitleLeftRule=new NeonRule(this);
        LinearLayout.LayoutParams subtitleRuleParams=new LinearLayout.LayoutParams(dp(34),dp(2));
        subtitleRuleParams.leftMargin=dp(10);
        subtitleRuleParams.rightMargin=dp(10);
        subtitleRow.addView(subtitleLeftRule,subtitleRuleParams);
        TextView subTitle=new TextView(this);
        subTitle.setText("GALACTIC COMMAND SYSTEM");
        subTitle.setTextColor(0xFF75DDFB);
        subTitle.setTextSize(14);
        subTitle.setLetterSpacing(0.18f);
        subTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        subTitle.setGravity(Gravity.CENTER);
        subtitleRow.addView(subTitle,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,LinearLayout.LayoutParams.WRAP_CONTENT));
        View subtitleRightRule=new NeonRule(this);
        LinearLayout.LayoutParams subtitleRightParams=new LinearLayout.LayoutParams(dp(34),dp(2));
        subtitleRightParams.leftMargin=dp(10);
        subtitleRightParams.rightMargin=dp(10);
        subtitleRow.addView(subtitleRightRule,subtitleRightParams);
        titleBlock.addView(subtitleRow);
        root.addView(titleBlock,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(82)));

        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams contentParams=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f);
        contentParams.topMargin=dp(7);
        contentParams.bottomMargin=dp(7);
        root.addView(content,contentParams);
        // Cyan command-deck rail beneath the three framed panels.
        // It mirrors the upper rail above the Escape Velocity heading.

        ImageView art=new ImageView(this);
        art.setImageBitmap(loadLauncherBitmap("left_space_scene.webp"));
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setPadding(dp(3),dp(3),dp(3),dp(3));
        art.setBackground(panelBackground(0xFF06182B));
        art.setForeground(panelBackground(Color.TRANSPARENT));
        art.setClipToOutline(true);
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
        universeTitle.setTextSize(17);
        universeTitle.setTypeface(Typeface.DEFAULT_BOLD);
        universeTitle.setGravity(Gravity.CENTER);
        universePanel.addView(universeTitle,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(35)));
        LinearLayout modesRow=new LinearLayout(this);
        modesRow.setOrientation(LinearLayout.HORIZONTAL);
        modesRow.setGravity(Gravity.CENTER);
        universePanel.addView(modesRow,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f));
        addMode(modesRow,"NOVA","Community edition · Updated display",NOVA,hasGameFiles(),PICK_NOVA);
        addMode(modesRow,"CLASSIC","Original EV · Faithful Nova-engine port",CLASSIC,hasEdition(CLASSIC),PICK_CLASSIC);
        addMode(modesRow,"OVERRIDE","Second EV game · Faithful Nova-engine port",OVERRIDE,hasEdition(OVERRIDE),PICK_OVERRIDE);
        TextView universeHint=new TextView(this);
        universeHint.setText("Tap a universe artwork panel to launch. Manage game files in Android Settings / Import.");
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
        commandTitle.setTextColor(0xFFEAF8FF);
        commandTitle.setTextColor(Color.WHITE);
        commandTitle.setTextSize(17);
        commandTitle.setTypeface(Typeface.DEFAULT_BOLD);
        commandPanel.addView(commandTitle,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(38)));

        addCommand(commandPanel,"▶   Continue / Launch Game",0xFF126A98,()->{
            // Continue honours the last selected universe; an installed Nova must
            // never override a selected Classic or Override edition.
            if(NOVA.equals(selectedEdition) && hasGameFiles()) launchGame(NOVA);
            else if(CLASSIC.equals(selectedEdition) && hasEdition(CLASSIC)) launchGame(CLASSIC);
            else if(OVERRIDE.equals(selectedEdition) && hasEdition(OVERRIDE)) launchGame(OVERRIDE);
            else if(hasEdition(CLASSIC)) { selectedEdition=CLASSIC; launchGame(CLASSIC); }
            else if(hasEdition(OVERRIDE)) { selectedEdition=OVERRIDE; launchGame(OVERRIDE); }
            else if(hasGameFiles()) { selectedEdition=NOVA; launchGame(NOVA); }
            else chooseZip(PICK_NOVA);
        });
        addCommand(commandPanel,"⚙   Android Settings / Import",0xFF174D72,()->{
            showStyledMenu("ANDROID SETTINGS / IMPORT",
                new String[]{
                    gameMenuLabel("NOVA",hasGameFiles()),
                    gameMenuLabel("CLASSIC",hasEdition(CLASSIC)),
                    gameMenuLabel("OVERRIDE",hasEdition(OVERRIDE)),
                    (hasRev()?"✓  ":"＋  ")+"EV Classic Revisited (rEV 1.1)"+(hasRev()?"   INSTALLED":"   IMPORT ZIP"),
                    (hasRev()?(isRevEnabled()?"☑  ":"☐  ")+"Use rEV 1.1"+(isRevEnabled()?"   ON":"   OFF"):"Use rEV 1.1   INSTALL FIRST"),
                    (hasRevXData()?"✓  ":"＋  ")+"rEV xData (optional)"+(hasRevXData()?"   INSTALLED":"   IMPORT ZIP"),
                    (hasRevXL()?"✓  ":"＋  ")+"rEV XL Ships (optional)"+(hasRevXL()?"   INSTALLED":"   IMPORT ZIP"),
                    "Import Pilots","Export Pilots","Open Android Settings","Copy Runtime Diagnostics / Menu Trace","Back"},
                new Runnable[]{
                    ()->chooseZip(PICK_NOVA),()->chooseZip(PICK_CLASSIC),()->chooseZip(PICK_OVERRIDE),
                    ()->chooseZip(PICK_REV),()->toggleRevPlugin(),()->chooseZip(PICK_REV_XDATA),()->chooseZip(PICK_REV_XL),
                    ()->choosePilotEdition(false),()->choosePilotEdition(true),
                    ()->{try{startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS));}
                        catch(Exception e){statusMessage="Android Settings could not be opened: "+e.getMessage();showScreen();}},
                    ()->copyRuntimeDiagnostics(),
                    ()->{}});
        });
        addCommand(commandPanel,"🧩   Plug-in Manager",0xFF126A98,()->showPluginHome());
        addCommand(commandPanel,"🎮   Controller Configuration",0xFF174D72,()->{
            showStyledMenu("CONTROLLER CONFIGURATION",
                new String[]{"Gamepad Settings","Controller Diagnostics","Back"},
                new Runnable[]{
                    ()->EVNovaGamepad.showLauncherSettings(this),
                    ()->EVNovaActivity.showControllerDiagnostics(this),
                    ()->{}
                });
        });
        addCommand(commandPanel,"✦   EV Maps Library",0xFF126A98,()->showMapMenu());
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
        root.addView(new NeonRule(this),new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(3)));
        root.addView(footer,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(23)));

        // Small white developer credit at the bottom of the space-themed launcher.
        // Keep the link visually quiet so it does not compete with the game choices.
        TextView developerLink=new TextView(this);
        developerLink.setText("Developed by Beano299  ·  GitHub");
        developerLink.setTextColor(Color.WHITE);
        developerLink.setTextSize(10);
        developerLink.setGravity(Gravity.CENTER);
        developerLink.setClickable(true);
        developerLink.setFocusable(true);
        developerLink.setOnClickListener(v->{
            try{
                startActivity(new Intent(Intent.ACTION_VIEW,
                    Uri.parse("https://github.com/Beano299/EVN-Native")));
            }catch(Exception ignored){}
        });
        root.addView(developerLink,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(22)));
        setContentView(root);
    }

    private File mapFile(String map){
        String filename;
        switch(map){
            case "classic": filename="EV Map.pdf"; break;
            case "override": filename="EV map overdrive.png"; break;
            case "traders": filename="EVN_Galactic_Trader's_Map.webp.png"; break;
            default: filename="EV Nova Map.pdf"; break;
        }
        return new File(new File(userFolder(),"Maps"),filename);
    }
    private boolean hasMap(String map){File f=mapFile(map);return f.isFile()&&f.length()>0;}
    private void showMapMenu(){
        showStyledMenu("EV MAP LIBRARY",
            new String[]{
                (hasMap("nova")?"✓  ":"✦  ")+"EV Nova Galaxy Map"+(hasMap("nova")?"   OPEN":"   IMPORT PDF"),
                (hasMap("classic")?"✓  ":"✦  ")+"Original EV / Classic Map"+(hasMap("classic")?"   OPEN":"   IMPORT PDF"),
                (hasMap("override")?"✓  ":"✦  ")+"EV Override Galaxy Map"+(hasMap("override")?"   OPEN":"   IMPORT IMAGE"),
                (hasMap("traders")?"✓  ":"✦  ")+"Galactic Trader's Map"+(hasMap("traders")?"   OPEN":"   IMPORT IMAGE"),
                "Back"},
            new Runnable[]{
                ()->openOrImportMap("nova"),()->openOrImportMap("classic"),
                ()->openOrImportMap("override"),()->openOrImportMap("traders"),()->{}});
    }
    private int mapRequestCode(String map){
        if("classic".equals(map))return PICK_CLASSIC_MAP;
        if("override".equals(map))return PICK_OVERRIDE_MAP;
        if("traders".equals(map))return PICK_TRADERS_MAP;
        return PICK_MAP;
    }
    private String mapForRequest(int requestCode){
        if(requestCode==PICK_CLASSIC_MAP)return "classic";
        if(requestCode==PICK_OVERRIDE_MAP)return "override";
        if(requestCode==PICK_TRADERS_MAP)return "traders";
        return "nova";
    }
    private void openOrImportMap(String map){
        if(hasMap(map)){
            reopenMapMenuOnReturn=true;
            startActivity(new Intent(this,MapActivity.class).putExtra("map.path",mapFile(map).getAbsolutePath()));
            return;
        }
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(("nova".equals(map)||"classic".equals(map))?"application/pdf":"image/*");
        startActivityForResult(intent,mapRequestCode(map));
    }

    private String gameMenuLabel(String title,boolean installed){return (installed?"✓  ":"＋  ")+title+" Game Files"+(installed?"   INSTALLED":"   NOT INSTALLED");}

    /** Dedicated plug-in hub, kept separate from general Android import/settings. */
    private void showPluginHome(){
        showStyledMenu("PLUG-IN MANAGER",
            new String[]{"Import Plug-in ZIP","Installed Plug-ins","Plug-in Guide","Resources & Community Links","Back"},
            new Runnable[]{()->chooseZip(PICK_PLUGIN),()->showPluginEditionMenu(),()->showPluginGuide(),()->showPluginResources(),()->showScreen()});
    }

    private void showPluginEditionMenu(){
        showStyledMenu("INSTALLED PLUG-INS — CHOOSE GAME",
            new String[]{"EV Nova","EV Classic (including rEV)","EV Override","Back"},
            new Runnable[]{()->showPluginManager(NOVA),()->showPluginManager(CLASSIC),()->showPluginManager(OVERRIDE),()->showPluginHome()});
    }

    private void showPluginGuide(){
        showStyledMenu("PLUG-IN GUIDE",
            new String[]{
                "1. Import a plug-in ZIP",
                "2. Automatic ZIP inspection",
                "3. Choose the compatible game",
                "4. Review and install safely",
                "5. Manage installed plug-ins",
                "6. Restart and check requirements",
                "7. EV Classic, rEV and scenario packages",
                "Back to Plug-in Manager"},
            new Runnable[]{
                ()->showPluginGuideStep(1),
                ()->showPluginGuideStep(2),
                ()->showPluginGuideStep(3),
                ()->showPluginGuideStep(4),
                ()->showPluginGuideStep(5),
                ()->showPluginGuideStep(6),
                ()->showPluginGuideStep(7),
                ()->showPluginHome()});
    }

    private void showPluginGuideStep(int step){
        String heading;
        String detail;
        switch(step){
            case 1:
                heading="1. IMPORT A PLUG-IN ZIP";
                detail="Choose Import Plug-in ZIP and select the archive from your device. The manager will inspect it before anything is installed.";
                break;
            case 2:
                heading="2. AUTOMATIC ZIP INSPECTION";
                detail="The manager checks the archive contents for game-edition clues and .rez resource files. Inspection does not install or modify anything.";
                break;
            case 3:
                heading="3. CHOOSE THE COMPATIBLE GAME";
                detail="If the archive does not clearly identify its edition, choose EV Nova, EV Classic (including optional rEV), or EV Override yourself. Do not guess if the archive documentation specifies a different target.";
                break;
            case 4:
                heading="4. REVIEW AND INSTALL SAFELY";
                detail="Review the detected game, confidence and archive contents. Confirm only when the target is correct. Files are placed in that game's own Plug-ins folder. Existing files are not overwritten.";
                break;
            case 5:
                heading="5. MANAGE INSTALLED PLUG-INS";
                detail="Open Installed Plug-ins, select the game edition, then choose a plug-in. You can enable or disable it and move enabled plug-ins earlier or later in load order.";
                break;
            case 6:
                heading="6. RESTART AND CHECK REQUIREMENTS";
                detail="Restart the game after changing plug-ins. Read the archive's documentation for dependencies, conflicts, installation notes and pilot restrictions. Edition detection is a guide, not a compatibility guarantee.";
                break;
            default:
                heading="7. EV CLASSIC, rEV AND SCENARIO PACKAGES";
                detail="rEV is an optional plug-in for EV Classic for Nova, not a separate game edition. Complete .nplay scenario packages are imported as game editions, not installed as ordinary plug-ins.";
                break;
        }
        showStyledMenu(heading,
            new String[]{detail,"Back to Plug-in Guide","Plug-in Manager home"},
            new Runnable[]{null,()->showPluginGuide(),()->showPluginHome()});
    }

    private void showPluginResources(){
        showStyledMenu("PLUG-IN RESOURCES",
            new String[]{"Escape Velocity Project — Our website","Escape Velocity Community & Downloads","Guy's EV Stuff — ports and plug-ins","Ambrosia Garden — community resources","EV Classic converted plug-ins discussion","EV Override converted plug-ins discussion","Cythera Guides — EV Nova archive","Back"},
            new Runnable[]{
                ()->openPluginResource("https://beano299.github.io/escape-velocity-project/"),
                ()->openPluginResource("https://escape-velocity.games/"),
                ()->openPluginResource("https://andrews05.github.io/evstuff/"),
                ()->openPluginResource("https://community.ambrosia.garden/d/5-resources"),
                ()->openPluginResource("https://community.ambrosia.garden/d/25-i-ported-all-the-ev-classic-plug-ins"),
                ()->openPluginResource("https://community.ambrosia.garden/d/27-the-evo-plugin-library-has-been-ported-to-the-nova-engine"),
                ()->openPluginResource("https://www.cytheraguides.com/archives/ambrosia_addons/evn/"),
                ()->showPluginHome()});
    }

    private void openPluginResource(String address){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(address)));}
        catch(Exception e){new AlertDialog.Builder(this).setTitle("Could not open link")
            .setMessage("No browser is available to open this resource.\n\n"+address)
            .setPositiveButton("OK",(d,w)->showPluginResources()).show();}
    }

    private java.util.ArrayList<String> readPluginOrder(String edition){
        java.util.ArrayList<String> order=new java.util.ArrayList<>();
        File config=new File(editionFolder(edition),"edition.json");
        if(config.isFile())try(InputStream in=new FileInputStream(config);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)bytes.write(b,0,n);
            org.json.JSONObject json=new org.json.JSONObject(bytes.toString("UTF-8"));
            org.json.JSONArray array=json.optJSONArray("plugins");
            if(array!=null)for(int i=0;i<array.length();i++){
                String name=array.optString(i,"");
                if(!name.isEmpty()&&!order.contains(name))order.add(name);
            }
        }catch(Exception ignored){}
        return order;
    }

    private byte[] readAllBytes(File file)throws Exception{
        try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);
            return out.toByteArray();
        }
    }

    private void writePluginOrder(String edition,java.util.List<String> order)throws Exception{
        File config=new File(editionFolder(edition),"edition.json");
        File parent=config.getParentFile();
        if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create the edition settings folder.");
        org.json.JSONArray array=new org.json.JSONArray();
        for(String name:order)array.put(name);
        org.json.JSONObject json=config.isFile()
            ?new org.json.JSONObject(new String(readAllBytes(config),"UTF-8"))
            :new org.json.JSONObject();
        json.put("plugins",array);
        File temp=new File(parent,"edition.json.tmp");
        try(FileOutputStream stream=new FileOutputStream(temp);
            Writer out=new OutputStreamWriter(stream,java.nio.charset.StandardCharsets.UTF_8)){
            out.write(json.toString(2));out.write("\n");out.flush();stream.getFD().sync();
        }
        try{
            java.nio.file.Files.move(temp.toPath(),config.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }catch(java.nio.file.AtomicMoveNotSupportedException unsupported){
            File backup=new File(parent,"edition.json.bak");
            if(backup.exists()&&!backup.delete()){temp.delete();throw new Exception("Cannot prepare the edition settings backup.");}
            boolean hadConfig=config.isFile();
            if(hadConfig&&!config.renameTo(backup)){temp.delete();throw new Exception("Cannot protect the existing edition settings file.");}
            if(!temp.renameTo(config)){
                if(hadConfig&&!backup.renameTo(config))throw new Exception("Could not save plug-in settings or restore the previous settings file.");
                temp.delete();throw new Exception("Cannot save the plug-in settings file.");
            }
            if(hadConfig)backup.delete();
        }catch(Exception failure){
            temp.delete();
            throw failure;
        }
    }

    private java.util.ArrayList<String> installedPluginNames(String edition){
        java.util.ArrayList<String> names=new java.util.ArrayList<>();
        File folder=new File(editionFolder(edition),"Plugins");
        File[] files=folder.listFiles();
        if(files!=null)for(File f:files){
            if(f.isDirectory()||f.isFile()&&f.getName().toLowerCase(Locale.ROOT).endsWith(".rez"))names.add(f.getName());
        }
        java.util.Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    private java.util.ArrayList<String> missingEnabledPlugins(String edition,java.util.List<String> installed){
        java.util.ArrayList<String> missing=new java.util.ArrayList<>();
        for(String name:readPluginOrder(edition))if(!installed.contains(name))missing.add(name);
        return missing;
    }

    private void confirmRemoveMissingPluginEntries(String edition,java.util.List<String> expectedMissing){
        if(expectedMissing==null||expectedMissing.isEmpty()){showPluginManager(edition);return;}
        StringBuilder message=new StringBuilder("These entries are enabled in saved settings but their plug-in files are missing. This only cleans the saved list; it does not delete files.\n\n");
        for(String name:expectedMissing)message.append("• ").append(name).append('\n');
        message.append("\nRemove these missing entries?");
        showPluginPrompt("CLEAN MISSING PLUG-IN ENTRIES",message.toString(),"CANCEL","REMOVE ENTRIES",
            ()->showPluginManager(edition),()->{
                try{
                    java.util.ArrayList<String> installedNow=installedPluginNames(edition);
                    java.util.ArrayList<String> current=readPluginOrder(edition);
                    java.util.ArrayList<String> missingNow=missingEnabledPlugins(edition,installedNow);
                    if(!missingNow.equals(expectedMissing)){
                        showPluginPrompt("PLUG-IN LIST CHANGED","The saved list or installed files changed while this confirmation was open. Nothing was removed. Review the manager again.",null,"OK",()->showPluginManager(edition),()->showPluginManager(edition));
                        return;
                    }
                    current.removeAll(expectedMissing);
                    writePluginOrder(edition,current);
                    showPluginManager(edition);
                }catch(Exception e){pluginManagerError(edition,e);}
            });
    }

    private void showPluginManager(String edition){
        java.util.ArrayList<String> installed=installedPluginNames(edition);
        java.util.ArrayList<String> enabled=readPluginOrder(edition);
        java.util.ArrayList<String> missing=missingEnabledPlugins(edition,installed);
        int installedEnabled=enabled.size()-missing.size();
        java.util.ArrayList<String> displayOrder=new java.util.ArrayList<>();

        // Show enabled plug-ins in their actual saved load order first. The old
        // alphabetical list hid the order users were changing with Move earlier/later.
        for(String name:enabled)if(installed.contains(name)&&!displayOrder.contains(name))displayOrder.add(name);
        java.util.ArrayList<String> disabled=new java.util.ArrayList<>();
        for(String name:installed)if(!enabled.contains(name))disabled.add(name);
        java.util.Collections.sort(disabled,String.CASE_INSENSITIVE_ORDER);
        displayOrder.addAll(disabled);

        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions=new java.util.ArrayList<>();
        labels.add("MANAGE LOAD ORDER — "+installedEnabled+" ENABLED");
        actions.add(()->showPluginLoadOrder(edition));
        int position=0;
        for(String name:displayOrder){
            boolean on=enabled.contains(name);
            if(on)position++;
            final String selected=name;
            labels.add(on?(position+".  "+name+"   ENABLED"):"—  "+name+"   DISABLED");
            actions.add(()->showPluginActions(edition,selected));
        }
        if(!missing.isEmpty()){
            labels.add("MISSING FROM STORAGE — "+missing.size()+" SAVED ENTRY/ENTRIES");actions.add(null);
            for(String name:missing){labels.add("⚠  "+name+"   FILES MISSING");actions.add(null);}
            labels.add("Clean missing plug-in entries");actions.add(()->confirmRemoveMissingPluginEntries(edition,missing));
        }
        if(installed.isEmpty()){
            labels.add("No plug-ins installed");
            actions.add(null);
        }else{
            labels.add("Reset enabled plug-in order");
            actions.add(()->confirmResetPluginOrder(edition,installed,enabled));
        }
        labels.add("RESOURCE CONFLICT CHECK");
        actions.add(()->showPluginConflictReport(edition));
        labels.add("Import Plug-in ZIP");
        actions.add(()->chooseZip(PICK_PLUGIN));
        labels.add("Plug-in Guide");
        actions.add(()->showPluginGuide());
        labels.add("Resources & Community Links");
        actions.add(()->showPluginResources());
        labels.add("Back");
        actions.add(()->showPluginEditionMenu());
        showStyledMenu("PLUG-INS — "+edition.toUpperCase(Locale.ROOT)+" ("+installed.size()+" INSTALLED)",
            labels.toArray(new String[0]),actions.toArray(new Runnable[0]));
    }

    /** A dedicated, discoverable view of the saved enabled plug-in order. */
    /** Shows measured resource overlaps separately from unverified documentation hints. */
    private void showPluginConflictReport(String edition){
        File pluginsRoot=new File(editionFolder(edition),"Plugins");
        java.util.ArrayList<String> order=readPluginOrder(edition);
        java.util.List<String> overlaps=PluginRezScanner.conflictingPlugins(pluginsRoot,order);
        String scanReport=PluginRezScanner.conflictReport(pluginsRoot,order);
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions=new java.util.ArrayList<>();

        if(!overlaps.isEmpty()){
            labels.add("DETECTED RESOURCE OVERLAPS"); actions.add(null);
            labels.add("The scanner found matching resource type/ID pairs in enabled plug-ins. The overlap is confirmed, but a runtime compatibility failure is not: engine override precedence has not been verified."); actions.add(null);
            for(String line:scanReport.split("\n")){
                String item=line.trim();
                if(!item.isEmpty()&&!item.equals("DETECTED RESOURCE OVERLAPS")){labels.add(item);actions.add(null);}
            }
        }else if(scanReport.startsWith("RESOURCE SCAN INCOMPLETE")){
            labels.add("POSSIBLE RESOURCE ISSUES — SCAN INCOMPLETE"); actions.add(null);
            labels.add("Some enabled .rez files could not be checked. No overlap was confirmed, but this incomplete scan cannot establish that the plug-ins are conflict-free."); actions.add(null);
            for(String line:scanReport.split("\n")){
                String item=line.trim();
                if(!item.isEmpty()&&!item.equals("RESOURCE SCAN INCOMPLETE")){labels.add(item);actions.add(null);}
            }
        }else{
            labels.add("NO RESOURCE OVERLAPS DETECTED"); actions.add(null);
            labels.add("No duplicate resource type/ID pairs were found in the enabled .rez files that could be scanned. This does not assess undocumented dependencies or every possible runtime interaction."); actions.add(null);
        }

        java.util.LinkedHashSet<String> documentationNotes=new java.util.LinkedHashSet<>();
        for(String plugin:order){
            long[] stats={0,0,0};
            StringBuilder docs=new StringBuilder();
            collectPluginInfo(new File(pluginsRoot,plugin),stats,docs);
            String hints=pluginDependencyHints(docs.toString());
            if(!hints.isEmpty()){
                for(String hint:hints.split("\n"))
                    documentationNotes.add(plugin+": "+hint.replaceFirst("^[•*]\\s*",""));
            }
        }
        labels.add("DOCUMENTATION NOTES — UNVERIFIED"); actions.add(null);
        if(documentationNotes.isEmpty()){
            labels.add("No explicit dependency or incompatibility statements were found in the enabled plug-ins' scanned documentation."); actions.add(null);
        }else{
            labels.add("These statements were extracted from plug-in documentation and are not verified compatibility results:"); actions.add(null);
            for(String note:documentationNotes){labels.add(note);actions.add(null);}
        }

        if(!overlaps.isEmpty()){
            labels.add("MANUALLY DISABLE A PLUG-IN"); actions.add(null);
        }
        int infoCount=labels.size();
        if(!overlaps.isEmpty()){
            for(String plugin:overlaps){
                labels.add("Disable "+plugin);
                actions.add(()->disablePluginFromConflict(edition,plugin));
            }
        }
        labels.add("Refresh compatibility check"); actions.add(()->showPluginConflictReport(edition));
        labels.add("Back"); actions.add(()->showPluginManager(edition));
        showPluginInstructionMenu("COMPATIBILITY CHECK — "+edition.toUpperCase(Locale.ROOT),
            labels.toArray(new String[0]),actions.toArray(new Runnable[0]),infoCount);
    }

    private void disablePluginFromConflict(String edition,String plugin){
        try{
            java.util.ArrayList<String> order=readPluginOrder(edition);
            if(order.remove(plugin)){
                writePluginOrder(edition,order);
            }
            showPluginConflictReport(edition);
        }catch(Exception e){
            pluginManagerError(edition,e);
        }
    }

    private void showPluginLoadOrder(String edition){
        java.util.ArrayList<String> order=readPluginOrder(edition);
        java.util.ArrayList<String> installed=installedPluginNames(edition);
        java.util.ArrayList<String> missing=missingEnabledPlugins(edition,installed);
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions=new java.util.ArrayList<>();
        labels.add("TOP OF LIST LOADS FIRST");
        actions.add(null);
        if(order.isEmpty()){
            labels.add("No enabled plug-ins. Select an installed plug-in to enable it.");
            actions.add(null);
        }else{
            for(int i=0;i<order.size();i++){
                String name=order.get(i);
                final String selected=name;
                labels.add((i+1)+".  "+name+"   ENABLED");
                actions.add(()->showPluginActions(edition,selected));
            }
        }
        if(!missing.isEmpty()){
            labels.add("MISSING FROM STORAGE — NOT LOADABLE");actions.add(null);
            for(String name:missing){labels.add("⚠  "+name+"   FILES MISSING");actions.add(null);}
            labels.add("Clean missing plug-in entries");actions.add(()->confirmRemoveMissingPluginEntries(edition,missing));
        }
        java.util.ArrayList<String> disabled=new java.util.ArrayList<>();
        for(String name:installed)if(!order.contains(name))disabled.add(name);
        java.util.Collections.sort(disabled,String.CASE_INSENSITIVE_ORDER);
        if(!disabled.isEmpty()){
            labels.add("DISABLED PLUG-INS");
            actions.add(null);
            for(String name:disabled){
                final String selected=name;
                labels.add("—  "+name+"   DISABLED");
                actions.add(()->showPluginActions(edition,selected));
            }
        }
        labels.add("Select a plug-in to enable it or change its position.");
        actions.add(null);
        labels.add("RESOURCE CONFLICT CHECK");
        actions.add(()->showPluginConflictReport(edition));
        labels.add("Back to installed plug-ins");
        actions.add(()->showPluginManager(edition));
        showStyledMenu("LOAD ORDER — "+edition.toUpperCase(Locale.ROOT),
            labels.toArray(new String[0]),actions.toArray(new Runnable[0]));
    }

    private void showPluginActions(String edition,String plugin){
        java.util.ArrayList<String> order=readPluginOrder(edition);
        boolean on=order.contains(plugin);
        int at=order.indexOf(plugin);
        java.util.ArrayList<String> labels=new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions=new java.util.ArrayList<>();
        labels.add((on?"Disable ":"Enable ")+plugin);
        actions.add(()->{
            java.util.ArrayList<String> next=readPluginOrder(edition);
            if(next.contains(plugin)){
                next.remove(plugin);
                try{writePluginOrder(edition,next);showPluginManager(edition);}
                catch(Exception e){pluginManagerError(edition,e);}
            }else{
                next.add(plugin);
                String conflictReport=PluginRezScanner.conflictReport(
                    new File(editionFolder(edition),"Plugins"),next);
                if(conflictReport.startsWith("DETECTED RESOURCE OVERLAPS")||conflictReport.startsWith("RESOURCE SCAN INCOMPLETE")){
                    java.util.List<String> conflicts=PluginRezScanner.conflictingPlugins(
                        new File(editionFolder(edition),"Plugins"),next);
                    String message;
                    String warningTitle;
                    if(!conflicts.isEmpty()){
                        warningTitle="RESOURCE OVERLAP DETECTED";
                        StringBuilder names=new StringBuilder();
                        for(String name:conflicts){
                            if(names.length()>0)names.append(" and ");
                            names.append(name);
                        }
                        message="A resource overlap was detected: "+names+" share one or more resource type/ID pairs. This may affect compatibility, but a runtime failure is not confirmed.\n\nKeep this plug-in disabled, or enable it anyway?";
                    }else{
                        warningTitle="RESOURCE SCAN INCOMPLETE";
                        message="The resource scan was incomplete, so a possible overlap cannot be ruled out.\n\nKeep this plug-in disabled, or enable it anyway?";
                    }
                    showPluginPrompt(warningTitle,
                        message,"KEEP DISABLED","ENABLE ANYWAY",
                        ()->showPluginActions(edition,plugin),
                        ()->{try{writePluginOrder(edition,next);showPluginManager(edition);}
                            catch(Exception e){pluginManagerError(edition,e);}});
                }else{
                    try{writePluginOrder(edition,next);showPluginManager(edition);}
                    catch(Exception e){pluginManagerError(edition,e);}
                }
            }
        });
        if(on&&at>0){
            labels.add("Move earlier in load order");
            actions.add(()->movePluginOrder(edition,plugin,-1));
        }
        if(on&&at>=0&&at<order.size()-1){
            labels.add("Move later in load order");
            actions.add(()->movePluginOrder(edition,plugin,1));
        }
        labels.add("View plug-in information");
        actions.add(()->showPluginInfo(edition,plugin));
        labels.add("Uninstall plug-in");
        actions.add(()->confirmUninstallPlugin(edition,plugin));
        labels.add("Back to plug-in list");actions.add(()->showPluginManager(edition));
        showStyledMenu("PLUG-IN DETAILS",labels.toArray(new String[0]),actions.toArray(new Runnable[0]));
    }

    /** App-styled confirmation/notice used by plug-in actions. */
    private void showPluginPrompt(String title,String message,String negative,String positive,
            Runnable negativeAction,Runnable positiveAction){
        AlertDialog dialog=new AlertDialog.Builder(this).create();
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18),dp(16),dp(18),dp(14));
        panel.setBackground(panelBackground(0xFF071A2D));
        TextView heading=new TextView(this);
        heading.setText(title);
        heading.setTextColor(0xFF75DDFB);
        heading.setTextSize(17);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setGravity(Gravity.CENTER);
        panel.addView(heading,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(42)));
        TextView body=new TextView(this);
        body.setText(message);
        body.setTextColor(0xFFEAF3FA);
        body.setTextSize(14);
        body.setLineSpacing(dp(3),1f);
        body.setPadding(dp(4),dp(10),dp(4),dp(16));
        ScrollView messageScroll=new ScrollView(this){
            @Override protected void onMeasure(int widthMeasureSpec,int heightMeasureSpec){
                int available=getResources().getDisplayMetrics().heightPixels-dp(160);
                int maxHeight=Math.max(dp(120),Math.min(dp(360),available));
                super.onMeasure(widthMeasureSpec,MeasureSpec.makeMeasureSpec(
                    maxHeight,MeasureSpec.AT_MOST));
            }
        };
        messageScroll.setFillViewport(false);
        messageScroll.setVerticalScrollBarEnabled(true);
        messageScroll.addView(body,new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,ScrollView.LayoutParams.WRAP_CONTENT));
        panel.addView(messageScroll,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));
        LinearLayout buttons=new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        if(negative!=null){
            Button cancel=new Button(this);
            cancel.setText(negative);cancel.setAllCaps(false);
            cancel.setTextColor(0xFFB8D9E8);
            cancel.setBackground(panelBackground(0xFF103653));
            buttons.addView(cancel,new LinearLayout.LayoutParams(0,dp(44),1f));
            cancel.setOnClickListener(v->{dialog.dismiss();if(negativeAction!=null)negativeAction.run();});
        }
        Button accept=new Button(this);
        accept.setText(positive);accept.setAllCaps(false);
        accept.setTextColor(Color.WHITE);
        accept.setBackground(panelBackground(0xFF174D72));
        LinearLayout.LayoutParams acceptParams=new LinearLayout.LayoutParams(
            0,dp(44),1f);
        if(negative!=null)acceptParams.leftMargin=dp(8);
        buttons.addView(accept,acceptParams);
        accept.setOnClickListener(v->{dialog.dismiss();if(positiveAction!=null)positiveAction.run();});
        panel.addView(buttons);
        dialog.setView(panel);
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(
                Math.min(getResources().getDisplayMetrics().widthPixels-dp(40),dp(520)),
                LinearLayout.LayoutParams.WRAP_CONTENT);
        }
    }

    /** Ask before removing an installed plug-in and its saved load-order entry. */
    private void confirmUninstallPlugin(String edition,String plugin){
        showPluginPrompt("UNINSTALL PLUG-IN",
            "Uninstall \""+plugin+"\"? Its installed files will be deleted and it will be removed from the enabled load order. Pilot saves and other plug-ins will not be touched.",
            "CANCEL","UNINSTALL",
            ()->showPluginActions(edition,plugin),
            ()->uninstallPlugin(edition,plugin));
    }

    private void uninstallPlugin(String edition,String plugin){
        try{
            File pluginsFolder=new File(editionFolder(edition),"Plugins").getCanonicalFile();
            File selected=new File(pluginsFolder,plugin);
            // Check the original directory entry before canonicalisation: canonical
            // paths resolve symlinks and would otherwise hide a symlinked plug-in.
            if(java.nio.file.Files.isSymbolicLink(selected.toPath())){
                throw new Exception("The selected plug-in is a symbolic link; deletion was stopped.");
            }
            File target=selected.getCanonicalFile();
            boolean directChild=pluginsFolder.equals(target.getParentFile());
            boolean supportedEntry=target.isDirectory()
                ||target.isFile()&&target.getName().toLowerCase(Locale.ROOT).endsWith(".rez");
            if(!pluginsFolder.isDirectory()||!directChild||!supportedEntry
                ||!target.exists()){
                throw new Exception("The selected plug-in entry could not be verified.");
            }
            java.util.ArrayList<String> next=readPluginOrder(edition);
            next.remove(plugin);
            // Remove it from the enabled list first; if deletion fails it remains safely disabled.
            writePluginOrder(edition,next);
            deletePluginTree(target,target);
            showPluginManager(edition);
        }catch(Exception e){
            boolean safelyDisabled=false;
            try{safelyDisabled=!readPluginOrder(edition).contains(plugin);}
            catch(Exception ignored){}
            String status=safelyDisabled
                ?"The plug-in has been removed from the enabled load order, but some files may remain."
                :"The enabled load order could not be verified or changed. No further deletion was attempted.";
            showPluginPrompt("UNINSTALL INCOMPLETE",
                "The plug-in could not be fully uninstalled: "+e.getMessage()
                    +"\n\n"+status,
                null,"OK",null,()->showPluginManager(edition));
        }
    }

    private void deletePluginTree(File file,File root)throws Exception{
        // Never follow links while recursively deleting an imported archive.
        if(java.nio.file.Files.isSymbolicLink(file.toPath()))
            throw new Exception("A symbolic link was found inside the plug-in; deletion was stopped.");
        String rootPath=root.getCanonicalPath();
        String filePath=file.getCanonicalPath();
        if(!filePath.equals(rootPath)&&!filePath.startsWith(rootPath+File.separator))
            throw new Exception("A file points outside the selected plug-in folder; deletion was stopped.");
        if(file.isDirectory()){
            File[] children=file.listFiles();
            if(children==null)throw new Exception("Cannot read "+file.getName()+".");
            for(File child:children)deletePluginTree(child,root);
        }
        if(!file.delete())throw new Exception("Cannot delete "+file.getName()+".");
    }

    private void showPluginInfo(String edition,String plugin){
        File root=new File(new File(editionFolder(edition),"Plugins"),plugin);
        long[] stats={0,0,0};StringBuilder docs=new StringBuilder();
        collectPluginInfo(root,stats,docs);
        String hints=pluginDependencyHints(docs.toString());
        java.util.ArrayList<String> loadOrder=readPluginOrder(edition);
        boolean enabled=loadOrder.contains(plugin);
        String resourceReport=PluginRezScanner.report(
            new File(editionFolder(edition),"Plugins"),loadOrder,plugin);
        File artwork=findPluginArtwork(root);
        String description=pluginDescription(plugin,docs.toString());

        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16),dp(12),dp(16),dp(12));
        panel.setBackground(panelBackground(0xFF071A2D));

        LinearLayout header=new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=new TextView(this);
        heading.setText(plugin);
        heading.setTextColor(0xFF75DDFB);
        heading.setTextSize(17);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setMaxLines(2);
        header.addView(heading,new LinearLayout.LayoutParams(0,dp(44),1f));
        Button topBack=new Button(this);
        topBack.setText("← BACK");
        topBack.setAllCaps(false);
        topBack.setTextSize(12);
        topBack.setTextColor(Color.WHITE);
        topBack.setBackground(panelBackground(0xFF174D72));
        header.addView(topBack,new LinearLayout.LayoutParams(dp(88),dp(42)));
        panel.addView(header,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(46)));

        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams contentParams=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f);
        contentParams.topMargin=dp(8);
        panel.addView(content,contentParams);

        LinearLayout artColumn=new LinearLayout(this);
        artColumn.setOrientation(LinearLayout.VERTICAL);
        artColumn.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams artColumnParams=new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.MATCH_PARENT,0.82f);
        artColumnParams.rightMargin=dp(14);
        content.addView(artColumn,artColumnParams);

        android.graphics.Bitmap artworkBitmap=artwork==null?null:decodePluginArtwork(artwork);
        boolean usingEditionFallback=false;
        if(artworkBitmap==null){
            artworkBitmap=loadEditionFallbackArtwork(edition);
            usingEditionFallback=artworkBitmap!=null;
        }
        if(artworkBitmap!=null){
            ImageView cover=new ImageView(this);
            cover.setImageBitmap(artworkBitmap);
            cover.setScaleType(ImageView.ScaleType.FIT_CENTER);
            cover.setAdjustViewBounds(true);
            cover.setContentDescription(plugin+" artwork");
            artColumn.addView(cover,new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,0,1f));
        }else{
            UniverseArt fallback=new UniverseArt(this,"PLUG-IN");
            artColumn.addView(fallback,new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,0,1f));
        }
        TextView artworkCaption=new TextView(this);
        artworkCaption.setText(artworkBitmap==null?"NO ARTWORK AVAILABLE":
            usingEditionFallback?"GAME EDITION ARTWORK":"PLUG-IN / IN-GAME ART");
        artworkCaption.setTextColor(0xFF8FAFC2);
        artworkCaption.setTextSize(10);
        artworkCaption.setGravity(Gravity.CENTER);
        artworkCaption.setPadding(0,dp(6),0,0);
        artColumn.addView(artworkCaption);

        LinearLayout infoColumn=new LinearLayout(this);
        infoColumn.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoColumnParams=new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.MATCH_PARENT,1.18f);
        content.addView(infoColumn,infoColumnParams);

        TextView descriptionLabel=new TextView(this);
        descriptionLabel.setText("DESCRIPTION");
        descriptionLabel.setTextColor(0xFF75DDFB);
        descriptionLabel.setTextSize(12);
        descriptionLabel.setTypeface(Typeface.DEFAULT_BOLD);
        infoColumn.addView(descriptionLabel);
        TextView descriptionView=new TextView(this);
        descriptionView.setText(description);
        descriptionView.setTextColor(0xFFEAF3FA);
        descriptionView.setTextSize(13);
        descriptionView.setLineSpacing(dp(2),1f);
        descriptionView.setPadding(0,dp(5),0,dp(12));
        infoColumn.addView(descriptionView);

        StringBuilder details=new StringBuilder();
        details.append("GAME EDITION  ").append(edition).append("\n");
        details.append("STATUS  ").append(enabled?"ENABLED":"DISABLED").append("\n");
        details.append("FILES  ").append(stats[0]).append("   •   .REZ FILES  ").append(stats[1]).append("\n");
        details.append("SIZE  ").append(android.text.format.Formatter.formatShortFileSize(this,stats[2])).append("\n\n");
        details.append("AUTOMATED RESOURCE CHECK\n").append(resourceReport).append("\n");
        details.append("DOCUMENTATION NOTES (UNVERIFIED)\n");
        if(hints.isEmpty())details.append("No clear dependency or conflict statements were found in the scanned documentation.");
        else details.append(hints).append("\n\nThese statements come from plug-in documentation and are not confirmed compatibility results.");

        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(false);
        TextView detailsView=new TextView(this);
        detailsView.setText(details.toString());
        detailsView.setTextColor(0xFFB8CFDE);
        detailsView.setTextSize(12);
        detailsView.setLineSpacing(dp(3),1f);
        detailsView.setPadding(0,dp(8),dp(4),dp(8));
        scroll.addView(detailsView,new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,ScrollView.LayoutParams.WRAP_CONTENT));
        infoColumn.addView(scroll,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f));

        AlertDialog dialog=new AlertDialog.Builder(this).create();
        topBack.setOnClickListener(v->{dialog.dismiss();showPluginActions(edition,plugin);});
        dialog.setView(panel);
        dialog.setCanceledOnTouchOutside(false);
        // Deliberately do not reopen the actions menu from OnCancel: Android Back
        // should simply dismiss this screen, avoiding the repeated-popup behaviour.
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int maxWidth=(int)(getResources().getDisplayMetrics().widthPixels*.92f);
            int maxHeight=(int)(getResources().getDisplayMetrics().heightPixels*.84f);
            dialog.getWindow().setLayout(maxWidth,maxHeight);
        }
    }

    /**
     * Artwork fallback order: dedicated cover/key art, plug-in promotional art,
     * named in-game screenshots, then other substantial plug-in artwork.
     * Deliberately reject UI textures, icons and sprite sheets where possible.
     */
    private File findPluginArtwork(File root){
        File[] best={null};
        int[] bestScore={Integer.MIN_VALUE};
        findPluginArtwork(root,best,bestScore);
        if(best[0]!=null)return best[0];
        return findPluginRezArtwork(root);
    }

    /** Extract a representative PICT from the plug-in's own .rez files using evfiles. */
    private File findPluginRezArtwork(File root){
        if(!PLUGIN_ART_NATIVE_AVAILABLE)return null;
        java.util.ArrayList<File> archives=new java.util.ArrayList<>();
        collectPluginRezFiles(root,archives);
        File best=null;
        long bestScore=-1;
        int checked=0;
        for(File archive:archives){
            if(checked++>=24)break;
            String cacheName="plugin-art-"+Integer.toHexString(archive.getAbsolutePath().hashCode())
                +"-"+archive.length()+"-"+archive.lastModified()+".png";
            File preview=new File(getCacheDir(),cacheName);
            if(!preview.isFile()||preview.length()==0){
                if(!decodePluginPictNative(archive.getAbsolutePath(),preview.getAbsolutePath())){
                    if(preview.exists())preview.delete();
                    continue;
                }
            }
            BitmapFactory.Options bounds=new BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(preview.getAbsolutePath(),bounds);
            int width=bounds.outWidth,height=bounds.outHeight;
            if(width<120||height<80)continue;
            long area=(long)width*height;
            float ratio=(float)width/(float)height;
            long score=area+(ratio>=1.15f&&ratio<=2.05f?1000000L:0L);
            if(score>bestScore){bestScore=score;best=preview;}
        }
        return best;
    }

    private void collectPluginRezFiles(File file,java.util.List<File> archives){
        if(file==null||!file.exists()||archives.size()>=24)return;
        if(file.isDirectory()){
            File[] children=file.listFiles();
            if(children!=null)for(File child:children)collectPluginRezFiles(child,archives);
        }else if(file.getName().toLowerCase(Locale.ROOT).endsWith(".rez")
                &&file.length()>0&&file.length()<=134217728L){
            archives.add(file);
        }
    }

    private void findPluginArtwork(File file,File[] best,int[] bestScore){
        if(file==null||!file.exists())return;
        if(file.isDirectory()){
            File[] children=file.listFiles();
            if(children!=null)for(File child:children)findPluginArtwork(child,best,bestScore);
            return;
        }
        String name=file.getName().toLowerCase(Locale.ROOT);
        String path=file.getAbsolutePath().toLowerCase(Locale.ROOT);
        boolean supported=name.endsWith(".png")||name.endsWith(".jpg")
            ||name.endsWith(".jpeg")||name.endsWith(".webp")
            ||name.endsWith(".gif")||name.endsWith(".bmp");
        if(!supported||file.length()<=0||file.length()>25165824L)return;

        // Inspect dimensions without allocating the decoded bitmap.
        BitmapFactory.Options bounds=new BitmapFactory.Options();
        bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
        int width=bounds.outWidth,height=bounds.outHeight;
        if(width<120||height<80)return;

        if(path.contains("/interface/")||path.contains("/ui/")||path.contains("/hud/")
                ||path.contains("/buttons/")||path.contains("/cursors/")
                ||name.contains("spritesheet")||name.contains("sprite_sheet")
                ||name.contains("tilesheet")||name.contains("texture")
                ||name.contains("button")||name.contains("cursor")
                ||name.contains("icon")||name.contains("thumbnail"))return;

        int score=20;
        // Explicit cover artwork should win over every fallback category.
        if(name.contains("cover")||name.contains("artwork")||name.contains("keyart")
                ||name.contains("boxart")||name.contains("box_art"))score+=220;
        // Promotional/title-screen material is the next-best representative image.
        if(name.contains("banner")||name.contains("title")||name.contains("poster")
                ||name.contains("promo")||name.contains("logo"))score+=135;
        // Real gameplay captures are preferred over arbitrary resource images.
        if(name.contains("screenshot")||name.contains("screen_shot")
                ||name.contains("in-game")||name.contains("ingame")
                ||name.contains("gameplay")||name.contains("preview")
                ||name.contains("galaxy")||name.contains("system")
                ||name.contains("scene"))score+=110;
        // Intro/splash files and named ship or world artwork are useful fallbacks
        // when a plug-in has no dedicated cover or screenshot.
        if(name.contains("intro")||name.contains("splash")||name.contains("opening")
                ||name.contains("welcome"))score+=125;
        if(name.contains("ship")||name.contains("craft")||name.contains("vessel")
                ||name.contains("fighter")||name.contains("freighter")
                ||name.contains("planet")||name.contains("station")
                ||name.contains("weapon"))score+=95;
        if(name.contains("background")||name.contains("backdrop"))score+=75;

        // Prefer images large enough to read on a handheld, and landscape captures.
        if(width>=640&&height>=360)score+=35;
        else if(width>=400&&height>=240)score+=20;
        if(width>height)score+=18;
        if(width>=height*1.45f)score+=12;
        if(file.length()<4096)score-=30;
        if(file.length()>120000)score+=8;
        // Directory names can identify artwork folders, but never outweigh a named cover.
        if(path.contains("/art/")||path.contains("/artwork/")||path.contains("/screenshots/")
                ||path.contains("/images/"))score+=12;
        if(score>bestScore[0]){bestScore[0]=score;best[0]=file;}
    }

    /** Use matching built-in edition artwork only after the plug-in has no usable art. */
    private Bitmap loadEditionFallbackArtwork(String edition){
        String asset=NOVA.equals(edition)?"nova_cover.webp":
            CLASSIC.equals(edition)?(isRevEnabled()?"rev_cover.webp":"classic_cover.webp"):
            "override_cover.webp";
        Bitmap bitmap=loadLauncherBitmap(asset);
        if(bitmap==null&&CLASSIC.equals(edition))bitmap=createClassicCoverBitmap();
        return bitmap;
    }

    /** Decode large archive artwork at a bounded size for the handheld display. */
    private android.graphics.Bitmap decodePluginArtwork(File file){
        try{
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);
            if(bounds.outWidth<=0||bounds.outHeight<=0)return null;
            int sample=1;
            while(bounds.outWidth/sample>1200||bounds.outHeight/sample>800)sample*=2;
            android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
            options.inSampleSize=sample;
            options.inPreferredConfig=android.graphics.Bitmap.Config.RGB_565;
            return android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath(),options);
        }catch(Exception ignored){return null;}
    }

    /**
     * Convert RTF readmes to readable text. Plug-in readmes commonly use MacRoman
     * or Windows-1252 encoding; displaying their bytes as UTF-8 exposes RTF controls.
     */
    private String decodeRtfDocumentation(byte[] bytes){
        String source=new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1);
        StringBuilder out=new StringBuilder();
        java.util.ArrayDeque<RtfState> stack=new java.util.ArrayDeque<>();
        RtfState state=new RtfState();
        int fallback=0;
        for(int i=0;i<source.length();){
            char c=source.charAt(i++);
            if(c=='{'){
                stack.push(state.copy());
                state.groupStart=true;
                state.ignorable=false;
                continue;
            }
            if(c=='}'){
                if(!stack.isEmpty())state=stack.pop();
                continue;
            }
            if(c!='\\'){
                if(fallback>0){fallback--;continue;}
                if(!state.skip){
                    // RTF bytes are not Unicode text. Decode high bytes using the
                    // document's declared Windows-1252 or MacRoman code page.
                    if(c<=0x7f)out.append(c);
                    else out.append(decodeRtfByte(c&0xff,state.codePage));
                }
                state.groupStart=false;
                continue;
            }
            if(i>=source.length())break;
            char next=source.charAt(i++);
            if(next=='\\'||next=='{'||next=='}'){
                if(fallback>0)fallback--;
                else if(!state.skip)out.append(next);
                state.groupStart=false;
                continue;
            }
            if(next=='\''){
                if(i+1<source.length()){
                    try{
                        int value=Integer.parseInt(source.substring(i,i+2),16);
                        i+=2;
                        if(fallback>0)fallback--;
                        else if(!state.skip)out.append(decodeRtfByte(value,state.codePage));
                    }catch(Exception ignored){i=Math.min(source.length(),i+2);}
                }
                state.groupStart=false;
                continue;
            }
            if(!Character.isLetter(next)){
                if(next=='*'){state.ignorable=true;continue;}
                if(next=='~'&&!state.skip)out.append('\u00A0');
                else if(next=='_'&&!state.skip)out.append('\u2011');
                else if(next=='-'&&!state.skip)out.append('\u00AD');
                state.groupStart=false;
                continue;
            }
            int start=i-1;
            while(i<source.length()&&Character.isLetter(source.charAt(i)))i++;
            String word=source.substring(start,i).toLowerCase(java.util.Locale.ROOT);
            boolean negative=false;
            if(i<source.length()&&source.charAt(i)=='-'){negative=true;i++;}
            int number=0;boolean hasNumber=false;
            while(i<source.length()&&Character.isDigit(source.charAt(i))){
                hasNumber=true;number=Math.min(1000000,number*10+(source.charAt(i++)-'0'));
            }
            if(negative)number=-number;
            if(i<source.length()&&source.charAt(i)==' ')i++;

            if(state.groupStart&&isRtfDestination(word))state.skip=true;
            state.groupStart=false;
            if(state.ignorable){state.skip=true;state.ignorable=false;}
            if("ansicpg".equals(word)&&hasNumber)state.codePage=number;
            else if("mac".equals(word))state.codePage=10000;
            else if("ansi".equals(word)&&state.codePage==0)state.codePage=1252;
            else if("uc".equals(word)&&hasNumber)state.unicodeFallback=Math.max(0,Math.min(8,number));
            else if("u".equals(word)&&hasNumber){
                if(!state.skip)out.append((char)(number<0?number+65536:number));
                fallback=state.unicodeFallback;
            }else if(!state.skip){
                if("par".equals(word)||"line".equals(word))out.append('\n');
                else if("tab".equals(word))out.append('\t');
                else if("emdash".equals(word))out.append('\u2014');
                else if("endash".equals(word))out.append('\u2013');
                else if("bullet".equals(word))out.append('\u2022');
                else if("lquote".equals(word))out.append('\u2018');
                else if("rquote".equals(word))out.append('\u2019');
                else if("ldblquote".equals(word))out.append('\u201C');
                else if("rdblquote".equals(word))out.append('\u201D');
            }
            if("bin".equals(word)&&hasNumber&&number>0)i=Math.min(source.length(),i+number);
        }
        String decoded=out.toString().replace('\u0000',' ').replace('\r','\n');
        return decoded.replaceAll("[\\p{Cntrl}&&[^\n\\t]]"," ")
            .replaceAll("[ \\t]+"," ")
            .replaceAll(" *\n *","\n")
            .replaceAll("\n{3,}","\n\n").trim();
    }

    private static final class RtfState{
        boolean skip;
        boolean ignorable;
        boolean groupStart;
        int codePage=1252;
        int unicodeFallback=1;
        RtfState copy(){
            RtfState s=new RtfState();s.skip=skip;s.ignorable=ignorable;
            s.groupStart=groupStart;s.codePage=codePage;s.unicodeFallback=unicodeFallback;return s;
        }
    }

    private boolean isRtfDestination(String word){
        return "fonttbl".equals(word)||"colortbl".equals(word)||"stylesheet".equals(word)
            ||"info".equals(word)||"generator".equals(word)||"pict".equals(word)
            ||"object".equals(word)||"header".equals(word)||"headerl".equals(word)
            ||"headerr".equals(word)||"footer".equals(word)||"footerl".equals(word)
            ||"footerr".equals(word)||"filetbl".equals(word)||"listtable".equals(word)
            ||"listoverridetable".equals(word)||"xmlnstbl".equals(word)
            ||"datastore".equals(word)||"themedata".equals(word)||"colorschememapping".equals(word);
    }

    private char decodeRtfByte(int value,int codePage){
        try{
            String charset=codePage==10000?"x-MacRoman":codePage==1252?"windows-1252":"windows-"+codePage;
            return new String(new byte[]{(byte)value},java.nio.charset.Charset.forName(charset)).charAt(0);
        }catch(Exception ignored){return (char)value;}
    }

    /** Use included documentation as-is, with a short readable excerpt for the info screen. */
    /**
     * Prefer the author's introductory description. Readmes often put installation
     * steps and version notes before the actual scenario summary, so don't simply
     * display the first 620 characters of the document.
     */
    private String pluginDescription(String plugin,String documentation){
        if(documentation==null||documentation.trim().isEmpty())
            return "No readable description was found in the plug-in's readme or manual.";
        String value=documentation
            .replaceAll("(?is)<(script|style)[^>]*>.*?</\\1>"," ")
            .replaceAll("(?s)<[^>]+>"," ")
            // Normalize common Markdown so links and formatting do not leak into the description.
            .replaceAll("(?s)\\x60{3}.*?\\x60{3}|~~~.*?~~~"," ")
            .replaceAll("!\\[([^\\]]*)\\]\\([^)]*\\)","$1")
            .replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)","$1")
            .replaceAll("<https?://[^>]+>"," ")
            .replaceAll("(?m)^\\s*>\\s?","")
            .replaceAll("(?m)^\\s*[-*_]{3,}\\s*$"," ")
            .replaceAll("(?<!\\\\)[*_]{1,3}([^*_]+)(?<!\\\\)[*_]{1,3}","$1")
            .replaceAll("`([^`]+)`","$1")
            .replaceAll("(?m)^\\s*[-+*]\\s+","")
            .replaceAll("(?m)^\\s*\\d+[.)]\\s+","")
            .replaceAll("&nbsp;"," ").replaceAll("&amp;","&")
            .replaceAll("&lt;","<").replaceAll("&gt;",">")
            .replaceAll("&quot;","\\\"").replaceAll("&#39;","'")
            .replace('\r','\n');
        String[] lines=value.split("\n+");
        StringBuilder chosen=new StringBuilder();
        boolean descriptiveSection=false;
        boolean passedIntro=false;
        String pluginKey=plugin==null?"":plugin.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]","");
        for(String raw:lines){
            String line=raw.replaceAll("(?m)^\\s*(?:#{1,6}|[-=*]{3,})\\s*","")
                .replaceAll("^[•*\\-]+\\s*","").replaceAll("\\s+"," ").trim();
            if(line.isEmpty())continue;
            String lower=line.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]","");
            if(lower.matches("(installation|instructions for use|instructions|requirements|changes|changes in the new version|changelog|change log|frequently asked questions|faq|credits|about the author|contact|compatibility|known issues)")){
                if(descriptiveSection)break;
                passedIntro=true;
                continue;
            }
            if(lower.matches("(description|overview|backstory|story|scenario background|about|about the scenario|about the plugin)")){
                descriptiveSection=true;
                passedIntro=true;
                continue;
            }
            if(line.contains("://")||line.matches("(?i).*\\bwww\\..*")
                    ||line.matches("(?i).*@[a-z0-9.-]+\\.[a-z]{2,}.*")
                    ||lower.startsWith("author ")||lower.startsWith("created ")
                    ||lower.startsWith("creation date")||lower.startsWith("revision date")
                    ||lower.startsWith("version ")){
                continue;
            }
            String compact=lower.replaceAll(" ","");
            if(!pluginKey.isEmpty()&&(compact.equals(pluginKey)
                    ||compact.startsWith(pluginKey+"version")
                    ||compact.matches(".*version[0-9.]+.*")&&compact.contains(pluginKey))){
                continue;
            }
            if(passedIntro&&!descriptiveSection)continue;
            if(chosen.length()>0)chosen.append(" ");
            chosen.append(line);
            if(sentenceCount(chosen.toString())>=3||chosen.length()>=520)break;
        }
        // If the document has no marked introduction or story section, use its
        // first meaningful prose paragraph rather than headings or metadata.
        if(chosen.length()==0){
            for(String raw:lines){
                String line=raw.replaceAll("\\s+"," ").trim();
                if(line.length()>=45&&!line.matches("(?i).*(https?://|www\\.|@).*")){
                    chosen.append(line);break;
                }
            }
        }
        String result=chosen.toString().replaceAll("\\s+"," ").trim();
        if(result.length()>520){
            int cut=result.lastIndexOf(' ',520);
            if(cut<350)cut=520;
            result=result.substring(0,cut).trim()+"…";
        }
        return result.isEmpty()
            ?"The bundled documentation does not contain a clear introductory description."
            :result;
    }

    private int sentenceCount(String text){
        java.util.regex.Matcher matcher=java.util.regex.Pattern
            .compile("[.!?](?:\\s|$)").matcher(text);
        int count=0;while(matcher.find())count++;
        return count;
    }

    /** Read only a bounded documentation prefix; plug-in folders may contain very large files. */
    private byte[] readFilePrefix(File file,int limit)throws Exception{
        try(InputStream in=new FileInputStream(file);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[2048];int remaining=limit,n;
            while(remaining>0&&(n=in.read(buffer,0,Math.min(buffer.length,remaining)))!=-1){
                out.write(buffer,0,n);remaining-=n;
            }
            return out.toByteArray();
        }
    }

    /** Extract explicit wording from documentation only; these are hints, never compatibility verdicts. */
    private String pluginDependencyHints(String documentation){
        if(documentation==null||documentation.trim().isEmpty())return "";
        java.util.regex.Pattern pattern=java.util.regex.Pattern.compile(
            "(?i)(?:\\b(?:requires?|required by|depends on|dependency|dependencies)\\b|\\b(?:incompatible with|conflicts? with|do not use with|must not be used with)\\b)[^.!?]{0,110}[.!?]?");
        java.util.regex.Matcher matcher=pattern.matcher(documentation);
        StringBuilder result=new StringBuilder();
        java.util.LinkedHashSet<String> unique=new java.util.LinkedHashSet<>();
        while(matcher.find()&&unique.size()<5){
            String hint=matcher.group().trim();
            if(hint.length()>140)hint=hint.substring(0,140)+"…";
            unique.add(hint);
        }
        for(String hint:unique){
            if(result.length()>0)result.append("\n");
            result.append("• ").append(hint);
        }
        return result.toString();
    }

    private void collectPluginInfo(File file,long[] stats,StringBuilder docs){
        if(file==null||!file.exists())return;
        if(file.isDirectory()){
            File[] children=file.listFiles();
            if(children!=null){
                // Prefer the readme over installation notes or supplementary manuals.
                java.util.Arrays.sort(children,(a,b)->{
                    String x=a.getName().toLowerCase(Locale.ROOT);
                    String y=b.getName().toLowerCase(Locale.ROOT);
                    int px=x.contains("readme")?0:x.contains("description")?1:
                        x.contains("overview")?2:x.contains("about")?3:x.contains("manual")?4:5;
                    int py=y.contains("readme")?0:y.contains("description")?1:
                        y.contains("overview")?2:y.contains("about")?3:y.contains("manual")?4:5;
                    return Integer.compare(px,py);
                });
                for(File child:children)collectPluginInfo(child,stats,docs);
            }
            return;
        }
        stats[0]++;stats[2]+=file.length();
        if(file.getName().toLowerCase(Locale.ROOT).endsWith(".rez"))stats[1]++;
        String lower=file.getName().toLowerCase(Locale.ROOT);
        // Installation guides are not descriptions; prefer the actual readme,
        // overview, about or manual. Never display raw RTF control streams.
        boolean descriptionFile=lower.contains("readme")
            ||lower.contains("description")||lower.contains("about")
            ||lower.contains("manual")||lower.contains("overview")||lower.startsWith("info");
        boolean readable=lower.endsWith(".txt")||lower.endsWith(".md")||lower.endsWith(".nfo")
            ||lower.endsWith(".rtf")||lower.endsWith(".html")||lower.endsWith(".htm");
        if(docs.length()<12000&&descriptionFile&&readable&&!lower.contains("license")){
            try{
                byte[] bytes=readFilePrefix(file,32768);
                String content=lower.endsWith(".rtf")
                    ? decodeRtfDocumentation(bytes)
                    : new String(bytes,"UTF-8");
                content=content.replaceAll("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]"," ")
                    .replaceAll("[ \\t]+"," ")
                    .replaceAll(" *\n *","\n")
                    .replaceAll("\n{3,}","\n\n").trim();
                String probe=content.toLowerCase(Locale.ROOT);
                if(probe.contains("{\\rtf")||probe.contains("\\ansicpg")
                        ||probe.contains("\\fonttbl")||probe.contains("\\colortbl"))content="";
                if(!content.isEmpty()){
                    if(docs.length()>0)docs.append("\n\n");
                    docs.append(content.substring(0,Math.min(content.length(),12000-docs.length())));
                }
            }catch(Exception ignored){}
        }
    }

    /** Confirm the alphabetical reset and reject stale load-order updates. */
    private void confirmResetPluginOrder(String edition,java.util.List<String> installed,
            java.util.List<String> currentOrder){
        java.util.ArrayList<String> sorted=new java.util.ArrayList<>();
        for(String name:installed)if(currentOrder.contains(name))sorted.add(name);
        java.util.Collections.sort(sorted,String.CASE_INSENSITIVE_ORDER);
        if(sorted.equals(currentOrder)){
            showPluginPrompt("LOAD ORDER ALREADY RESET",
                "The enabled plug-ins are already in alphabetical order. No change is needed.",
                null,"OK",null,()->showPluginManager(edition));
            return;
        }
        StringBuilder preview=new StringBuilder("Reset the saved enabled plug-in order to alphabetical order?\n\n");
        preview.append("Current order: ").append(currentOrder.size()).append(" enabled\n");
        preview.append("Proposed order:");
        for(int i=0;i<sorted.size();i++)preview.append("\n").append(i+1).append(". ").append(sorted.get(i));
        preview.append("\n\nThis changes saved list positions only. Actual engine resource-override precedence is not verified.");
        showPluginPrompt("REVIEW LOAD-ORDER RESET",preview.toString(),
            "CANCEL","RESET ORDER",
            ()->showPluginManager(edition),
            ()->{
                java.util.ArrayList<String> latest=readPluginOrder(edition);
                if(!latest.equals(currentOrder)){
                    showPluginPrompt("LOAD ORDER CHANGED",
                        "The saved load order changed while this confirmation was open. No reset was made. Reopen the load-order list and try again.",
                        null,"OK",null,()->showPluginLoadOrder(edition));
                    return;
                }
                try{writePluginOrder(edition,sorted);showPluginManager(edition);}
                catch(Exception e){pluginManagerError(edition,e);}
            });
    }

    private void movePluginOrder(String edition,String plugin,int delta){
        java.util.ArrayList<String> order=readPluginOrder(edition);
        int at=order.indexOf(plugin),to=at+delta;
        if(at<0||to<0||to>=order.size()){showPluginLoadOrder(edition);return;}

        String neighbour=order.get(to);
        String direction=delta<0?"earlier":"later";
        String message="Move "+plugin+" "+direction+" in the saved load order?\n\n"
            +"Current position: "+(at+1)+"\n"
            +"New position: "+(to+1)+"\n"
            +"The adjacent plug-in is: "+neighbour+"\n"
            +"This changes the saved list position only. Actual engine resource-override precedence is not verified by this tool.";
        showPluginPrompt("REVIEW LOAD-ORDER CHANGE",message,
            "CANCEL","CONFIRM MOVE",
            ()->showPluginActions(edition,plugin),
            ()->{
                java.util.ArrayList<String> latest=readPluginOrder(edition);
                if(!latest.equals(order)){
                    showPluginPrompt("LOAD ORDER CHANGED",
                        "The saved load order changed while this confirmation was open. No change was made. Reopen the load-order list and try again.",
                        null,"OK",null,()->showPluginLoadOrder(edition));
                    return;
                }
                java.util.Collections.swap(latest,at,to);
                try{writePluginOrder(edition,latest);showPluginLoadOrder(edition);}
                catch(Exception e){pluginManagerError(edition,e);}
            });
    }

    private void pluginManagerError(String edition,Exception e){
        String reason=e==null||e.getMessage()==null
            ?"An unexpected error occurred.":e.getMessage();
        showPluginPrompt("PLUG-IN SETTINGS",
            "Could not save the plug-in change.\n\n"+reason,
            null,"OK",null,()->showPluginManager(edition));
    }

    private int menuItemHeight(String label){
        int length=label==null?0:label.length();
        return dp(length>230?160:length>180?136:length>130?112:length>80?88:length>45?68:48);
    }

    private void showStyledMenu(String heading,String[] labels,Runnable[] actions){
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18),dp(14),dp(18),dp(14));
        panel.setBackground(panelBackground(0xFF071A2D));

        TextView title=new TextView(this);
        title.setText(heading);
        title.setTextColor(0xFF75DDFB);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0,0,0,dp(12));
        panel.addView(title,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(42)));

        // Keep the border/title outside the scroll container. A long submenu
        // can now scroll without moving either horizontal edge of the blue frame
        // off-screen. Short lists retain their natural compact height.
        AlertDialog dialog=new AlertDialog.Builder(this).create();
        LinearLayout options=new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        for(int i=0;i<labels.length;i++){
            final int index=i;
            Button item=new Button(this);
            item.setText(labels[i]);
            item.setAllCaps(false);
            item.setTextColor(labels[i].startsWith("✓")?0xFF70F0A0:Color.WHITE);
            item.setTextSize(14);
            item.setSingleLine(false);
            item.setMaxLines(6);
            item.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
            item.setPadding(dp(14),dp(4),dp(8),dp(4));
            boolean actionable=actions[i]!=null;
            item.setEnabled(actionable);
            item.setClickable(actionable);
            item.setTextColor(actionable?(labels[i].startsWith("✓")?0xFF70F0A0:Color.WHITE):0xFFB8CFDE);
            item.setBackground(panelBackground(actionable?(i==labels.length-1?0xFF263F57:0xFF103653):0xFF0B263D));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,menuItemHeight(labels[i]));
            lp.topMargin=dp(5);
            options.addView(item,lp);
            if(actionable)item.setOnClickListener(v->{dialog.dismiss();actions[index].run();});
        }

        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        scroll.addView(options,new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,ScrollView.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams scrollParams=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT);
        panel.addView(scroll,scrollParams);

        // Measure the full option list so small menus remain compact while long
        // menus get a fixed on-screen frame with an independently scrolling body.
        int screenHeight=getResources().getDisplayMetrics().heightPixels;
        int maxHeight=(int)(screenHeight*0.78f);
        int fixedHeight=dp(14+42+14);
        int desiredOptionsHeight=0;
        for(String label:labels)desiredOptionsHeight+=menuItemHeight(label)+dp(5);
        int availableOptionsHeight=Math.max(dp(32),maxHeight-fixedHeight);
        int optionsHeight=Math.min(desiredOptionsHeight,availableOptionsHeight);
        int panelHeight=fixedHeight+optionsHeight;
        scrollParams.height=optionsHeight;
        dialog.setView(panel);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(
                Math.min(getResources().getDisplayMetrics().widthPixels-dp(48),dp(560)),
                panelHeight);
        }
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

    /** Drawn fallback cover: used when the bundled Classic image cannot be decoded. */
    private Bitmap createClassicCoverBitmap(){
        Bitmap bitmap=Bitmap.createBitmap(520,300,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        canvas.drawColor(0xFF050D1A);
        // Deep-space stars.
        for(int i=0;i<85;i++){
            float x=(i*73%509)+4;
            float y=(i*47%287)+4;
            p.setColor(i%7==0?0xFF8FEAFF:0xFFB8CDE0);
            p.setAlpha(i%4==0?220:125);
            canvas.drawCircle(x,y,i%9==0?2.2f:1.1f,p);
        }
        // Blue planet and atmospheric rim.
        p.setAlpha(255);p.setColor(0xFF174A78);
        canvas.drawCircle(404,112,104,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(9);p.setColor(0xFF55C8F5);
        canvas.drawCircle(404,112,105,p);p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF2D79A8);
        canvas.drawOval(326,92,484,154,p);
        p.setColor(0xFF123A62);
        canvas.drawOval(350,65,470,116,p);
        // Classic-style starship silhouette and engine glow.
        p.setColor(0xFFFFB66D);canvas.drawCircle(120,154,18,p);
        p.setColor(0xFF5BCFFF);canvas.drawCircle(120,154,9,p);
        Path ship=new Path();
        ship.moveTo(105,145);ship.lineTo(204,126);ship.lineTo(168,154);
        ship.lineTo(204,181);ship.lineTo(105,163);ship.lineTo(72,174);
        ship.lineTo(88,154);ship.lineTo(72,134);ship.close();
        p.setColor(0xFFD9E7F2);canvas.drawPath(ship,p);
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);p.setColor(0xFF527D9E);
        canvas.drawPath(ship,p);p.setStyle(Paint.Style.FILL);
        // Title band and readable game name.
        p.setColor(0xCC020812);canvas.drawRect(0,224,520,300,p);
        p.setColor(0xFFEAF7FF);p.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD_ITALIC));
        p.setTextSize(31);canvas.drawText("ESCAPE VELOCITY",18,263,p);
        p.setColor(0xFF69D7FF);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(19);
        canvas.drawText("CLASSIC",20,288,p);
        return bitmap;
    }

    /** Short, source-grounded descriptions shown from each universe tile's info icon. */
    private void showModeInfo(String title){
        String heading;
        String body;
        if("NOVA".equals(title)){
            heading="EV NOVA COMMUNITY EDITION";
            body="EV Nova Community Edition is the community edition build of EV Nova. Its release notes describe compatibility updates and improved display handling, including configurable resolution, experimental interface scaling and improved image scaling.";
        }else if("CLASSIC".equals(title)){
            heading="ESCAPE VELOCITY CLASSIC";
            body="EV Classic for Nova is a port of Ambrosia Software's original Escape Velocity to the EV Nova engine. Import EV Nova Community Edition first; it provides the shared engine. Classic remains a separate game with its own pilots and plug-ins.";
        }else{
            heading="EV OVERRIDE";
            body="EV Override for Nova is a port of Ambrosia Software's EV Override to the EV Nova engine. Import EV Nova Community Edition first; it provides the shared engine. Override remains a separate game with its own pilots and plug-ins.";
        }

        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18),dp(16),dp(18),dp(12));
        panel.setBackground(panelBackground(0xFF071A2D));
        TextView titleView=new TextView(this);
        titleView.setText(heading);
        titleView.setTextColor(0xFF75DDFB);
        titleView.setTextSize(16);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setGravity(Gravity.CENTER);
        panel.addView(titleView,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(36)));
        TextView description=new TextView(this);
        description.setText(body);
        description.setTextColor(0xFFEAF3FA);
        description.setTextSize(14);
        description.setLineSpacing(dp(3),1f);
        description.setPadding(0,dp(10),0,dp(12));
        panel.addView(description,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));
        Button close=new Button(this);
        close.setText("CLOSE");
        close.setAllCaps(false);
        close.setTextColor(Color.WHITE);
        close.setBackground(panelBackground(0xFF174D72));
        panel.addView(close,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(44)));
        AlertDialog dialog=new AlertDialog.Builder(this).create();
        close.setOnClickListener(v->dialog.dismiss());
        dialog.setView(panel);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            int maxWidth=Math.min(getResources().getDisplayMetrics().widthPixels-dp(40),dp(520));
            dialog.getWindow().setLayout(maxWidth,LinearLayout.LayoutParams.WRAP_CONTENT);
        }
    }

    private void addMode(LinearLayout card,String title,String subtitle,String edition,boolean ready,int requestCode){
        LinearLayout tile=new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        // Let the cover absorb the available height. Fixed-height artwork plus
        // fixed-height controls overflowed the card on some handheld aspect ratios.
        tile.setPadding(dp(7),dp(4),dp(7),dp(4));
        tile.setClipChildren(true);
        tile.setClipToPadding(true);
        tile.setBackground(panelBackground(edition.equals(selectedEdition)?0xFF174766:0xFF112B43));
        tile.setFocusable(true);
        tile.setClickable(true);
        View.OnClickListener selectTile=v->{selectedEdition=edition;if(ready){launchGame(edition);}else{statusMessage=edition+" is not installed yet. Use IMPORT ZIP to add its game files.";showScreen();}};
        tile.setOnClickListener(selectTile);
        LinearLayout.LayoutParams tileParams=new LinearLayout.LayoutParams(
            0,LinearLayout.LayoutParams.MATCH_PARENT,1f);
        tileParams.leftMargin=dp(4);
        tileParams.rightMargin=dp(4);
        card.addView(tile,tileParams);

        ImageView cover=new ImageView(this);
        boolean revActive=title.equals("CLASSIC")&&hasRev()&&isRevEnabled();
        String coverFile=title.equals("NOVA")?"nova_cover.webp":title.equals("CLASSIC")?(revActive?"rev_cover.webp":"classic_cover.webp"):"override_cover.webp";
        Bitmap coverBitmap=loadLauncherBitmap(coverFile);
        if(coverBitmap==null && title.equals("CLASSIC")) coverBitmap=createClassicCoverBitmap();
        if(coverBitmap!=null){
            cover.setImageBitmap(coverBitmap);
            // rEVisited's supplied artwork is a wide composition with its title at the
            // lower centre. Centre-crop only this tile so the logo is enlarged and stays
            // readable in the portrait-ish cover area; keep the other editions uncropped.
            cover.setScaleType(revActive
                ? ImageView.ScaleType.CENTER_CROP
                : ImageView.ScaleType.FIT_CENTER);
        }else if(title.equals("CLASSIC")){
            cover.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            cover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF183D2B,0xFF06150F}));
            cover.setImageResource(android.R.drawable.ic_menu_compass);
            cover.setColorFilter(0xFF72F28A);
            cover.setContentDescription("Escape Velocity Classic cover artwork fallback");
        }else{
            cover.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            cover.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF173B5B,0xFF061321}));
        }
        GradientDrawable coverShape=new GradientDrawable();
        coverShape.setColor(0xFF071321);
        coverShape.setCornerRadius(dp(8));
        cover.setBackground(coverBitmap!=null?coverShape:cover.getBackground());
        cover.setForeground(panelBackground(Color.TRANSPARENT));
        cover.setClipToOutline(true);
        LinearLayout.LayoutParams coverParams=new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f);
        coverParams.bottomMargin=dp(2);
        if(revActive){
            // The rEV source cover is an in-game screenshot and contains no
            // reliable title lettering. Add a permanent title band over the art
            // rather than trying to crop a logo out of the screenshot.
            FrameLayout coverFrame=new FrameLayout(this);
            tile.addView(coverFrame,coverParams);
            coverFrame.addView(cover,new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.MATCH_PARENT));
            LinearLayout revTitleBand=new LinearLayout(this);
            revTitleBand.setOrientation(LinearLayout.VERTICAL);
            revTitleBand.setGravity(Gravity.CENTER);
            revTitleBand.setPadding(dp(6),dp(3),dp(6),dp(3));
            revTitleBand.setBackgroundColor(0xD9000914);
            TextView revTitle=new TextView(this);
            revTitle.setText("rEVisited");
            revTitle.setTextColor(0xFFEAF8FF);
            revTitle.setTextSize(20);
            revTitle.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD_ITALIC));
            revTitle.setShadowLayer(dp(5),0,0,0xFF20C9F5);
            revTitle.setGravity(Gravity.CENTER);
            revTitleBand.addView(revTitle,new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,dp(25)));
            TextView revSubtitle=new TextView(this);
            revSubtitle.setText("ESCAPE VELOCITY");
            revSubtitle.setTextColor(0xFF75DDFB);
            revSubtitle.setTextSize(9);
            revSubtitle.setTypeface(Typeface.DEFAULT_BOLD);
            revSubtitle.setLetterSpacing(0.16f);
            revSubtitle.setGravity(Gravity.CENTER);
            revTitleBand.addView(revSubtitle,new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,dp(14)));
            FrameLayout.LayoutParams bandParams=new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,dp(46),Gravity.BOTTOM);
            coverFrame.addView(revTitleBand,bandParams);
            coverFrame.setOnClickListener(selectTile);
        }else{
            tile.addView(cover,coverParams);
            cover.setOnClickListener(selectTile);
        }

        LinearLayout titleRow=new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        tile.addView(titleRow,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(20)));
        TextView label=new TextView(this);
        String displayTitle=title.equals("CLASSIC")&&revActive?"rEVisited"
            :title.equals("OVERRIDE")?"Override":title;
        label.setText(displayTitle+(ready?"  ✓":""));
        label.setTextColor(ready?0xFF8DE0B4:Color.WHITE);
        // Use a compact condensed face for the longer rEV name so the final "d"
        // remains visible beside the information icon on narrow handheld tiles.
        label.setTextSize((title.equals("CLASSIC")&&revActive)||title.equals("OVERRIDE")?10:12);
        label.setMaxLines(1);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setIncludeFontPadding(false);
        label.setTypeface(Typeface.create("sans-serif-condensed",Typeface.BOLD));
        titleRow.addView(label,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.MATCH_PARENT,1f));
        label.setOnClickListener(selectTile);
        TextView info=new TextView(this);
        info.setText("ⓘ");
        info.setTextColor(0xFF75DDFB);
        info.setTextSize(16);
        info.setGravity(Gravity.CENTER);
        info.setContentDescription("About "+title);
        info.setFocusable(true);
        info.setClickable(true);
        titleRow.addView(info,new LinearLayout.LayoutParams(dp(24),LinearLayout.LayoutParams.MATCH_PARENT));
        info.setOnClickListener(v->showModeInfo(title));
        TextView desc=new TextView(this);
        desc.setText(title.equals("CLASSIC")&&revActive?"Escape Velocity Revisited · enabled":subtitle);
        desc.setTextColor(0xFF9EB6C9);
        desc.setTextSize(8);
        desc.setMaxLines(2);
        desc.setGravity(Gravity.CENTER);
        desc.setIncludeFontPadding(false);
        tile.addView(desc,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,dp(24)));
        desc.setOnClickListener(selectTile);

    }


    /** Thin glowing cyan rails framing the heading and the panel deck. */
    private final class NeonRule extends View {
        private final Paint rail=new Paint(Paint.ANTI_ALIAS_FLAG);
        NeonRule(android.content.Context context){super(context);setLayerType(View.LAYER_TYPE_SOFTWARE,null);}
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            float y=getHeight()*.5f;
            rail.setStyle(Paint.Style.STROKE);
            rail.setStrokeWidth(dp(2));
            rail.setStrokeCap(Paint.Cap.SQUARE);
            rail.setShader(new android.graphics.LinearGradient(0,y,getWidth(),y,
                new int[]{0x0020C9F5,0xFF20C9F5,0xFF70E8FF,0xFF20C9F5,0x0020C9F5},
                null,android.graphics.Shader.TileMode.CLAMP));
            rail.setShadowLayer(dp(5),0,0,0xFF20BFFF);
            canvas.drawLine(0,y,getWidth(),y,rail);
            rail.clearShadowLayer();
            rail.setShader(null);
        }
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

    /** Illustrated vertical universe covers with distinct cinematic scenes. */
    private final class UniverseArt extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String universe;
        UniverseArt(android.content.Context c,String name){super(c);universe=name;}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);
            float w=getWidth(),h=getHeight();
            int top=universe.equals("NOVA")?0xFF164E83:universe.equals("CLASSIC")?0xFF56366F:0xFF176B65;
            int bottom=universe.equals("NOVA")?0xFF061426:universe.equals("CLASSIC")?0xFF160D25:0xFF061C25;
            p.setShader(new android.graphics.LinearGradient(0,0,w,h,top,bottom,android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(0,0,w,h,dp(7),dp(7),p);p.setShader(null);
            p.setShader(new android.graphics.RadialGradient(w*.48f,h*.43f,w*.72f,
                new int[]{universe.equals("CLASSIC")?0x887D4EA9:universe.equals("OVERRIDE")?0x8854CDB8:0x8850BCEB,0x00305080},
                null,android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,p);p.setShader(null);
            for(int i=0;i<34;i++){
                float x=((i*37+13)%101)/101f*w, y=((i*53+7)%97)/97f*h;
                p.setColor(i%7==0?0xFFFFFFFF:0xFF9BCBEA);
                c.drawCircle(x,y,dp(i%7==0?1.25f:.65f),p);
            }
            int planet=universe.equals("CLASSIC")?0xFFB88AD7:universe.equals("OVERRIDE")?0xFF61D0A6:0xFF49BFEA;
            float cx=w*.70f,cy=h*.34f,r=Math.min(w,h)*.30f;
            p.setColor(0x553EC7F5);c.drawCircle(cx,cy,r*1.22f,p);
            p.setColor(planet);c.drawCircle(cx,cy,r,p);
            p.setShader(new android.graphics.LinearGradient(cx-r,cy-r,cx+r,cy+r,
                0x00FFFFFF,0xAA061020,android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(cx,cy,r,p);p.setShader(null);
            p.setColor(0x5579D7EF);p.setStrokeWidth(dp(2));
            c.drawArc(cx-r*.86f,cy-r*.65f,cx+r*.86f,cy+r*.65f,195,145,false,p);
            c.save();c.translate(w*.34f,h*.63f);c.rotate(-18);
            Path ship=new Path();
            ship.moveTo(0,-h*.23f);ship.lineTo(w*.105f,h*.11f);ship.lineTo(w*.025f,h*.065f);
            ship.lineTo(0,h*.14f);ship.lineTo(-w*.025f,h*.065f);ship.lineTo(-w*.105f,h*.11f);ship.close();
            p.setColor(0xFFE1EDF7);c.drawPath(ship,p);
            p.setColor(0xFF607F9B);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.2f));c.drawPath(ship,p);p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF3DCBF5);c.drawOval(-w*.023f,-h*.045f,w*.023f,h*.025f,p);
            p.setColor(0xFFFFB45F);c.drawOval(-w*.018f,h*.12f,w*.018f,h*.22f,p);
            c.restore();
            p.setColor(0x99030B17);c.drawRect(0,h*.78f,w,h,p);
            p.setColor(Color.WHITE);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(dp(11));
            c.drawText(universe,dp(6),h*.91f,p);
            p.setColor(0xFF9CCDEB);p.setTextSize(dp(6.5f));p.setTypeface(Typeface.DEFAULT);
            c.drawText(universe.equals("NOVA")?"COMMUNITY EDITION":universe.equals("CLASSIC")?"THE ORIGINAL FRONTIER":"NEW FRONTIERS",dp(6),h*.97f,p);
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
            super.onDraw(c);
            // Keep the view background and cyan stroke visible: paint the space scene inside its frame.
            c.save();
            float inset=dp(4);c.translate(inset,inset);
            float w=getWidth()-inset*2,h=getHeight()-inset*2;
            c.clipRect(0,0,w,h);
            p.setShader(new android.graphics.LinearGradient(0,0,w,h,0xFF102C4A,0xFF020711,android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(0,0,w,h,dp(24),dp(24),p);p.setShader(null);
            p.setShader(new android.graphics.RadialGradient(w*.55f,h*.40f,Math.max(w,h)*.72f,
                new int[]{0x884B2C78,0x44306D91,0x00030A16},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawRect(0,0,w,h,p);p.setShader(null);
            for(int i=0;i<stars.length;i+=2){
                p.setColor(i%8==0?0xFFE4F5FF:0xFF7296B5);
                float x=stars[i]*w;
                float y=((stars[i+1]+drift*.42f)%1f)*h;
                float twinkle=(float)(0.55+0.45*Math.sin((drift*6.28318)+(i*1.7))*0.5+0.22);
                p.setAlpha((int)(255*Math.min(1f,twinkle)));
                c.drawCircle(x,y,dp(i%8==0?1.8f:1f),p);
            }
            p.setAlpha(255);
            float pr=Math.min(w,h)*.235f,px=w*.72f,py=h*.30f;
            p.setColor(0x6649BCEB);c.drawCircle(px,py,pr*1.16f,p);
            p.setShader(new android.graphics.RadialGradient(px-pr*.25f,py-pr*.25f,pr*1.7f,
                new int[]{0xFF3F8CB5,0xFF17466F,0xFF071629},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(px,py,pr,p);p.setShader(null);
            p.setColor(0x557ED4E8);p.setStrokeWidth(dp(2));
            c.drawArc(px-pr*.92f,py-pr*.55f,px+pr*.92f,py+pr*.55f,195,145,false,p);
            p.setColor(0x8875C9E7);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(3));
            c.drawOval(px-pr*1.6f,py-pr*.48f,px+pr*1.6f,py+pr*.48f,p);p.setStyle(Paint.Style.FILL);
            c.save();c.translate(w*.40f,h*.55f);c.rotate(-20);
            Path hull=new Path();hull.moveTo(0,-h*.22f);hull.lineTo(w*.075f,h*.07f);
            hull.lineTo(w*.16f,h*.16f);hull.lineTo(w*.055f,h*.12f);
            hull.lineTo(0,h*.19f);hull.lineTo(-w*.055f,h*.12f);
            hull.lineTo(-w*.16f,h*.16f);hull.lineTo(-w*.075f,h*.07f);hull.close();
            p.setColor(0xFFCFDCE8);c.drawPath(hull,p);
            p.setColor(0xFF526C86);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(1.5f));c.drawPath(hull,p);p.setStyle(Paint.Style.FILL);
            Path wing=new Path();wing.moveTo(-w*.055f,h*.02f);wing.lineTo(-w*.18f,h*.18f);wing.lineTo(-w*.06f,h*.12f);wing.close();
            c.drawPath(wing,p);wing.reset();wing.moveTo(w*.055f,h*.02f);wing.lineTo(w*.18f,h*.18f);wing.lineTo(w*.06f,h*.12f);wing.close();c.drawPath(wing,p);
            p.setColor(0xFF4DCDF5);c.drawOval(-w*.027f,-h*.085f,w*.027f,h*.015f,p);
            p.setColor(0xFFFFC078);c.drawOval(-dp(4),h*.15f,dp(4),h*.27f,p);
            p.setColor(0x8846CFFF);c.drawOval(-dp(9),h*.16f,dp(9),h*.30f,p);
            p.setColor(0xFF8099AF);p.setStrokeWidth(dp(1));
            c.drawLine(-w*.07f,h*.09f,-w*.025f,h*.13f,p);c.drawLine(w*.07f,h*.09f,w*.025f,h*.13f,p);
            c.restore();
            p.setColor(0xAA020915);c.drawRect(0,h*.82f,w,h,p);
            p.setColor(0xFFE8F4FF);p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.DEFAULT_BOLD);p.setTextSize(dp(17));
            c.drawText("THE FRONTIER AWAITS",w*.5f,h*.89f,p);
            p.setColor(0xFF69C9F2);p.setTextSize(dp(10));p.setTypeface(Typeface.DEFAULT);
            c.drawText("A NEW JOURNEY BEGINS",w*.5f,h*.935f,p);
            p.setColor(0xFFE8F4FF);p.setTextSize(dp(8));p.setTypeface(Typeface.DEFAULT_BOLD);
            c.drawText("Developed by Beano299",w*.5f,h*.965f,p);
            c.restore();
            // Keep the cyan frame visible above the space artwork.
            p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));
            p.setColor(0xFF20C9F5);p.setShadowLayer(dp(6),0,0,0xFF20BFFF);
            c.drawRoundRect(dp(1),dp(1),getWidth()-dp(1),getHeight()-dp(1),dp(10),dp(10),p);
            p.clearShadowLayer();p.setStyle(Paint.Style.FILL);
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


    /** Display numbered ZIP/install guidance as one information panel, not separate button-like rows. */
    private void showPluginInstructionMenu(String heading,String[] labels,Runnable[] actions,int infoCount){
        LinearLayout panel=new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(18),dp(14),dp(18),dp(14));
        panel.setBackground(panelBackground(0xFF071A2D));
        TextView title=new TextView(this);
        title.setText(heading);
        title.setTextColor(0xFF75DDFB);
        title.setTextSize(17);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0,0,0,dp(12));
        panel.addView(title,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,dp(42)));

        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout information=new LinearLayout(this);
        information.setOrientation(LinearLayout.VERTICAL);
        information.setPadding(dp(14),dp(8),dp(14),dp(8));
        information.setBackground(panelBackground(0xFF103653));
        for(int i=0;i<Math.min(infoCount,labels.length);i++){
            TextView point=new TextView(this);
            point.setText(labels[i]);
            point.setTextColor(0xFFEAF3FA);
            point.setTextSize(14);
            point.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
            point.setPadding(0,dp(6),0,dp(6));
            point.setLineSpacing(dp(2),1f);
            information.addView(point,new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        body.addView(information,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog=new AlertDialog.Builder(this).create();
        for(int i=infoCount;i<labels.length;i++){
            final int index=i;
            if(actions[i]==null)continue;
            Button action=new Button(this);
            action.setText(labels[i]);
            action.setAllCaps(false);
            action.setTextColor(Color.WHITE);
            action.setTextSize(14);
            action.setGravity(Gravity.CENTER);
            action.setBackground(panelBackground(i==labels.length-1?0xFF263F57:0xFF174D72));
            LinearLayout.LayoutParams actionParams=new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,dp(46));
            actionParams.topMargin=dp(7);
            body.addView(action,actionParams);
            action.setOnClickListener(v->{dialog.dismiss();actions[index].run();});
        }
        ScrollView scroll=new ScrollView(this);
        scroll.setFillViewport(false);
        scroll.setVerticalScrollBarEnabled(true);
        scroll.addView(body,new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT,ScrollView.LayoutParams.WRAP_CONTENT));
        panel.addView(scroll,new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,0,1f));

        int screenHeight=getResources().getDisplayMetrics().heightPixels;
        int maxHeight=(int)(screenHeight*0.78f);
        int contentHeight=dp(12);
        for(int i=0;i<Math.min(infoCount,labels.length);i++)contentHeight+=menuItemHeight(labels[i]);
        contentHeight+=dp(Math.max(0,infoCount-1)*3);
        for(int i=infoCount;i<labels.length;i++)if(actions[i]!=null)contentHeight+=dp(53);
        int panelHeight=Math.min(maxHeight,dp(14+42+14)+contentHeight);
        dialog.setView(panel);
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
        if(dialog.getWindow()!=null){
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            dialog.getWindow().setLayout(
                Math.min(getResources().getDisplayMetrics().widthPixels-dp(48),dp(560)),
                panelHeight);
        }
    }

    private void showPluginInspection(Uri uri,PluginZipInspector.Result result){
        if(result.scenarioPackage){
            String name=result.scenarioName==null||result.scenarioName.isEmpty()?"This archive":result.scenarioName;
            showPluginInstructionMenu("COMPLETE GAME SCENARIO",
                new String[]{
                    "1. Archive: "+name,
                    "2. This is a complete EV Nova-engine scenario package, not an ordinary plug-in.",
                    "3. Import it using the EV Classic or EV Override edition importer.",
                    "4. Evidence: "+shortPluginEvidence(result.evidence),
                    "5. Back to Plug-in Manager"},
                new Runnable[]{null,null,null,null,()->showPluginHome()},4);
            return;
        }
        if(result.rezFiles==0){
            showPluginInstructionMenu("ZIP INSPECTION — NOT A PLUG-IN",
                new String[]{
                    "1. Result: no .rez resource files were found.",
                    "2. This archive cannot be installed as an Escape Velocity plug-in.",
                    "3. Inspection evidence: "+shortPluginEvidence(result.evidence),
                    "4. Back to Plug-in Manager"},
                new Runnable[]{null,null,null,()->showPluginHome()},3);
            return;
        }
        String target=result.isKnown()?result.edition:"Not identified — choose manually";
        showPluginInstructionMenu("PLUG-IN ZIP INSPECTION",
            new String[]{
                "1. Detected game: "+target,
                "2. Detection confidence: "+result.confidence,
                "3. ZIP entries: "+result.entries,
                "4. .rez resource files: "+result.rezFiles,
                "5. Inspection evidence: "+shortPluginEvidence(result.evidence),
                "6. Older plug-ins may not contain edition metadata. Nothing is installed until you confirm the target game.",
                result.isKnown()?"7. CONTINUE TO INSTALL":"7. CHOOSE GAME",
                "8. Cancel"},
            new Runnable[]{
                null,null,null,null,null,null,
                ()->{if(result.isKnown())confirmPluginInstall(uri,result.edition,result.confidence);else choosePluginTarget(uri);},
                ()->showPluginHome()},6);
    }

    private String shortPluginEvidence(String evidence){
        if(evidence==null||evidence.trim().isEmpty())return "No additional ZIP evidence was available.";
        String value=evidence.replaceAll("\\s+"," ").trim();
        return value.length()>180?value.substring(0,177)+"…":value;
    }

    /** Keep longer inspection explanations readable while matching the launcher's dark cyan theme. */
    private void showPluginNotice(String title,String message,String positive,Runnable action){
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setMessage(message)
            .setPositiveButton(positive,(d,w)->{if(action!=null)action.run();})
            .setNegativeButton("CANCEL",(d,w)->showPluginHome()).create();
        dialog.setOnShowListener(d->{
            int cyan=0xFF75DDFB;
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(cyan);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(0xFFB8D9E8);
            android.widget.TextView messageView=dialog.findViewById(android.R.id.message);
            if(messageView!=null){messageView.setTextColor(Color.WHITE);messageView.setTextSize(16);}
        });
        dialog.show();
        dialog.getWindow().setBackgroundDrawable(panelBackground(0xFF071B2B));
    }
    private void choosePluginTarget(Uri uri){
        showStyledMenu("WHICH GAME IS THIS PLUG-IN FOR?",
            new String[]{"1. EV Nova","2. EV Classic (including optional rEV)","3. EV Override","4. Cancel"},
            new Runnable[]{
                ()->confirmPluginInstall(uri,NOVA,"Manually selected"),
                ()->confirmPluginInstall(uri,CLASSIC,"Manually selected"),
                ()->confirmPluginInstall(uri,OVERRIDE,"Manually selected"),
                ()->showPluginHome()});
    }
    private void confirmPluginInstall(Uri uri,String edition,String confidence){
        showPluginInstructionMenu("INSTALL PLUG-IN",
            new String[]{
                "1. Target game: "+edition,
                "2. Detection: "+confidence,
                "3. Install location: this game's own Plug-ins folder.",
                "4. Existing files will not be overwritten. The plug-in will be enabled after installation.",
                "5. INSTALL PLUG-IN",
                "6. Cancel"},
            new Runnable[]{
                null,null,null,null,
                ()->{
                    statusMessage="Installing plug-in for "+edition+"…";showScreen();
                    new Thread(()->{
                        try{
                            String result=installPluginZip(uri,edition);
                            if(result.startsWith("INSTALL_REVIEW\n")){
                                String details=result.substring("INSTALL_REVIEW\n".length());
                                int split=details.indexOf('\n');
                                String plugin=split<0?details:details.substring(0,split);
                                String report=split<0?"":details.substring(split+1);
                                java.util.ArrayList<String> proposedOrder=readPluginOrder(edition);
                                proposedOrder.add(plugin);
                                java.util.List<String> conflicting=PluginRezScanner.conflictingPlugins(
                                    new File(editionFolder(edition),"Plugins"),proposedOrder);
                                conflicting.remove(plugin);
                                String conflictNames=String.join(", ",conflicting);
                                runOnUiThread(()->{
                                    boolean incomplete=report.startsWith("RESOURCE SCAN INCOMPLETE");
                                    String message;
                                    if(!conflictNames.isEmpty()){
                                        message="A conflict was detected with: "+conflictNames+". The plug-in has been installed successfully and will be left disabled.";
                                    }else if(incomplete){
                                        message="The plug-in could not be fully checked for conflicts. It has been installed successfully and will be left disabled.";
                                    }else{
                                        message="A conflict was detected. The plug-in has been installed successfully and will be left disabled.";
                                    }
                                    showStyledMenu("PLUG-IN INSTALLED",
                                        new String[]{message,"Back to installed plug-ins"},
                                        new Runnable[]{null,()->showPluginManager(edition)});
                                });
                            }else{
                                statusMessage=result;
                                runOnUiThread(this::showScreen);
                            }
                        }catch(Exception e){
                            statusMessage="Plug-in installation failed: "+e.getMessage();
                            runOnUiThread(this::showScreen);
                        }
                    },"EVNova-Plugin-Install").start();
                },
                ()->showPluginHome()},4);
    }

    /** Fingerprint the complete set of .rez payloads, independent of ZIP filename or wrapper folder. */
    private String rezSetFingerprint(File root)throws Exception{
        java.util.ArrayList<File> rezFiles=new java.util.ArrayList<>();
        collectRezFiles(root,root.getCanonicalFile(),rezFiles);
        if(rezFiles.isEmpty())return null;
        if(rezFiles.size()>5000)throw new Exception("Too many .rez files to check for duplicates safely.");
        java.util.ArrayList<String> hashes=new java.util.ArrayList<>();
        long total=0;
        for(File file:rezFiles){
            total+=file.length();
            if(total>2147483648L)throw new Exception("The plug-in's combined .rez files exceed the 2 GiB fingerprint safety limit.");
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream in=new BufferedInputStream(new FileInputStream(file))){
                byte[] buffer=new byte[65536];int n;
                while((n=in.read(buffer))!=-1)digest.update(buffer,0,n);
            }
            StringBuilder hex=new StringBuilder();
            for(byte value:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",value&0xff));
            hashes.add(hex.toString());
        }
        java.util.Collections.sort(hashes);
        MessageDigest combined=MessageDigest.getInstance("SHA-256");
        for(String hash:hashes)combined.update(hash.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        StringBuilder result=new StringBuilder();
        for(byte value:combined.digest())result.append(String.format(Locale.ROOT,"%02x",value&0xff));
        return hashes.size()+":"+result.toString();
    }

    private void collectRezFiles(File current,File canonicalRoot,java.util.List<File> output)throws Exception{
        if(java.nio.file.Files.isSymbolicLink(current.toPath()))
            throw new Exception("A linked path was found inside a plug-in folder.");
        File canonical=current.getCanonicalFile();
        if(!canonical.toPath().startsWith(canonicalRoot.toPath()))
            throw new Exception("A linked path points outside the plug-in folder.");
        if(current.isDirectory()){
            File[] children=current.listFiles();
            if(children==null)throw new Exception("Cannot read the plug-in files for duplicate checking.");
            java.util.Arrays.sort(children,(a,b)->a.getName().compareToIgnoreCase(b.getName()));
            for(File child:children)collectRezFiles(child,canonicalRoot,output);
        }else if(current.isFile()&&current.getName().toLowerCase(Locale.ROOT).endsWith(".rez")){
            output.add(current);
        }
    }

    private String findInstalledDuplicate(File plugins,String fingerprint)throws Exception{
        File[] installed=plugins.listFiles();
        if(installed==null)return null;
        for(File candidate:installed){
            if(!candidate.isDirectory())continue;
            String existing=rezSetFingerprint(candidate);
            if(fingerprint.equals(existing))return candidate.getName();
        }
        return null;
    }

    private String installPluginZip(Uri uri,String edition)throws Exception{
        File temp=new File(getCacheDir(),"plugin-inspect-install");deleteTree(temp);
        if(!temp.mkdirs())throw new Exception("Cannot prepare the temporary import folder.");
        try{
            extractZip(uri,temp);
            if(!containsSuffix(temp,".rez"))throw new Exception("No .rez resource files were found.");
            File plugins=new File(editionFolder(edition),"Plugins");
            if(!plugins.exists()&&!plugins.mkdirs())throw new Exception("Cannot create this game's Plug-ins folder.");
            String fingerprint=rezSetFingerprint(temp);
            String duplicate=findInstalledDuplicate(plugins,fingerprint);
            if(duplicate!=null)return "This plug-in is already installed for "+edition+" as \""+duplicate+"\". No files were copied and the existing plug-in was left unchanged.";
            String raw=displayName(uri);
            if(raw==null||raw.trim().isEmpty())raw="Imported Plug-in";
            int slash=raw.lastIndexOf('/');if(slash>=0)raw=raw.substring(slash+1);
            raw=raw.replaceAll("(?i)\\.zip$","").replaceAll("[^A-Za-z0-9 _().-]","_").trim();
            if(raw.isEmpty())raw="Imported Plug-in";
            File destination=new File(plugins,raw);int suffix=2;
            while(destination.exists())destination=new File(plugins,raw+" ("+(suffix++)+")");
            copyTree(temp,destination);
            java.util.ArrayList<String> proposedOrder=readPluginOrder(edition);
            proposedOrder.add(destination.getName());
            String automaticReport=PluginRezScanner.conflictReport(plugins,proposedOrder);
            if(automaticReport.startsWith("DETECTED RESOURCE OVERLAPS")
                    ||automaticReport.startsWith("RESOURCE SCAN INCOMPLETE")){
                // Do not silently activate a plug-in that conflicts or could not be fully scanned.
                // The install screen will present the report and let the user explicitly opt in.
                return "INSTALL_REVIEW\n"+destination.getName()+"\n"+automaticReport;
            }
            try{enablePluginForEdition(edition,destination.getName());}
            catch(Exception e){deleteTree(destination);throw e;}
            return "Installed and automatically checked and enabled "+destination.getName()+" for "+edition+". No resource overlaps were detected. Restart the game to load it.";
        }finally{deleteTree(temp);}
    }
    private void copyTree(File source,File destination)throws Exception{
        if(source.isDirectory()){
            if(!destination.exists()&&!destination.mkdirs())throw new Exception("Cannot create "+destination.getName()+".");
            File[] children=source.listFiles();if(children==null)throw new Exception("Cannot read extracted plug-in files.");
            for(File child:children)copyTree(child,new File(destination,child.getName()));
        }else copyFile(source,destination);
    }
    private void enablePluginForEdition(String edition,String pluginName)throws Exception{
        File config=new File(editionFolder(edition),"edition.json");
        java.util.LinkedHashSet<String> selected=new java.util.LinkedHashSet<>();
        if(config.isFile()){
            try(InputStream in=new FileInputStream(config);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)bytes.write(b,0,n);
                org.json.JSONArray old=new org.json.JSONObject(bytes.toString("UTF-8")).optJSONArray("plugins");
                if(old!=null)for(int i=0;i<old.length();i++){String value=old.optString(i,null);if(value!=null)selected.add(value);}
            }catch(Exception e){throw new Exception("Could not read the existing plug-in settings; no settings were changed.");}
        }
        selected.add(pluginName);
        org.json.JSONArray array=new org.json.JSONArray();for(String name:selected)array.put(name);
        org.json.JSONObject json=config.isFile()
            ?new org.json.JSONObject(new String(readAllBytes(config),"UTF-8"))
            :new org.json.JSONObject();
        json.put("plugins",array);
        File parent=config.getParentFile();if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create game settings folder.");
        try(Writer out=new OutputStreamWriter(new FileOutputStream(config),java.nio.charset.StandardCharsets.UTF_8)){out.write(json.toString(2));out.write("\n");}
    }

    private void chooseZip(int requestCode){
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/zip");startActivityForResult(intent,requestCode);
    }
    @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
        super.onActivityResult(requestCode,resultCode,data);
        if(resultCode!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(requestCode==PICK_PLUGIN){
            statusMessage="Inspecting plug-in ZIP…";showScreen();
            new Thread(()->{
                try{
                    PluginZipInspector.Result result=PluginZipInspector.inspect(getContentResolver().openInputStream(uri));
                    runOnUiThread(()->showPluginInspection(uri,result));
                }catch(Exception e){
                    statusMessage="Plug-in inspection failed: "+e.getMessage();
                    runOnUiThread(this::showScreen);
                }
            },"EVNova-Plugin-Inspect").start();
            return;
        }
        if(requestCode==PICK_MAP||requestCode==PICK_OVERRIDE_MAP||requestCode==PICK_CLASSIC_MAP||requestCode==PICK_TRADERS_MAP){
            final String map=mapForRequest(requestCode);
            statusMessage="Importing galaxy map…";showScreen();
            new Thread(()->{
                try{
                    File destination=mapFile(map);
                    File parent=destination.getParentFile();
                    if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create the Maps folder.");
                    try(InputStream in=new BufferedInputStream(getContentResolver().openInputStream(uri));
                        OutputStream out=new BufferedOutputStream(new FileOutputStream(destination))){
                        if(in==null)throw new Exception("Cannot read the selected map.");
                        byte[] buffer=new byte[32768];int n;
                        while((n=in.read(buffer))!=-1)out.write(buffer,0,n);
                    }
                    if(!hasMap(map))throw new Exception("The selected map file is empty.");
                    statusMessage="Map saved: "+destination.getName();
                }catch(Exception e){statusMessage="Map import failed: "+e.getMessage();}
                runOnUiThread(this::showScreen);
            },"EVNova-Map-Import").start();
            return;
        }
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
            new Thread(()->{try{statusMessage=importPilots(data);}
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
                    File root=userFolder();if(!root.exists()&&!root.mkdirs())throw new Exception("Cannot create the game folder.");
                    // The supplied Classic and Override archives already contain
                    // their edition-named root directory; extract beside it, not
                    // inside a second directory with the same name.
                    extractZip(uri,root);
                    normalizeEditionFolder(edition);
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


    /** Copy the native game's diagnostic log from shared app-private storage. */
    private void copyRuntimeDiagnostics(){
        File log=new File(userFolder(),"Diagnostics/evnova-runtime.log");
        if(!log.isFile()||log.length()==0){
            new AlertDialog.Builder(this).setTitle("Runtime diagnostics")
                .setMessage("No runtime log is available yet. Launch a game, load a pilot, open a gameplay menu, then return to the launcher and try again.")
                .setPositiveButton("OK",null).show();
            return;
        }
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(log),java.nio.charset.StandardCharsets.UTF_8))){
            StringBuilder report=new StringBuilder();String line;
            while((line=reader.readLine())!=null){
                if(report.length()>500000)throw new Exception("The diagnostic log is unexpectedly large. Please try again after restarting the game.");
                report.append(line).append('\n');
            }
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(clipboard==null)throw new Exception("Android clipboard is unavailable.");
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("EV Nova runtime diagnostics",report.toString()));
            new AlertDialog.Builder(this).setTitle("Runtime diagnostics copied")
                .setMessage("The native runtime log has been copied. Paste it into this ChatGPT conversation.")
                .setPositiveButton("OK",null).show();
        }catch(Exception e){
            new AlertDialog.Builder(this).setTitle("Could not copy diagnostics")
                .setMessage(e.getMessage()).setPositiveButton("OK",null).show();
        }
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

    /** Copies the selected .plt files into the chosen game and returns a summary. */
    private String importPilots(Intent data)throws Exception{
        java.util.ArrayList<Uri> selected=new java.util.ArrayList<>();
        if(data.getClipData()!=null){
            android.content.ClipData clip=data.getClipData();
            for(int i=0;i<clip.getItemCount();i++)if(clip.getItemAt(i).getUri()!=null)selected.add(clip.getItemAt(i).getUri());
        }else if(data.getData()!=null)selected.add(data.getData());
        if(selected.isEmpty())throw new Exception("No files were selected.");
        final String edition=pilotEdition;
        File pilots=new File(editionFolder(edition),"Pilots");
        if(!pilots.exists()&&!pilots.mkdirs())throw new Exception("Cannot create the pilot folder for "+edition+".");
        File backups=new File(editionFolder(edition),"Pilot Backups");
        int imported=0;
        java.util.ArrayList<String> skipped=new java.util.ArrayList<>(), failed=new java.util.ArrayList<>();
        for(Uri source:selected){
            String name=displayName(source);
            if(name==null||name.length()<5||!name.toLowerCase(Locale.ROOT).endsWith(".plt")
                    ||name.contains("/")||name.contains("\\")){
                skipped.add(name==null?"unnamed file":name);
                continue;
            }
            try{importPilot(source,name,pilots,backups);imported++;}
            catch(Exception e){failed.add(name+" ("+e.getMessage()+")");}
        }
        StringBuilder summary=new StringBuilder("Imported "+imported+" pilot(s) into "+edition+".");
        if(!failed.isEmpty())summary.append(" Failed: ").append(android.text.TextUtils.join(", ",failed)).append(".");
        if(!skipped.isEmpty())summary.append(" Skipped non-.plt files: ").append(android.text.TextUtils.join(", ",skipped)).append(".");
        if(imported==0)throw new Exception(summary.toString());
        return summary.toString();
    }

    /** Stages one pilot first, so a failed read never damages the existing save. */
    private void importPilot(Uri source,String name,File pilots,File backups)throws Exception{
        // The game treats names as Windows does: reuse a save that differs only in case.
        File destination=new File(pilots,name);
        if(!destination.exists()){
            File[] existing=pilots.listFiles();
            if(existing!=null)for(File f:existing)if(f.getName().equalsIgnoreCase(name)){destination=f;break;}
        }
        File staged=File.createTempFile(".import-",".tmp",pilots);
        try{
            InputStream raw=getContentResolver().openInputStream(source);
            if(raw==null)throw new Exception("cannot read the file");
            try(InputStream in=new BufferedInputStream(raw);
                OutputStream out=new BufferedOutputStream(new FileOutputStream(staged))){
                copyStream(in,out);
            }
            if(staged.length()==0)throw new Exception("the file is empty");
            if(destination.exists()){
                if(!backups.exists()&&!backups.mkdirs())throw new Exception("cannot create a safety backup folder");
                copyFile(destination,new File(backups,destination.getName()+"."+System.currentTimeMillis()+".bak"));
            }
            if(!staged.renameTo(destination))throw new Exception("cannot save the pilot");
        }finally{
            if(staged.exists())staged.delete();
        }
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
        // Bound archive expansion as well as path traversal: a small ZIP must not be
        // able to exhaust the app's private storage or memory during import.
        final int maxEntries=20000;
        final long maxEntryBytes=536870912L; // 512 MiB
        final long maxTotalBytes=2147483648L; // 2 GiB
        final int maxPathLength=1024;
        if(!destination.exists()&&!destination.mkdirs())throw new Exception("Cannot create the destination folder.");
        File root=destination.getCanonicalFile();byte[] buffer=new byte[65536];
        int entries=0;long totalBytes=0;
        java.util.HashSet<String> paths=new java.util.HashSet<>();
        InputStream raw=getContentResolver().openInputStream(uri);if(raw==null)throw new Exception("Cannot open selected ZIP.");
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
            ZipEntry entry;while((entry=zip.getNextEntry())!=null){
                if(++entries>maxEntries)throw new Exception("The ZIP contains too many files to import safely.");
                String name=entry.getName().replace('\\','/');
                if(name.length()==0||name.length()>maxPathLength||name.indexOf('\0')>=0
                        ||name.startsWith("/")||name.matches("^[A-Za-z]:.*"))
                    throw new Exception("Unsafe or excessively long path in ZIP.");
                String[] parts=name.split("/",-1);
                for(String part:parts)if("..".equals(part)||".".equals(part))
                    throw new Exception("Unsafe path in ZIP.");
                File out=new File(root,name).getCanonicalFile();
                if(!out.toPath().startsWith(root.toPath()))throw new Exception("Unsafe path in ZIP.");
                String key=out.getPath();
                if(!paths.add(key))throw new Exception("The ZIP contains duplicate file paths.");
                if(entry.isDirectory()){
                    if(!out.exists()&&!out.mkdirs())throw new Exception("Cannot create game folder.");
                    while(zip.read(buffer)!=-1){}
                }else{
                    File parent=out.getParentFile();if(parent!=null&&!parent.exists()&&!parent.mkdirs())throw new Exception("Cannot create game folder.");
                    long entryBytes=0;
                    try(BufferedOutputStream file=new BufferedOutputStream(new FileOutputStream(out))){
                        int n;while((n=zip.read(buffer))!=-1){
                            entryBytes+=n;totalBytes+=n;
                            if(entryBytes>maxEntryBytes)throw new Exception("A file in this ZIP is too large to import safely.");
                            if(totalBytes>maxTotalBytes)throw new Exception("The expanded ZIP is too large to import safely.");
                            file.write(buffer,0,n);
                        }
                    }
                }
                zip.closeEntry();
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
    private void enableRevPlugin()throws Exception{setRevEnabled(true);}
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
        // Classic and Override are separate selectable games, but both use the
        // imported EV Nova Community Edition as their shared engine.
        if((CLASSIC.equals(edition)||OVERRIDE.equals(edition))&&!hasGameFiles()){
            new AlertDialog.Builder(this)
                .setTitle("EV Nova engine required")
                .setMessage((CLASSIC.equals(edition)?"EV Classic":"EV Override")
                    +" uses the EV Nova Community Edition engine. Import EV Nova once; "
                    +"then you can launch this game directly from its own launcher tile.")
                .setPositiveButton("IMPORT EV NOVA",(dialog,which)->chooseZip(PICK_NOVA))
                .setNegativeButton("NOT NOW",(dialog,which)->showScreen())
                .show();
            return;
        }
        String resourceReport=PluginRezScanner.conflictReport(
            new File(editionFolder(edition),"Plugins"),readPluginOrder(edition));
        if(resourceReport.startsWith("DETECTED RESOURCE OVERLAPS")
                ||resourceReport.startsWith("RESOURCE SCAN INCOMPLETE")){
            showPluginPrompt("RESOURCE CHECK BEFORE LAUNCH",
                resourceReport+"\n\nThe game may resolve overlapping resources according to its own precedence rules. Launch anyway?",
                "CANCEL","LAUNCH ANYWAY",
                ()->showScreen(),
                ()->startGameActivity(edition));
            return;
        }
        startGameActivity(edition);
    }

    private void startGameActivity(String edition){
        Intent intent=new Intent(this,EVNovaActivity.class);
        intent.putExtra("evnova.edition",edition);
        startActivity(intent);
        // Keep this launcher underneath the game so Return to Launcher can come back here.
    }

    /** Cinematic branded opening shown before the existing universe launcher. */
    private final class IntroSplashView extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long started=System.currentTimeMillis();
        private final Random random=new Random(299);
        private final float[] starX=new float[360], starY=new float[360], starR=new float[360], starPhase=new float[360];
        private final Path planetLand=new Path();
        private final Path ship=new Path();

        IntroSplashView(android.content.Context context){
            super(context);
            setLayerType(View.LAYER_TYPE_SOFTWARE,null);
            for(int i=0;i<starX.length;i++){
                starX[i]=random.nextFloat()*1600f;
                starY[i]=random.nextFloat()*900f;
                starR[i]=0.45f+random.nextFloat()*1.65f;
                starPhase[i]=random.nextFloat()*6.28f;
            }
            setOnTouchListener((v,event)->{
                if(event.getAction()==MotionEvent.ACTION_DOWN){finishIntroScreen();return true;}
                return true;
            });
        }

        private void glow(Canvas c,float x,float y,float radius,int color){
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.RadialGradient(x,y,radius,
                new int[]{color, color&0x00FFFFFF},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(x,y,radius,p);p.setShader(null);
        }

        private void text(Canvas c,String value,float x,float y,float size,int color,boolean bold,boolean italic){
            p.setShader(null);p.setStyle(Paint.Style.FILL);p.setColor(color);p.setTextSize(size);
            p.setTypeface(Typeface.create("sans-serif",(bold?Typeface.BOLD:Typeface.NORMAL)|(italic?Typeface.ITALIC:0)));
            p.setTextAlign(Paint.Align.CENTER);p.clearShadowLayer();
            c.drawText(value,x,y,p);
        }

        private void line(Canvas c,float x1,float y1,float x2,float y2,int color,float width){
            p.setShader(null);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);
            p.setStrokeCap(Paint.Cap.ROUND);p.setColor(color);c.drawLine(x1,y1,x2,y2,p);
        }

        private void drawNebula(Canvas c){
            glow(c,1040,330,620,0x30205DEB);
            glow(c,1290,690,470,0x2831A9E8);
            glow(c,690,720,390,0x203D5BCE);
            glow(c,1490,190,340,0x302D72C7);
            glow(c,910,260,245,0x1833D6E8);
            // Fine illuminated dust gives the clouds depth without obscuring the logo.
            for(int i=0;i<75;i++){
                float x=610+randomValue(i,17)*870;
                float y=90+randomValue(i,31)*720;
                float r=1.2f+randomValue(i,47)*4.5f;
                p.setStyle(Paint.Style.FILL);p.setColor(0x1439BFEF);c.drawCircle(x,y,r,p);
            }
        }

        private float randomValue(int n,int seed){
            double v=Math.sin((n+1)*12.9898+seed*78.233)*43758.5453;
            return (float)(v-Math.floor(v));
        }

        private void drawPlanet(Canvas c){
            // Large atmospheric world, deliberately cropped by the left edge.
            p.setShader(new android.graphics.RadialGradient(110,490,575,
                new int[]{0xFF244C78,0xFF142F56,0xFF08172F,0xFF030B1B},
                new float[]{0f,0.58f,0.86f,1f},android.graphics.Shader.TileMode.CLAMP));
            p.setStyle(Paint.Style.FILL);c.drawCircle(-115,520,555,p);p.setShader(null);
            c.save();
            Path clip=new Path();clip.addCircle(-115,520,550,Path.Direction.CW);c.clipPath(clip);
            p.setStyle(Paint.Style.FILL);p.setColor(0x203F9BC5);
            for(int i=0;i<8;i++){
                float yy=180+i*82;
                c.drawOval(-690,yy,-40,yy+35+(i%3)*16,p);
            }
            planetLand.reset();planetLand.moveTo(-500,240);planetLand.cubicTo(-330,175,-280,260,-310,330);
            planetLand.cubicTo(-365,390,-260,430,-340,510);planetLand.cubicTo(-430,610,-300,680,-470,780);
            planetLand.lineTo(-700,780);planetLand.close();
            p.setColor(0x263F8C9E);c.drawPath(planetLand,p);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);p.setColor(0x305DC4E7);
            for(int i=0;i<5;i++)c.drawArc(-630,245+i*88,170,365+i*88,195,115,false,p);
            c.restore();
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);
            p.setShader(new android.graphics.LinearGradient(0,0,390,0,
                new int[]{0x001E8CEB,0xFF43C9FF,0xAA2A79D8,0x001E8CEB},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawCircle(-115,520,555,p);p.setShader(null);
            glow(c,315,235,130,0x162EBCF3);
        }

        private void drawShip(Canvas c,long now){
            float drift=(float)Math.sin((now-started)/1150.0)*9f;
            c.save();c.translate(drift,0);
            // Twin engine plumes and a layered, angular exploration craft.
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.LinearGradient(1150,530,1490,530,
                new int[]{0x0024DFFF,0x5524DFFF,0xCC39D8FF,0x00FFFFFF},null,android.graphics.Shader.TileMode.CLAMP));
            p.setStrokeWidth(30);p.setStrokeCap(Paint.Cap.ROUND);c.drawLine(1135,528,1480,528,p);p.setShader(null);
            glow(c,1160,528,52,0x5533BFFF);
            ship.reset();ship.moveTo(1110,512);ship.lineTo(1215,500);ship.lineTo(1320,526);
            ship.lineTo(1435,548);ship.lineTo(1315,561);ship.lineTo(1200,572);
            ship.lineTo(1120,544);ship.close();
            p.setShader(new android.graphics.LinearGradient(1120,500,1320,575,
                new int[]{0xFFE7F4FF,0xFF719DBA,0xFF233F60},null,android.graphics.Shader.TileMode.CLAMP));
            c.drawPath(ship,p);p.setShader(null);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(3);p.setColor(0xFF8CEBFF);c.drawPath(ship,p);
            p.setStyle(Paint.Style.FILL);p.setColor(0xFF1B567C);
            Path wing=new Path();wing.moveTo(1210,515);wing.lineTo(1270,455);wing.lineTo(1335,526);wing.close();c.drawPath(wing,p);
            wing.reset();wing.moveTo(1210,558);wing.lineTo(1270,620);wing.lineTo(1335,550);wing.close();c.drawPath(wing,p);
            p.setColor(0xFF8CCFE8);c.drawOval(1240,519,1302,546,p);
            p.setColor(0xFF153A59);c.drawOval(1250,522,1295,542,p);
            glow(c,1280,532,15,0xAA35DFFF);
            c.restore();
        }

        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            if(getWidth()==0||getHeight()==0)return;
            float scale=Math.max(getWidth()/1600f,getHeight()/900f);
            canvas.save();canvas.scale(scale,scale);
            canvas.translate((getWidth()/scale-1600f)/2f,(getHeight()/scale-900f)/2f);
            p.setShader(new android.graphics.LinearGradient(0,0,0,900,
                new int[]{0xFF020817,0xFF06152B,0xFF020713},null,android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(0,0,1600,900,p);p.setShader(null);
            long now=System.currentTimeMillis();
            drawNebula(canvas);drawPlanet(canvas);

            // Dense, layered starfield with subtle twinkle and occasional fine streaks.
            for(int i=0;i<starX.length;i++){
                int alpha=75+(int)(150*(0.5+0.5*Math.sin((now-started)/620.0+starPhase[i])));
                p.setStyle(Paint.Style.FILL);p.setColor((alpha<<24)|0x00D8F5FF);
                canvas.drawCircle(starX[i],starY[i],starR[i],p);
                if(i%29==0){
                    p.setStrokeWidth(1.1f);p.setColor((alpha/2<<24)|0x00A9DFFF);
                    canvas.drawLine(starX[i]-10,starY[i],starX[i]+10,starY[i],p);
                }
            }

            // Delicate orbital arcs and a luminous horizon line.
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setColor(0x2543BDEB);
            canvas.drawOval(500,105,1510,795,p);
            p.setStrokeWidth(1);p.setColor(0x1839A8D8);canvas.drawOval(570,145,1440,750,p);
            line(canvas,460,755,1510,755,0x3338C7F0,1);
            drawShip(canvas,now);

            float pulse=0.78f+0.22f*(float)Math.sin((now-started)/430.0);
            glow(canvas,1040,286,190,0x1731CFF5);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.5f);p.setColor(0xAA42D8F4);
            p.setShadowLayer(20,0,0,0xFF16BDEB);canvas.drawOval(505,142,1375,447,p);p.clearShadowLayer();
            p.setStrokeWidth(1);p.setColor(0x5575DDF2);canvas.drawOval(535,162,1345,427,p);
            glow(canvas,1300,290,42,(int)(0x5538DFFF*pulse));
            p.setStyle(Paint.Style.FILL);p.setColor(0xFFB5F5FF);canvas.drawCircle(1300,290,5*pulse,p);

            // Premium wordmark treatment: restrained tracking, bright core and soft cyan bloom.
            p.setTextAlign(Paint.Align.CENTER);p.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL));
            p.setTextSize(116);p.setColor(0xFFBDEEFF);p.setShadowLayer(26,0,0,0xFF13AEDD);
            canvas.drawText("EVN",920,305,p);p.clearShadowLayer();
            p.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));p.setTextSize(72);
            p.setColor(0xFFF2FAFF);canvas.drawText("NATIVE",920,390,p);
            p.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL));p.setTextSize(29);
            p.setColor(0xFF4ADAF4);canvas.drawText("P R O J E C T",920,443,p);
            line(canvas,720,474,1120,474,0xAA38C8E9,1.5f);
            text(canvas,"ESCAPE VELOCITY NOVA  /  ANDROID EDITION",920,520,22,0xFFB8D9EB,false,false);

            text(canvas,"INITIALISING SYSTEMS",920,675,22,0xFFE8F6FF,true,false);
            float progress=Math.min(1f,(now-started)/2800f);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2);p.setColor(0x8847BBD9);
            canvas.drawRoundRect(650,704,1190,720,8,8,p);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new android.graphics.LinearGradient(650,0,1190,0,
                new int[]{0xFF167DBD,0xFF43E4FF,0xFF167DBD},null,android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRoundRect(652,706,652+536*progress,718,6,6,p);p.setShader(null);
            text(canvas,"T A P   T O   S K I P",920,824,18,0xFF76CDE5,false,false);
            canvas.restore();
            if(!introFinished)postInvalidateDelayed(45);
        }
    }


}

