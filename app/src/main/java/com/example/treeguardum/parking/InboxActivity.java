package com.example.treeguardum.parking;

import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.example.treeguardum.R;
import com.example.treeguardum.map.MapActivity;
import com.example.treeguardum.map.ZoneState;
import java.util.*;

public final class InboxActivity extends CommunityScreen {
    static class Alert {
        String id,zone_id,zone_state,message;
        Date created_at,read_at;
    }
    static class Page {Alert[] alerts;String next_cursor;}
    private String draft,requestId;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!begin(R.layout.activity_inbox,state))return;
        View send=findViewById(R.id.broadcast);
        if(app.getCurrentProfile()!=null && app.getCurrentProfile().isAdmin()){
            send.setVisibility(View.VISIBLE);
            send.setOnClickListener(v->compose());
        }
        setup();
    }
    @Override void reload(){load(null);}
    private void load(String cursor){
        request(()->api.getJson("/alerts",Collections.singletonMap("cursor",cursor),Page.class),page->{
            if(cursor==null)rows.removeAllViews();
            else rows.removeViewAt(rows.getChildCount()-1);
            if(rows.getChildCount()==0&&page.alerts.length==0)status.setText("No alerts in the last 14 days. Choose alerts in Parking and alert settings.");
            for(Alert a:page.alerts){
                String type=a.zone_id==null?"Campus broadcast":ZoneState.fromApi(a.zone_state).label;
                action((a.read_at==null?"New · ":"")+type+"\n"+a.message+"\n"+when(a.created_at),v->
                    request(()->api.putJson("/alerts/"+a.id+"/read",Collections.emptyMap(),Object.class),ok->{
                        v.setAlpha(0.8f);
                        ((android.widget.Button)v).setText(type+"\n"+a.message+"\n"+when(a.created_at));
                        if(a.zone_id!=null)startActivity(new Intent(this,MapActivity.class).putExtra("zone",a.zone_id));
                        else new AlertDialog.Builder(this).setTitle(type).setMessage(a.message).setPositiveButton("Close",null).show();
                    }));
                if(a.id.equals(getIntent().getStringExtra("alert_id"))){
                    getIntent().removeExtra("alert_id");rows.getChildAt(rows.getChildCount()-1).performClick();
                }
            }
            if(page.next_cursor!=null)action("Older alerts",v->load(page.next_cursor));
        });
    }
    private void compose(){
        EditText text=new EditText(this);
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(140)});
        text.setHint("140 characters · No personal details");
        text.setText(draft);
        new AlertDialog.Builder(this).setTitle("Campus broadcast").setView(text)
            .setNegativeButton("Cancel",null).setPositiveButton("Preview",(dialog,which)->{
                String msg=text.getText().toString().trim();
                if(msg.isEmpty()){say("Enter a message.");return;}
                if(!msg.equals(draft)){draft=msg;requestId=UUID.randomUUID().toString();}
                String key=requestId;
                new AlertDialog.Builder(this).setTitle("Send to all opted-in users?")
                    .setMessage(msg+"\n\nOne broadcast is allowed every 30 minutes.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Send",(d,w)->
                      request(()->api.postJson("/admin/broadcasts",Collections.singletonMap("message",msg),key,Object.class),
                      ok->{draft=null;say("Broadcast sent to inboxes.");reload();})).show();
            }).show();
    }
}
