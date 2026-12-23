/*
 * JNI bridge for app.adzero.firewall.NativeEngine. Only this file knows about the JVM.
 * Callbacks arrive on the engine thread, which is the thread inside nativeRun, so the JNIEnv captured there
 * is the right one for them. A Kotlin exception in a callback is logged and cleared: none may stay pending.
 */
#include <jni.h>
#include <android/log.h>
#include <malloc.h>
#include <stdlib.h>
#include <string.h>

#include "adz.h"

#define TAG "AdZeroFirewall"

struct bridge {
    JNIEnv *env;          /* the engine thread's, valid only during nativeRun */
    jobject listener;     /* global ref */
    jmethodID on_new_flow, on_dns, on_flow_closed, on_flow_bytes;
    struct adz_engine *engine;
};

static int failed(JNIEnv *env, const char *where) {
    if (!(*env)->ExceptionCheck(env)) return 0;
    __android_log_print(ANDROID_LOG_ERROR, TAG, "exception in %s", where);
    (*env)->ExceptionDescribe(env);
    (*env)->ExceptionClear(env);
    return 1;
}

static jbyteArray bytes(JNIEnv *env, const uint8_t *b, size_t n) {
    jbyteArray a = (*env)->NewByteArray(env, (jsize)n);
    if (a) (*env)->SetByteArrayRegion(env, a, 0, (jsize)n, (const jbyte *)b);
    return a;
}

static void on_new_flow(void *ctx, const struct adz_flow *f) {
    struct bridge *b = ctx;
    JNIEnv *env = b->env;
    size_t n = f->family == 4 ? 4 : 16;
    jbyteArray src = bytes(env, f->src, n), dst = bytes(env, f->dst, n);
    if (src && dst) {
        (*env)->CallVoidMethod(env, b->listener, b->on_new_flow, (jlong)f->id, (jint)f->proto,
                               src, (jint)f->sport, dst, (jint)f->dport, (jint)f->fd);
    }
    /* No decision can follow a failed call, so refuse now rather than leave the app waiting 30 s. */
    if (failed(env, "onNewFlow") || !src || !dst) adz_verdict(b->engine, f->id, 0, -1);
    if (src) (*env)->DeleteLocalRef(env, src);
    if (dst) (*env)->DeleteLocalRef(env, dst);
}

static void on_dns(void *ctx, const uint8_t *packet, size_t len) {
    struct bridge *b = ctx;
    JNIEnv *env = b->env;
    jbyteArray p = bytes(env, packet, len);
    if (!p) return (void)failed(env, "onDns alloc");
    (*env)->CallVoidMethod(env, b->listener, b->on_dns, p);
    failed(env, "onDns");
    (*env)->DeleteLocalRef(env, p);
}

static void on_flow_bytes(void *ctx, const uint64_t *triples, size_t n) {
    struct bridge *b = ctx;
    JNIEnv *env = b->env;
    jlongArray a = (*env)->NewLongArray(env, (jsize)(n * 3));
    if (!a) return (void)failed(env, "onFlowBytes alloc");
    (*env)->SetLongArrayRegion(env, a, 0, (jsize)(n * 3), (const jlong *)triples);
    (*env)->CallVoidMethod(env, b->listener, b->on_flow_bytes, a);
    failed(env, "onFlowBytes");
    (*env)->DeleteLocalRef(env, a);
}

static void on_flow_closed(void *ctx, uint64_t id, uint64_t in, uint64_t out) {
    struct bridge *b = ctx;
    (*b->env)->CallVoidMethod(b->env, b->listener, b->on_flow_closed, (jlong)id, (jlong)in, (jlong)out);
    failed(b->env, "onFlowClosed");
}

