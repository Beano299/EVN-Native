package com.evnova.app;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.RelativeLayout;

import org.libsdl.app.SDLActivity;

/**
 * SDL3 owns the Android lifecycle and forwards controller, keyboard and touch events
 * to the native runtime. The optional overlay is hidden until the player opens it.
 */
public final class EVNovaActivity extends SDLActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!mBrokenLibraries && mLayout != null) {
            EVNovaTouchControls controls = new EVNovaTouchControls(this);
            mLayout.addView(controls, new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
            controls.bringToFront();
        }
    }
}
