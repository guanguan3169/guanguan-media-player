// MPV JNI 桥（个人版）：dlopen libmpv.so 并调用其 C API。
// libmpv.so 取自老三影视 MPV 外挂内核包 libmpv-full-arm64-v8a.so（FFmpeg n9.1 + mpv master，仅 arm64-v8a）。
#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <thread>
#include <android/log.h>
#include <string>
#include <deque>
#include <atomic>
#include <csignal>
#include <fcntl.h>
#include <unistd.h>
#include <vector>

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
    int (*request_log_messages)(void*, const char*) = nullptr;
    void* (*wait_event)(void*, double) = nullptr;
    char* (*get_property_string)(void*, const char*) = nullptr;
    void (*free_fn)(void*) = nullptr;
    int (*av_jni_set_java_vm)(void*) = nullptr;
    bool ok = false;
};

JavaVM* gJavaVm = nullptr;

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
        instance.request_log_messages = reinterpret_cast<decltype(instance.request_log_messages)>(sym("mpv_request_log_messages"));
        instance.wait_event = reinterpret_cast<decltype(instance.wait_event)>(sym("mpv_wait_event"));
        instance.get_property_string = reinterpret_cast<decltype(instance.get_property_string)>(sym("mpv_get_property_string"));
        instance.free_fn = reinterpret_cast<decltype(instance.free_fn)>(sym("mpv_free"));
        instance.av_jni_set_java_vm = reinterpret_cast<decltype(instance.av_jni_set_java_vm)>(sym("av_jni_set_java_vm"));
        // 关键：hwdec=mediacodec(-copy) 与 mediacodec_embed 都要经 JNI 调
        // android.media.MediaCodec，libmpv 里的 FFmpeg 必须先拿到 JavaVM，
        // 否则视频链初始化失败（current-vo=null、有声无画）甚至崩。
        if (instance.av_jni_set_java_vm && gJavaVm) instance.av_jni_set_java_vm(gJavaVm);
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
    std::thread logThread;
    std::atomic<bool> logStop{false};
    std::mutex logMutex;
    std::deque<std::string> logs;
    std::atomic<int> loadError{0};
    std::vector<ANativeWindow*> oldWindows;
};

// 崩溃信号落盘：async-signal-safe 写信号号 + 预格式化上下文
// （当前 mode/vo/hwdec + 最近 MPV 日志尾巴），诊断报告带出。
// 上下文由日志线程/创建路径预先写入静态缓冲，handler 只 write。
char gCrashPath[512] = {0};
char gCrashContext[8192] = {0};
volatile sig_atomic_t gCrashContextLen = 0;
std::mutex gCrashContextMutex;
void updateCrashContext(const std::string& text) {
    std::lock_guard<std::mutex> lock(gCrashContextMutex);
    size_t n = text.size() < sizeof(gCrashContext) - 1 ? text.size() : sizeof(gCrashContext) - 1;
    memcpy(gCrashContext, text.data(), n);
    gCrashContext[n] = 0;
    gCrashContextLen = static_cast<sig_atomic_t>(n);
}
void crashHandler(int sig) {
    if (gCrashPath[0]) {
        int fd = open(gCrashPath, O_WRONLY | O_CREAT | O_APPEND, 0600);
        if (fd >= 0) {
            const char* pre = "native signal ";
            write(fd, pre, strlen(pre));
            char buf[16]; int n = 0; int v = sig;
            if (v == 0) buf[n++] = '0';
            char tmp[16]; int t = 0;
            while (v > 0) { tmp[t++] = char('0' + v % 10); v /= 10; }
            while (t > 0) buf[n++] = tmp[--t];
            buf[n++] = '\n';
            write(fd, buf, n);
            if (gCrashContextLen > 0) {
                write(fd, gCrashContext, gCrashContextLen);
                write(fd, "\n", 1);
            }
            close(fd);
        }
    }
    signal(sig, SIG_DFL);
    raise(sig);
}
void installCrashHandler() {
    static std::once_flag once;
    std::call_once(once, [] {
        struct sigaction sa{}; sa.sa_handler = crashHandler; sigemptyset(&sa.sa_mask);
        sigaction(SIGSEGV, &sa, nullptr);
        sigaction(SIGABRT, &sa, nullptr);
        sigaction(SIGBUS, &sa, nullptr);
    });
}

