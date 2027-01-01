package com.evnova.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import java.io.InputStream;
import java.util.List;

/**
 * Shows the EVN-Native intro artwork while the isolated SDL :game process exits,
 * then starts a fresh game activity for the same edition.
 */
public final class RestartActivity extends Activity {
    private static final String TAG = "EVNovaRestart";
    private static final long POLL_MS = 250L;
    private static final long MAX_WAIT_MS = 12000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String edition;
    private long deadline;

    private final Runnable waitForGameExit = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (!isGameProcessRunning()) {
                launchFreshGame();
                return;
            }
            if (android.os.SystemClock.elapsedRealtime() >= deadline) {
                int pid = findGameProcessPid();
                if (pid > 0) {
                    Log.w(TAG, "Old :game process did not exit cleanly; terminating PID " + pid);
                    android.os.Process.killProcess(pid);
                    deadline = android.os.SystemClock.elapsedRealtime() + 3000L;
                } else {
                    deadline = android.os.SystemClock.elapsedRealtime() + 1000L;
                }
            }
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        edition = getIntent() != null
                ? getIntent().getStringExtra("evnova.edition") : null;
        if (edition == null || edition.trim().isEmpty()) edition = "EV Nova";

        // This activity is deliberately opaque and fullscreen so the launcher
        // underneath it is never exposed during the restart handoff.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(new RestartSplashView());
        deadline = android.os.SystemClock.elapsedRealtime() + MAX_WAIT_MS;
        // Give the outgoing Activity time to run SDLActivity.onDestroy/nativeQuit.
        handler.postDelayed(waitForGameExit, 500L);
    }

    private int findGameProcessPid() {
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (manager == null) return -1;
        List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) return -1;
        String gameProcess = getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (gameProcess.equals(process.processName)) return process.pid;
        }
        return -1;
    }

    private boolean isGameProcessRunning() {
        return findGameProcessPid() > 0;
    }

    private void launchFreshGame() {
        if (isFinishing()) return;
        Intent launch = new Intent(this, EVNovaActivity.class);
        launch.putExtra("evnova.edition", edition);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            startActivity(launch);
            finish();
        } catch (RuntimeException error) {
            Log.e(TAG, "Could not reopen selected edition: " + edition, error);
            finish();
        }
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Same bundled 16:9 intro artwork and restrained loading treatment as the launcher. */
    private final class RestartSplashView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Bitmap background;

        RestartSplashView() {
            super(RestartActivity.this);
            Bitmap loaded = null;
            try (InputStream in = getAssets().open("launcher/evn_native_project_intro.webp")) {
                loaded = BitmapFactory.decodeStream(in);
            } catch (Exception error) {
                Log.w(TAG, "Could not load restart intro artwork", error);
            }
            background = loaded;
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (getWidth() <= 0 || getHeight() <= 0) return;
            canvas.drawColor(0xFF020817);
            if (background != null) {
                float scale = Math.min(getWidth() / (float) background.getWidth(),
                                       getHeight() / (float) background.getHeight());
                float width = background.getWidth() * scale;
                float height = background.getHeight() * scale;
                float left = (getWidth() - width) / 2f;
                float top = (getHeight() - height) / 2f;
                canvas.drawBitmap(background, null,
                        new RectF(left, top, left + width, top + height), paint);
            }

            float density = getResources().getDisplayMetrics().density;
            float centerX = getWidth() / 2f;
            float barWidth = Math.min(getWidth() * 0.34f, 520f * density);
            float y = getHeight() - 42f * density;
            float phase = (android.os.SystemClock.uptimeMillis() % 1400L) / 1400f;
            float segment = barWidth * 0.28f;
            float left = centerX - barWidth / 2f + (barWidth + segment) * phase - segment;

            paint.setShader(null);
            paint.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(10f * density);
            paint.setColor(0xDDE8F6FF);
            canvas.drawText("RESTARTING SYSTEMS", centerX, y - 13f * density, paint);

            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.2f * density);
            paint.setColor(0xAA7BCBE0);
            canvas.drawRoundRect(centerX - barWidth / 2f, y,
                    centerX + barWidth / 2f, y + 5f * density,
                    3f * density, 3f * density, paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new android.graphics.LinearGradient(left, 0,
                    left + segment, 0,
                    new int[] { 0x00167DBD, 0xFF43E4FF, 0x00167DBD },
                    null, android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRoundRect(centerX - barWidth / 2f + 1f * density, y + 1f * density,
                    centerX + barWidth / 2f - 1f * density, y + 4f * density,
                    2f * density, 2f * density, paint);
            paint.setShader(null);
            postInvalidateDelayed(45L);
        }
    }
}
