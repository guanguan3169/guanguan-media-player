// MPV 崩溃信号落盘桥（个人版）：MPV 对接已换 dev.jdtech.mpv:libmpv 的 MPVLib，
// 本桥只剩 native 崩溃信号处理，写 files/mpv-crash.log 供诊断报告带出。
#include <jni.h>
#include <csignal>
#include <cstring>
#include <fcntl.h>
#include <mutex>
#include <string>
#include <unistd.h>

namespace {
char gCrashPath[512] = {0};
char gCrashContext[8192] = {0};
volatile sig_atomic_t gCrashContextLen = 0;
std::mutex gMutex;

void crashHandler(int sig) {
    if (gCrashPath[0]) {
        int fd = open(gCrashPath, O_WRONLY | O_CREAT | O_APPEND, 0600);
        if (fd >= 0) {
            const char* pre = "native signal ";
            write(fd, pre, strlen(pre));
            char buf[16]; int n = 0; int v = sig;
            char tmp[16]; int t = 0;
            if (v == 0) buf[n++] = '0';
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
}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSetCrashLogPath(JNIEnv* env, jclass, jstring path) {
    installCrashHandler();
    if (!path) return;
    const char* chars = env->GetStringUTFChars(path, nullptr);
    if (!chars) return;
    std::lock_guard<std::mutex> lock(gMutex);
    strncpy(gCrashPath, chars, sizeof(gCrashPath) - 1);
    gCrashPath[sizeof(gCrashPath) - 1] = 0;
    env->ReleaseStringUTFChars(path, chars);
}

extern "C" JNIEXPORT void JNICALL
Java_xyz_doikki_videoplayer_mpv_MpvPlayer_nativeSetCrashContext(JNIEnv* env, jclass, jstring context) {
    if (!context) return;
    const char* chars = env->GetStringUTFChars(context, nullptr);
    if (!chars) return;
    std::lock_guard<std::mutex> lock(gMutex);
    size_t n = strlen(chars);
    if (n > sizeof(gCrashContext) - 1) n = sizeof(gCrashContext) - 1;
    memcpy(gCrashContext, chars, n);
    gCrashContext[n] = 0;
    gCrashContextLen = static_cast<sig_atomic_t>(n);
    env->ReleaseStringUTFChars(context, chars);
}
