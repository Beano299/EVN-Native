/* Boot test: the translated EV Nova.exe (Community Edition) on the portable runtime, no x86 anywhere.
 *
 * Maps EV Nova.exe into the 4 GB guest window with our loader (every import a thunk to a shim),
 * mounts the game folder at a Windows path, runs the image's TLS callbacks, then its entry point
 * (CE's start-up, which calls the original CRT start-up). Every Windows call the game makes goes
 * through the thunks; the first one with no shim stops the run and names itself, which is the
 * to-do list for the stand-ins.
 *
 * usage: boot <EV Nova folder>
 *   The folder is used as it is, and the game writes to it (prefs, pilots): run it on a copy.
 *
 * EVN_TRACE=1      every Windows call, as it is made (thunk.c)
 * EVN_FILELOG=1    every file the game opens (k32_io.c)
 * EVN_NOAUDIO=1    sound effects in silence (wave.c)
 * EVN_SHOT=<dir>   frames as PNG files, every EVN_SHOT_EVERY-th (present.c)
 * EVN_MAC_FONTS=1  CE's Geneva.ttf and Charcoal.ttf instead of the built-in fonts (fonts.c)
 * EVN_MODULE=<p>   built with XI_SPLIT (the launcher's host, ev-host): the game module to load
 *                  (runtime/xi_game.h), else ev_game.dylib beside the program
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#ifdef __ANDROID__
#include <SDL3/SDL.h>
#include <SDL3/SDL_main.h>
#endif
#ifdef _WIN32
#include <windows.h>
#elif !defined(__ANDROID__)
#include <execinfo.h>
#include <pthread.h>
#include <signal.h>
#include <sys/stat.h>
#include <unistd.h>
#endif

#include "boot.h"
#include "runtime.h"
#include "gthread.h"
#include "gwin.h"
#include "k32.h"
#include "pe.h"
#include "plat.h"
#include "thunk.h"
#include "shell.h"
#include "user32.h"
#include "vfs.h"
#include "evn.h"
#include "gdi.h"
#ifdef XI_SPLIT
#include "xi_game.h"
#endif

#define GAME_DIR "C:\\EV Nova"
#define EXE_NAME "EV Nova.exe"

/* A thread the game had suspended or ended, faulting before it got to stop: it just ends there
 * (kobj.c); 0 when that isn't the case. */
int k_thread_fault(void);

#if defined(__ANDROID__)
/* SDLActivity owns Android lifecycle and signal handling. */
static void catch_crashes(void) { }
#elif !defined(_WIN32)
/* SIGUSR2: this thread's native stack (translated functions are f_<guest address>) */
static void on_stack_request(int sig)
{
    (void)sig;
    static pthread_mutex_t m = PTHREAD_MUTEX_INITIALIZER;
    pthread_mutex_lock(&m);
    void* frames[64];
    int k = backtrace(frames, 64);
    char head[64];
    int n = snprintf(head, sizeof head, "[boot] stack of thread %u:\n", plat_thread_id());
    write(2, head, (size_t)n);
    backtrace_symbols_fd(frames, k, 2);
    pthread_mutex_unlock(&m);
}

/* A host crash (SIGBUS/SIGSEGV/SIGILL/SIGTRAP): where, the guest registers as last stored, and
 * the native stack, before dying. */
static void on_crash(int sig, siginfo_t* si, void* ctx)
{
    (void)ctx;
    /* a thread the game had suspended or ended, faulting before it got to stop: it just ends */
    if ((sig == SIGBUS || sig == SIGSEGV) && k_thread_fault())
        return;
    char line[200];
    int n = snprintf(line, sizeof line, "\n[boot] signal %d at address %p (guest %08lx)\n", sig, si->si_addr,
        (unsigned long)((unsigned char*)si->si_addr - rt_guest_base));
    write(2, line, (size_t)n);
    GThread* t = gt_holds() ? gt_self() : NULL;
    if (t)
    {
        const Guest* g = &t->g;
        n = snprintf(line, sizeof line, "  last stored: eax=%08x ecx=%08x edx=%08x ebx=%08x esp=%08x ebp=%08x esi=%08x edi=%08x\n",
            g->eax, g->ecx, g->edx, g->ebx, g->esp, g->ebp, g->esi, g->edi);
        write(2, line, (size_t)n);
    }
    void* frames[40];
    int k = backtrace(frames, 40);
    backtrace_symbols_fd(frames, k, 2);
    _exit(128 + sig);
}

