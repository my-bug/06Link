from pathlib import Path
import subprocess,tempfile,sys
ROOT=Path(__file__).resolve().parents[2];HERE=Path(__file__).resolve().parent
e={'__file__':str(HERE/'test_cluster.py'),'__name__':'fixture'};exec(compile((HERE/'test_cluster.py').read_text().split('\nwith tempfile.TemporaryDirectory(',1)[0],str(HERE/'test_cluster.py'),'exec'),e)
files=e['files'];JDK=e['JDK']
for n in ['Probe','E01AmapOutput']:files.pop('com/shilapi/xcertplay/'+n+'.java',None)
files['android/content/Context.java']=files['android/content/Context.java'].replace('public Context getApplicationContext()', 'public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}public Context getApplicationContext()')
files['android/content/pm/PackageManager.java']='package android.content.pm;public class PackageManager{public static boolean missing;public static int code=21000001;public static String version="7.5.0.600082";public PackageInfo getPackageInfo(String n,int f)throws NameNotFoundException{if(missing)throw new NameNotFoundException();PackageInfo p=new PackageInfo();p.versionCode=code;p.versionName=version;return p;}public static class NameNotFoundException extends Exception{}}'
files['com/shilapi/xcertplay/E01ClusterMode.java']='package com.shilapi.xcertplay;public class E01ClusterMode{static boolean projectionAllowed(android.content.Context c){return c.getSharedPreferences("xcertplay_airplay",0).getBoolean("cluster_map_enabled",false);}static void displayConfigured(String s){}}'
files['com/shilapi/xcertplay/E01PrivilegedShell.java']='''package com.shilapi.xcertplay;import java.util.*;public class E01PrivilegedShell{static final List<String> commands=new ArrayList<String>();static boolean failPause,failRestore;static String process="123:1000";static Runnable afterService,afterPause;static String execute(android.content.Context x,String c)throws Exception{return execute(c);}static String execute(String c)throws Exception{commands.add(c);if(c.equals("busybox id -u")){if(afterService!=null){Runnable r=afterService;afterService=null;r.run();}return "0";}if(c.contains("EXTRA_GUIDEINFO_OUTPUT 0")){if(afterPause!=null){Runnable r=afterPause;afterPause=null;r.run();}if(failPause)throw new Exception("lost pause reply");return "OUTPUT_OK";}if(c.contains("EXTRA_GUIDEINFO_OUTPUT 1")){if(failRestore)throw new Exception("lost restore reply");return "OUTPUT_OK";}if(c.contains("pm list packages"))return "ABSENT";if(c.contains("busybox pidof"))return process;return "CLEAN";}}'''
files['com/shilapi/xcertplay/OutputProbe.java']='''package com.shilapi.xcertplay;import android.content.*;import android.os.*;public class OutputProbe{
 static int checks;static final Context c=new Context();static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}static void on(boolean v){c.getSharedPreferences("xcertplay_airplay",0).edit().putBoolean("cluster_map_enabled",v).commit();}static void later(){SystemClock.now+=4000;}static boolean pending(){return c.getSharedPreferences("06link-oem-navigation",0).getBoolean("restore_output",false);}static int count(String key){int n=0;for(String s:E01PrivilegedShell.commands)if(s.contains(key))n++;return n;}

 static void manualModes(){
    on(true);
    android.content.pm.PackageManager.missing=false;
    E01PrivilegedShell.commands.clear();
    E01AmapOutput o=new E01AmapOutput();
    ok(E01AmapOutput.pauseEnabled(c),"older installs without the setting retain the pause policy");
    ok(E01AmapOutput.savePauseEnabled(c,false),"manual direct mode is saved");
    o.ensure(c);
    SystemClock.now+=31000;
    E01PrivilegedShell.process="126:5000";
    o.ensure(c);
    o.finish(c);
    ok(E01PrivilegedShell.commands.isEmpty()&&!pending(),"direct sessions do not probe, pause or restore Amap even on a process change");
    ok(E01AmapOutput.savePauseEnabled(c,true),"user can switch back to pausing");
    later();
    o.ensure(c);
    ok(count("EXTRA_GUIDEINFO_OUTPUT 0")==1&&pending(),"switch back resumes the legacy pause path");
    ok(E01AmapOutput.savePauseEnabled(c,false),"switch active session to direct mode");
    // Simulate process loss after persisting the choice, before restoring our previous pause.
    o=new E01AmapOutput();
    E01PrivilegedShell.failRestore=true;
    o.ensure(c);
    ok(pending()&&count("EXTRA_GUIDEINFO_OUTPUT 1")==1,"lost restoration reply keeps the saved obligation");
    E01PrivilegedShell.failRestore=false;
    later();
    o.ensure(c);
    ok(!pending()&&count("EXTRA_GUIDEINFO_OUTPUT 1")==2&&count("EXTRA_GUIDEINFO_OUTPUT 0")==1,
        "direct mode retries the outstanding restore without sending another pause");
    int afterRestore=E01PrivilegedShell.commands.size();
    o.finish(c);
    new E01AmapOutput().ensure(c);
    ok(E01PrivilegedShell.commands.size()==afterRestore,"later disconnect or restart leaves an unowned publisher alone");

    // Flip the selection while the OEM command is in flight.
    E01AmapOutput.savePauseEnabled(c,true);
    E01PrivilegedShell.afterPause=()->E01AmapOutput.savePauseEnabled(c,false);
    later();
    o.ensure(c);
    ok(!pending()&&count("EXTRA_GUIDEINFO_OUTPUT 0")==2&&count("EXTRA_GUIDEINFO_OUTPUT 1")==3,
        "late pause completion is balanced once under the new policy");
    afterRestore=E01PrivilegedShell.commands.size();
    later();
    o.ensure(c);
    ok(afterRestore==E01PrivilegedShell.commands.size(),"direct mode stays quiet after the in-flight restore");
 }
 public static void main(String[]a){E01AmapOutput o=new E01AmapOutput();ok(o.finish(c)&&E01PrivilegedShell.commands.isEmpty(),"idle finish never contacts factory service or legacy cleanup without ownership");ok(!o.ensure(c)&&E01PrivilegedShell.commands.isEmpty(),"disabled ensure never changes factory output");
 on(true);later();ok(o.ensure(c)&&count("EXTRA_GUIDEINFO_OUTPUT 0")==1&&pending(),"enabled pause saves restoration ownership before sending");int n=E01PrivilegedShell.commands.size();ok(o.ensure(c)&&n==E01PrivilegedShell.commands.size(),"steady pause does not resend");on(false);ok(o.finish(c)&&count("EXTRA_GUIDEINFO_OUTPUT 1")==1&&!pending(),"disable restores exactly own prior pause");n=E01PrivilegedShell.commands.size();ok(o.finish(c)&&n==E01PrivilegedShell.commands.size(),"finished cleanup does not toggle native publisher repeatedly");
 on(true);o=new E01AmapOutput();E01PrivilegedShell.failPause=true;later();ok(!o.ensure(c)&&pending(),"lost pause reply retains ownership obligation");on(false);E01PrivilegedShell.failPause=false;E01PrivilegedShell.failRestore=true;later();ok(!o.finish(c)&&pending(),"failed restore retains saved obligation");E01PrivilegedShell.failRestore=false;later();ok(o.finish(c)&&!pending(),"restore retry clears obligation only after success");
 c.getSharedPreferences("06link-oem-navigation",0).edit().putBoolean("restore_output",true).commit();o=new E01AmapOutput();later();ok(o.finish(c)&&!pending(),"disabled restart recovers own saved output pause");
 on(true);o=new E01AmapOutput();int pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");E01PrivilegedShell.afterService=new Runnable(){public void run(){on(false);}};later();ok(!o.ensure(c)&&count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses&&!pending(),"disable during slow service acquisition cannot subsequently pause output");

 // The complete factory system image has 4.3.7, not the separately upgraded 7.5 package.
 on(true);android.content.pm.PackageManager.code=400004;android.content.pm.PackageManager.version="4.3.7.603046";o=new E01AmapOutput();later();pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");ok(o.ensure(c)&&count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses+1&&pending(),"stock E01 4.3 dispatches verified pause instead of version rejection");ok(o.diagnosticState().contains("e01-stock43-native13032")&&o.diagnosticState().contains("actual_output=unverified"),"factory protocol evidence is distinct from actual output verification");
 int restoreCount=count("EXTRA_GUIDEINFO_OUTPUT 1");pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");SystemClock.now+=31000;o.ensure(c);ok(count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses,"unchanged OEM process is not repeatedly paused");
 E01PrivilegedShell.process="123:2000";SystemClock.now+=31000;o.ensure(c);ok(count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses+1&&count("EXTRA_GUIDEINFO_OUTPUT 1")==restoreCount,"same PID with new start ticks reasserts pause without opening output");
 E01PrivilegedShell.process="NONE";SystemClock.now+=31000;o.ensure(c);pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");ok(count("EXTRA_GUIDEINFO_OUTPUT 1")==restoreCount,"OEM process disappearing does not restore output");
 E01PrivilegedShell.process="124:3000";SystemClock.now+=31000;o.ensure(c);ok(count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses+1,"OEM publisher restart receives a fresh pause");
 E01PrivilegedShell.process="UNKNOWN";SystemClock.now+=31000;pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");o.ensure(c);ok(count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses&&pending(),"unreadable process identity neither repeats commands nor loses restoration ownership");
 on(false);later();ok(o.finish(c)&&!pending()&&count("EXTRA_GUIDEINFO_OUTPUT 1")==restoreCount+1,"factory 4.3 restores the same official protocol on session exit");
 on(true);android.content.pm.PackageManager.version="4.3.7.other";o=new E01AmapOutput();later();pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");ok(!o.ensure(c)&&count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses&&!pending(),"unverified same-code revision is diagnosed, never blindly controlled");ok(o.diagnosticState().contains("protocol=unverified"),"unknown version remains visible in bounded diagnostics");
 android.content.pm.PackageManager.code=21000001;android.content.pm.PackageManager.version="7.5.0.600082";E01PrivilegedShell.process="125:4000";o=new E01AmapOutput();later();ok(o.ensure(c)&&o.diagnosticState().contains("e01-upgrade75-json13032"),"known 7.5 upgrade remains supported");on(false);later();ok(o.finish(c),"7.5 restoration is retained");
 android.content.pm.PackageManager.missing=true;on(true);o=new E01AmapOutput();later();pauses=count("EXTRA_GUIDEINFO_OUTPUT 0");ok(o.ensure(c)&&count("EXTRA_GUIDEINFO_OUTPUT 0")==pauses&&!pending(),"actually absent OEM package allows projection without pause request");
 for(String command:E01PrivilegedShell.commands)if(command.contains("EXTRA_GUIDEINFO_OUTPUT"))ok(command.contains("com.autonavi.amapauto/com.autonavi.amapauto.adapter.internal.AmapAutoBroadcastReceiver")&&command.contains("--ei KEY_TYPE 13032"),"only verified same-package guide output receiver is called");
 manualModes();
 System.out.println("{\\"checks_passed\\":"+checks+",\\"scope\\":\\"actual E01AmapOutput; mocked OEM shell/package/preferences and lost replies; no vehicle proof\\"}");}}
'''
source=ROOT/'src/e01/com/shilapi/xcertplay/E01AmapOutput.java'
with tempfile.TemporaryDirectory(prefix='06link-output-regression-') as temp:
 d=Path(temp)
 for n,t in files.items():p=d/n;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(t)
 r=subprocess.run([str(JDK/'javac'),'--release','8','-d',str(d/'classes'),*map(str,d.rglob('*.java')),str(source)],capture_output=True,text=True);assert r.returncode==0,r.stderr
 r=subprocess.run([str(JDK/'java'),'-cp',str(d/'classes'),'com.shilapi.xcertplay.OutputProbe'],capture_output=True,text=True,timeout=15);print(r.stdout+r.stderr);(HERE/'output-result.json').write_text(r.stdout+r.stderr)
 if r.returncode:raise SystemExit(r.returncode)
