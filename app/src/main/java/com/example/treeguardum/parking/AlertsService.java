package com.example.treeguardum.parking;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import com.example.treeguardum.R;
import com.example.treeguardum.core.*;
import com.google.firebase.messaging.*;
import java.util.*;

public final class AlertsService extends FirebaseMessagingService {
    private static final String CHANNEL="campus";
    private static boolean allowed(Context c){
        return Build.VERSION.SDK_INT<33||c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
    }
    public static void permission(Activity activity,SessionProfile p){
        if(!ApiConfig.baseUrl().startsWith("https:"))return;
        if((p.targetedEnabled||p.broadcastEnabled)&&!allowed(activity)){
            activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},42);
        }else sync(activity,p);
    }
    public static void sync(Context context,SessionProfile p){
        if(!ApiConfig.baseUrl().startsWith("https:"))return;
        Context c=context.getApplicationContext();
        if(!allowed(c)||(!p.targetedEnabled&&!p.broadcastEnabled)){
            unregister(c,p.uid);return;
        }
        FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token->register(c,p.uid,token));
    }
    private static void register(Context c,String uid,String token){
        AppContainer app=AppContainer.getInstance();
        app.getIoExecutor().execute(()->{
            if(!uid.equals(app.getSessionProvider().cachedUid()))return;
            SharedPreferences prefs=c.getSharedPreferences("device",0);
            String id=prefs.getString(uid,UUID.randomUUID().toString());
            prefs.edit().putString(uid,id).apply();
            try{
                app.getApiClient().putJson("/devices/"+id,Collections.singletonMap("token",token),Object.class);
            }catch(ApiError ignored){ /* Retry on home resume. Inbox is independent. */ }
        });
    }
    public static void unregister(Context c,String uid){
        unregister(c,uid,()->{});
    }
    public static void unregister(Context c,String uid,Runnable done){
        String id=c.getSharedPreferences("device",0).getString(uid,null);
        if(id==null){done.run();return;}
        AppContainer app=AppContainer.getInstance();
        app.getIoExecutor().execute(()->{
            try{if(uid.equals(app.getSessionProvider().cachedUid()))app.getApiClient().change("DELETE","/devices/"+id,null,null,Object.class);}
            catch(ApiError ignored){ /* Incoming messages also check the active account. */ }
            finally{app.getMainHandler().post(done);}
        });
    }
    @Override public void onNewToken(@NonNull String token){
        SessionProfile p=AppContainer.getInstance().getCurrentProfile();
        if(p!=null&&allowed(this)&&(p.targetedEnabled||p.broadcastEnabled)&&ApiConfig.baseUrl().startsWith("https:"))
            register(this,p.uid,token);
    }
    @Override public void onMessageReceived(@NonNull RemoteMessage message){
        String id=message.getData().get("alert_id"),uid=message.getData().get("uid");
        if(id==null||uid==null||!uid.equals(AppContainer.getInstance().getSessionProvider().cachedUid())||!allowed(this))return;
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(new NotificationChannel(CHANNEL,"Campus alerts",NotificationManager.IMPORTANCE_DEFAULT));
        Intent intent=new Intent(this,com.example.treeguardum.MainActivity.class)
            .putExtra("alert_id",id).putExtra("alert_owner",uid);
        PendingIntent open=PendingIntent.getActivity(this,id.hashCode(),intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        manager.notify(id,1,new NotificationCompat.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(getString(R.string.app_name)).setContentText("Open your inbox for a campus update.")
            .setContentIntent(open).setAutoCancel(true).build());
    }
}
