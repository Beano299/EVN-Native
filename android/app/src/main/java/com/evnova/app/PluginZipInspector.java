package com.evnova.app;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Conservative edition detector for third-party Escape Velocity plug-in archives. */
public final class PluginZipInspector {
    public static final class Result {
        public final String edition;
        public final String confidence;
        public final int entries;
        public final int rezFiles;
        public final String evidence;
        public final boolean scenarioPackage;
        public final String scenarioName;
        Result(String e,String c,int n,int r,String v,boolean scenario,String name){
            edition=e;confidence=c;entries=n;rezFiles=r;evidence=v;
            scenarioPackage=scenario;scenarioName=name;
        }
        public boolean isKnown(){return !"Unknown".equals(edition);}
    }
    private PluginZipInspector(){}
    public static Result inspect(InputStream input)throws Exception{
        int nova=0,classic=0,override=0,entries=0,rez=0,scenarioRez=0,nplay=0;
        String scenarioName="";
        boolean novaEngineDescription=false;
        StringBuilder evidence=new StringBuilder();
        byte[] buf=new byte[8192];
        try(ZipInputStream zip=new ZipInputStream(input)){
            ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){
                if(++entries>12000)throw new Exception("The ZIP contains too many entries to inspect safely.");
                String name=entry.getName().replace('\\','/').toLowerCase(Locale.ROOT);
                if(name.endsWith(".rez")){
                    rez++;
                    if(name.contains("/nova files/"))scenarioRez++;
                }
                if(name.endsWith(".nplay"))nplay++;
                String text="";
                String ext=name.substring(name.lastIndexOf('/')+1);
                if(!entry.isDirectory()&&(ext.endsWith(".txt")||ext.endsWith(".md")||ext.endsWith(".nfo")||ext.endsWith(".rtf")||ext.endsWith(".html")||ext.endsWith(".htm")||ext.endsWith(".json")||ext.endsWith(".nplay")||ext.startsWith("readme")||ext.startsWith("license"))){
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    int total=0,n;
                    while((n=zip.read(buf))!=-1&&total<131072){int take=Math.min(n,131072-total);out.write(buf,0,take);total+=take;}
                    text=new String(out.toByteArray(),Charset.forName("UTF-8")).toLowerCase(Locale.ROOT);
                    if(ext.endsWith(".nplay")){
                        java.util.regex.Matcher m=java.util.regex.Pattern.compile("\\\"name\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").matcher(text);
                        if(m.find())scenarioName=m.group(1);
                        if(text.contains("to the ev nova engine"))novaEngineDescription=true;
                    }
                }else{while(zip.read(buf)!=-1){}}
                int[] s=score(name+" "+text,true,new int[]{nova,classic,override});
                nova=s[0];classic=s[1];override=s[2];
                if(text.length()>0&&evidence.length()<420){
                    if(text.contains("ev nova")||text.contains("ev classic")||text.contains("ev override")||text.contains("revisited"))
                        evidence.append(ext).append(" mentions an Escape Velocity edition; ");
                }
                zip.closeEntry();
            }
        }
        int max=Math.max(nova,Math.max(classic,override));
        int second=(nova==max?Math.max(classic,override):classic==max?Math.max(nova,override):Math.max(nova,classic));
        String edition="Unknown",confidence="Uncertain";
        if(max>=5&&max-second>=3){
            edition=nova==max?"EV Nova":classic==max?"EV Classic for Nova":"EV Override for Nova";
            confidence=max>=9?"High":"Likely";
        }
        if(classic>=5&&evidence.toString().toLowerCase(Locale.ROOT).contains("revisited")){
            edition="EV Classic for Nova";confidence="High";
        }
        boolean scenarioPackage=nplay>0&&(scenarioRez>=2||novaEngineDescription);
        if(scenarioPackage){
            evidence.append("This archive contains a .nplay scenario launcher and base-game resources; it is a complete Nova-engine scenario package, not a plug-in. ");
            if(scenarioName.isEmpty())scenarioName="Escape Velocity scenario";
            if(scenarioName.contains("classic")){
                edition="EV Classic for Nova";confidence="High";
                evidence.append("Scenario metadata identifies EV Classic for Nova; it requires an EV Nova-compatible engine. ");
            }else if(scenarioName.contains("override")){
                edition="EV Override for Nova";confidence="High";
                evidence.append("Scenario metadata identifies EV Override for Nova; it requires an EV Nova-compatible engine. ");
            }
        }
        if(rez==0)evidence.append("No .rez resource files found. ");
        else evidence.append(rez).append(" .rez resource file(s) found. ");
        if(evidence.length()==0)evidence.append("No clear edition markers found.");
        return new Result(edition,confidence,entries,rez,evidence.toString(),scenarioPackage,scenarioName);
    }
    private static int[] score(String value,boolean includeText,int[] scores){
        String s=value.toLowerCase(Locale.ROOT);
        if(s.contains("ev override")||s.contains("escape velocity override")||s.contains("override for nova"))scores[2]+=includeText?8:5;
        if(s.contains("ev classic")||s.contains("escape velocity classic")||s.contains("classic for nova")||s.contains("rev 1.1")||s.contains("revisited"))scores[1]+=includeText?8:5;
        if(s.contains("ev nova")||s.contains("escape velocity nova")||s.contains("nova plug-ins")||s.contains("nova plugins"))scores[0]+=includeText?8:5;
        if(s.contains("rev base.rez")||s.contains("rev ships.rez")||s.contains("rev universe.rez"))scores[1]+=includeText?8:5;
        return scores;
    }
}
