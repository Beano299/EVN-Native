#include <jni.h>
#include <stdint.h>

extern int32_t evn_plugin_artwork(const char *input_path, const char *output_path);

JNIEXPORT jboolean JNICALL
Java_com_evnova_app_ImportActivity_decodePluginPictNative(
        JNIEnv *env, jobject instance, jstring input, jstring output) {
    (void)instance;
    if (input == NULL || output == NULL) return JNI_FALSE;
    const char *input_path = (*env)->GetStringUTFChars(env, input, NULL);
    if (input_path == NULL) return JNI_FALSE;
    const char *output_path = (*env)->GetStringUTFChars(env, output, NULL);
    if (output_path == NULL) {
        (*env)->ReleaseStringUTFChars(env, input, input_path);
        return JNI_FALSE;
    }
    int32_t result = evn_plugin_artwork(input_path, output_path);
    (*env)->ReleaseStringUTFChars(env, output, output_path);
    (*env)->ReleaseStringUTFChars(env, input, input_path);
    return result == 0 ? JNI_TRUE : JNI_FALSE;
}
