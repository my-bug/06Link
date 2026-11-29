"""Exercise real E01 instrument logic and the real card bridge against an in-process IPKServer."""
from pathlib import Path
import subprocess
import tempfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
entry = HERE / "test_cluster.py"
fixture = {"__file__": str(entry), "__name__": "fixture"}
prefix = entry.read_text().split("source=ROOT/'src/e01/com/shilapi/xcertplay'", 1)[0]
exec(compile(prefix, str(entry), "exec"), fixture)
files = fixture["files"]
jdk = fixture["JDK"]
app = "com/shilapi/xcertplay/"
oem = "com/ecarx/xui/adaptapi/diminteraction/"
files.pop(app + "Probe.java")
files.pop(app + "E01IpkCard.java", None)
files[app + "IpkCardTest.java"] = (HERE / "IpkCardTest.java").read_text()
files["android/content/Context.java"] = files["android/content/Context.java"].replace(
    "public class Context{", """public class Context {
    public static final int BIND_AUTO_CREATE=1;
    public ClassLoader getClassLoader(){return getClass().getClassLoader();}
    public boolean bindService(Intent intent,ServiceConnection conn,int flags){return false;}
    public void unbindService(ServiceConnection conn){}
    """)
files["android/content/ComponentName.java"] = """package android.content;
public class ComponentName {
    final String pkg, name;
    public ComponentName(String pkg,String name){this.pkg=pkg;this.name=name;}
    public String getPackageName(){return pkg;}
    public String getClassName(){return name;}
}"""
files["android/content/Intent.java"] = files["android/content/Intent.java"].replace(
    "public Intent(String s)", """private ComponentName component;
    public Intent(){this("");}
    public Intent setComponent(ComponentName c){component=c;return this;}
    public Intent setClassName(String p,String n){return setComponent(new ComponentName(p,n));}
    public ComponentName getComponent(){return component;}
    public Intent(String s)""")
files[oem + "NaviInfoModel.java"] = """package com.ecarx.xui.adaptapi.diminteraction;
import java.util.*;
public class NaviInfoModel {
    public int turn,status,areaType,laneCount;
    public long next,remaining,seconds;
    public String road;
    public List<Integer> positions;
    public Map<Integer,Integer> icons;
    public void setNavigationInfo(int turn,long rem,long next,long sec,String road,int status,int direction){
        this.turn=turn;this.remaining=rem;this.next=next;this.seconds=sec;this.road=road;this.status=status;
    }
    public void setAreaInfo(int type,String name,int distance,int minutes){this.areaType=type;}
    public void setLaneInfo(ArrayList<Integer> positions,HashMap<Integer,Integer> icons,int count){
        this.positions=positions;this.icons=icons;this.laneCount=count;
    }
}"""
files[oem + "INaviTransListener.java"] = """package com.ecarx.xui.adaptapi.diminteraction;
import android.os.IBinder;
public interface INaviTransListener {
    void updateNavigationInfo(NaviInfoModel model);
    class Stub {
        public static INaviTransListener asInterface(IBinder binder){return (INaviTransListener)binder;}
    }
}"""

production = ROOT / "src/e01/com/shilapi/xcertplay"
classes = ("E01ClusterMode", "E01ClusterIntro", "E01ClusterPower", "E01LaneCapability",
           "E01TbtPackets", "E01RouteSummary", "E01CardDiagnostic", "E01LaneDiagnostic", "E01IpkCard")
with tempfile.TemporaryDirectory(prefix="06link-ipk-card-") as temp:
    base = Path(temp)
    for name, contents in files.items():
        source = base / name
        source.parent.mkdir(parents=True, exist_ok=True)
        source.write_text(contents)
    sources = [*base.rglob("*.java"), *(production / (name + ".java") for name in classes)]
    subprocess.run([str(jdk/"javac"), "--release", "8", "-d", str(base/"classes"), *map(str, sources)], check=True)
    subprocess.run([str(jdk/"java"), "-cp", str(base/"classes"), "com.shilapi.xcertplay.IpkCardTest"],
                   check=True, timeout=20)
