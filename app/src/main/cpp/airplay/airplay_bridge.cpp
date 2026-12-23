/*
 * Drivxfnx: AirPlay mirroring receiver. Thin JNI layer over UxPlay's library (see README.md here).
 * It runs only in the app's ":airplay" process: UxPlay ends the process on some failures, and that
 * must never take Android Auto down with it.
 *
 * Copyright (C) 2026 Drivxfnx. AGPL-3.0, like the rest of the app. The library stays GPL-3.0.
 */
#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <cstdio>
#include <cstring>
#include <string>

extern "C" {
#include "raop.h"
#include "dnssd.h"
#include "logger.h"
}

#define TAG "AirPlayMirror"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

JavaVM *g_vm = nullptr;
pthread_key_t g_detach_key;
std::string g_host_name = "drivxfnx";

struct Server {
    raop_t *raop = nullptr;
    dnssd_t *dnssd = nullptr;
    raop_callbacks_t callbacks{};
    jobject listener = nullptr;
    jmethodID on_video, on_video_size, on_audio, on_audio_format, on_audio_stop, on_volume,
        on_mirroring, on_heartbeat, on_reset;
};

/* UxPlay's threads are plain pthreads: attach on first use, detach when the thread ends. */
JNIEnv *env_for_thread() {
    JNIEnv *env = nullptr;
    if (g_vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return nullptr;
        pthread_setspecific(g_detach_key, env);
    }
    return env;
}

template <typename... Args>
void call(void *cls, jmethodID Server::*method, Args... args) {
    auto *server = static_cast<Server *>(cls);
    JNIEnv *env = env_for_thread();
    if (!env) return;
    env->CallVoidMethod(server->listener, server->*method, args...);
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
}

jbyteArray to_bytes(JNIEnv *env, const unsigned char *data, int length) {
    jbyteArray array = env->NewByteArray(length);
    if (!array) { env->ExceptionClear(); return nullptr; }
    env->SetByteArrayRegion(array, 0, length, reinterpret_cast<const jbyte *>(data));
    return array;
}

void video_process(void *cls, raop_ntp_t *, video_decode_struct *frame) {
    if (!frame->data || frame->data_len <= 0) return;
    /* The library marks a frame it could not decrypt by overwriting the start code. */
    if (frame->data[0]) { LOGE("dropped an undecryptable frame"); return; }
    JNIEnv *env = env_for_thread();
    if (!env) return;
    jbyteArray bytes = to_bytes(env, frame->data, frame->data_len);
    if (!bytes) return;
    call(cls, &Server::on_video, bytes);
    env->DeleteLocalRef(bytes);
}

void audio_process(void *cls, raop_ntp_t *, audio_decode_struct *packet) {
    if (!packet->data || packet->data_len <= 0) return;
    JNIEnv *env = env_for_thread();
    if (!env) return;
    jbyteArray bytes = to_bytes(env, packet->data, packet->data_len);
    if (!bytes) return;
    call(cls, &Server::on_audio, bytes);
    env->DeleteLocalRef(bytes);
}

int video_set_codec_and_size(void *cls, video_codec_t codec, unsigned short width_source,
                             unsigned short height_source, unsigned short, unsigned short,
                             unsigned short, unsigned short) {
    LOGI("video codec %d, %ux%u", codec, width_source, height_source);
    if (codec != VIDEO_CODEC_H264) return -1;
    call(cls, &Server::on_video_size, static_cast<jint>(width_source), static_cast<jint>(height_source));
    return 0;
}

void audio_get_format(void *cls, unsigned char *ct, unsigned short *spf, bool *, bool *, uint64_t *) {
    LOGI("audio type %d, %d samples per frame", *ct, *spf);
    call(cls, &Server::on_audio_format, static_cast<jint>(*ct), static_cast<jint>(*spf));
}

