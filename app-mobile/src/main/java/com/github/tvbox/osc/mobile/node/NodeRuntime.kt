package com.github.tvbox.osc.mobile.node

/**
 * 嵌入式 Node.js 运行时的 JNI 桥。
 *
 * libnode 的 node::Start 一旦进入事件循环就不会返回，同进程内也无法二次启动；
 * 因此 [start] 只保证一次成功调用，重启 worker 不需要重启运行时。
 */
object NodeRuntime {
    @Volatile private var loaded = false
    @Volatile private var loadError: String? = null

    @Synchronized
    private fun ensureLoaded(): Boolean {
        com.github.tvbox.osc.security.ExecutionGuard.require("node")
        if (loaded) return true
        return try {
            System.loadLibrary("node_bridge")
            loaded = true
            true
        } catch (error: Throwable) {
            loadError = error.message
            android.util.Log.e("NodeRuntime", "load node_bridge failed", error)
            false
        }
    }

    /**
     * 启动 Node 线程；返回 0 成功。
     * 1=本进程已启动过 2=libnode.so 加载失败 3=node::Start 符号缺失 4=桥接库加载失败
     */
    fun start(args: List<String>): Int {
        if (!ensureLoaded()) return 4
        return nativeStartNode(args.toTypedArray(), null)
    }

    fun isRunning(): Boolean {
        if (!ensureLoaded()) return false
        return nativeIsRunning()
    }

    fun markStopped() {
        if (!ensureLoaded()) return
        nativeMarkStopped()
    }

    fun describeCode(code: Int): String = when (code) {
        0 -> "ok"
        1 -> "Node 运行时已在本进程启动过，无法二次启动；请重启应用"
        2 -> "libnode.so 加载失败"
        3 -> "libnode.so 缺少 node::Start 符号"
        4 -> "node_bridge 加载失败：${loadError ?: "unknown"}"
        else -> "Node 运行时启动失败（code=$code）"
    }

    private external fun nativeStartNode(args: Array<String>, libraryPath: String?): Int
    private external fun nativeIsRunning(): Boolean
    private external fun nativeMarkStopped()
}
