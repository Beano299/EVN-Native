/* Shared native host entry point. Paths are host filesystem paths, not guest Windows paths. */
#pragma once

#ifdef __cplusplus
extern "C" {
#endif

/* game_dir contains "EV Nova.exe"; user_dir is writable app-private storage;
 * module_path is the XI_SPLIT game module (.so). argv is forwarded to shell_init. */
int boot_run(const char* game_dir, const char* user_dir, const char* module_path, int argc, char** argv);

#ifdef __cplusplus
}
#endif
