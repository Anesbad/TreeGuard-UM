package com.example.treeguardum.report;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.location.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import com.example.treeguardum.R;
import com.example.treeguardum.classification.PhotoClassifier;
import com.example.treeguardum.classification.Prediction;
import android.view.View;
import java.util.concurrent.Future;
import java.io.*;
import java.text.DateFormat;
import java.util.*;

public final class ReportActivity extends ReportScreen {
    private CampusView campus;
    private EditText latitude,longitude,note;
    private Spinner types;
    private TextView analysis;
    private Button accept;
    private Prediction prediction;
    private Future<?> inference;
    private CheckBox consent;
    private ImageView preview;
    private TextView location;
    private Button time,submit;
    private File image, raw;
    private long captured, cameraTime;
    private String source, replacement;
    private Double accuracy;
    private double lat,lng;
    private boolean busy;
    private LocationManager manager;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable timedOut=()->{ stopGps(); say("No GPS fix. Tap the campus map instead."); };
    private final LocationListener listener=new LocationListener(){
        @Override public void onLocationChanged(Location value){
            stopGps();
            select(value.getLatitude(),value.getLongitude(),"gps",value.hasAccuracy()?(double)value.getAccuracy():null);
        }
        @Override public void onProviderDisabled(String provider){timedOut.run();}
        @Override public void onProviderEnabled(String provider){}
        @Override public void onStatusChanged(String provider,int status,Bundle extras){}
    };
    private final ActivityResultLauncher<String[]> permissions=registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),result->locate(false));
    private final ActivityResultLauncher<Uri> camera=registerForActivityResult(
            new ActivityResultContracts.TakePicture(),ok->{
                File f=raw;raw=null;
                if(ok && f!=null)prepare(Uri.fromFile(f),f);
                else if(f!=null)f.delete();
            });
    private final ActivityResultLauncher<PickVisualMediaRequest> gallery=registerForActivityResult(
            new ActivityResultContracts.PickVisualMedia(),uri->{if(uri!=null)prepare(uri,null);});

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if(!begin(R.layout.m2_form,state))return;
        campus=findViewById(R.id.m2_map);
        latitude=findViewById(R.id.m2_lat);longitude=findViewById(R.id.m2_lng);
        location=findViewById(R.id.m2_source);
        types=findViewById(R.id.m2_category);note=findViewById(R.id.m2_notes);
        consent=findViewById(R.id.m2_consent);preview=findViewById(R.id.m2_preview);
        time=findViewById(R.id.m2_time);submit=findViewById(R.id.m2_submit);
        ArrayList<String> options=new ArrayList<>();
        options.add("Select a category");
        for(String key:ReportData.TYPES)options.add(ReportData.label(key));
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        types.setAdapter(adapter);
        analysis=findViewById(R.id.m3_status);
        accept=findViewById(R.id.m3_accept);
        accept.setOnClickListener(v->{
            if(!busy && prediction!=null && prediction.reason==null)
                types.setSelection(Arrays.asList(ReportData.TYPES).indexOf(prediction.category)+1);
        });
        manager=(LocationManager)getSystemService(LOCATION_SERVICE);
        findViewById(R.id.m2_camera).setOnClickListener(v->takePhoto());
        findViewById(R.id.m2_gallery).setOnClickListener(v->{
            try {gallery.launch(new PickVisualMediaRequest.Builder().setMediaType(
                    ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());}
            catch(ActivityNotFoundException|SecurityException e){say("Cannot open picker. Try the camera.");}
        });
        time.setOnClickListener(v->chooseTime());
        findViewById(R.id.m2_gps).setOnClickListener(v->locate(true));
        campus.listener=(a,b)->{stopGps();select(a,b,"manual",null);};
        findViewById(R.id.m2_zoom_in).setOnClickListener(v->campus.zoom(true));
        findViewById(R.id.m2_zoom_out).setOnClickListener(v->campus.zoom(false));
        findViewById(R.id.m2_edit).setOnClickListener(v->applyTyped());
        submit.setOnClickListener(v->save());
        replacement=getIntent().getStringExtra("replace");
        if(state!=null){
            if(state.containsKey("raw"))raw=new File(state.getString("raw"));
            cameraTime=state.getLong("cameraTime");
            if(state.containsKey("preview")){
                image=new File(state.getString("preview"));captured=state.getLong("time");showPhoto();
                if(image!=null){
                    prediction=ReportData.JSON.fromJson(state.getString("m3"),Prediction.class);
                    if(prediction==null)analysePhoto(); else showPrediction();
                }
            }
            if(state.containsKey("source"))select(state.getDouble("lat"),state.getDouble("lng"),
                    state.getString("source"),state.containsKey("accuracy")?state.getDouble("accuracy"):null);
        } else if(replacement!=null)loadFailed();
    }

    private void loadFailed(){
        setBusy(true);
        app.getIoExecutor().execute(()->{
            ReportStore.Entry old=ReportStore.open(this).get(owner,replacement);
            runOnUiThread(()->{
                if(!active())return;
                setBusy(false);
                if(old==null || !"failed".equals(old.state)){finish();return;}
                ReportData d=ReportData.JSON.fromJson(old.payload,ReportData.class);
                note.setText(d.note);types.setSelection(Arrays.asList(ReportData.TYPES).indexOf(d.category)+1);
                select(d.lat,d.lng,d.location_source,d.accuracy_m);
                File f=ReportWorker.photo(this,old.id);
                if(f.isFile() && ReportData.fresh(old.captured,System.currentTimeMillis())){
                    image=f;captured=old.captured;showPhoto();
                    analysePhoto();
                }else say("Choose a fresh photo and check current conditions.");
            });
        });
    }

    private void setBusy(boolean value){
        accept.setEnabled(!value);
        busy=value;submit.setEnabled(!value);
        findViewById(R.id.m2_camera).setEnabled(!value);
        findViewById(R.id.m2_gallery).setEnabled(!value);
        time.setEnabled(!value);
    }
    private void takePhoto(){
        try{
            File dir=new File(getCacheDir(),"m2camera");
            if(!dir.isDirectory() && !dir.mkdirs())throw new IOException();
            raw=File.createTempFile("capture-",".jpg",dir);
            cameraTime=System.currentTimeMillis();
            camera.launch(FileProvider.getUriForFile(this,getPackageName()+".m2.files",raw));
        }catch(IOException|RuntimeException ex){
            if(raw!=null)raw.delete();raw=null;
            say("Camera unavailable or denied. Choose a photo instead.");
        }
    }
    private void prepare(Uri uri,File cameraFile){
        setBusy(true);
        app.getIoExecutor().execute(()->{
            try{
                File clean=PhotoCodec.clean(this,uri);
                runOnUiThread(()->{
                    if(!active()){clean.delete();return;}
                    clearPreview();
                    image=clean;captured=cameraFile==null?0:cameraTime;
                    consent.setChecked(false);showPhoto();setBusy(false);
                    types.setSelection(0);
                    analysePhoto();
                    if(cameraFile==null)chooseTime();
                });
            }catch(IOException|RuntimeException e){
                runOnUiThread(()->{if(active()){setBusy(false);say("Cannot read image. Choose a different photo.");}});
            }finally{if(cameraFile!=null)cameraFile.delete();}
        });
    }
    private void analysePhoto(){
        if(inference!=null)inference.cancel(false);
        prediction=null;
        accept.setVisibility(View.GONE);
        analysis.setText(com.example.treeguardum.BuildConfig.DEBUG?R.string.m3_loading:R.string.m3_manual);
        File photo=image;
        inference=app.getIoExecutor().submit(()->{
            Prediction result=PhotoClassifier.classify(getApplicationContext(),photo);
            runOnUiThread(()->{
                if(!active() || photo!=image)return;
                prediction=result;
                showPrediction();
            });
        });
    }

    private void showPrediction(){
        if(prediction.category==null){
            analysis.setText("validation_pending".equals(prediction.reason)?R.string.m3_manual:R.string.m3_unavailable);
            return;
        }
        boolean confident=prediction.reason==null;
        analysis.setText(getString(confident?R.string.m3_result:R.string.m3_low,
                ReportData.label(prediction.category),100*prediction.score));
        accept.setVisibility(confident?View.VISIBLE:View.GONE);
    }

    private void clearPreview(){if(image!=null && image.getParentFile().equals(getCacheDir()))image.delete();}
    private void showPhoto(){
        if(image==null||!image.isFile()){image=null;consent.setChecked(false);return;}
        preview.setImageBitmap(BitmapFactory.decodeFile(image.getPath()));
        preview.setVisibility(android.view.View.VISIBLE);
        time.setText(captured==0?"Confirm capture time":DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM,DateFormat.SHORT).format(new Date(captured))+"  ·  Edit");
    }
    private void chooseTime(){
        if(image==null){say("Choose a photo first.");return;}
        Calendar t=Calendar.getInstance();
        if(captured!=0)t.setTimeInMillis(captured);
        new DatePickerDialog(this,(picker,y,m,d)->{
            t.set(y,m,d);
            new TimePickerDialog(this,(clock,h,min)->{
                t.set(Calendar.HOUR_OF_DAY,h);t.set(Calendar.MINUTE,min);
                t.set(Calendar.SECOND,0);t.set(Calendar.MILLISECOND,0);
                captured=t.getTimeInMillis();showPhoto();
            },t.get(Calendar.HOUR_OF_DAY),t.get(Calendar.MINUTE),true).show();
        },t.get(Calendar.YEAR),t.get(Calendar.MONTH),t.get(Calendar.DAY_OF_MONTH)).show();
    }

    @SuppressLint("MissingPermission")
    private void locate(boolean ask){
        boolean fine=checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if(!fine && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            if(ask)permissions.launch(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION});
            else say("Location permission denied. Tap the campus map instead.");
            return;
        }
        try{
            stopGps();
            String provider=fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER)?
                    LocationManager.GPS_PROVIDER:LocationManager.NETWORK_PROVIDER;
            if(!manager.isProviderEnabled(provider)){timedOut.run();return;}
            manager.requestLocationUpdates(provider,0L,0f,listener,Looper.getMainLooper());
            handler.postDelayed(timedOut,15000);
            say("Finding location… You can also move the pin.");
        }catch(RuntimeException e){timedOut.run();}
    }
    private void stopGps(){
        handler.removeCallbacks(timedOut);
        if(manager!=null)manager.removeUpdates(listener);
    }
    @Override protected void onStop(){stopGps();super.onStop();}
    private static String coord(double n){return String.format(Locale.US,"%.7f",n);}
    private boolean select(double a,double b,String mode,Double precision){
        if(!Double.isFinite(a)||!Double.isFinite(b)||!campus.contains(a,b)){
            source=null;location.setText("Outside the main campus. Select a point inside the outline.");
            latitude.setText("");longitude.setText("");campus.pin(Double.NaN,0);
            say("Choose a location inside UM main campus.");return false;
        }
        lat=a;lng=b;source=mode;accuracy=precision;
        latitude.setText(coord(a));longitude.setText(coord(b));campus.pin(a,b);
        location.setText("gps".equals(mode)?"GPS"+(precision==null?"":String.format(Locale.US," · ±%.0f m",precision)):"Manual pin");
        return true;
    }
    private boolean applyTyped(){
        stopGps();
        try{return select(Double.parseDouble(latitude.getText().toString()),
                Double.parseDouble(longitude.getText().toString()),"manual",null);}
        catch(NumberFormatException e){say("Tap the map or enter both coordinates.");return false;}
    }

    private void save(){
        if(busy || !active())return;
        if(image==null || !image.isFile()){say("Choose a photo.");return;}
        if(captured==0){chooseTime();return;}
        if(!ReportData.fresh(captured,System.currentTimeMillis())){say("Check current conditions. Use a photo from the last 24 hours and check the time.");return;}
        if(!consent.isChecked()){say("Review the photo and confirm sharing.");return;}
        if((source==null || !coord(lat).equals(latitude.getText().toString()) ||
                !coord(lng).equals(longitude.getText().toString())) && !applyTyped())return;
        if(types.getSelectedItemPosition()<1){say("Choose a hazard type.");return;}
        stopGps();setBusy(true);
        ReportData d=new ReportData();
        d.report_id=UUID.randomUUID().toString();
        d.lat=lat;d.lng=lng;d.location_source=source;d.accuracy_m=accuracy;
        d.captured_at=ReportData.utc(captured);
        d.category=ReportData.TYPES[types.getSelectedItemPosition()-1];
        (prediction==null?Prediction.manual(com.example.treeguardum.BuildConfig.DEBUG?"analysis_pending":"validation_pending"):prediction).applyTo(d);
        d.photo_share_consent_version="m2-v1";
        String memo=note.getText().toString().trim();
        d.note=memo.isEmpty()?null:memo;
        ReportStore.Entry e=new ReportStore.Entry();
        e.owner=owner;e.id=d.report_id;e.captured=captured;e.created=System.currentTimeMillis();
        e.payload=ReportData.JSON.toJson(d);
        File safe=image;
        app.getIoExecutor().execute(()->{
            File target=ReportWorker.photo(this,e.id);
            ReportStore.Rows rows=ReportStore.open(this);
            try{
                try(FileInputStream in=new FileInputStream(safe);FileOutputStream out=new FileOutputStream(target)){
                    byte[] buf=new byte[16384];int n;
                    while((n=in.read(buf))!=-1)out.write(buf,0,n);
                    out.getFD().sync();
                }
                rows.add(e);
            }catch(IOException|RuntimeException ex){
                target.delete();
                runOnUiThread(()->{if(active()){setBusy(false);say("Could not save. Check device storage and retry.");}});
                return;
            }
            ReportWorker.schedule(this,e);
            if(replacement!=null){
                ReportStore.Entry old=rows.get(owner,replacement);
                if(old!=null && "failed".equals(old.state)){rows.delete(old);ReportWorker.photo(this,old.id).delete();}
            }
            clearPreview();
            runOnUiThread(()->{
                if(active()){startActivity(new Intent(this,HistoryActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));finish();}
            });
        });
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        if(raw!=null)b.putString("raw",raw.getPath());
        if(image!=null)b.putString("preview",image.getPath());
        if(prediction!=null)b.putString("m3",ReportData.JSON.toJson(prediction));
        b.putLong("cameraTime",cameraTime);b.putLong("time",captured);
        if(source!=null){b.putString("source",source);b.putDouble("lat",lat);b.putDouble("lng",lng);}
        if(accuracy!=null)b.putDouble("accuracy",accuracy);
    }
    @Override protected void onDestroy(){
        if(inference!=null)inference.cancel(false);
        if(isFinishing()&&!busy)clearPreview();
        super.onDestroy();
    }
}
