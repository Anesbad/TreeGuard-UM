package com.example.treeguardum.report;

import android.content.Context;
import android.graphics.*;
import android.util.AttributeSet;
import android.view.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Offline picker. Geography arrays use GeoJSON order [longitude, latitude]. */
public final class CampusView extends View {
    static class MapData {
        double[][] boundary;
        double[][][] roads, water, buildings;
        Object[][] labels;
    }
    private static MapData data;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dp=getResources().getDisplayMetrics().density;
    private double cx=101.6559,cy=3.12575,level=1,lat=Double.NaN,lng;
    public interface Listener { void selected(double lat,double lng); }
    public Listener listener;
    public CampusView(Context c, AttributeSet attrs) {
        super(c,attrs);
        if (data==null) try (Reader r=new InputStreamReader(c.getAssets().open("m2_campus.json"),StandardCharsets.UTF_8)) {
            data=ReportData.JSON.fromJson(r,MapData.class);
        } catch(IOException e){ throw new IllegalStateException("Missing campus map",e); }
        setClickable(true);
    }
    private double scale(){ return level*Math.min(getWidth()/.0175,getHeight()/.0265); }
    private float x(double longitude){return (float)(getWidth()/2.0+(longitude-cx)*scale());}
    private float y(double latitude){return (float)(getHeight()/2.0-(latitude-cy)*scale());}
    public void zoom(boolean in){
        level=Math.max(1,Math.min(8,level*(in?2:.5)));
        cx=level==1 || Double.isNaN(lat)?101.6559:lng;
        cy=level==1 || Double.isNaN(lat)?3.12575:lat;
        invalidate();
    }
    public void pin(double a,double b){
        lat=a;lng=b;
        if (level>1 && (x(b)<0||x(b)>getWidth()||y(a)<0||y(a)>getHeight())) {cx=b;cy=a;}
        invalidate();
    }
    public boolean contains(double a,double b){
        double[][] p=data.boundary;
        boolean inside=false;
        for(int i=0,j=p.length-1;i<p.length;j=i++){
            double u=p[i][0],v=p[i][1],dx=p[j][0]-u,dy=p[j][1]-v;
            if (Math.abs((b-u)*dy-(a-v)*dx)<1e-13 && (a-v)*(a-p[j][1])<=0 && (b-u)*(b-p[j][0])<=0) return true;
            if ((v>a)!=(p[j][1]>a) && b < u+(a-v)*dx/dy) inside=!inside;
        }
        return inside;
    }
    private void line(Canvas c,double[][] points,int color,float stroke){
        Path path=new Path();
        path.moveTo(x(points[0][0]),y(points[0][1]));
        for(int i=1;i<points.length;i++)path.lineTo(x(points[i][0]),y(points[i][1]));
        paint.setColor(color);
        paint.setStyle(stroke==0?Paint.Style.FILL:Paint.Style.STROKE);
        paint.setStrokeWidth(stroke*dp);
        c.drawPath(path,paint);
    }
    @Override protected void onDraw(Canvas c) {
        c.drawColor(0xffeff2ed);
        line(c,data.boundary,0xffd6ebd9,0);
        for(double[][] a:data.buildings)line(c,a,0xffb6c6bc,0);
        for(double[][] a:data.roads)line(c,a,Color.WHITE,1.3f);
        for(double[][] a:data.water)line(c,a,0xff8ecbdc,0);
        line(c,data.boundary,0xff42825e,1.3f);
        paint.setTextSize(11*dp);paint.setFakeBoldText(true);
        paint.setTextAlign(Paint.Align.CENTER);
        for(Object[] label:data.labels){
            float x=x((double)label[0]),y=y((double)label[1]);
            String name=(String)label[2];
            paint.setStyle(Paint.Style.STROKE);paint.setColor(Color.WHITE);paint.setStrokeWidth(3*dp);
            c.drawText(name,x,y,paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xff163d2c);c.drawText(name,x,y,paint);
        }
        if(!Double.isNaN(lat)){
            paint.setColor(Color.WHITE);c.drawCircle(x(lng),y(lat),10*dp,paint);
            paint.setColor(0xffb3261e);c.drawCircle(x(lng),y(lat),7*dp,paint);
            paint.setColor(Color.WHITE);c.drawCircle(x(lng),y(lat),2*dp,paint);
        }
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override public boolean onTouchEvent(MotionEvent ev){
        int action=ev.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN)getParent().requestDisallowInterceptTouchEvent(true);
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP)getParent().requestDisallowInterceptTouchEvent(false);
        if(action==MotionEvent.ACTION_CANCEL)return true;
        double a=cy-(ev.getY()-getHeight()/2.0)/scale(),b=cx+(ev.getX()-getWidth()/2.0)/scale();
        if(listener!=null && (contains(a,b)||action==MotionEvent.ACTION_UP))listener.selected(a,b);
        if(action==MotionEvent.ACTION_UP)performClick();
        return true;
    }
}
