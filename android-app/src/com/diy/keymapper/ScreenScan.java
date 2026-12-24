package com.diy.keymapper;

import android.app.Activity;
import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.List;

/** One editor request, one user consent and one frame. All lifecycle callbacks run on main. */
public final class ScreenScan {
    static final String DISPLAY = "HYA-Layout-Snapshot";
    interface Listener {
        void processing();
        void complete(List<LayoutScan.Hit> hits, String error);
    }

    // Non-exported components share the overlay's process. Ignore late permission results.
    private static ScreenScan current;
    private static int sequence;
    private final int id = ++sequence;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context app;
    private final Listener listener;
    private final int w, h;
    private Grab grab;
    private Thread worker;
    private final Runnable timeout = () -> finish(null, "识别超时，请重试或从控制页选图");
    private final Runnable blocked = () -> finish(null, "未能打开授权窗口，请检查后台弹窗权限或从控制页选图");

    ScreenScan(Context ctx, int width, int height, Listener listener) {
        this.listener = listener;
        app = ctx.getApplicationContext();
        float scale = Math.min(1, Math.min(3000f / width, 1280f / height));
        w = Math.round(width * scale);
        h = Math.round(height * scale);
    }

    void start() {
        current = this;
        // Some systems silently suppress activities launched from overlay services.
        main.postDelayed(blocked, 4000);
        try {
            app.startActivity(new Intent(app, Consent.class).putExtra("request", id)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
        } catch (RuntimeException ex) {
            finish(null, "无法打开系统授权，请从控制页选图");
        }
    }

    private static ScreenScan request(Intent i) {
        return current != null && i != null && i.getIntExtra("request", -1) == current.id ? current : null;
    }

    void cancel() {
        if (current != this) return;
        current = null;
        main.removeCallbacksAndMessages(null);
        if (worker != null) worker.interrupt();
        if (grab != null) grab.release();
    }

    private void finish(List<LayoutScan.Hit> hits, String error) {
        if (current != this) return;
        cancel();
        listener.complete(hits, error);
    }

    private void process(int[] pixels) {
        main.removeCallbacks(timeout);
        listener.processing();
        worker = new Thread(() -> {
            try (InputStream in = new BufferedInputStream(app.getResources().openRawResource(R.raw.layout_features))) {
                List<LayoutScan.Hit> hits = LayoutScan.detect(new LayoutScan.Frame(pixels, w, h), in);
                main.post(() -> finish(hits, null));
            } catch (InterruptedException cancelled) {
                // Editor closed, rotated or cancelled.
            } catch (Exception | OutOfMemoryError ex) {
                main.post(() -> finish(null, "识别失败，请重试或从控制页选图"));
            }
        }, "layout-detect");
        worker.start();
    }

    /** Separate translucent task so requesting consent doesn't bring MainActivity over the game. */
    public static final class Consent extends Activity {
        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            ScreenScan scan = request(getIntent());
            if (scan == null) { finish(); return; }
            scan.main.removeCallbacks(scan.blocked);
            if (state != null) return;
            scan.main.postDelayed(scan.timeout, 60000);
            try {
                MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
                Intent prompt = Build.VERSION.SDK_INT >= 34
                        ? manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
                        : manager.createScreenCaptureIntent();
                startActivityForResult(prompt, 1);
            } catch (RuntimeException ex) {
                scan.finish(null, "系统不支持截屏，请从控制页选图");
                finish();
            }
        }

        @Override protected void onActivityResult(int code, int result, Intent data) {
            super.onActivityResult(code, result, data);
            ScreenScan scan = request(getIntent());
            if (scan != null && code == 1) {
                if (result != RESULT_OK || data == null) scan.finish(null, "已取消识别");
                else try {
                    scan.main.removeCallbacks(scan.timeout);
                    scan.main.postDelayed(scan.timeout, 9000);
                    startForegroundService(new Intent(this, Grab.class)
                            .putExtra("request", scan.id).putExtra("grant", data));
                } catch (RuntimeException ex) {
                    scan.finish(null, "无法启动截屏，请从控制页选图");
                }
            }
            finish();
            overridePendingTransition(0, 0);
        }
    }

    /** This foreground service ends before image matching begins. */
    public static final class Grab extends Service {
        private ScreenScan owner;
        private MediaProjection projection;
        private ImageReader reader;
        private VirtualDisplay display;
        private final MediaProjection.Callback callback = new MediaProjection.Callback() {
            @Override public void onStop() {
                if (owner != null) owner.finish(null, "系统已停止截屏");
            }
        };

        @Override public IBinder onBind(Intent intent) { return null; }

        @Override public int onStartCommand(Intent intent, int flags, int startId) {
            ScreenScan scan = request(intent);
            if (owner != null) return START_NOT_STICKY;
            if (scan == null || scan.worker != null) { stopSelf(startId); return START_NOT_STICKY; }
            owner = scan;
            scan.grab = this;
            try {
                Notification note = new Notification.Builder(this, "run").setSmallIcon(R.drawable.icon)
                        .setContentTitle("正在获取当前布局").setOngoing(true).build();
                if (Build.VERSION.SDK_INT >= 29)
                    startForeground(27, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                else startForeground(27, note);
                Intent grant = intent.getParcelableExtra("grant");
                projection = getSystemService(MediaProjectionManager.class)
                        .getMediaProjection(Activity.RESULT_OK, grant);
                projection.registerCallback(callback, scan.main);
                // Wait for the system dialog and the translucent task to leave the display.
                scan.main.postDelayed(this::capture, 650);
            } catch (RuntimeException ex) {
                scan.finish(null, "系统未允许截屏，请重试或从控制页选图");
            }
            return START_NOT_STICKY;
        }

        private void capture() {
            if (owner == null) return;
            try {
                reader = ImageReader.newInstance(owner.w, owner.h, PixelFormat.RGBA_8888, 2);
                reader.setOnImageAvailableListener(this::read, owner.main);
                display = projection.createVirtualDisplay(DISPLAY, owner.w, owner.h,
                        getResources().getDisplayMetrics().densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.getSurface(), null, owner.main);
                if (display == null) owner.finish(null, "无法获取屏幕，请从控制页选图");
            } catch (RuntimeException | OutOfMemoryError ex) {
                owner.finish(null, "无法获取屏幕，请从控制页选图");
            }
        }

        private void read(ImageReader source) {
            if (owner == null || reader != source) return;
            ScreenScan scan = owner;
            int[] pixels;
            try (Image image = source.acquireLatestImage()) {
                if (image == null) return;
                Image.Plane plane = image.getPlanes()[0];
                pixels = LayoutScan.Frame.copyRgba(plane.getBuffer(), scan.w, scan.h,
                        plane.getRowStride(), plane.getPixelStride());
            } catch (RuntimeException | OutOfMemoryError ex) {
                scan.finish(null, "画面读取失败，请从控制页选图");
                return;
            }
            release();
            scan.process(pixels);
        }

        private void release() {
            if (owner == null) return;
            owner.grab = null;
            owner = null;
            if (reader != null) reader.setOnImageAvailableListener(null, null);
            if (display != null) display.release();
            if (reader != null) reader.close();
            if (projection != null) {
                projection.unregisterCallback(callback);
                projection.stop();
            }
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }

        @Override public void onDestroy() {
            if (owner != null) owner.finish(null, "系统已停止截屏");
            super.onDestroy();
        }
    }
}
