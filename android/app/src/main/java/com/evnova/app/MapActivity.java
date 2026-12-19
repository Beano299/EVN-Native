package com.evnova.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.graphics.drawable.GradientDrawable;
import android.widget.Toast;
import android.os.ParcelFileDescriptor;
import java.io.File;

public final class MapActivity extends Activity {
    private ParcelFileDescriptor descriptor;
    private PdfRenderer renderer;
    private Bitmap pageBitmap;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        String path=getIntent().getStringExtra("map.path");
        try {
            if(path==null)throw new Exception("No map file was selected.");
            File mapFile=new File(path);
            if(path.toLowerCase().endsWith(".pdf")){
                descriptor=ParcelFileDescriptor.open(mapFile,ParcelFileDescriptor.MODE_READ_ONLY);
                renderer=new PdfRenderer(descriptor);
                if(renderer.getPageCount()<1)throw new Exception("The PDF has no pages.");
                PdfRenderer.Page page=renderer.openPage(0);
                int width=Math.max(1600,page.getWidth()*2);
                int height=Math.max(1000,page.getHeight()*2);
                pageBitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                pageBitmap.eraseColor(Color.BLACK);
                page.render(pageBitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                page.close();
            }else{
                pageBitmap=BitmapFactory.decodeFile(path);
                if(pageBitmap==null)throw new Exception("The image could not be decoded.");
            }
            FrameLayout root=new FrameLayout(this);
            root.addView(new MapCanvas(),new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.MATCH_PARENT));
            Button back=new Button(this);
            back.setText("←  BACK TO MAPS");
            back.setAllCaps(false);
            back.setTextColor(Color.WHITE);
            back.setTextSize(13f);
            back.setPadding(22,4,22,4);
            GradientDrawable buttonBg=new GradientDrawable();
            buttonBg.setColor(0xEE103653);
            buttonBg.setCornerRadius(18f);
            buttonBg.setStroke(2,0xFF20C9F5);
            back.setBackground(buttonBg);
            FrameLayout.LayoutParams backParams=new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.TOP|android.view.Gravity.START);
            backParams.setMargins(18,18,0,0);
            root.addView(back,backParams);
            back.setOnClickListener(v->finish());
            setContentView(root);
        } catch(Exception e) {
            Toast.makeText(this,"Could not open galaxy map: "+e.getMessage(),Toast.LENGTH_LONG).show();
            finish();
        }
    }

    @Override protected void onDestroy() {
        if(pageBitmap!=null&&!pageBitmap.isRecycled())pageBitmap.recycle();
        try{if(renderer!=null)renderer.close();}catch(Exception ignored){}
        try{if(descriptor!=null)descriptor.close();}catch(Exception ignored){}
        super.onDestroy();
    }

    private final class MapCanvas extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        private final Paint label=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ScaleGestureDetector scaleDetector;
        private float zoom=1f,offsetX,offsetY,lastX,lastY;
        private boolean dragging;
        MapCanvas() {
            super(MapActivity.this);
            setBackgroundColor(Color.BLACK);
            label.setColor(Color.WHITE);label.setTextSize(30f);label.setShadowLayer(4f,1f,1f,Color.BLACK);
            scaleDetector=new ScaleGestureDetector(MapActivity.this,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
                @Override public boolean onScale(ScaleGestureDetector detector){
                    zoom=Math.max(1f,Math.min(6f,zoom*detector.getScaleFactor()));
                    invalidate();return true;
                }
            });
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if(pageBitmap==null)return;
            float fit=Math.min(getWidth()/(float)pageBitmap.getWidth(),getHeight()/(float)pageBitmap.getHeight());
            float scale=fit*zoom;
            float left=(getWidth()-pageBitmap.getWidth()*scale)/2f+offsetX;
            float top=(getHeight()-pageBitmap.getHeight()*scale)/2f+offsetY;
            canvas.drawBitmap(pageBitmap,null,new Rect(
                Math.round(left),Math.round(top),
                Math.round(left+pageBitmap.getWidth()*scale),
                Math.round(top+pageBitmap.getHeight()*scale)),paint);
            canvas.drawText("ESCAPE VELOCITY GALAXY MAP  •  PINCH TO ZOOM  •  DRAG TO PAN  •  BACK TO EXIT",
                24f,getHeight()-24f,label);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            scaleDetector.onTouchEvent(event);
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:
                    lastX=event.getX();lastY=event.getY();dragging=true;return true;
                case MotionEvent.ACTION_POINTER_DOWN:
                    dragging=false;return true;
                case MotionEvent.ACTION_MOVE:
                    if(dragging&&!scaleDetector.isInProgress()&&event.getPointerCount()==1){
                        offsetX+=event.getX()-lastX;offsetY+=event.getY()-lastY;
                        lastX=event.getX();lastY=event.getY();invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_POINTER_UP:
                    if(event.getPointerCount()>2)dragging=false;
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging=false;return true;
            }
            return true;
        }
    }
}
