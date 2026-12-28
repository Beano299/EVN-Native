# EV Nova portable runtime and optional translated game library.
set(EVN_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../../" )
get_filename_component(EVN_ROOT "${EVN_ROOT}" ABSOLUTE)

set(EVN_RUNTIME_SOURCES
    "${EVN_ROOT}/runtime/runtime.c"
    "${EVN_ROOT}/runtime/portable/plat_posix.c"
    "${EVN_ROOT}/runtime/portable/gwin.c"
    "${EVN_ROOT}/runtime/portable/gthread.c"
    "${EVN_ROOT}/runtime/portable/thunk.c"
    "${EVN_ROOT}/runtime/portable/pe.c"
    "${EVN_ROOT}/runtime/portable/k32.c"
    "${EVN_ROOT}/runtime/portable/k32_io.c"
    "${EVN_ROOT}/runtime/portable/k32_misc.c"
    "${EVN_ROOT}/runtime/portable/kobj.c"
    "${EVN_ROOT}/runtime/portable/vfs.c"
    "${EVN_ROOT}/runtime/portable/vfile.c"
    "${EVN_ROOT}/runtime/portable/inflate.c"
    "${EVN_ROOT}/runtime/portable/reg.c"
    "${EVN_ROOT}/runtime/portable/user32.c"
    "${EVN_ROOT}/runtime/portable/input.c"
    "${EVN_ROOT}/runtime/portable/overlay_none.c"
    "${EVN_ROOT}/runtime/portable/gfx_null.c"
    "${EVN_ROOT}/runtime/portable/msvcrt.c"
    "${EVN_ROOT}/runtime/portable/evn_misc.c"
    "${EVN_ROOT}/runtime/portable/quicktime.c"
    "${EVN_ROOT}/runtime/portable/gdi32.c"
    "${EVN_ROOT}/runtime/portable/fonts.c"
    "${EVN_ROOT}/runtime/portable/gdi_text.c"
    "${EVN_ROOT}/runtime/portable/ddraw.c"
    "${EVN_ROOT}/runtime/portable/present.c"
    "${EVN_ROOT}/runtime/portable/wave.c"
    "${EVN_ROOT}/runtime/portable/dsound.c"
    "${EVN_ROOT}/runtime/portable/gdiplus.c"
    "${EVN_ROOT}/runtime/portable/shell.c"
    "${EVN_ROOT}/runtime/portable/music.c"
    "${EVN_ROOT}/runtime/portable/movie_none.c"
)

add_library(evn_runtime STATIC ${EVN_RUNTIME_SOURCES})
set_target_properties(evn_runtime PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(evn_runtime PUBLIC
    "${EVN_ROOT}/runtime"
    "${EVN_ROOT}/runtime/portable"
    "${EVN_ROOT}/third_party/stb"
    "${EVN_ROOT}/build"
)
target_compile_definitions(evn_runtime PUBLIC _GNU_SOURCE RT_GUEST_WINDOW EV_HOOK_NEAREST_MAP EV_HOOK_DIALOG_SCALE)
target_compile_options(evn_runtime PRIVATE -O2 -fno-strict-aliasing)
find_library(ANDROID_MEDIA_NDK mediandk REQUIRED)
target_link_libraries(evn_runtime PUBLIC SDL3::SDL3 android log m ${ANDROID_MEDIA_NDK})

option(EVN_BUILD_GAME "Link the translated EV Nova game into the Android SDL app" ON)
if(EVN_BUILD_GAME)
    file(GLOB EVN_GAME_SOURCES CONFIGURE_DEPENDS "${EVN_ROOT}/generated/c/*.c")
    if(NOT EVN_GAME_SOURCES)
        message(FATAL_ERROR
            "generated/c is missing. Put your legally obtained EV Nova CE r4 files in inputs/ "
            "and follow the repository README translation steps before building the APK. "
            "Game-derived C is intentionally not stored in Git.")
    endif()

    add_library(main SHARED "${EVN_ROOT}/tests/boot.c" "${CMAKE_CURRENT_LIST_DIR}/evn_android_input.c" ${EVN_GAME_SOURCES})
    # Each translated C file is large (the biggest needs roughly 1.6 GB to compile).
    # Limit Ninja's parallel compile fan-out to reduce out-of-memory failures.
    set_property(GLOBAL APPEND PROPERTY JOB_POOLS evn_game_compile=2)
    set_property(TARGET main PROPERTY JOB_POOL_COMPILE evn_game_compile)
    set_target_properties(main PROPERTIES
        C_STANDARD 11
        C_STANDARD_REQUIRED ON
        C_EXTENSIONS OFF
    )
    target_include_directories(main PRIVATE
        "${EVN_ROOT}/runtime"
        "${EVN_ROOT}/runtime/portable"
        "${EVN_ROOT}/tests"
        "${EVN_ROOT}/generated/c"
        "${EVN_ROOT}/build"
    )
    target_compile_definitions(main PRIVATE _GNU_SOURCE RT_GUEST_WINDOW)
    target_compile_options(main PRIVATE -O2 -fno-strict-aliasing
        -Wno-unused-label -Wno-unused-variable -Wno-unused-but-set-variable
        -Wno-unused-function -Wno-parentheses-equality -Wno-unreachable-code)
    target_link_libraries(main PRIVATE evn_runtime SDL3::SDL3 android log m)
endif()


# Rust decoder for .rez QuickDraw PICT previews in the plug-in information screen.
set(EVN_RUST_ART_LIB "${EVN_ROOT}/android/app/src/main/jniLibs/arm64-v8a/libevn_art_android.so")
if(NOT EXISTS "${EVN_RUST_ART_LIB}")
    message(FATAL_ERROR "The Rust plug-in artwork decoder was not built before CMake configuration.")
endif()
add_library(evn_art_android SHARED IMPORTED)
set_target_properties(evn_art_android PROPERTIES IMPORTED_LOCATION "${EVN_RUST_ART_LIB}")
add_library(evn_plugin_art SHARED "${CMAKE_CURRENT_LIST_DIR}/evn_plugin_art_jni.c")
target_link_libraries(evn_plugin_art PRIVATE evn_art_android log)
