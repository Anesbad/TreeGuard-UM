package com.example.treeguardum.map;

import android.graphics.Color;
import android.graphics.Bitmap;
import android.widget.*;
import com.example.treeguardum.R;
import com.example.treeguardum.core.*;
import com.google.gson.*;
import org.maplibre.android.style.layers.BackgroundLayer;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;


import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.layers.CircleLayer;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.sources.GeoJsonSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CampusMapFragment extends Fragment {
    private static final String SOURCE_ZONES = "treeguard-zones-src";
    private static final String LAYER_ZONE_CIRCLE = "treeguard-zone-circle";


    private MapView mapView;
    @Nullable private MapLibreMap mapLibreMap;
    private TextView tvStatusBanner;
    private MapViewModel viewModel;
    private final AppContainer app=AppContainer.getInstance();
    private List<ZoneRecord> zones=Collections.emptyList();
    private final Runnable refresh=new Runnable(){
        @Override public void run(){
            triggerRefresh();
            if(mapView!=null)mapView.postDelayed(this,30000);
        }
    };

    @Override public View onCreateView(@NonNull LayoutInflater inflater,ViewGroup parent,Bundle state){
        return inflater.inflate(R.layout.fragment_campus,parent,false);
    }
    @Override public void onViewCreated(@NonNull View view,Bundle state){
        viewModel=new ViewModelProvider(this).get(MapViewModel.class);
        mapView=view.findViewById(R.id.mapView);
        tvStatusBanner=view.findViewById(R.id.status);
        tvStatusBanner.setText("Loading active zones…");
        view.findViewById(R.id.browse).setOnClickListener(v->browse());
        mapView.onCreate(state);
        MapView current=mapView;
        mapView.getMapAsync(map->{
            if(current!=mapView)return;
            mapLibreMap=map;
            map.setStyle(new Style.Builder().fromJson("{\"version\":8,\"sources\":{},\"layers\":[]}"),style->{
                if(current!=mapView)return;
                initCampusBoundaryLayer(style);
                initZonesLayers(style);
                bindMapClickHandler(map);
                renderZonesGeoJson(zones);
            });
        });
        viewModel.feed.observe(getViewLifecycleOwner(),feed->{
            zones=feed.activeZones;
            renderZonesGeoJson(zones);
            String time=feed.fetchedAtIso==null?"":" · "+feed.fetchedAtIso;
            tvStatusBanner.setText(feed.staleCache?feed.errorMessage+(time.isEmpty()?" · Retry with Refresh":" · Cached"+time):
                zones.size()+" active zones"+time);
        });
        String id=requireActivity().getIntent().getStringExtra("zone");
        if(id!=null){requireActivity().getIntent().removeExtra("zone");showDetail(id);}
    }

    private void browse(){
        if(zones.isEmpty()){toast("No active zones loaded.");return;}
        List<ZoneRecord> snapshot=zones;
        String[] titles=new String[snapshot.size()];
        for(int i=0;i<titles.length;i++){
            ZoneRecord z=snapshot.get(i);
            titles[i]=z.category.label+" · "+z.badgeText();
        }
        new AlertDialog.Builder(requireContext()).setTitle("Active zones").setItems(titles,(d,i)->showDetail(snapshot.get(i).id)).show();
    }

    // Both the editable pin picker and MapLibre use the bundled ODbL extract.
    private void initCampusBoundaryLayer(Style style){
        style.addLayer(new BackgroundLayer("campus-background").withProperties(PropertyFactory.backgroundColor(0xffedf3ed)));
        try(java.io.Reader reader=new java.io.InputStreamReader(requireContext().getAssets().open("m2_campus.json"),StandardCharsets.UTF_8)){
            JsonObject data=JsonParser.parseReader(reader).getAsJsonObject();
            for(String key:new String[]{"boundary","buildings","roads","water"}){
                JsonArray lines=data.getAsJsonArray(key);
                if(key.equals("boundary")){
                    JsonArray wrapped=new JsonArray();wrapped.add(lines);lines=wrapped;
                }
                JsonObject geometry=new JsonObject();
                geometry.addProperty("type","MultiLineString");
                geometry.add("coordinates",lines);
                style.addSource(new GeoJsonSource(key,geometry.toString()));
                int color=key.equals("water")?0xff65b0d4:key.equals("buildings")?0xffb9cabb:key.equals("roads")?Color.WHITE:0xff398155;
                style.addLayer(new LineLayer(key+"-line",key).withProperties(PropertyFactory.lineColor(color),
                    PropertyFactory.lineWidth(key.equals("roads")?3f:1.4f)));
            }
            // Native text views stay readable without a hosted font or sprite service.
            FrameLayout labels=requireView().findViewById(R.id.landmarks);
            for(JsonElement row:data.getAsJsonArray("labels")){
                JsonArray label=row.getAsJsonArray();
                TextView text=new TextView(requireContext());
                text.setText(label.get(2).getAsString());
                text.setTag(new LatLng(label.get(1).getAsDouble(),label.get(0).getAsDouble()));
                text.setTextColor(0xff173e2d);
                text.setBackgroundColor(0xdfffffff);
                text.setTextSize(11);
                labels.addView(text,-2,-2);
            }
            Runnable position=()->{
                if(mapLibreMap==null || !labels.isAttachedToWindow())return;
                labels.setVisibility(mapLibreMap.getCameraPosition().zoom<13.3?View.INVISIBLE:View.VISIBLE);
                for(int i=0;i<labels.getChildCount();i++){
                    View label=labels.getChildAt(i);
                    android.graphics.PointF point=mapLibreMap.getProjection().toScreenLocation((LatLng)label.getTag());
                    label.setX(point.x-label.getWidth()/2f);
                    label.setY(point.y+12*label.getResources().getDisplayMetrics().density);
                }
            };
            labels.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->position.run());
            mapLibreMap.addOnCameraMoveListener(position::run);
            mapLibreMap.addOnCameraIdleListener(position::run);
            labels.post(position);
        }catch(IOException e){toast("Campus data unavailable.");}
        mapLibreMap.setCameraPosition(new CameraPosition.Builder().target(new LatLng(3.12575,101.6559)).zoom(13.7).build());
    }

    private void initZonesLayers(Style style) {
        style.addSource(new GeoJsonSource(SOURCE_ZONES, "{\"type\":\"FeatureCollection\",\"features\":[]}"));

        // 35 metres at UM latitude, in screen pixels for 512px world tiles at zoom zero.
        style.addLayer(new CircleLayer("illustrative-radius",SOURCE_ZONES).withProperties(
            PropertyFactory.circleRadius(Expression.interpolate(Expression.exponential(2f), Expression.zoom(),
                Expression.stop(12,1.84f),Expression.stop(20,470f))),
            PropertyFactory.circleColor(0x44b8321a),PropertyFactory.circleStrokeColor(0x88b8321a),
            PropertyFactory.circleStrokeWidth(1f)));
        style.addLayer(new CircleLayer(LAYER_ZONE_CIRCLE, SOURCE_ZONES)
                .withProperties(
                        PropertyFactory.circleRadius(Expression.match(
                                Expression.get("state"),
                                Expression.literal(9f),
                                Expression.stop("corroborated", 12f),
                                Expression.stop("community_reported", 9f)
                        )),
                        PropertyFactory.circleColor(Expression.match(
                                Expression.get("state"),
                                Expression.color(0xffa45200),
                                Expression.stop("corroborated", Expression.color(0xffb31412)),
                                Expression.stop("community_reported", Expression.color(0xffad5c00))
                        )),
                        PropertyFactory.circleStrokeWidth(2.5f),
                        PropertyFactory.circleStrokeColor(Color.WHITE)
                ));

    }

    private void bindMapClickHandler(MapLibreMap map) {
        map.addOnMapClickListener(point -> {
            android.graphics.PointF screenPt = map.getProjection().toScreenLocation(point);
            List<org.maplibre.geojson.Feature> hits =
                    map.queryRenderedFeatures(screenPt, LAYER_ZONE_CIRCLE,"illustrative-radius");
            if (hits.isEmpty()) return false;

            org.maplibre.geojson.Feature hit = hits.get(0);
            String zoneId = hit.getStringProperty("id");
            if (TextUtils.isEmpty(zoneId)) return false;

            showDetail(zoneId);
            return true;
        });
    }

    private void renderZonesGeoJson(List<ZoneRecord> zones) {
        if (mapLibreMap == null || mapLibreMap.getStyle() == null) return;
        GeoJsonSource source = mapLibreMap.getStyle().getSourceAs(SOURCE_ZONES);
        if (source == null) return;

        List<org.maplibre.geojson.Feature> features = new ArrayList<>();
        for (ZoneRecord z : zones) {
            if (!z.state.isActiveOnMap()) continue;
            org.maplibre.geojson.Point pt = org.maplibre.geojson.Point.fromLngLat(z.lng, z.lat);
            org.maplibre.geojson.Feature f = org.maplibre.geojson.Feature.fromGeometry(pt, null, z.id);
            f.addStringProperty("id", z.id);
            f.addStringProperty("category", z.category.apiValue);
            f.addStringProperty("state", z.state.apiValue);
            f.addNumberProperty("radius_m", z.radiusMeters);
            f.addNumberProperty("visible_count", z.visibleCount);
            f.addStringProperty("updated_at", z.updatedAtIso);
            features.add(f);
        }
        source.setGeoJson(org.maplibre.geojson.FeatureCollection.fromFeatures(features));
    }

    public void triggerRefresh(){viewModel.refresh();}
    private void toast(String message){
        if(isAdded())Toast.makeText(requireContext(),message,Toast.LENGTH_LONG).show();
    }

    private void showDetail(String id){
        MapView current=mapView;
        app.getIoExecutor().execute(()->{
            try{
                ZoneRecord zone=viewModel.client.detail(id);
                app.getMainHandler().post(()->{
                    if(current!=mapView||!isResumed())return;
                    if(zone.state.isActiveOnMap())focusZone(zone.lat,zone.lng);
                    else triggerRefresh();
                    showSheet(zone);
                });
            }catch(ApiError|RuntimeException e){
                app.getMainHandler().post(()->{
                    if(current==mapView){toast("Zone unavailable. Refresh to see current reports.");triggerRefresh();}
                });
            }
        });
    }

    private void showSheet(ZoneRecord zone){
        List<ZoneReportSummary> photos=new ArrayList<>();
        for(ZoneReportSummary report:zone.reports)if(report.photoAvailable)photos.add(report);
        String timestamp=java.text.DateFormat.getDateTimeInstance(3,3).format(
            new Gson().fromJson(new JsonPrimitive(zone.updatedAtIso),java.util.Date.class));
        AlertDialog.Builder builder=new AlertDialog.Builder(requireContext())
            .setTitle(zone.category.label+" · "+zone.badgeText()).setNegativeButton("Close",null);
        if(photos.isEmpty()){
            builder.setMessage("Updated "+timestamp+"\nNo public photos available.").show();return;
        }
        LinearLayout panel=new LinearLayout(requireContext());
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding=(int)(16*getResources().getDisplayMetrics().density);
        panel.setPadding(padding,0,padding,0);
        TextView info=new TextView(requireContext());
        info.setText("Updated "+timestamp);
        panel.addView(info);
        ImageView image=new ImageView(requireContext());
        image.setContentDescription(zone.category.label+" report photo");
        image.setAdjustViewBounds(true);
        panel.addView(image,-1,14*padding);
        TextView status=new TextView(requireContext());
        panel.addView(status);
        Button next=new com.google.android.material.button.MaterialButton(requireContext());
        Button flag=new com.google.android.material.button.MaterialButton(requireContext());
        flag.setText("Flag photo");next.setText("Next photo");
        panel.addView(next);panel.addView(flag);
        ScrollView scroll=new ScrollView(requireContext());scroll.addView(panel);
        AlertDialog dialog=builder.setView(scroll).show();
        int[] index={0};
        Runnable load=()->{
            String report=photos.get(index[0]).reportId;
            next.setEnabled(false);flag.setEnabled(false);
            status.setText("Loading photo…");image.setImageDrawable(null);
            app.getIoExecutor().execute(()->{
                Bitmap photo=null;
                try{
                    JsonObject meta=app.getApiClient().getJson("/reports/"+report+"/photo",Collections.emptyMap(),JsonObject.class);
                    photo=PhotoDownload.load(meta.get("url").getAsString());
                }catch(IOException|RuntimeException ignored){}
                Bitmap result=photo;
                app.getMainHandler().post(()->{
                    if(!isAdded()||!dialog.isShowing())return;
                    image.setImageBitmap(result);
                    status.setText(result==null?"Photo unavailable. Tap here to retry.":"Photo "+(index[0]+1)+" of "+photos.size());
                    next.setEnabled(true);
                    next.setVisibility(photos.size()>1?View.VISIBLE:View.GONE);
                    flag.setEnabled(result!=null);
                    flag.setOnClickListener(v->flagPhoto(report));
                });
            });
        };
        next.setOnClickListener(v->{index[0]=(index[0]+1)%photos.size();load.run();});
        status.setOnClickListener(v->{if(next.isEnabled()&&image.getDrawable()==null)load.run();});
        load.run();
    }

    private void flagPhoto(String id){
        FlagReason[] reasons=FlagReason.values();
        String[] labels=new String[reasons.length];
        for(int i=0;i<labels.length;i++)labels[i]=reasons[i].label;
        new AlertDialog.Builder(requireContext()).setTitle("Why flag this photo?").setNegativeButton("Cancel",null)
            .setItems(labels,(d,index)->app.getIoExecutor().execute(()->{
                try{
                    app.getApiClient().postJson("/reports/"+id+"/flags",Collections.singletonMap("reason",reasons[index].apiValue),null,Object.class);
                    app.getMainHandler().post(()->toast("Flag sent for review."));
                }catch(ApiError e){app.getMainHandler().post(()->toast(e.getMessage()));}
            })).show();
    }

    public void focusZone(double lat, double lng) {
        if (mapLibreMap != null) {
            mapLibreMap.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lng), 16.5f));
        }
    }

    @Override public void onStart() { super.onStart(); if (mapView != null) mapView.onStart(); }
    @Override public void onResume() { super.onResume(); if (mapView != null){mapView.onResume();refresh.run();} }
    @Override public void onPause() { super.onPause(); if (mapView != null){mapView.removeCallbacks(refresh);mapView.onPause();} }
    @Override public void onStop() { super.onStop(); if (mapView != null) mapView.onStop(); }
    @Override public void onDestroyView() { super.onDestroyView(); if (mapView != null) mapView.onDestroy(); mapView = null;mapLibreMap=null; }
    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mapView != null) mapView.onSaveInstanceState(outState);
    }
}
