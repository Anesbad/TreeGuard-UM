package com.example.treeguardum.report;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.example.treeguardum.R;
import com.example.treeguardum.core.ApiError;
import com.google.android.material.card.MaterialCardView;
import java.util.*;
import java.text.DateFormat;

public final class HistoryActivity extends ReportScreen {
    private LinearLayout list;
    private TextView message;
    private int generation;
    private List<ReportStore.Entry> local=Collections.emptyList();
    private final Map<String,ReportData.Receipt> server=new LinkedHashMap<>();
    private boolean live;
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(!begin(R.layout.m2_history,state))return;
        list=findViewById(R.id.m2_list);
        message=findViewById(R.id.m2_message);
        findViewById(R.id.m2_refresh).setOnClickListener(v->{ReportWorker.recover(this);refresh();});
        ReportStore.open(this).watch(owner).observe(this,rows->{
            if(!active())return;
            local=rows;
            render();
        });
    }
    @Override protected void onResume(){super.onResume();if(active())refresh();}
    private void refresh(){
        int run=++generation;
        message.setText("Refreshing your reports…");
        app.getIoExecutor().execute(()->{
            try{
                List<ReportData.Receipt> data=new ReportGateway().mine();
                runOnUiThread(()->{
                    if(!active()||run!=generation)return;
                    server.clear();
                    for(ReportData.Receipt d:data)server.put(d.report_id,d);
                    live=true;
                    message.setText("Last checked at "+DateFormat.getTimeInstance().format(new Date()));
                    render();
                });
            }catch(ApiError e){
                runOnUiThread(()->{
                    if(!active()||run!=generation)return;
                    live=false;
                    message.setText("Showing saved information. "+e.getMessage());render();
                });
            }
        });
    }
    private int dp(int v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private TextView text(LinearLayout parent,String value,int size){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setPadding(0,0,0,dp(6));parent.addView(t);return t;
    }
    private void render(){
        list.removeAllViews();
        Set<String> seen=new HashSet<>();
        for(ReportStore.Entry e:local){
            ReportData.Receipt remote=server.get(e.id);
            if(remote==null && e.receipt!=null)remote=ReportData.JSON.fromJson(e.receipt,ReportData.Receipt.class);
            ReportData body=ReportData.JSON.fromJson(e.payload,ReportData.class);
            card(e.id,body.category,body.captured_at,remote,e);
            seen.add(e.id);
        }
        for(ReportData.Receipt r:server.values())if(!seen.contains(r.report_id))card(r.report_id,r.category,r.captured_at,r,null);
        if(list.getChildCount()==0)text(list,getString(R.string.m2_no_reports),15);
    }
    private void card(String id,String category,String timestamp,ReportData.Receipt r,ReportStore.Entry row){
        MaterialCardView card=new MaterialCardView(this);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(14);
        list.addView(card,lp);
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16),dp(16),dp(16),dp(12));card.addView(content);
        text(content,ReportData.label(category),19).setTypeface(null,android.graphics.Typeface.BOLD);
        text(content,timestamp==null?"":timestamp.replace('T',' ').replace("Z"," UTC"),13);
        text(content,"Report "+id,12).setTextIsSelectable(true);
        if(r!=null){
            String zone=ReportData.label(r.zone_state);
            String status="Synced · "+zone;
            if(!"visible".equals(r.visibility))status+=" · "+ReportData.label(r.visibility);
            if(r.photo_hidden)status+=" · Photo hidden";
            if(!live || !server.containsKey(id))status+=" (last known)";
            text(content,status,16).setTextColor(getColor(R.color.tg_primary));
            return;
        }
        if(row==null)return;
        boolean failed="failed".equals(row.state);
        text(content,failed?"Needs attention":"Pending sync",16).setTextColor(getColor(
                failed?R.color.tg_badge_flag_fg:R.color.tg_badge_warn_fg));
        if(row.error!=null)text(content,row.error,14);
        if(failed){
            Button edit=new Button(this);edit.setText("Correct and resubmit");
            edit.setOnClickListener(v->startActivity(new Intent(this,ReportActivity.class).putExtra("replace",id)));
            content.addView(edit);
        }else{
            Button retry=new Button(this);retry.setText("Retry sync");
            retry.setOnClickListener(v->{ReportWorker.schedule(this,row);say("Queued for sync when connected.");});
            content.addView(retry);
        }
        Button discard=new Button(this);discard.setText("Discard local copy");
        discard.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Discard local copy?")
                .setMessage("This stops pending retries. It cannot retract an upload already received by the server.")
                .setNegativeButton("Keep",null).setPositiveButton("Discard",(dialog,which)->{
                    androidx.work.WorkManager.getInstance(this).cancelUniqueWork("m2-"+id);
                    app.getIoExecutor().execute(()->{
                        ReportStore.open(this).delete(row);
                        ReportWorker.photo(this,id).delete();
                    });
                }).show());
        content.addView(discard);
    }
}