static void catch_crashes(void)
{
    /* its own stack, so a native stack overflow (runaway recursion in the game) still reports */
    stack_t alt = { .ss_sp = malloc(1 << 16), .ss_size = 1 << 16, .ss_flags = 0 };
    sigaltstack(&alt, NULL);
    struct sigaction sa;
    memset(&sa, 0, sizeof sa);
    sa.sa_sigaction = on_crash;
    sa.sa_flags = SA_SIGINFO | SA_ONSTACK;
    sigaction(SIGBUS, &sa, NULL);
    sigaction(SIGSEGV, &sa, NULL);
    sigaction(SIGILL, &sa, NULL);
    sigaction(SIGTRAP, &sa, NULL);
    signal(SIGUSR2, on_stack_request);
}
#else
/* Windows: the same two cases. A fault in a thread told to stop ends that thread (a vectored
 * handler, which runs first); anything else is reported as the POSIX handler does, then the
 * process dies as Windows would have it. */
static LONG WINAPI on_fault(EXCEPTION_POINTERS* e)
{
    if (e->ExceptionRecord->ExceptionCode == EXCEPTION_ACCESS_VIOLATION && k_thread_fault())
        return EXCEPTION_CONTINUE_EXECUTION; /* not reached: k_thread_fault ends the thread */
    return EXCEPTION_CONTINUE_SEARCH;
}

static LONG WINAPI on_crash(EXCEPTION_POINTERS* e)
{
    const EXCEPTION_RECORD* r = e->ExceptionRecord;
    unsigned char* at = r->NumberParameters >= 2 ? (unsigned char*)r->ExceptionInformation[1] : NULL;
    fprintf(stderr, "\n[boot] exception %08lx at %p, address %p (guest %08lx)\n", (unsigned long)r->ExceptionCode,
        r->ExceptionAddress, (void*)at, (unsigned long)(at - rt_guest_base));
    GThread* t = gt_holds() ? gt_self() : NULL;
    if (t)
    {
        const Guest* g = &t->g;
        fprintf(stderr, "  last stored: eax=%08x ecx=%08x edx=%08x ebx=%08x esp=%08x ebp=%08x esi=%08x edi=%08x\n",
            g->eax, g->ecx, g->edx, g->ebx, g->esp, g->ebp, g->esi, g->edi);
    }
    void* frames[40];
    USHORT k = CaptureStackBackTrace(0, 40, frames, NULL);
    for (USHORT i = 0; i < k; ++i)
        fprintf(stderr, "  %2u %p\n", i, frames[i]);
    fflush(stderr);
    return EXCEPTION_EXECUTE_HANDLER;
}

static void catch_crashes(void)
{
    AddVectoredExceptionHandler(1, on_fault);
    SetUnhandledExceptionFilter(on_crash);
}

/* Windows has no exec, and a restart (the player's new plug-ins: shell.c's ed_restart) needs a new
 * process. So the host the launcher starts runs the game in a process of its own (EVN_GAME_CHILD
 * set), with the same command line, output and folder, and starts it again when it ends with
 * SHELL_RESTART_EXIT; otherwise it ends as the game did. The launcher's child lives as long as the
 * game, and a job object ends the game when the host ends. A scripted run moves on to its next
 * script here, as ed_restart does before exec on POSIX (EVN_INPUT_RESTART "a;b": a, then b). True
 * when the game ran (*code: how it ended); false in the game's own process, or when the game's
 * process can't be made (then the game runs in this one). */
