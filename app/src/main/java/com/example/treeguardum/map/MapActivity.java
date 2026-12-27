package com.example.treeguardum.map;

import android.os.Bundle;
import com.example.treeguardum.R;
import com.example.treeguardum.report.ReportScreen;
import org.maplibre.android.MapLibre;

public final class MapActivity extends ReportScreen {
    @Override protected void onCreate(Bundle state){
        MapLibre.getInstance(getApplicationContext());
        super.onCreate(state);
        if(!begin(R.layout.activity_map,state))return;
        if(state==null)getSupportFragmentManager().beginTransaction()
            .replace(R.id.map_host,new CampusMapFragment()).commitNow();
        findViewById(R.id.refresh).setOnClickListener(v->{
            CampusMapFragment f=(CampusMapFragment)getSupportFragmentManager().findFragmentById(R.id.map_host);
            if(f!=null)f.triggerRefresh();
        });
    }
}