// mpv_event / mpv_event_log_message 布局（libmpv client.h）
struct MpvEvent { int event_id; int error; uint64_t reply_userdata; void* data; };
struct MpvLogMessage { const char* prefix; const char* level; const char* text; int log_level; };
constexpr int MPV_EVENT_LOG_MESSAGE = 2;
constexpr int MPV_EVENT_END_FILE = 7;
struct MpvEndFile { int reason; int error; int64_t playlist_entry_id; int64_t playlist_insert_id; int playlist_insert_num_entries; };
constexpr int MPV_END_FILE_REASON_ERROR = 4;

void startLogThread(Holder* holder) {
    MpvApi& a = api();
    if (!a.request_log_messages || !a.wait_event) return;
    a.request_log_messages(holder->mpv, "v");
    holder->logThread = std::thread([holder] {
        while (!holder->logStop) {
            auto* ev = static_cast<MpvEvent*>(api().wait_event(holder->mpv, 0.2));
            if (!ev || ev->event_id == 0) continue;
            if (ev->event_id == MPV_EVENT_END_FILE && ev->data) {
                auto* ef = static_cast<MpvEndFile*>(ev->data);
                if (ef->reason == MPV_END_FILE_REASON_ERROR)
                    holder->loadError = ef->error ? ef->error : -1;
            }
            if (ev->event_id == MPV_EVENT_LOG_MESSAGE && ev->data) {
                auto* msg = static_cast<MpvLogMessage*>(ev->data);
                std::string line = std::string("[") + (msg->prefix ? msg->prefix : "?") +
                                   "] " + (msg->text ? msg->text : "");
                while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) line.pop_back();
                __android_log_print(ANDROID_LOG_INFO, "KoreplayMPV", "%s", line.c_str());
                std::string tail;
                {
                    std::lock_guard<std::mutex> lock(holder->logMutex);
                    holder->logs.push_back(line);
                    while (holder->logs.size() > 80) holder->logs.pop_front();
                    size_t count = 0;
                    for (auto it = holder->logs.rbegin(); it != holder->logs.rend() && count < 15; ++it, ++count)
                        tail = *it + "\n" + tail;
                }
                updateCrashContext("mpv log tail:\n" + tail);
            }
        }
    });
}