static int watch_game(DWORD* code)
{
    if (GetEnvironmentVariableA("EVN_GAME_CHILD", NULL, 0))
        return 0;
    SetEnvironmentVariableA("EVN_GAME_CHILD", "1");
    HANDLE job = CreateJobObjectA(NULL, NULL);
    if (job)
    {
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION li;
        memset(&li, 0, sizeof li);
        li.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        SetInformationJobObject(job, JobObjectExtendedLimitInformation, &li, sizeof li);
    }
    STARTUPINFOW si;
    memset(&si, 0, sizeof si);
    si.cb = sizeof si;
    si.dwFlags = STARTF_USESTDHANDLES;
    si.hStdInput = GetStdHandle(STD_INPUT_HANDLE);
    si.hStdOutput = GetStdHandle(STD_OUTPUT_HANDLE);
    si.hStdError = GetStdHandle(STD_ERROR_HANDLE);
    HANDLE std[3] = { si.hStdInput, si.hStdOutput, si.hStdError };
    for (int i = 0; i < 3; ++i)
        if (std[i] && std[i] != INVALID_HANDLE_VALUE)
            SetHandleInformation(std[i], HANDLE_FLAG_INHERIT, HANDLE_FLAG_INHERIT);
    /* started without a console (the launcher's way): the game's process makes none either */
    DWORD flags = CREATE_SUSPENDED | (GetConsoleWindow() ? 0 : CREATE_NO_WINDOW);
    for (int runs = 0;; ++runs)
    {
        wchar_t* cmd = _wcsdup(GetCommandLineW());
        PROCESS_INFORMATION pi;
        BOOL ok = cmd && CreateProcessW(NULL, cmd, NULL, NULL, TRUE, flags, NULL, NULL, &si, &pi);
        free(cmd);
        if (!ok)
        {
            fprintf(stderr, "[boot] cannot start the game's process (error %lu)%s\n", (unsigned long)GetLastError(),
                runs ? "" : ": the game runs in this one, without restarts");
            if (runs)
                return *code = 1, 1;
            SetEnvironmentVariableA("EVN_GAME_CHILD", NULL);
            return 0;
        }
        if (job)
            AssignProcessToJobObject(job, pi.hProcess);
        ResumeThread(pi.hThread);
        WaitForSingleObject(pi.hProcess, INFINITE);
        *code = 1;
        GetExitCodeProcess(pi.hProcess, code);
        CloseHandle(pi.hThread);
        CloseHandle(pi.hProcess);
        if (*code != SHELL_RESTART_EXIT)
            return 1;
        char next[2048] = "";
        GetEnvironmentVariableA("EVN_INPUT_RESTART", next, sizeof next);
        char* rest = strchr(next, ';');
        if (rest)
            *rest++ = 0;
        SetEnvironmentVariableA("EVN_INPUT", next[0] ? next : NULL);
        SetEnvironmentVariableA("EVN_INPUT_RESTART", rest && *rest ? rest : NULL);
    }
}
#endif

int boot_run(const char* game_dir, const char* user_dir, const char* module_path, int argc, char** argv)
{
    catch_crashes();
#if defined(__ANDROID__)
    rt_log("[boot] stage 00: boot_run entered; game_dir=%s user_dir=%s argc=%d\n", game_dir ? game_dir : "(null)", user_dir ? user_dir : "(null)", argc);
#endif
#ifdef _WIN32
    setvbuf(stdout, NULL, _IONBF, 0);
    setvbuf(stderr, NULL, _IONBF, 0);
#else
    setvbuf(stdout, NULL, _IOLBF, 0);
#endif
    if (!game_dir || !*game_dir)
    {
        printf("no game-data folder was supplied\n");
        return 2;
    }
    char exe[1024];
    snprintf(exe, sizeof exe, "%s%c" EXE_NAME, game_dir, plat_path_sep);

#ifdef XI_SPLIT
    /* An explicit host path takes precedence over EVN_MODULE and the desktop beside-host default. */
    char mod[1024], err[1200];
    const char* requested_module = module_path && *module_path ? module_path :
        (getenv("EVN_MODULE") && *getenv("EVN_MODULE") ? getenv("EVN_MODULE") : NULL);
    if (requested_module)
        snprintf(mod, sizeof mod, "%s", requested_module);
    else
    {
        snprintf(mod, sizeof mod, "%s", argv && argv[0] ? argv[0] : "");
        char* slash = strrchr(mod, '/');
#ifdef _WIN32
        if (strrchr(mod, '\\') > slash)
            slash = strrchr(mod, '\\');
#endif
        snprintf(slash ? slash + 1 : mod, sizeof mod - (size_t)(slash ? slash + 1 - mod : 0), "ev_game.%s",
#if defined(__APPLE__)
            "dylib"
#elif defined(_WIN32)
            "dll"
#else
            "so"
#endif
        );
    }
    if (!xi_game_load(mod, err, sizeof err))
    {
        printf("cannot load the game: %s\n", err);
        return 1;
    }
    printf("game module %s (build %s)\n", mod, xi_game->build);
#endif
    rt_log("[boot] stage 01: reserving guest window\n");
    if (!gwin_init())
    {
        printf("cannot reserve the guest window\n");
        return 1;
    }
#ifdef XI_SPLIT
    xi_game_bind();
#endif
    printf("guest window at %p\n", (void*)rt_guest_base);
#if defined(__ANDROID__)
    rt_log("[boot] stage 02: guest window ready at %p\n", (void*)rt_guest_base);
#endif
    gt_init();
#if defined(__ANDROID__)
    rt_log("[boot] stage 03: guest threads initialised\n");
#endif
    vfs_mount(GAME_DIR, game_dir);
    const char* user = user_dir && *user_dir ? user_dir :
        (getenv("EVN_USER") && *getenv("EVN_USER") ? getenv("EVN_USER") : "evn-user");
    char d[1024];
    static const char* const subs[] = { "", "/drive_c", "/drive_c/Windows", "/drive_c/Windows/System32", "/drive_c/users",
                                        "/drive_c/users/Player", "/drive_c/users/Player/Documents",
                                        "/drive_c/users/Player/AppData", "/drive_c/users/Player/AppData/Roaming",
                                        "/drive_c/users/Player/AppData/Local", "/drive_c/users/Player/AppData/Local/Temp",
                                        "/drive_c/users/Player/Desktop" };
    for (unsigned i = 0; i < sizeof subs / sizeof subs[0]; ++i)
    {
        snprintf(d, sizeof d, "%s%s", user, subs[i]);
        plat_mkdir(d);
    }
    snprintf(d, sizeof d, "%s/drive_c/", user);
    vfs_mount("C:\\", d);
    k32_init(GAME_DIR, GAME_DIR "\\" EXE_NAME);
    k32_io_init();
    k32_misc_init();
    user32_init();
    rt_log("[boot] stage 04: initialising edition shell\n");
    shell_init(GAME_DIR, argc, argv);
#if defined(__ANDROID__)
    rt_log("[boot] stage 05: edition shell ready\n");
#endif
    msvcrt_init();
    evn_misc_init();
    quicktime_init();
    gdi_init(GAME_DIR);
    ddraw_init();
    wave_init();
    dsound_init();
    gdiplus_init();
    vfs_init(GAME_DIR);
    reg_init(NULL, 0, NULL);
    rt_set_native_handler(thunk_dispatch);
#if defined(__ANDROID__)
    rt_log("[boot] stage 06: runtime shims ready; loading executable %s\n", exe);
#endif
    if (!pe_load(exe))
        return 1;
    msvcrt_bind(GAME_DIR "\\" EXE_NAME);
    unsigned missing = thunk_report_missing();
    printf("imports with no shim yet: %u (the run stops at the first one called)\n", missing);
#if defined(__ANDROID__)
    rt_log("[boot] stage 07: executable mapped; imports checked (%u missing)\n", missing);
    rt_log("[boot] stage 08: running TLS callbacks\n");
#endif
    pe_tls_callbacks(1);
#if defined(__ANDROID__)
    rt_log("[boot] stage 09: TLS callbacks complete; entering guest OEP %08x\n", rt_image_oep);
#endif
    uint32_t result = guest_call(rt_image_oep, 0, NULL);
#if defined(__ANDROID__)
    rt_log("[boot] stage 10: guest entry point returned %u\n", result);
#endif
    printf("the entry point returned %u\n", result);
    return 0;
}