JNIEXPORT jlong JNICALL Java_app_adzero_firewall_NativeEngine_nativeCreate(
    JNIEnv *env, jclass cls, jint tun, jint mtu, jbyteArray dns4, jbyteArray dns6, jobject listener) {
    (void)cls;
    if ((*env)->GetArrayLength(env, dns4) != 4 || (*env)->GetArrayLength(env, dns6) != 16) return 0;
    struct bridge *b = calloc(1, sizeof *b);
    if (!b) return 0;
    jclass lc = (*env)->GetObjectClass(env, listener);
    b->on_new_flow = (*env)->GetMethodID(env, lc, "onNewFlow", "(JI[BI[BII)V");
    b->on_dns = (*env)->GetMethodID(env, lc, "onDns", "([B)V");
    b->on_flow_closed = (*env)->GetMethodID(env, lc, "onFlowClosed", "(JJJ)V");
    b->on_flow_bytes = (*env)->GetMethodID(env, lc, "onFlowBytes", "([J)V");
    if (failed(env, "nativeCreate") || !b->on_new_flow || !b->on_dns || !b->on_flow_closed || !b->on_flow_bytes) {
        free(b);
        return 0;
    }
    struct adz_config config = {.mtu = mtu};
    (*env)->GetByteArrayRegion(env, dns4, 0, 4, (jbyte *)config.dns4);
    (*env)->GetByteArrayRegion(env, dns6, 0, 16, (jbyte *)config.dns6);
    struct adz_callbacks cb = {.ctx = b, .new_flow = on_new_flow, .dns = on_dns, .flow_closed = on_flow_closed, .flow_bytes = on_flow_bytes};
    b->engine = adz_create(tun, &config, &cb);
    if (!b->engine) {
        free(b);
        return 0;
    }
    b->listener = (*env)->NewGlobalRef(env, listener);
    return (jlong)(intptr_t)b;
}

#define BRIDGE ((struct bridge *)(intptr_t)handle)

JNIEXPORT jint JNICALL Java_app_adzero_firewall_NativeEngine_nativeRun(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    BRIDGE->env = env;
    return adz_run(BRIDGE->engine);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeStop(JNIEnv *env, jclass cls, jlong handle) {
    (void)env, (void)cls;
    adz_stop(BRIDGE->engine);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeDestroy(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    adz_destroy(BRIDGE->engine);
    (*env)->DeleteGlobalRef(env, BRIDGE->listener);
    free(BRIDGE);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeVerdict(
    JNIEnv *env, jclass cls, jlong handle, jlong id, jboolean allow, jint uid) {
    (void)env, (void)cls;
    adz_verdict(BRIDGE->engine, (uint64_t)id, allow ? 1 : 0, uid);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeSetNetwork(
    JNIEnv *env, jclass cls, jlong handle, jlong net) {
    (void)env, (void)cls;
    adz_set_network(BRIDGE->engine, (uint64_t)net);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeResetUpstream(JNIEnv *env, jclass cls, jlong handle) {
    (void)env, (void)cls;
    adz_reset_upstream(BRIDGE->engine);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeAbortUids(
    JNIEnv *env, jclass cls, jlong handle, jintArray uids) {
    (void)cls;
    jsize n = (*env)->GetArrayLength(env, uids);
    if (n == 0) return;
    jint *u = (*env)->GetIntArrayElements(env, uids, NULL);
    if (!u) return;
    adz_abort_uids(BRIDGE->engine, (const int32_t *)u, (size_t)n);
    (*env)->ReleaseIntArrayElements(env, uids, u, JNI_ABORT);
}

JNIEXPORT void JNICALL Java_app_adzero_firewall_NativeEngine_nativeSnapshot(JNIEnv *env, jclass cls, jlong handle) {
    (void)env, (void)cls;
    adz_snapshot(BRIDGE->engine);
}

JNIEXPORT jlongArray JNICALL Java_app_adzero_firewall_NativeEngine_nativeCounters(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    uint64_t c[ADZ_COUNTERS];
    adz_counters(BRIDGE->engine, c);
    jlongArray out = (*env)->NewLongArray(env, ADZ_COUNTERS);
    if (out) (*env)->SetLongArrayRegion(env, out, 0, ADZ_COUNTERS, (const jlong *)c);
    return out;
}

/* M5 C-3: return free malloc pages to the OS after a list compile. M_PURGE is bionic's (API 28+). */
JNIEXPORT void JNICALL Java_app_adzero_firewall_FirewallSupport_nativePurge(JNIEnv *env, jclass cls) {
    (void) env;
    (void) cls;
#ifdef M_PURGE
    mallopt(M_PURGE, 0);
#endif
}