void audio_stop(void *cls) { call(cls, &Server::on_audio_stop); }
void audio_volume(void *cls, float db) { call(cls, &Server::on_volume, static_cast<jfloat>(db)); }
double initial_volume(void *) { return 0.0; }
void mirroring(void *cls, bool running) { call(cls, &Server::on_mirroring, static_cast<jboolean>(running)); }
void heartbeat(void *cls) { call(cls, &Server::on_heartbeat); }
void conn_reset(void *cls, int reason) {
    LOGI("connection reset asked for (%d)", reason);
    call(cls, &Server::on_reset);
}
void video_reset(void *cls, reset_type_t type) {
    /* iOS 27 ends mirroring without the older per-stream message; this covers both. */
    if (type == RESET_TYPE_RTP_SHUTDOWN || type == RESET_TYPE_NOHOLD) {
        call(cls, &Server::on_mirroring, static_cast<jboolean>(false));
    }
}

/* The library calls these without a null check. Mirroring has no use for them. */
void ignore(void *) {}
void ignore_float(void *, const float) {}
void ignore_play(void *, const char *, const float) {}
void ignore_info(void *, playback_info_t *info) { memset(info, 0, sizeof(*info)); }
float ignore_remove(void *) { return 0.0f; }

void log_line(void *, int level, const char *message) {
    __android_log_print(level <= LOGGER_ERR ? ANDROID_LOG_ERROR
                        : level == LOGGER_WARNING ? ANDROID_LOG_WARN : ANDROID_LOG_INFO,
                        TAG, "%s", message);
}

void destroy(JNIEnv *env, Server *server) {
    /* The advertisement goes first, so no phone picks a receiver that is closing. */
    if (server->dnssd) {
        dnssd_unregister_raop(server->dnssd);
        dnssd_unregister_airplay(server->dnssd);
    }
    if (server->raop) {
        raop_stop_httpd(server->raop);
        raop_destroy(server->raop);
    }
    if (server->dnssd) dnssd_destroy(server->dnssd);
    if (server->listener) env->DeleteGlobalRef(server->listener);
    delete server;
}

} // namespace

/*
 * Stands in for gethostname() in UxPlay's responder (see CMakeLists.txt). Android answers
 * "localhost" there, and no iPhone resolves localhost.local to this unit.
 */
extern "C" int drivxfnx_gethostname(char *name, size_t length) {
    snprintf(name, length, "%s", g_host_name.c_str());
    return 0;
}

extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *) {
    g_vm = vm;
    pthread_key_create(&g_detach_key, [](void *) { g_vm->DetachCurrentThread(); });
    ntp_global_init();
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_andrerinas_openheadunit_connection_airplaymirror_MirrorNative_start(
        JNIEnv *env, jobject, jobject listener, jstring name, jbyteArray hw_addr, jstring key_file,
        jint width, jint height) {
    char mac[6];
    if (env->GetArrayLength(hw_addr) != 6) return 0;
    env->GetByteArrayRegion(hw_addr, 0, 6, reinterpret_cast<jbyte *>(mac));
    const auto *m = reinterpret_cast<unsigned char *>(mac);
    char device_id[18];
    snprintf(device_id, sizeof(device_id), "%02X:%02X:%02X:%02X:%02X:%02X", m[0], m[1], m[2], m[3], m[4], m[5]);
    char host[32];
    snprintf(host, sizeof(host), "drivxfnx-%02x%02x%02x", m[3], m[4], m[5]);
    g_host_name = host;

    auto *server = new Server();
    server->listener = env->NewGlobalRef(listener);
    jclass cls = env->GetObjectClass(listener);
    server->on_video = env->GetMethodID(cls, "onVideo", "([B)V");
    server->on_video_size = env->GetMethodID(cls, "onVideoSize", "(II)V");
    server->on_audio = env->GetMethodID(cls, "onAudio", "([B)V");
    server->on_audio_format = env->GetMethodID(cls, "onAudioFormat", "(II)V");
    server->on_audio_stop = env->GetMethodID(cls, "onAudioStop", "()V");
    server->on_volume = env->GetMethodID(cls, "onVolume", "(F)V");
    server->on_mirroring = env->GetMethodID(cls, "onMirroring", "(Z)V");
    server->on_heartbeat = env->GetMethodID(cls, "onHeartbeat", "()V");
    server->on_reset = env->GetMethodID(cls, "onReset", "()V");
    if (env->ExceptionCheck()) { destroy(env, server); return 0; }

    raop_callbacks_t &cb = server->callbacks;
    cb.cls = server;
    cb.video_process = video_process;
    cb.audio_process = audio_process;
    cb.video_set_codec_and_size = video_set_codec_and_size;
    cb.audio_get_format = audio_get_format;
    cb.audio_stop_coverart_rendering = audio_stop;
    cb.audio_set_volume = audio_volume;
    cb.audio_set_client_volume = initial_volume;
    cb.mirror_video_running = mirroring;
    cb.conn_feedback = heartbeat;
    cb.conn_reset = conn_reset;
    cb.video_reset = video_reset;
    cb.video_pause = ignore;
    cb.video_resume = ignore;
    cb.on_video_play = ignore_play;
    cb.on_video_scrub = ignore_float;
    cb.on_video_rate = ignore_float;
    cb.on_video_stop = ignore;
    cb.on_video_acquire_playback_info = ignore_info;
    cb.on_video_playlist_remove = ignore_remove;

    server->raop = raop_init(&cb);
    if (!server->raop) { LOGE("raop_init failed"); destroy(env, server); return 0; }
    raop_set_log_callback(server->raop, log_line, nullptr);
    raop_set_log_level(server->raop, LOGGER_INFO);

    const char *key_path = env->GetStringUTFChars(key_file, nullptr);
    /* nohold: a new phone replaces the current one instead of waiting for it. */
    int failed = raop_init2(server->raop, 1, device_id, key_path);
    env->ReleaseStringUTFChars(key_file, key_path);
    if (failed) {
        LOGE("raop_init2 failed");
        /* Half made, it cannot be destroyed: the library would stop a server it never made. */
        server->raop = nullptr;
        destroy(env, server);
        return 0;
    }

    raop_set_plist(server->raop, "width", width);
    raop_set_plist(server->raop, "height", height);
    raop_set_plist(server->raop, "refreshRate", 60);
    raop_set_plist(server->raop, "maxFPS", 30);

    int error = 0;
    const char *shown_name = env->GetStringUTFChars(name, nullptr);
    server->dnssd = dnssd_init(shown_name, static_cast<int>(strlen(shown_name)), mac, 6, 0, &error);
    env->ReleaseStringUTFChars(name, shown_name);
    if (!server->dnssd) { LOGE("discovery setup failed (%d)", error); destroy(env, server); return 0; }
    /* No H.265: iPhones send it only above 1080p, which is never asked for. */
    dnssd_set_airplay_features(server->dnssd, 42, 0);
    raop_set_dnssd(server->raop, server->dnssd);

    /* Port 0: any free one. 7000 is what native CarPlay asks for first. */
    unsigned short port = 0;
    if (raop_start_httpd(server->raop, &port) < 0) { LOGE("could not listen"); destroy(env, server); return 0; }
    raop_set_port(server->raop, port);
    if (dnssd_register_raop(server->dnssd, port) || dnssd_register_airplay(server->dnssd, port)) {
        LOGE("could not advertise");
        destroy(env, server);
        return 0;
    }
    LOGI("listening on port %d as %s.local", port, g_host_name.c_str());
    return reinterpret_cast<jlong>(server);
}

extern "C" JNIEXPORT void JNICALL
Java_com_andrerinas_openheadunit_connection_airplaymirror_MirrorNative_stop(JNIEnv *env, jobject, jlong handle) {
    if (handle) destroy(env, reinterpret_cast<Server *>(handle));
}
