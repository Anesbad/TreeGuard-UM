package com.example.treeguardum.parking;

import android.view.View;
import android.widget.*;
import com.example.treeguardum.R;
import com.example.treeguardum.core.*;
import com.example.treeguardum.report.ReportScreen;
import com.google.android.material.button.MaterialButton;
import java.util.*;

abstract class CommunityScreen extends ReportScreen {
    final ApiClient api=app.getApiClient();
    LinearLayout rows;
    TextView status;
    private boolean busy;

    abstract void reload();
    interface Job<T> { T run() throws ApiError; }

    void setup(){
        rows=findViewById(R.id.rows);
        status=findViewById(R.id.status);
        findViewById(R.id.refresh).setOnClickListener(v->reload());
        reload();
    }

    <T> void request(Job<T> job,java.util.function.Consumer<T> done){
        if(busy){ say("Please wait for the current request.");return; }
        busy=true;
        status.setText("Updating…");
        app.getIoExecutor().execute(()->{
            try{
                if(!owner.equals(app.getSessionProvider().cachedUid()))throw ApiError.signedOut();
                T result=job.run();
                runOnUiThread(()->{
                    busy=false;
                    if(active()){status.setText("");done.accept(result);}
                });
            }catch(ApiError e){
                runOnUiThread(()->{
                    busy=false;
                    if(active()){status.setText(e.getMessage()+" Refresh to check current data.");say(e.getMessage());}
                });
            }
        });
    }

    void action(String text,View.OnClickListener listener){
        Button b=new MaterialButton(this,null,com.google.android.material.R.attr.materialButtonOutlinedStyle);
        b.setText(text);
        b.setOnClickListener(listener);
        rows.addView(b);
    }

    static String when(Date date){
        return java.text.DateFormat.getDateTimeInstance(3,3).format(date);
    }
}
