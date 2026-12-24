#include <jni.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

int32_t evn_plugin_artwork(const char *input_path, const char *output_path);

JNIEXPORT jboolean JNICALL
Java_com_evnova_app_ImportActivity_decodePluginPictNative(
        JNIEnv *env, jobject thiz, jstring input_path, jstring output_path) {
    (void) thiz;
    if (env == NULL || input_path == NULL || output_path == NULL) {
        return JNI_FALSE;
    }

    const char *input = (*env)->GetStringUTFChars(env, input_path, NULL);
    if (input == NULL) {
        return JNI_FALSE;
    }

    const char *output = (*env)->GetStringUTFChars(env, output_path, NULL);
    if (output == NULL) {
        (*env)->ReleaseStringUTFChars(env, input_path, input);
        return JNI_FALSE;
    }

    const int32_t result = evn_plugin_artwork(input, output);

    (*env)->ReleaseStringUTFChars(env, output_path, output);
    (*env)->ReleaseStringUTFChars(env, input_path, input);
    return result == 0 ? JNI_TRUE : JNI_FALSE;
}

#ifdef __cplusplus
}
#endif
