package com.diy.keymapper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.List;

/** Local import and review. No service, device permissions or board writes. */
public final class LayoutActivity extends Activity {
    private static final int PICK = 45;
    private Ui ui;
    private Preview preview;
    private TextView status;
    private Button create, list, pick;
    private LinearLayout tools;
    private ProgressBar progress;
    private Thread worker;
    private List<LayoutScan.Hit> hits;
    private LayoutScan.Hit selected;
    private boolean placing;
    private int imageW, imageH;
    private String source;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new Ui(this,true,true);
        LinearLayout root = ui.column();
        root.setBackgroundColor(0xff101216);
        LinearLayout top = ui.line();
        top.setPadding(ui.px(6),0,ui.px(6),0);
        top.addView(ui.plain("返回",ui.sub,this::finish));
        status = ui.text("暗区突围",15,Color.WHITE,true);
        status.setSingleLine();
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(status,Ui.lp(0,-2,1));
        top.addView(pick = ui.plain("选择截图",ui.accent,this::choose));
        top.addView(list = ui.plain("按键",ui.accent,this::showList));
        top.addView(create = ui.button("新建配置",true,this::confirm));
        root.addView(top,Ui.lp(-1,-2,0));
        progress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setVisibility(View.GONE);
        root.addView(progress,Ui.lp(-1,ui.px(4),0));
        preview = new Preview();
        root.addView(preview,Ui.lp(-1,0,1));
        tools = ui.line();
        tools.setGravity(Gravity.CENTER);
        tools.addView(ui.plain("缩小",ui.accent,() -> resize(.92f)));
        tools.addView(ui.plain("放大",ui.accent,() -> resize(1.08f)));
        tools.addView(ui.plain("移除",ui.danger,() -> {
            if (selected.target.key == LayoutScan.JOY) hits.get(1).enabled = false;
            selected.enabled = false;
            select(null,false);
        }));
        tools.addView(ui.plain("完成",ui.good,() -> select(null,false)));
        root.addView(tools,Ui.lp(-1,-2,0));
        setContentView(root);
        select(null,false);
        if (state == null) choose();
        else {
            source = state.getString("uri");
            if (source != null) load(Uri.parse(source),state);
        }
    }

    private void choose() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
                .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(i,PICK); }
        catch (android.content.ActivityNotFoundException e) { fail("系统图片选择器不可用"); }
    }

    @Override protected void onActivityResult(int req, int result, Intent data) {
        super.onActivityResult(req,result,data);
        if (req != PICK) return;
        if (result == RESULT_OK && data != null && data.getData() != null) load(data.getData(),null);
        else if (hits == null) finish();
    }

    private void fail(String message) {
        pick.setEnabled(true);
        select(null,false);
        new AlertDialog.Builder(this).setTitle("未导入截图").setMessage(message)
                .setPositiveButton("重新选择",(d,w)->choose())
                .setNegativeButton("取消",(d,w)->{if (hits==null) finish();}).show();
    }

    private Bitmap decode(Uri uri, BitmapFactory.Options opts) throws IOException {
        try (InputStream s=getContentResolver().openInputStream(uri)) {
            if(s==null) throw new IOException();
            return BitmapFactory.decodeStream(s,null,opts);
        }
    }

    private void load(Uri uri, Bundle restore) {
        select(null,false);
        pick.setEnabled(false);
        list.setEnabled(false);
        create.setEnabled(false);
        preview.setEnabled(false);
        progress.setVisibility(View.VISIBLE);
        status.setText("正在识别按键…");
        worker = new Thread(() -> {
            String error="无法读取图片，请选择横屏布局原图。";
            try {
                BitmapFactory.Options opts=new BitmapFactory.Options();
                opts.inJustDecodeBounds=true;
                decode(uri,opts);
                int w=opts.outWidth,h=opts.outHeight;
                if (w<=h || h<400 || w>4*h || w>16000) {
                    runOnUiThread(()->endError("请选择完整横屏的自定义按键截图，短边至少 400 像素。"));
                    return;
                }
                opts.inJustDecodeBounds=false;
                opts.inSampleSize=1;
                while(w/opts.inSampleSize>3200 || h/opts.inSampleSize>1500) opts.inSampleSize*=2;
                Bitmap bitmap=decode(uri,opts);
                if(bitmap==null) throw new IOException();
                int width=bitmap.getWidth(), height=bitmap.getHeight();
                int[] px=new int[width*height];
                bitmap.getPixels(px,0,width,0,0,width,height);
                List<LayoutScan.Hit> found;
                try(InputStream s=new BufferedInputStream(getResources().openRawResource(R.raw.layout_features))) {
                    found=LayoutScan.detect(new LayoutScan.Frame(px,width,height),s);
                }
                if(found.stream().filter(a->a.enabled).count()<4) {
                    runOnUiThread(()->endError("匹配的控件太少。请选择暗区突围的自定义布局截图，关闭悬浮按键和标注后再试。"));
                    return;
                }
                runOnUiThread(()->{
                    if(isFinishing() || isDestroyed()) return;
                    hits=found; imageW=w; imageH=h; source=uri.toString();
                    preview.image=bitmap;
                    if(restore!=null) restoreHits(restore.getFloatArray("layout"));
                    progress.setVisibility(View.GONE);
                    preview.setEnabled(true);
                    pick.setEnabled(true);
                    select(null,false);
                });
                return;
            } catch (InterruptedException ex) { return; }
            catch (OutOfMemoryError ex) { error="图片过大，请选择较小的原比例截图。"; }
            catch (IOException | RuntimeException ex) { android.util.Log.w("Layout","Import failed",ex); }
            String message=error;
            runOnUiThread(()->endError(message));
        },"LayoutScan");
        worker.start();
    }

    private void endError(String message) {
        if(isFinishing() || isDestroyed()) return;
        progress.setVisibility(View.GONE);
        preview.setEnabled(true);
        fail(message);
    }

    @Override protected void onDestroy() {
        if (worker!=null) worker.interrupt();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if(hits==null) return;
        state.putString("uri",source);
        float[] a=new float[4*hits.size()];
        int i=0;
        for(LayoutScan.Hit hit:hits) {
            a[i++]=hit.enabled?1:0; a[i++]=hit.x; a[i++]=hit.y; a[i++]=hit.r;
        }
        state.putFloatArray("layout",a);
    }

    private void restoreHits(float[] a) {
        if(a==null || a.length!=4*hits.size()) return;
        int i=0;
        for(LayoutScan.Hit hit:hits) {
            hit.enabled=a[i++]!=0; hit.x=a[i++]; hit.y=a[i++]; hit.r=a[i++];
        }
    }

    private int count() {
        int n=0;
        if(hits!=null) for(LayoutScan.Hit a:hits) if(a.enabled) n++;
        return n;
    }

    private void select(LayoutScan.Hit hit,boolean place) {
        selected=hit;
        placing=place;
        tools.setVisibility(hit!=null && !place ? View.VISIBLE : View.GONE);
        int n=count();
        status.setText(hit==null ? (hits==null ? "暗区突围" : "暗区突围  ·  "+n+" 项")
                : (place?"点选位置：":"")+hit.target.title+"  ·  "+hit.label());
        list.setEnabled(hits!=null);
        list.setText(hits==null?"按键":"按键 ("+(hits.size()-n)+" 待补)");
        create.setEnabled(n>0 && !place);
        preview.invalidate();
    }

    private void showList() {
        String[] rows=new String[hits.size()];
        for(int i=0;i<rows.length;i++) {
            LayoutScan.Hit a=hits.get(i);
            rows[i]=(a.enabled?"已放置   ":"待补点   ")+a.target.title+"   ·   "+a.label();
        }
        new AlertDialog.Builder(this).setTitle("暗区突围 · 键位")
                .setItems(rows,(d,i)->{
                    LayoutScan.Hit a=hits.get(i);
                    if(a.target.key==LayoutScan.RUN && !hits.get(0).enabled) {
                        toast("请先放置移动轮盘"); return;
                    }
                    select(a,!a.enabled);
                }).setNegativeButton("返回",null).show();
    }

    private void resize(float factor) {
        if(selected==null) return;
        selected.r=Math.min(.25f,Math.max(.012f,selected.r*factor));
        position(selected,selected.x,selected.y);
    }

    private static float clamp(float value,float lo,float hi) {
        return Math.min(hi,Math.max(lo,value));
    }
    private void position(LayoutScan.Hit hit,float x,float y) {
        float rx=hit.r*imageH/imageW;
        hit.x=clamp(x,rx,1-rx);
        hit.y=clamp(y,hit.r,1-hit.r);
        hit.enabled=true;
        if(hit.target.key<0) {
            LayoutScan.Hit joy=hits.get(0), run=hits.get(1);
            if(run.enabled) {
                run.x=joy.x;
                run.y=clamp(run.y,Math.max(run.r,joy.y-7.99f*joy.r),joy.y-1.11f*joy.r);
                if(run.y<run.r) { run.enabled=false; toast("轮盘上方空间不足，冲刺已移入待补点"); }
            }
        }
        preview.invalidate();
    }

    private void confirm() {
        Store store=Store.get(this);
        Profile p=LayoutScan.profile(hits,imageW,imageH,"暗区突围");
        p.rotation=store.turn(getWindowManager().getDefaultDisplay().getRotation());
        StringBuilder note=new StringBuilder("新建本地配置，不修改已有键位，不自动写入开发板。");
        if(!p.uses(Keys.MOUSE_BACK).isEmpty() || !p.uses(Keys.MOUSE_FORWARD).isEmpty())
            note.append("\n原版只支持单键，切换倍率和检查弹匣暂用鼠标后、前侧键。");
        Point screen=new Point();
        getWindowManager().getDefaultDisplay().getRealSize(screen);
        if(Math.abs((double)screen.x*imageH/(screen.y*imageW)-1)>.025)
            note.append("\n截图与本机比例不同，请在悬浮编辑器复核位置。");
        if(count()<hits.size()) {
            note.append("\n\n未加入：");
            for(LayoutScan.Hit a:hits) if(!a.enabled) note.append(a.target.title).append("、");
            note.setLength(note.length()-1);
        }
        if(p.uses(9).size()>1 || p.uses(5).size()>1 || p.uses(0x15).size()>1)
            note.append("\n\n同键多点会同时触发；请确认各位置不会误触。");
        if(OverlayService.running) note.append("\n悬浮球运行中，保存后不切换当前配置。");
        new AlertDialog.Builder(this).setTitle("新建暗区突围配置？").setMessage(note)
                .setNegativeButton("返回检查",null).setPositiveButton("保存到手机",(d,w)->{
                    if(isFinishing()) return;
                    store.addLayout(p,!OverlayService.running);
                    toast("已保存："+p.name);
                    finish();
                }).show();
    }
    private void toast(String message) { Toast.makeText(this,message,Toast.LENGTH_SHORT).show(); }

    @Override public void onBackPressed() {
        if(selected!=null) select(null,false); else super.onBackPressed();
    }

    private final class Preview extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
        final RectF area=new RectF();
        Bitmap image;
        LayoutScan.Hit drag;
        float dx,dy;
        Preview() { super(LayoutActivity.this); setBackgroundColor(0xff080a0c); }
        void circle(Canvas c,float x,float y,float r,String key,int color,boolean active) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x55000000);
            c.drawCircle(x,y,r,paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(active?Color.WHITE:color);
            paint.setStrokeWidth(active?2*ui.dp:1.25f*ui.dp);
            c.drawCircle(x,y,Math.max(0,r-paint.getStrokeWidth()/2),paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setTextSize(Math.min(r*1.2f,14*ui.dp));
            float width=paint.measureText(key);
            if(width>1.55f*r) paint.setTextSize(paint.getTextSize()*1.55f*r/width);
            paint.setShadowLayer(3,0,1,Color.BLACK);
            c.drawText(key,x,y-(paint.ascent()+paint.descent())/2,paint);
            paint.clearShadowLayer();
        }
        @Override protected void onDraw(Canvas c) {
            if(image==null) return;
            float k=Math.min(getWidth()/(float)imageW,getHeight()/(float)imageH);
            float w=imageW*k,h=imageH*k;
            area.set(0,0,w,h);
            area.offset((getWidth()-w)/2,(getHeight()-h)/2);
            c.drawBitmap(image,null,area,null);
            c.save();
            c.translate(area.left,area.top);
            paint.setTextAlign(Paint.Align.CENTER);
            Profile p=LayoutScan.profile(hits,imageW,imageH,"");
            paint.setColor(0x1942a5f5);
            paint.setStyle(Paint.Style.FILL);
            RectF look=new RectF(w*p.lookX,h*p.lookY,w*(p.lookX+p.lookW),h*(p.lookY+p.lookH));
            c.drawRect(look,paint);
            paint.setColor(0xff42a5f5);
            paint.setStrokeWidth(ui.dp);
            paint.setStyle(Paint.Style.STROKE);
            c.drawRect(look,paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setTextSize(11*ui.dp);
            c.drawText("视角区域",look.centerX(),look.top+ui.px(14),paint);
            if(p.sprintOn) {
                paint.setColor(0xffffb947);
                c.drawLine(w*p.joyX,h*(p.joyY-p.joyR),w*p.joyX,h*(p.sprintY()+p.sprintR()),paint);
            }
            for(LayoutScan.Hit a:hits) if(a.enabled) {
                int color=a.target.key==LayoutScan.JOY ? 0xff67ce74 : a.target.key==LayoutScan.RUN ? 0xffffb947 : 0xffff5b56;
                circle(c,w*a.x,h*a.y,h*a.r,a.label(),color,a==selected);
            }
            c.restore();
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if(!isEnabled() || image==null || area.isEmpty()) return false;
            float x=(e.getX()-area.left)/area.width(), y=(e.getY()-area.top)/area.height();
            switch(e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if(!area.contains(e.getX(),e.getY())) return false;
                    drag=null;
                    if(placing) {
                        position(selected,x,y);
                        select(selected.enabled?selected:null,false);
                        return true;
                    }
                    double distance=Double.MAX_VALUE;
                    for(LayoutScan.Hit a:hits) if(a.enabled) {
                        double gap=Math.hypot((x-a.x)*area.width(),(y-a.y)*area.height());
                        if(gap<=Math.max(ui.px(12),area.height()*a.r) && gap<distance) {
                            distance=gap; drag=a;
                        }
                    }
                    if(drag!=null) { dx=drag.x-x; dy=drag.y-y; }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if(drag!=null) position(drag,x+dx,y+dy);
                    break;
                case MotionEvent.ACTION_UP:
                    if(drag!=null) select(drag.enabled?drag:null,false);
                    drag=null;
                    break;
                case MotionEvent.ACTION_CANCEL: drag=null; break;
            }
            return true;
        }
    }
}
