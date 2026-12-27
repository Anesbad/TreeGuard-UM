package com.example.treeguardum.report;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.*;
import com.example.treeguardum.R;
import com.example.treeguardum.core.*;

public abstract class ReportScreen extends AppCompatActivity {
    protected final AppContainer app=AppContainer.getInstance();
    protected String owner;
    protected boolean begin(int layout,Bundle state) {
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(layout);
        View root=findViewById(R.id.m2_root);
        ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{
            androidx.core.graphics.Insets p=insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(p.left,p.top,p.right,p.bottom);
            return insets;
        });
        SessionProfile profile=app.getCurrentProfile();
        owner=state==null?null:state.getString("owner");
        if(owner==null && profile!=null)owner=profile.uid;
        if(owner==null)owner=app.getSessionProvider().cachedUid();
        if(!active()){finish();return false;}
        findViewById(R.id.m2_back).setOnClickListener(v->finish());
        return true;
    }
    protected boolean active(){
        String uid=app.getSessionProvider().cachedUid();
        SessionProfile p=app.getCurrentProfile();
        return !isDestroyed() && !isFinishing() && owner!=null &&
                owner.equals(uid!=null?uid:p==null?null:p.uid);
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("owner",owner);}
    @Override protected void onResume(){super.onResume();if(!active())finish();}
    protected void say(String msg){if(active())Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
}
