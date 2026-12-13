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
    private static final String DEFAULT_EDITION = "EV Nova";

    @Override
    protected String[] getArguments() {
        String edition = getIntent() != null
                ? getIntent().getStringExtra("evnova.edition") : null;
        if (edition == null || edition.trim().isEmpty()) edition = DEFAULT_EDITION;
        // SDL_main receives this as argv[1]; the native shell uses it to select
        // the edition folder and its matching TC, pilots and plug-ins.
        return new String[] { edition };
    }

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
