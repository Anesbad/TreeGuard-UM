package com.example.treeguardum.map;

import androidx.lifecycle.*;
import com.example.treeguardum.core.*;
import java.util.*;

public final class MapViewModel extends ViewModel {
    final MutableLiveData<MapFeedState> feed=new MutableLiveData<>();
    final MapApiClient client=new MapApiClient();
    private boolean loading;

    void refresh(){
        if(loading)return;
        loading=true;
        AppContainer app=AppContainer.getInstance();
        MapFeedState previous=feed.getValue();
        app.getIoExecutor().execute(()->{
            MapFeedState result;
            try{
                result=new MapFeedState(client.zones(),false,java.text.DateFormat.getTimeInstance().format(new Date()),null);
            }catch(ApiError|RuntimeException e){
                result=new MapFeedState(previous==null?Collections.emptyList():previous.activeZones,true,
                    previous==null?null:previous.fetchedAtIso,"Live zones unavailable");
            }
            MapFeedState next=result;
            app.getMainHandler().post(()->{loading=false;feed.setValue(next);});
        });
    }
}
