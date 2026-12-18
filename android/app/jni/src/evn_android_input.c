/*
 * JNI bridge for Android map zoom controls.
 *
 * SDLActivity declares these methods as native, but SDL's stock Android
 * glue does not provide them. Export them from libmain.so and enqueue the
 * same SDL pinch events consumed by runtime/portable/user32.c.
 */
#include <jni.h>
#include <SDL3/SDL.h>
#include "user32.h"

static SDL_Window *evn_pinch_window(void)
{
    SDL_Window *window = SDL_GetKeyboardFocus();
    if (!window) {
        window = SDL_GetMouseFocus();
    }
    return window;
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
    if (scancode != SDL_SCANCODE_CAPSLOCK) {
        SDL_Log("EV Nova Android tap: unsupported scancode %d", scancode);
        return;
    }
    /* Use the runtime's own game-input tap path. It tags the event as synthetic game input
       and releases it from the normal message pump after 100 ms. */
    user32_tap_key(scancode);
}
