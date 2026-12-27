package com.example.treeguardum.parking;

import android.os.Bundle;
import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.example.treeguardum.R;
import com.example.treeguardum.core.SessionProfile;
import com.example.treeguardum.report.CampusView;
import java.util.*;

public final class ParkingActivity extends CommunityScreen {
    static class Place {
        String id,label;
        double lat,lng;
        Date expires_at;
    }
    static class State {
        boolean targeted_enabled,broadcast_enabled;
        Place[] locations;
    }
    private static final long SPOT_MS=12*60*60*1000L;
    private CompoundButton nearby,bulletins;
    private boolean loaded;
    private String spotKey;
    private String lastPin;

    private LocationListener finder;
    private final Handler timer=new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!begin(R.layout.activity_parking,state))return;
        nearby=findViewById(R.id.nearby);
        bulletins=findViewById(R.id.bulletins);
        findViewById(R.id.save_preferences).setOnClickListener(v->{
            if(!loaded)return;
            Map<String,Boolean> prefs=new HashMap<>();
            prefs.put("targeted_enabled",nearby.isChecked());
            prefs.put("broadcast_enabled",bulletins.isChecked());
            request(()->api.change("PATCH","/me/alerts",prefs,null,Object.class),ok->{
                SessionProfile profile=app.getCurrentProfile();
                if(profile!=null){
                    profile.targetedEnabled=prefs.get("targeted_enabled");
                    profile.broadcastEnabled=prefs.get("broadcast_enabled");
                    AlertsService.permission(this,profile);
                }
                say("Alert settings saved. Check your inbox for updates.");
                reload();
            });
        });
        findViewById(R.id.area).setOnClickListener(v->edit(null,false));
        findViewById(R.id.spot).setOnClickListener(v->askConsent());
        setup();
    }

    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        SessionProfile p=app.getCurrentProfile();
        if(code==42 && p!=null)AlertsService.sync(this,p);
        if(code==100)say("Tap Use my location again, or tap the map.");
    }

    @Override void reload(){
        request(()->api.getJson("/parking",Collections.emptyMap(),State.class),data->{
            loaded=true;
            nearby.setChecked(data.targeted_enabled);
            bulletins.setChecked(data.broadcast_enabled);
            rows.removeAllViews();
            int count=0;
            for(Place p:data.locations){
                boolean spot=p.expires_at!=null;
                if(!spot)count++;
                String title=spot?"Parked at "+when(new Date(p.expires_at.getTime()-SPOT_MS))
                        +", until "+when(p.expires_at):p.label;
                action(title+" · Edit",v->edit(p,spot));
                action(spot?"Clear parked spot":"Delete "+title,v->new AlertDialog.Builder(this)
                    .setTitle("Remove this location?").setMessage(title)
                    .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->
                        request(()->api.change("DELETE",spot?"/parking/spot":"/parking/areas/"+p.id,null,null,Object.class),
                          ok->{spotKey=null;reload();})).show());
            }
            findViewById(R.id.area).setEnabled(count<3);
            status.setText(count+" of 3 saved areas");
        });
    }

    private void askConsent(){
        new AlertDialog.Builder(this).setTitle("Confirm parking status")
                .setMessage("TreeGuard uses your parking location only to alert you about tree hazards nearby. "
                        +"Other users cannot see it. It expires after 12 hours and you can clear it at any time.")
                .setNegativeButton("Cancel",null).setPositiveButton("I agree",(d,w)->edit(null,true)).show();
    }

    private void edit(Place old,boolean temporary){
        ScrollView scroll=new ScrollView(this);
        View form=getLayoutInflater().inflate(R.layout.parking_pin,scroll,false);
        EditText label=form.findViewById(R.id.label);
        label.setVisibility(temporary?View.GONE:View.VISIBLE);
        TextView position=form.findViewById(R.id.position);
        CampusView map=form.findViewById(R.id.m2_map);
        Place pin=new Place();
        pin.lat=Double.NaN;
        String areaId=old==null?UUID.randomUUID().toString():old.id;
        map.listener=(a,b)->{
            stopLocating();
            boolean inside=map.contains(a,b);
            pin.lat=inside?a:Double.NaN;
            pin.lng=b;
            map.pin(pin.lat,b);
            position.setText(inside?String.format(Locale.US,"%.5f, %.5f",a,b):"Choose a point inside campus.");
        };
        if(old!=null){label.setText(old.label);map.listener.selected(old.lat,old.lng);}
        form.findViewById(R.id.use_location).setOnClickListener(v->locate(map));
        form.findViewById(R.id.m2_zoom_in).setOnClickListener(v->map.zoom(true));
        form.findViewById(R.id.m2_zoom_out).setOnClickListener(v->map.zoom(false));
        scroll.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(temporary?"Park for 12 hours":"Parking area")
            .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
        dialog.setOnDismissListener(d->stopLocating());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!Double.isFinite(pin.lat)){say("Tap the campus map first.");return;}
            if(!temporary){
                pin.label=label.getText().toString().trim();
                if(pin.label.isEmpty()){label.setError("Name this area");return;}
            }
            String fingerprint=pin.lat+","+pin.lng;
            if(temporary&&(!fingerprint.equals(lastPin)||spotKey==null)){
                lastPin=fingerprint;spotKey=UUID.randomUUID().toString();
            }
            String key=temporary?spotKey:null;
            String path=temporary?"/parking/spot":"/parking/areas/"+areaId;
            request(()->api.change("PUT",path,pin,key,Object.class),ok->{
                dialog.dismiss();spotKey=null;reload();
            });
        });
    }
    @SuppressLint("MissingPermission")
    private void locate(CampusView map){
        boolean precise=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if(!precise&&checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},100);
            return;
        }
        stopLocating();
        LocationManager manager=getSystemService(LocationManager.class);
        String provider=precise&&manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
                ?LocationManager.GPS_PROVIDER:LocationManager.NETWORK_PROVIDER;
        if(!manager.isProviderEnabled(provider)){say("Turn on location, or tap the map.");return;}
        finder=new LocationListener(){
            @Override public void onLocationChanged(Location here){map.listener.selected(here.getLatitude(),here.getLongitude());}
            @Override public void onProviderEnabled(String name){}
            @Override public void onProviderDisabled(String name){}
            @Override public void onStatusChanged(String name,int status,Bundle extras){}
        };
        manager.requestLocationUpdates(provider,0L,0f,finder,Looper.getMainLooper());
        timer.postDelayed(()->{stopLocating();say("No location found. Tap the map instead.");},15000);
        say("Finding your location…");
    }

    private void stopLocating(){
        timer.removeCallbacksAndMessages(null);
        if(finder!=null)getSystemService(LocationManager.class).removeUpdates(finder);
        finder=null;
    }

    @Override protected void onStop(){stopLocating();super.onStop();}

    // permission for 15 secs for a loc, then drops the pin if you tapped on the map
}
