package com.evnova.app;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.List;

/**
 * Runs in the normal application process while SDL's dedicated :game process
 * shuts down. A fresh SDL activity is launched only after the old process exits.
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
                Log.e(TAG, "Timed out waiting for old :game process to exit; keeping handoff alive.");
                handler.postDelayed(this, POLL_MS);
                return;
            }
            handler.postDelayed(this, POLL_MS);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        edition = getIntent() != null
                ? getIntent().getStringExtra("evnova.edition") : null;
        if (edition == null || edition.trim().isEmpty()) edition = "EV Nova";
        deadline = android.os.SystemClock.elapsedRealtime() + MAX_WAIT_MS;
        // Give the outgoing Activity time to run SDLActivity.onDestroy/nativeQuit.
        handler.postDelayed(waitForGameExit, 500L);
    }

    private boolean isGameProcessRunning() {
        ActivityManager manager = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
        if (manager == null) return false;
        List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
        if (processes == null) return false;
        String gameProcess = getPackageName() + ":game";
        for (ActivityManager.RunningAppProcessInfo process : processes) {
            if (gameProcess.equals(process.processName)) return true;
        }
        return false;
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
}