std::string toStdString(JNIEnv* env, jstring value) {
    if (!value) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    gJavaVm = vm;
    return JNI_VERSION_1_6;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeAvailable(JNIEnv*, jobject) {
    return api().ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeCreate(JNIEnv* env, jobject, jobject surface, jint mode) {
    MpvApi& a = api();
    if (!a.ok) return 0;
    void* mpv = a.create();
    if (!mpv) return 0;
    auto* holder = new Holder();
    holder->mpv = mpv;
    // 渲染降级链（Java 层检测 current-vo 为空自动重建下一档）：
    // 0=mediacodec_embed+mediacodec（硬解直通 Surface，绕 GPU/EGL，首选）；
    // 1=gpu+软解；2=gpu-next+软解（最后兜底）。
    // abort 无法降级，第一档必须是最可能不 abort 的：personal.9 老三 libmpv
    // 档0 gpu-next 软解仍 SIGABRT（TLS 已通、HLS 已开、轨道已识别，崩在
    // vo 初始化/首帧），雷电 EGL/gpu-next 嫌疑最大。此前硬解 abort 是道长
    // media_kit lib 时期（personal.5），老三 lib 的 mediacodec_embed 未验，
    // 故改硬解直通打头、gpu-next 垫底。
    const char* voName = "mediacodec_embed";
    const char* hwdecName = "mediacodec";
    if (mode == 1) {
        voName = "gpu";
        hwdecName = "no";
        a.set_option_string(mpv, "vo", "gpu");
        a.set_option_string(mpv, "gpu-api", "opengl");
        a.set_option_string(mpv, "gpu-context", "android");
        a.set_option_string(mpv, "hwdec", "no");
    } else if (mode == 2) {
        voName = "gpu-next";
        hwdecName = "no";
        a.set_option_string(mpv, "vo", "gpu-next");
        a.set_option_string(mpv, "gpu-api", "opengl");
        a.set_option_string(mpv, "gpu-context", "android");
        a.set_option_string(mpv, "hwdec", "no");
    } else {
        a.set_option_string(mpv, "vo", "mediacodec_embed");
        a.set_option_string(mpv, "hwdec", "mediacodec");
    }
    // vo/vd 详细日志：崩溃日志尾巴能看到 vo 初始化到哪一步。
    a.set_option_string(mpv, "msg-level", "all=info,vo=v,vd=v");
    updateCrashContext(std::string("mpv mode=") + std::to_string(mode) +
                       " vo=" + voName + " hwdec=" + hwdecName + "\n");
    // libmpv 内置 ffmpeg 无 CA 证书包，https 起播 TLS 校验必失败
    // （personal.8 实测 certificate verify failed）；个人自用关校验。
    a.set_option_string(mpv, "tls-verify", "no");
    a.set_option_string(mpv, "ao", "opensles");
    a.set_option_string(mpv, "vid", "auto");
    if (surface) {
        holder->window = ANativeWindow_fromSurface(env, surface);
        if (holder->window) {
            std::string wid = std::to_string(reinterpret_cast<int64_t>(holder->window));
            a.set_option_string(mpv, "wid", wid.c_str());
        }
    }
    a.set_option_string(mpv, "keep-open", "yes");
    a.set_option_string(mpv, "idle", "yes");
    a.set_option_string(mpv, "config", "no");
    a.set_option_string(mpv, "osc", "no");
    a.set_option_string(mpv, "input-default-bindings", "no");
    if (a.initialize(mpv) < 0) {
        a.terminate_destroy(mpv);
        if (holder->window) ANativeWindow_release(holder->window);
        delete holder;
        return 0;
    }
    startLogThread(holder);
    return reinterpret_cast<jlong>(holder);
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeDestroy(JNIEnv*, jobject, jlong handle) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder) return;
    holder->logStop = true;
    // 先 join 日志线程再销毁 mpv：旧实现 detach 后 terminate_destroy，
    // 线程还在 wait_event(holder->mpv) 上，切内核/退出时 use-after-free 闪退。
    if (holder->logThread.joinable()) holder->logThread.join();
    if (holder->mpv) api().terminate_destroy(holder->mpv);
    if (holder->window) ANativeWindow_release(holder->window);
    for (auto* w : holder->oldWindows) ANativeWindow_release(w);
    delete holder;
}

JNIEXPORT jboolean JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeLoad(JNIEnv* env, jobject, jlong handle, jstring url) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv) return JNI_FALSE;
    holder->loadError = 0;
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
    // 旧 window 不立即 release：mpv 异步重配 vo 时可能仍在用，留到 destroy
    if (holder->window) holder->oldWindows.push_back(holder->window);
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

JNIEXPORT jstring JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeGetPropertyString(JNIEnv* env, jobject, jlong handle, jstring name) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder || !holder->mpv || !api().get_property_string) return nullptr;
    std::string n = toStdString(env, name);
    char* value = api().get_property_string(holder->mpv, n.c_str());
    if (!value) return nullptr;
    jstring result = env->NewStringUTF(value);
    if (api().free_fn) api().free_fn(value);
    return result;
}

JNIEXPORT jstring JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeGetLogs(JNIEnv* env, jobject, jlong handle) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    if (!holder) return env->NewStringUTF("");
    std::string out;
    std::lock_guard<std::mutex> lock(holder->logMutex);
    for (auto& line : holder->logs) { out += line; out += "\n"; }
    return env->NewStringUTF(out.c_str());
}

JNIEXPORT jint JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeGetLoadError(JNIEnv*, jobject, jlong handle) {
    auto* holder = reinterpret_cast<Holder*>(handle);
    return holder ? holder->loadError.load() : 0;
}

JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSetCrashLogPath(JNIEnv* env, jobject, jstring path) {
    std::string p = toStdString(env, path);
    if (p.size() < sizeof(gCrashPath)) {
        memcpy(gCrashPath, p.c_str(), p.size() + 1);
        installCrashHandler();
    }
}

}  // extern "C"