#ifndef __ANDROID__
int main(int argc, char** argv)
{
#ifdef _WIN32
    DWORD ended;
    if (argc >= 2 && watch_game(&ended))
        ExitProcess(ended);
#endif
    if (argc < 2)
    {
        printf("usage: boot <EV Nova folder>\n");
        return 2;
    }
    return boot_run(argv[1], getenv("EVN_USER"), getenv("EVN_MODULE"), argc, argv);
}
#endif
#ifdef __ANDROID__
/* SDLActivity calls this exported entry point after loading the native library.
 * Game files are user-supplied in the app-specific external files directory;
 * saves and preferences stay in private internal storage. */
SDLMAIN_DECLSPEC int SDL_main(int argc, char** argv)
{
    const char* external = SDL_GetAndroidExternalStoragePath();
    const char* internal = SDL_GetAndroidInternalStoragePath();
    if (!external || !internal)
    {
        SDL_Log("EV Nova: Android storage paths are unavailable: %s", SDL_GetError());
        return 2;
    }
    char game_dir[1024], user_dir[1024];
    if (snprintf(game_dir, sizeof game_dir, "%s/EV Nova", external) >= (int)sizeof game_dir ||
        snprintf(user_dir, sizeof user_dir, "%s/evn-user", internal) >= (int)sizeof user_dir)
    {
        SDL_Log("EV Nova: Android storage path is too long");
        return 2;
    }
    plat_mkdir(game_dir);
    plat_mkdir(user_dir);
    /* Keep each selected game's pilots and plug-ins in its own edition folder. */
    if (setenv("EVN_HOME", user_dir, 1) != 0)
    {
        SDL_Log("EV Nova: cannot set the editions folder");
        return 2;
    }
    const char* edition = argc > 1 && argv[1] && argv[1][0] ? argv[1] : "EV Nova";
    if (setenv("EVN_EDITION", edition, 1) != 0)
    {
        SDL_Log("EV Nova: cannot select the requested game edition");
        return 2;
    }
    char exe[1100];
    snprintf(exe, sizeof exe, "%s/EV Nova.exe", game_dir);
    PlatStat st;
    if (!plat_stat(exe, &st) || st.is_dir)
    {
        SDL_Log("EV Nova: place your legally obtained game files in: %s", game_dir);
        return 2;
    }
    return boot_run(game_dir, user_dir, NULL, argc, argv);
}
#endif
