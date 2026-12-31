package app.sentineleye.phone;
import android.app.*;
import android.os.*;
import android.content.*;
import android.widget.*;
import android.view.*;
import android.graphics.Color;
import java.net.*;
import java.util.*;
public class Main extends Activity {
 static String ip(){
  try{
   for(NetworkInterface n:Collections.list(NetworkInterface.getNetworkInterfaces())){
    if(!n.getName().startsWith("tun")||!n.isUp())continue;
    for(InetAddress a:Collections.list(n.getInetAddresses())){
     byte[] b=a.getAddress();
     if(b.length==4&&b[0]==100&&(b[1]&192)==64)return a.getHostAddress();
    }
   }
  }catch(Exception ignored){}
  return null;
 }
 static synchronized String secret(Context c){
  SharedPreferences p=c.getSharedPreferences("pair",0);
  String s=p.getString("key",null);
  if(s==null){s=UUID.randomUUID().toString();p.edit().putString("key",s).commit();}
  return s;
 }
 LinearLayout panel; TextView state,url; Button start,stop,copy,reset; Switch front;
 TextView label(String s,int size,String color){
  TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(Color.parseColor(color));t.setPadding(0,22,0,22);panel.addView(t);return t;
 }
 Button button(String s,View.OnClickListener click){
  Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(click);panel.addView(b,-1,-2);return b;
 }
 Handler ui=new Handler(Looper.getMainLooper());
 Runnable refresh=new Runnable(){public void run(){
  String addr=ip();boolean active=Stream.running;
  state.setText(Stream.status);
  url.setText(addr==null?"Connect Tailscale on this phone first.":"http://"+addr+":8765/"+secret(Main.this)+"/video");
  start.setEnabled(!active&&addr!=null);stop.setEnabled(active);copy.setEnabled(addr!=null);reset.setEnabled(!active);front.setEnabled(!active);
  ui.postDelayed(this,1000);
 }};
 public void onResume(){super.onResume();ui.post(refresh);}
 public void onPause(){ui.removeCallbacks(refresh);super.onPause();}
 public void onCreate(Bundle b){
  super.onCreate(b);
  ScrollView sc=new ScrollView(this);panel=new LinearLayout(this);panel.setOrientation(1);
  int d=(int)(24*getResources().getDisplayMetrics().density);
  panel.setPadding(d,d*2,d,d*2);sc.setBackgroundColor(Color.rgb(9,20,30));sc.addView(panel);setContentView(sc);
  label("S E N T I N E L E Y E",14,"#6DE9D0");label("Phone camera",30,"#FFFFFF");
  state=label("Off",18,"#6DE9D0");
  label("Video only. Streaming continues when you leave this screen. Use Stop here or in the notification. Only stream with permission.",15,"#BAD0DD");
  front=new Switch(this);front.setText("Front camera");front.setPadding(0,15,0,25);panel.addView(front);
  start=button("Start streaming",v->{
   ArrayList<String> need=new ArrayList<>();
   for(String p:Build.VERSION.SDK_INT>=33?new String[]{"android.permission.CAMERA","android.permission.POST_NOTIFICATIONS"}:new String[]{"android.permission.CAMERA"})
    if(checkSelfPermission(p)!=0)need.add(p);
   if(!need.isEmpty()){requestPermissions(need.toArray(new String[0]),1);return;}
   if(!getSystemService(NotificationManager.class).areNotificationsEnabled()){toast("Enable notifications in Settings first.");return;}
   startForegroundService(new Intent(this,Stream.class).putExtra("front",front.isChecked()));
  });
  start.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(52,210,184)));start.setTextColor(Color.BLACK);
  stop=button("Stop camera",v->stopService(new Intent(this,Stream.class)));
  label("Private stream URL",19,"#FFFFFF");url=label("",15,"#BCD9EC");url.setTextIsSelectable(true);
  copy=button("Copy for SentinelEye",v->getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Private camera",url.getText())));
  reset=button("Reset private link",v->new AlertDialog.Builder(this).setMessage("Replace the link? Update SentinelEye after this.").setPositiveButton("Reset",(dialog,which)->getSharedPreferences("pair",0).edit().clear().commit()).setNegativeButton("Cancel",null).show());
  label("Sign in to Tailscale on both devices. Add the URL as a remote camera on your PC. Keep it private. Streaming uses data and battery.",14,"#BAD0DD");
 }
 void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
 public void onRequestPermissionsResult(int code,String[] p,int[] results){super.onRequestPermissionsResult(code,p,results);toast("After granting permissions, tap Start streaming again.");}
}