// SPDX-License-Identifier: GPL-3.0-only
#include <jni.h>

#include <string>
#include <vector>

#include "lm_scorer.h"

extern "C" {

JNIEXPORT jlong JNICALL Java_helium314_keyboard_latin_smartcorrect_LlamaLm_nativeLoad(
        JNIEnv * env, jclass, jstring path, jint threads, jint nctx) {
    const char * p = env->GetStringUTFChars(path, nullptr);
    std::string err;
    LmScorer * s = lm_load(p, threads, nctx, &err);
    env->ReleaseStringUTFChars(path, p);
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL Java_helium314_keyboard_latin_smartcorrect_LlamaLm_nativeFree(JNIEnv *, jclass, jlong h) {
    lm_free(reinterpret_cast<LmScorer *>(h));
}

JNIEXPORT jfloatArray JNICALL Java_helium314_keyboard_latin_smartcorrect_LlamaLm_nativeScore(
        JNIEnv * env, jclass, jlong h, jstring prefix, jobjectArray cands) {
    auto * s = reinterpret_cast<LmScorer *>(h);
    if (!s) return nullptr;
    const char * pf = env->GetStringUTFChars(prefix, nullptr);
    std::string pre(pf);
    env->ReleaseStringUTFChars(prefix, pf);
    const jsize n = env->GetArrayLength(cands);
    std::vector<std::string> cs;
    for (jsize i = 0; i < n; i++) {
        auto js = (jstring) env->GetObjectArrayElement(cands, i);
        const char * c = env->GetStringUTFChars(js, nullptr);
        cs.emplace_back(c);
        env->ReleaseStringUTFChars(js, c);
        env->DeleteLocalRef(js);
    }
    std::vector<float> out;
    if (!lm_score(s, pre, cs, out)) return nullptr;
    jfloatArray arr = env->NewFloatArray((jsize) out.size());
    env->SetFloatArrayRegion(arr, 0, (jsize) out.size(), out.data());
    return arr;
}

}  // extern "C"
