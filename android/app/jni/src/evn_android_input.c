/*
 * JNI bridge for Android map zoom controls.
 *
 * SDLActivity declares these methods as native, but SDL's stock Android
 * glue does not provide them. Export them from libmain.so and enqueue the
 * same SDL pinch events consumed by runtime/portable/user32.c.
 */
#include <jni.h>
#include <stdlib.h>
#include <stdio.h>
#include <stdint.h>
#include <string.h>
#include <sys/stat.h>
#include <SDL3/SDL.h>
#include "user32.h"
#include "k32.h"
#include "shell.h"

static SDL_Window *evn_pinch_window(void)
{
    SDL_Window *window = SDL_GetKeyboardFocus();
    if (!window) {
        window = SDL_GetMouseFocus();
    }
    /* Android overlay touches can leave SDL without keyboard/mouse focus even
       though the game window is alive. Fall back to the primary live window so
       map zoom events still reach the guest window. */
    if (!window) {
        int count = 0;
        SDL_Window **windows = SDL_GetWindows(&count);
        if (windows && count > 0) {
            window = windows[0];
        }
    }
    return window;
}

/* Inject a direct guest-window click for Android's invisible map controls. */
JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativeGuestClick(JNIEnv *env, jclass clazz,
                                                    jfloat x, jfloat y)
{
    (void)env;
    (void)clazz;
    uint32_t x_bits = 0, y_bits = 0;
    memcpy(&x_bits, &x, sizeof x);
    memcpy(&y_bits, &y, sizeof y);
    SDL_Event event;
    SDL_zero(event);
    event.type = SDL_EVENT_USER;
    event.user.code = EVN_ANDROID_CLICK_EVENT;
    event.user.data1 = (void *)(uintptr_t)x_bits;
    event.user.data2 = (void *)(uintptr_t)y_bits;
    if (!SDL_PushEvent(&event))
        SDL_Log("EV Nova Android direct click: queue failed: %s", SDL_GetError());
}

/* Inject an Android overlay mouse action into the focused guest window.
 * x/y arrive normalized to the Android game surface, so the click remains
 * aligned with the game window even when SDL uses a different logical size. */
JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativeMouse(JNIEnv *env, jclass clazz,
                                               jint button, jint action,
                                               jfloat x, jfloat y,
                                               jboolean relative)
{
    (void)env;
    (void)clazz;
    (void)relative;
    SDL_Window *window = SDL_GetMouseFocus();
    if (!window) window = SDL_GetKeyboardFocus();
    if (!window) {
        int count = 0;
        SDL_Window **windows = SDL_GetWindows(&count);
        if (windows && count > 0) window = windows[0];
    }
    if (!window) {
        SDL_Log("EV Nova Android mouse: no live SDL window");
        return;
    }

    int width = 0, height = 0;
    SDL_GetWindowSize(window, &width, &height);
    if (width <= 0 || height <= 0) return;
    float guestX = x * (float)width;
    float guestY = y * (float)height;

    SDL_Event event;
    SDL_zero(event);
    if (action == 2) { /* Android MotionEvent.ACTION_MOVE */
        event.type = SDL_EVENT_MOUSE_MOTION;
        event.motion.windowID = SDL_GetWindowID(window);
        event.motion.x = guestX;
        event.motion.y = guestY;
        SDL_PushEvent(&event);
        return;
    }
    if (action == 0 || action == 1) { /* ACTION_DOWN / ACTION_UP */
        bool down = action == 0;
        event.type = down ? SDL_EVENT_MOUSE_BUTTON_DOWN : SDL_EVENT_MOUSE_BUTTON_UP;
        event.button.windowID = SDL_GetWindowID(window);
        event.button.button = button == 0 ? SDL_BUTTON_LEFT : (Uint8)button;
        event.button.down = down;
        event.button.clicks = 1;
        event.button.x = guestX;
        event.button.y = guestY;
        SDL_PushEvent(&event);
    }
}

static void evn_push_pinch_event(SDL_EventType type, float scale)
{
    SDL_Window *window = evn_pinch_window();
    if (!window) {
        SDL_Log("EV Nova Android zoom: no focused SDL window");
        return;
    }

    SDL_Event event;
    SDL_zero(event);
    event.type = type;
    event.pinch.windowID = SDL_GetWindowID(window);
    event.pinch.scale = scale;
    if (!SDL_PushEvent(&event)) {
        SDL_Log("EV Nova Android zoom: SDL_PushEvent failed: %s", SDL_GetError());
    }
}

JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativeStartTextInput(JNIEnv *env, jclass clazz)
{
    (void)env;
    (void)clazz;
    SDL_Window *window = SDL_GetKeyboardFocus();
    if (!window) window = SDL_GetMouseFocus();
    if (window) {
        SDL_StartTextInput(window);
        SDL_Log("EV Nova Android: text input requested from controls panel");
    } else {
        SDL_Log("EV Nova Android: cannot start text input without a focused window");
    }
}

JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativeStopTextInput(JNIEnv *env, jclass clazz)
{
    (void)env;
    (void)clazz;
    SDL_Window *window = SDL_GetKeyboardFocus();
    if (!window) window = SDL_GetMouseFocus();
    if (window) SDL_StopTextInput(window);
}

JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativePinchStart(JNIEnv *env, jclass clazz)
{
    (void)env;
    (void)clazz;
    evn_push_pinch_event(SDL_EVENT_PINCH_BEGIN, 1.0f);
}

JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativePinchUpdate(JNIEnv *env, jclass clazz, jfloat scale)
{
    (void)env;
    (void)clazz;
    evn_push_pinch_event(SDL_EVENT_PINCH_UPDATE, scale);
}

JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativePinchEnd(JNIEnv *env, jclass clazz)
{
    (void)env;
    (void)clazz;
    evn_push_pinch_event(SDL_EVENT_PINCH_END, 1.0f);
}


JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativeTapScancode(JNIEnv *env, jclass clazz, jint scancode)
{
    (void)env;
    (void)clazz;
    if (scancode != 0x14) {
        SDL_Log("EV Nova Android tap: unsupported Windows virtual key 0x%x", scancode);
        return;
    }
    /* EV Nova ddraw.ini configures X2 as VK_CAPITAL (0x14). Inject into
       Win32 and DirectInput state directly instead of relying on Android SDL. */
    user32_tap_virtual_key(scancode);
}


JNIEXPORT void JNICALL
Java_org_libsdl_app_SDLActivity_onNativeSetSpeedMode(JNIEnv *env, jclass clazz, jboolean enabled)
{
    (void)env;
    (void)clazz;
    k32_clock_speed(enabled ? 1 : 0);
    SDL_Log("EV Nova Android speed mode: %s", enabled ? "2X" : "normal");
}


/* Keep the native edition manager's storage root aligned with ImportActivity.userFolder().
 * This runs on SDL's startup thread immediately before SDL_main(), so getenv() in shell.c
 * sees the same path into which Android extracted each game's ZIP. */

JNIEXPORT void JNICALL
Java_com_evnova_app_EVNovaActivity_nativeSetGameMenuScale(JNIEnv *env, jclass clazz, jint value)
{
    (void)env;
    (void)clazz;
    shell_set_game_menu_scale((int)value);
}

JNIEXPORT jboolean JNICALL
Java_com_evnova_app_EVNovaActivity_nativeConfigurePaths(JNIEnv *env, jclass clazz,
                                                         jstring user_folder, jstring edition)
{
    (void)clazz;
    if (!user_folder || !edition)
        return JNI_FALSE;

    const char *home = (*env)->GetStringUTFChars(env, user_folder, NULL);
    const char *name = (*env)->GetStringUTFChars(env, edition, NULL);
    if (!home || !name) {
        if (home) (*env)->ReleaseStringUTFChars(env, user_folder, home);
        if (name) (*env)->ReleaseStringUTFChars(env, edition, name);
        return JNI_FALSE;
    }

    char diagnostics_dir[1200];
    char log_path[1400];
    int dir_len = snprintf(diagnostics_dir, sizeof diagnostics_dir, "%s/Diagnostics", home);
    int path_ok = dir_len > 0 && (size_t)dir_len < sizeof diagnostics_dir;
    if (path_ok && mkdir(diagnostics_dir, 0700) != 0) {
        struct stat st;
        path_ok = stat(diagnostics_dir, &st) == 0 && S_ISDIR(st.st_mode);
    }
    int log_len = path_ok ? snprintf(log_path, sizeof log_path,
        "%s/evnova-runtime.log", diagnostics_dir) : -1;
    int log_path_ok = log_len > 0 && (size_t)log_len < sizeof log_path;
    int ok = setenv("EVN_HOME", home, 1) == 0 && setenv("EVN_EDITION", name, 1) == 0;
    if (ok && log_path_ok) ok = setenv("EVN_LOG_PATH", log_path, 1) == 0;
    /* An old explicit TC path must not override the edition's own imported .nplay. */
    if (ok)
        unsetenv("EVN_TC");
    SDL_Log("EV Nova Android paths: EVN_HOME=%s EVN_EDITION=%s log=%s (%s)", home, name,
            log_path_ok ? log_path : "unavailable", ok ? "configured" : "failed");

    (*env)->ReleaseStringUTFChars(env, user_folder, home);
    (*env)->ReleaseStringUTFChars(env, edition, name);
    return ok ? JNI_TRUE : JNI_FALSE;
}
