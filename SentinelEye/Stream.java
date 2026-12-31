package app.sentineleye.phone;
import android.app.*;
import android.os.*;
import android.content.*;
import android.hardware.Camera;
import android.graphics.*;
import java.net.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.*;
public class Stream extends Service {
 static volatile boolean running;
 static volatile String status="Camera off";
 volatile boolean closed;
 volatile ServerSocket server;
 volatile Socket viewer;
 Camera cam; SurfaceTexture texture;
 Handler worker; PowerManager.WakeLock wake;
 final Object mutex=new Object(); byte[] frame; long stamp;
 String addr,path; String error;
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int flags,int id){
  if(i==null||"stop".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
  if(running)return START_NOT_STICKY;
  NotificationManager nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("camera","Camera streaming",NotificationManager.IMPORTANCE_LOW));
  if(!nm.areNotificationsEnabled()||nm.getNotificationChannel("camera").getImportance()==0){error="Enable camera notifications";stopSelf();return START_NOT_STICKY;}
  PendingIntent end=PendingIntent.getService(this,2,new Intent(this,Stream.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
  Notification note=new Notification.Builder(this,"camera").setSmallIcon(android.R.drawable.ic_menu_camera)
   .setContentTitle("SentinelEye camera active").setContentText("Private video stream • Tap Stop to turn off")
   .setContentIntent(PendingIntent.getActivity(this,1,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE))
   .addAction(android.R.drawable.ic_delete,"Stop",end).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build();
  try{
   if(Build.VERSION.SDK_INT>=30)startForeground(1,note,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
   else startForeground(1,note);
   running=true;status="Starting camera";addr=Main.ip();path="/"+Main.secret(this)+"/video";
   if(addr==null)throw new IOException();
   wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"SentinelEye:stream");wake.acquire();
   HandlerThread ht=new HandlerThread("Camera");ht.start();worker=new Handler(ht.getLooper());
   worker.post(()->open(i.getBooleanExtra("front",false)));
  }catch(Exception e){fail("Check Tailscale and camera permissions");}
  return START_NOT_STICKY;
 }
 void fail(String s){if(!closed){error=s;stopSelf();}}
 void open(boolean front){
  if(closed)return;
  try{
   Camera.CameraInfo info=new Camera.CameraInfo();
   for(int j=0;j<Camera.getNumberOfCameras();j++){
    Camera.getCameraInfo(j,info);
    if(info.facing==(front?1:0)){cam=Camera.open(j);break;}
   }
   if(cam==null)throw new IOException();
   Camera.Parameters p=cam.getParameters();
   Camera.Size size=Collections.min(p.getSupportedPreviewSizes(),Comparator.comparingInt((Camera.Size s)->Math.abs(s.width-640)+Math.abs(s.height-480)));
   p.setPreviewSize(size.width,size.height);p.setPreviewFormat(ImageFormat.NV21);
   if(p.getSupportedFocusModes().contains("continuous-video"))p.setFocusMode("continuous-video");
   cam.setParameters(p);texture=new SurfaceTexture(false);cam.setPreviewTexture(texture);
   cam.setErrorCallback((code,c)->fail("Camera interrupted. Tap Start to retry."));
   cam.setPreviewCallback((data,c)->{
    long now=SystemClock.elapsedRealtime();
    if(data==null||closed||viewer==null||now-stamp<165)return;
    try{
     ByteArrayOutputStream buf=new ByteArrayOutputStream();
     if(new YuvImage(data,ImageFormat.NV21,size.width,size.height,null).compressToJpeg(new Rect(0,0,size.width,size.height),68,buf)){
      synchronized(mutex){frame=buf.toByteArray();stamp=now;mutex.notifyAll();}
     }
    }catch(Exception e){fail("Video encoding failed");}
   });
   cam.startPreview();
   if(!closed)new Thread(this::serve,"Private stream").start();
  }catch(Exception e){fail("Camera unavailable. Close other camera apps and retry.");}
 }
 void serve(){
  while(!closed){
   if(!addr.equals(Main.ip())){status="Camera active • Waiting for VPN";SystemClock.sleep(1500);continue;}
   try(ServerSocket ss=new ServerSocket()){
    server=ss;ss.setReuseAddress(true);ss.bind(new InetSocketAddress(InetAddress.getByName(addr),8765),3);
    ss.setSoTimeout(2000);
    while(!closed&&addr.equals(Main.ip())){
     status="Camera active • Waiting for PC";
     try(Socket s=ss.accept()){
      s.setSoTimeout(4000);InputStream in=s.getInputStream();StringBuilder line=new StringBuilder();
      for(int k=0;k<8192;k++){
       int b=in.read();if(b<0)break;line.append((char)b);
       if(b==10&&line.toString().endsWith("\r\n\r\n"))break;
      }
      OutputStream out=s.getOutputStream();
      if(!line.toString().startsWith("GET "+path+" HTTP/1.")){
       out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".getBytes());continue;}
      out.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".getBytes());
      if(closed)return;
      viewer=s;status="Live • PC connected";byte[] last=null;
      while(!closed&&addr.equals(Main.ip())){
       synchronized(mutex){
        if(frame==null||frame==last||SystemClock.elapsedRealtime()-stamp>2000)mutex.wait(2500);
        if(closed||frame==null||frame==last)break;
        last=frame;
       }
       out.write(("--frame\r\nContent-Type: image/jpeg\r\nContent-Length: "+last.length+"\r\n\r\n").getBytes());out.write(last);out.write(13);out.write(10);out.flush();
      }
     }catch(Exception ignored){}finally{viewer=null;synchronized(mutex){frame=null;}}
    }
   }catch(IOException e){if(!closed){status="Camera active • Retrying private address";SystemClock.sleep(1800);}}
  }
 }
 public void onDestroy(){
  closed=true;running=false;status=error==null?"Camera off":error;
  synchronized(mutex){mutex.notifyAll();}
  try{if(server!=null)server.close();}catch(Exception ignored){}
  try{if(viewer!=null)viewer.close();}catch(Exception ignored){}
  if(worker!=null)worker.post(()->{
   if(cam!=null){try{cam.setPreviewCallback(null);cam.stopPreview();}catch(Exception ignored){}cam.release();}
   if(texture!=null)texture.release();Looper.myLooper().quitSafely();
  });
  if(wake!=null&&wake.isHeld())wake.release();
  stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
 }
}