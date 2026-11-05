#include <jni.h>
#include <string>

extern "C"
JNIEXPORT jstring JNICALL
Java_com_orion_assistant_LlamaBridge_nativeStatus(
    JNIEnv* env,
    jobject
) {
    std::string status =
        "Moteur natif ORION initialise.";

    return env->NewStringUTF(status.c_str());
}
