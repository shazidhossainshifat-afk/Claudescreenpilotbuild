// JNI bridge to the TinyASR static library (built in .github/workflows/build.yml).
// All calls must come from one thread: it is pinned to the big cores for speed.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "tinyasr.h"
#include "tinylid.h"

#define FN(name) Java_com_example_voice_asr_TinyAsrNative_##name

static int pin_to_big_cores(void) {
    int cap[64], n = 0, max = 0, big = 0;
    for (; n < 64; n++) {
        char path[80];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++)
        if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

static void fail(JNIEnv *env, const char *message) {
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), message);
}

static uint8_t *read_all(const char *path, size_t *len) {
    FILE *f = fopen(path, "rb");
    if (f == NULL) return NULL;
    uint8_t *data = NULL;
    if (fseek(f, 0, SEEK_END) == 0) {
        long size = ftell(f);
        if (size > 0 && fseek(f, 0, SEEK_SET) == 0 && (data = malloc((size_t)size)) != NULL) {
            if (fread(data, 1, (size_t)size, f) == (size_t)size) *len = (size_t)size;
            else { free(data); data = NULL; }
        }
    }
    fclose(f);
    return data;
}

JNIEXPORT jlong JNICALL FN(loadModel)(JNIEnv *env, jobject self, jstring asrPath, jstring vadPath) {
    const char *asr = (*env)->GetStringUTFChars(env, asrPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    char err[512] = "Could not load the speech model";
    tinyasr_models *m = tinyasr_load_file(asr, vad, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, asrPath, asr);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    if (m == NULL) { fail(env, err); return 0; }
    int big = pin_to_big_cores();
    tinyasr_set_threads(m, big > 0 && big < 4 ? (uint32_t)big : (big >= 4 ? 4 : 2));
    return (jlong)(intptr_t)m;
}

// Returns the recognized pieces as UTF-8 JSON arrays, one per line.
JNIEXPORT jbyteArray JNICALL FN(transcribe)(JNIEnv *env, jobject self, jlong handle, jstring language,
                                            jfloatArray audio) {
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    char err[512] = "Could not start recognition";
    tinyasr_file *file = tinyasr_file_new((tinyasr_models *)(intptr_t)handle, lang, 0, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (file == NULL) { fail(env, err); return NULL; }

    jsize samples = (*env)->GetArrayLength(env, audio);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, audio, NULL);
    tinyasr_file_push(file, pcm, (size_t)samples);
    tinyasr_file_finish(file);
    (*env)->ReleaseFloatArrayElements(env, audio, pcm, JNI_ABORT);

    char *out = NULL;
    size_t used = 0;
    const char *piece;
    while ((piece = tinyasr_file_next(file)) != NULL) {
        size_t n = strlen(piece);
        char *grown = realloc(out, used + n + 1);
        if (grown == NULL) break;
        out = grown;
        memcpy(out + used, piece, n);
        out[used + n] = '\n';
        used += n + 1;
    }
    tinyasr_file_free(file);

    jbyteArray result = (*env)->NewByteArray(env, (jsize)used);
    if (result != NULL && used > 0) (*env)->SetByteArrayRegion(env, result, 0, (jsize)used, (const jbyte *)out);
    free(out);
    return result;
}

JNIEXPORT jlong JNICALL FN(loadDetector)(JNIEnv *env, jobject self, jstring lidPath, jstring vadPath) {
    const char *lid = (*env)->GetStringUTFChars(env, lidPath, NULL);
    const char *vad = (*env)->GetStringUTFChars(env, vadPath, NULL);
    size_t lidLen = 0, vadLen = 0;
    uint8_t *lidData = read_all(lid, &lidLen);
    uint8_t *vadData = read_all(vad, &vadLen);
    (*env)->ReleaseStringUTFChars(env, lidPath, lid);
    (*env)->ReleaseStringUTFChars(env, vadPath, vad);
    TinylidModel *m = lidData == NULL ? NULL : tinylid_load(lidData, lidLen);
    if (m != NULL && vadData != NULL) tinylid_set_vad(m, vadData, vadLen);
    free(lidData);
    free(vadData);
    if (m == NULL) { fail(env, "Could not load the language detector"); return 0; }
    tinylid_set_threads(m, 2);
    return (jlong)(intptr_t)m;
}

// "bn 0.93", or "" when no language was found.
JNIEXPORT jstring JNICALL FN(detect)(JNIEnv *env, jobject self, jlong handle, jfloatArray audio,
                                     jstring candidates) {
    const char *list = (*env)->GetStringUTFChars(env, candidates, NULL);
    jsize samples = (*env)->GetArrayLength(env, audio);
    jfloat *pcm = (*env)->GetFloatArrayElements(env, audio, NULL);
    char lang[32] = "", out[64] = "";
    float p = 0;
    if (tinylid_detect((TinylidModel *)(intptr_t)handle, pcm, (size_t)samples, list, lang, sizeof lang, &p) == 1)
        snprintf(out, sizeof out, "%s %d", lang, (int)(p * 100));
    (*env)->ReleaseFloatArrayElements(env, audio, pcm, JNI_ABORT);
    (*env)->ReleaseStringUTFChars(env, candidates, list);
    return (*env)->NewStringUTF(env, out);
}
