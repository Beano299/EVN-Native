package com.evnova.app;

import org.libsdl.app.SDLActivity;

/**
 * SDL3 owns the Android lifecycle and forwards controller, keyboard and touch events
 * to the native runtime. Keep this class deliberately small; customize SDLActivity
 * only when the game needs an Android-specific lifecycle hook.
 */
public final class EVNovaActivity extends SDLActivity {
}
