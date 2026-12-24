// MPV JNI 桥（个人版）：dlopen libmpv.so 并调用其 C API。
// libmpv.so 取自道长 dsplayer-plugin 的 mpv 插件包（仅 arm64-v8a）。
#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>

namespace {

struct MpvApi {
    void* lib = nullptr;
    void* (*create)() = nullptr;
    int (*initialize)(void*) = nullptr;
    void (*terminate_destroy)(void*) = nullptr;
    int (*set_option_string)(void*, const char*, const char*) = nullptr;
    int (*set_property_string)(void*, const char*, const char*) = nullptr;
    int (*set_property)(void*, const char*, int, void*) = nullptr;
    int (*get_property)(void*, const char*, int, void*) = nullptr;
    int (*command)(void*, const char**) = nullptr;
    bool ok = false;
};

MpvApi& api() {
    static MpvApi instance;
    static std::once_flag once;
    std::call_once(once, [] {
        instance.lib = dlopen("libmpv.so", RTLD_NOW | RTLD_GLOBAL);
        if (!instance.lib) return;
        auto sym = [&](const char* name) { return dlsym(instance.lib, name); };
        instance.create = reinterpret_cast<decltype(instance.create)>(sym("mpv_create"));
        instance.initialize = reinterpret_cast<decltype(instance.initialize)>(sym("mpv_initialize"));
        instance.terminate_destroy =
            reinterpret_cast<decltype(instance.terminate_destroy)>(sym("mpv_terminate_destroy"));
        instance.set_option_string =
            reinterpret_cast<decltype(instance.set_option_string)>(sym("mpv_set_option_string"));
        instance.set_property_string =
            reinterpret_cast<decltype(instance.set_property_string)>(sym("mpv_set_property_string"));
        instance.set_property =
            reinterpret_cast<decltype(instance.set_property)>(sym("mpv_set_property"));
        instance.get_property =
            reinterpret_cast<decltype(instance.get_property)>(sym("mpv_get_property"));
        instance.command = reinterpret_cast<decltype(instance.command)>(sym("mpv_command"));
        instance.ok = instance.create && instance.initialize && instance.terminate_destroy &&
                      instance.set_option_string && instance.set_property_string &&
                      instance.set_property && instance.get_property && instance.command;
    });
    return instance;
}

// mpv_format
constexpr int MPV_FORMAT_FLAG = 3;
constexpr int MPV_FORMAT_INT64 = 4;
constexpr int MPV_FORMAT_DOUBLE = 5;

struct Holder {
    void* mpv = nullptr;
    ANativeWindow* window = nullptr;
};

std::string toStdString(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeAvailable(JNIEnv*, jobject) {
    return api().ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeCreate(JNIEnv*, jobject) {
    MpvApi& a = api();
    if (!a.ok) return 0;
    void* mpv = a.create();
    if (!mpv) return 0;
    a.set_option_string(mpv, "vo", "gpu");
    a.set_option_string(mpv, "gpu-context", "android");
    a.set_option_string(mpv, "ao", "opensles");
    a.set_option_string(mpv, "hwdec", "mediacodec");
    a.set_option_string(mpv, "keep-open", "yes");
    a.set_option_string(mpv, "idle", "yes");
    a.set_option_string(mpv, "config", "no");
    a.set_option_string(mpv, "osc", "no");
    a.set_option_string(mpv, "input-default-bindings", "no");
    if (a.initialize(mpv) < 0) {
        a.terminate_destroy(mpv);
        return 0;
    }
    auto* holder = new Holder();
    holder->mpv = mpv;
    return reinterpret_cast<jlong>(holder);
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder) return;
    if (holder->mpv) api().terminate_destroy(holder->mpv);
    if (holder->window) ANativeWindow_release(holder->window);
    delete holder;
}

JNIEXPORT jboolean JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeLoad(JNIEnv* env, jobject, jlong handle, jstring url) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return JNI_FALSE;
    std::string path = toStdString(env, url);
    const char* cmd[] = {"loadfile", path.c_str(), nullptr};
    return api().command(holder->mpv, cmd) >= 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeStop(JNIEnv*, jobject, jlong handle) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return;
    const char* cmd[] = {"stop", nullptr};
    api().command(holder->mpv, cmd);
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSetPause(JNIEnv*, jobject, jlong handle, jboolean pause) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return;
    int flag = pause ? 1 : 0;
    api().set_property(holder->mpv, "pause", MPV_FORMAT_FLAG, &flag);
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSeek(JNIEnv*, jobject, jlong handle, jdouble seconds) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return;
    std::string pos = std::to_string(seconds);
    const char* cmd[] = {"seek", pos.c_str(), "absolute", nullptr};
    api().command(holder->mpv, cmd);
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSetSurface(JNIEnv* env, jobject, jlong handle, jobject surface) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return;
    ANativeWindow* window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    int64_t wid = reinterpret_cast<int64_t>(window);
    api().set_property(holder->mpv, "wid", MPV_FORMAT_INT64, &wid);
    if (holder->window) ANativeWindow_release(holder->window);
    holder->window = window;
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSetOption(JNIEnv* env, jobject, jlong handle,
                                                           jstring name, jstring value) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return;
    std::string n = toStdString(env, name);
    std::string v = toStdString(env, value);
    // 运行时可改的属性走 property，option 只在 initialize 前有效；
    // user-agent/http-header-fields 在 loadfile 前设置 property 同样生效。
    api().set_property_string(holder->mpv, n.c_str(), v.c_str());
}

JNIEXPORT jdouble JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeGetPropertyDouble(JNIEnv* env, jobject, jlong handle, jstring name) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return -1;
    std::string n = toStdString(env, name);
    double value = -1;
    if (api().get_property(holder->mpv, n.c_str(), MPV_FORMAT_DOUBLE, &value) < 0) return -1;
    return value;
}

JNIEXPORT jboolean JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeGetPropertyFlag(JNIEnv* env, jobject, jlong handle, jstring name) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return JNI_FALSE;
    std::string n = toStdString(env, name);
    int value = 0;
    if (api().get_property(holder->mpv, n.c_str(), MPV_FORMAT_FLAG, &value) < 0) return JNI_FALSE;
    return value ? JNI_TRUE : JNI_FALSE;
}

}  // extern "C"
