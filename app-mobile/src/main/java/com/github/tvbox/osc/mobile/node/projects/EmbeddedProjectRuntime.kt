package com.github.tvbox.osc.mobile.node.projects

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.system.Os
import com.github.tvbox.osc.mobile.node.projects.api.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.UUID

/** Embedded Node/npm processes; no project executes in the app's Node worker thread. */
object EmbeddedProjectRuntime : ProjectRuntime {
    private const val MAX_TASKS = 4
    private val tasks = ConcurrentHashMap<String, ActiveTask>()
    private val lifecycle = Any()

    private class ActiveTask(val request: RuntimeRequest) {
        val startedAt = System.currentTimeMillis()
        val monotonicStart = SystemClock.elapsedRealtime()
        val stopped = AtomicBoolean(false)
        val terminating = AtomicBoolean(false)
        val ready = AtomicBoolean(false)
        val ports = ConcurrentHashMap.newKeySet<Int>()
        @Volatile var process: Process? = null
        @Volatile var pid: Int? = null
        @Volatile var group: Int? = null
        @Volatile var timeout = false
        @Volatile var error: String? = null
        @Volatile var stderr = ""
        @Volatile var diagnostic = ""
        @Volatile var control: File? = null
    }

    override suspend fun inspect(context: Context): RuntimeCapabilities = withContext(Dispatchers.IO) {
        try {
            val files = ProjectRuntimeFiles.prepare(context.applicationContext)
            val process = ProcessBuilder(files.runner.absolutePath, "--version")
                .redirectErrorStream(true).apply { configureEnvironment(context, environment(), files, "inspect", files.root, files.root, emptyMap()) }.start()
            val text = async { process.inputStream.bufferedReader().use { it.readText() } }
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(3, TimeUnit.SECONDS)
                error("读取 Node.js 版本超时")
            }
            val output = text.await().trim()
            check(process.exitValue() == 0) { output.ifBlank { "Node.js 执行器退出码 ${process.exitValue()}" } }
            RuntimeCapabilities(true, output.lineSequence().firstOrNull { it.startsWith("v") }.orEmpty(), files.npmVersion,
                actualAbi(), File("/system/bin/sh").canExecute(), MAX_TASKS,
                "内置 Node/npm；Android sh 可执行。Linux/Windows 系统命令及原生模块须与设备兼容。")
        } catch (error: Exception) {
            RuntimeCapabilities(false, abi = actualAbi(), message = error.message ?: error.javaClass.simpleName)
        } catch (error: LinkageError) {
            RuntimeCapabilities(false, abi = actualAbi(), message = "Node.js 原生执行器与设备不兼容：${error.message}")
        }
    }

    override fun runningTasks(): List<RuntimeTask> = tasks.values.map {
        RuntimeTask(it.request.taskId, it.request.projectId, it.pid, it.request.operation, it.startedAt, it.ports.sorted())
    }

    override suspend fun execute(context: Context, request: RuntimeRequest, onEvent: (RuntimeEvent) -> Unit): RuntimeResult = withContext(Dispatchers.IO) {
        validate(request)
        val application = context.applicationContext
        val task = ActiveTask(request)
        synchronized(lifecycle) {
            check(!tasks.containsKey(request.taskId)) { "任务正在执行：${request.taskId}" }
            check(tasks.size < MAX_TASKS) { "最多同时执行 $MAX_TASKS 个项目任务，请停止一个任务后重试。" }
            tasks[request.taskId] = task
        }
        val eventLock = Any()
        fun emit(kind: RuntimeEventKind, message: String, port: Int? = null, exitCode: Int? = null) {
            synchronized(eventLock) { onEvent(RuntimeEvent(kind, message, pid = task.pid, port = port, exitCode = exitCode)) }
        }
        var exitCode: Int? = null
        try {
            startForeground(application)
            emit(RuntimeEventKind.PREPARING, "正在准备内置 Node.js / npm 执行环境")
            val files = ProjectRuntimeFiles.prepare(application)
            if (task.stopped.get()) return@withContext RuntimeResult(request.taskId, null, null, elapsed(task), stopped = true)
            val taskDirectory = File(files.root, "tasks/${request.taskId}").apply { check(mkdirs() || isDirectory) }
            val control = File(taskDirectory, "events.jsonl").apply { writeText("") }
            task.control = control
            val command = mutableListOf(files.runner.absolutePath)
            when (request.executable) {
                "node" -> command.addAll(request.arguments)
                "npm" -> { command += files.npmCli.absolutePath; command.addAll(request.arguments) }
                "shell" -> { command += files.shellAdapter.absolutePath; command += "-c"; command += request.arguments.single() }
            }
            val workingDirectory = File(request.workingDirectory)
            val builder = ProcessBuilder(command).directory(workingDirectory)
            configureEnvironment(application, builder.environment(), files, request.projectId, File(request.projectDirectory), workingDirectory, request.environment)
            val mayNeedNpmLinks = builder.environment()["KOREPLAY_EXTERNAL_PROJECT"] == "1" ||
                (request.executable == "npm" && request.arguments.firstOrNull() in setOf("install", "ci", "rebuild", "update", "add"))
            if (mayNeedNpmLinks && !supportsSymlinks(workingDirectory)) {
                builder.environment()["npm_config_bin_links"] = "false"
                builder.environment()["npm_config_install_links"] = "true"
                emit(RuntimeEventKind.STATUS, "项目目录不支持符号链接：npm 将使用普通依赖目录，命令启动器保存在运行时缓存中；项目仍在原目录运行。")
            }
            builder.environment()["KOREPLAY_TASK_CONTROL"] = control.absolutePath
            request.expectedPort?.let { builder.environment().putIfAbsent("PORT", it.toString()) }
            val process = try { builder.start() } catch (error: Exception) {
                throw IllegalStateException("无法启动内置 ${request.executable}：${error.message}。请确认运行时插件包含当前 ABI 的执行器；当前宿主需要允许执行应用内的 Node 程序。", error)
            }
            task.process = process
            val processStartedAt = SystemClock.elapsedRealtime()
            process.outputStream.close()
            if (task.stopped.get()) terminate(task)
            coroutineScope {
                val stdout = launch { stream(process.inputStream) { emit(RuntimeEventKind.STDOUT, it) } }
                val stderr = launch { stream(process.errorStream) {
                    task.stderr = (task.stderr + it + "\n").takeLast(12_000)
                    emit(RuntimeEventKind.STDERR, it)
                } }
                try {
                RandomAccessFile(control, "r").use { events ->
                    fun drainEvents() {
                        while (true) {
                            val position = events.filePointer
                            val line = events.readLine() ?: break
                            // readLine may return a half-written final record; retry it on the next poll.
                            val json = runCatching { JSONObject(String(line.toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)) }.getOrNull()
                            if (json == null) { events.seek(position); break }
                            when (json.optString("kind")) {
                                "started" -> {
                                    task.pid = json.optInt("pid").takeIf { it > 1 }
                                    task.group = json.optInt("group").takeIf { it > 1 }
                                    emit(RuntimeEventKind.STARTED, "进程已创建（PID ${task.pid}）")
                                    if (!request.serviceMode && task.ready.compareAndSet(false, true)) emit(RuntimeEventKind.READY, "进程正在执行")
                                }
                                "port" -> {
                                    val port = json.optInt("port")
                                    if (port in 1..65535 && task.ports.add(port)) {
                                        emit(RuntimeEventKind.PORT, "项目进程已监听端口 $port", port)
                                        if (request.serviceMode && (request.expectedPort == null || request.expectedPort == port) && task.ready.compareAndSet(false, true)) {
                                            emit(RuntimeEventKind.READY, "服务已启动，端口 $port", port)
                                        }
                                    }
                                }
                                "error" -> {
                                    task.diagnostic = json.optString("message")
                                    emit(RuntimeEventKind.ERROR, task.diagnostic)
                                }
                            }
                        }
                    }
                    var lastProgressAt = SystemClock.elapsedRealtime()
                    while (process.isAlive) {
                        ensureActive()
                        drainEvents()
                        if (task.stopped.get()) { terminate(task); break }
                        val duration = elapsed(task)
                        if ((request.serviceMode && !task.ready.get() && SystemClock.elapsedRealtime() - processStartedAt > request.startupTimeoutMs) ||
                            (request.executionTimeoutMs > 0 && duration > request.executionTimeoutMs)) {
                            task.timeout = true
                            task.error = if (request.serviceMode && !task.ready.get()) {
                                "启动超时：${request.startupTimeoutMs / 1000} 秒内未检测到本项目监听${request.expectedPort?.let { "端口 $it" } ?: "服务端口"}。请检查启动脚本、端口或改用普通进程模式。"
                            } else "执行超时：已达到 ${request.executionTimeoutMs / 1000} 秒限制。"
                            emit(RuntimeEventKind.ERROR, task.error!!)
                            terminate(task)
                            break
                        }
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastProgressAt >= 5_000) {
                            val installing = request.executable == "npm" && request.arguments.firstOrNull() in setOf("install", "ci")
                            emit(RuntimeEventKind.STATUS, "${if (installing) "依赖安装" else "任务执行"}中，已运行 ${duration / 1000} 秒")
                            lastProgressAt = now
                        }
                        delay(100)
                    }
                    process.waitFor(5, TimeUnit.SECONDS)
                    drainEvents()
                    if (process.isAlive) {
                        terminate(task)
                        check(!process.isAlive) { "停止任务失败：进程仍在运行，请重试停止。" }
                    }
                    exitCode = process.exitValue()
                    // npm/shell can leave children holding stdout open after the leader exits.
                    task.group?.let { NativeProjectSignals.signal(it, 9) }
                    withTimeoutOrNull(3_000) { stdout.join(); stderr.join() }
                    process.inputStream.close()
                    process.errorStream.close()
                    stdout.cancel()
                    stderr.cancel()
                    if (!task.stopped.get() && !task.timeout) {
                        if (exitCode != 0) task.error = diagnose(task.stderr.ifBlank { task.diagnostic }, exitCode!!)
                        else if (request.serviceMode && !task.ready.get()) task.error = "进程已退出（退出码 0），但没有监听服务端口；一次性命令请使用普通进程模式。"
                    }
                    emit(RuntimeEventKind.EXIT, "进程已退出，退出码 $exitCode，耗时 ${elapsed(task) / 1000} 秒", exitCode = exitCode)
                }
                } catch (failure: Throwable) {
                    // Pipe readers block in read(), so cancelling their coroutine alone
                    // cannot finish coroutineScope. End the process before scope joins
                    // its children; an outer catch only runs after those joins.
                    withContext(NonCancellable + Dispatchers.IO) {
                        if (failure is CancellationException) task.stopped.set(true)
                        try { terminate(task) } finally {
                            runCatching { process.inputStream.close() }
                            runCatching { process.errorStream.close() }
                        }
                    }
                    throw failure
                }
            }
            RuntimeResult(request.taskId, task.pid, exitCode, elapsed(task), task.stopped.get(), task.timeout, task.error)
        } catch (error: CancellationException) {
            withContext(NonCancellable + Dispatchers.IO) { task.stopped.set(true); terminate(task) }
            throw error
        } catch (error: Exception) {
            withContext(NonCancellable + Dispatchers.IO) { terminate(task) }
            val message = error.message ?: error.javaClass.simpleName
            emit(RuntimeEventKind.ERROR, message)
            RuntimeResult(request.taskId, task.pid, exitCode, elapsed(task), task.stopped.get(), task.timeout, message)
        } catch (error: LinkageError) {
            // Capability preparation loads the bridge before any process is created.
            val message = "Node.js 原生执行器与设备不兼容：${error.message}"
            emit(RuntimeEventKind.ERROR, message)
            RuntimeResult(request.taskId, task.pid, exitCode, elapsed(task), error = message)
        } finally {
            synchronized(lifecycle) {
                tasks.remove(request.taskId, task)
                if (tasks.isEmpty()) application.stopService(Intent(application, NodeProjectForegroundService::class.java))
            }
            task.control?.parentFile?.deleteRecursively()
        }
    }

    override suspend fun stop(taskId: String): Boolean = withContext(Dispatchers.IO) {
        val task = tasks[taskId] ?: return@withContext false
        task.stopped.set(true)
        terminate(task)
        true
    }

    internal suspend fun stopAll() { tasks.keys.toList().forEach { stop(it) } }
    internal fun stopForegroundIfIdle(context: Context) = synchronized(lifecycle) {
        if (tasks.isEmpty()) context.stopService(Intent(context, NodeProjectForegroundService::class.java))
    }

    private suspend fun terminate(task: ActiveTask) {
        val process = task.process ?: return
        if (!task.terminating.compareAndSet(false, true)) {
            while (task.terminating.get()) delay(25)
            return
        }
        try {
            // A stop may race the first control event. Read the supervisor's group directly.
            if (task.group == null) {
                repeat(20) {
                    task.control?.takeIf { it.isFile }?.useLines { lines ->
                        lines.mapNotNull { line -> runCatching { JSONObject(line) }.getOrNull() }
                            .firstOrNull { it.optString("kind") == "started" }?.let {
                                task.group = it.optInt("group").takeIf { value -> value > 1 }
                                task.pid = it.optInt("pid").takeIf { value -> value > 1 }
                            }
                    }
                    if (task.group != null || !process.isAlive) return@repeat
                    delay(25)
                }
            }
            val group = task.group
            if (group != null) NativeProjectSignals.signal(group, 15) else process.destroy()
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                if (group != null) NativeProjectSignals.signal(group, 9)
                process.destroyForcibly()
                check(process.waitFor(5, TimeUnit.SECONDS)) { "任务无法终止，请重试停止。" }
            }
            // Clean up descendants even if the supervisor already exited successfully.
            if (group != null) NativeProjectSignals.signal(group, 9)
        } finally { task.terminating.set(false) }
    }

    private suspend fun stream(input: InputStream, output: (String) -> Unit) = withContext(Dispatchers.IO) {
        try {
            input.reader(Charsets.UTF_8).use { reader ->
                val block = CharArray(4096)
                val line = StringBuilder()
                while (true) {
                    val size = reader.read(block)
                    if (size < 0) break
                    for (index in 0 until size) {
                        val c = block[index]
                        if (c == '\n' || c == '\r') {
                            if (line.isNotEmpty()) { output(line.toString()); line.setLength(0) }
                        } else line.append(c)
                        if (line.length >= 8192) { output(line.toString()); line.setLength(0) }
                    }
                    // npm progress and scripts without a trailing newline still become visible immediately.
                    if (line.isNotEmpty()) { output(line.toString()); line.setLength(0) }
                }
            }
        } catch (_: java.io.IOException) {
            // Stopping the task closes its pipe while a reader may be blocked.
            // The process wait/exit result remains the authoritative outcome.
        }
    }

    private fun configureEnvironment(context: Context, env: MutableMap<String, String>, files: PreparedProjectRuntime, projectId: String, projectDirectory: File, workingDirectory: File, custom: Map<String, String>) {
        env.putAll(custom)
        env.keys.filter { it.startsWith("KOREPLAY_") }.toList().forEach { env.remove(it) }
        val home = File(files.root, "projects/$projectId").apply { check(mkdirs() || isDirectory) }
        val cache = File(home, "npm-cache").apply { check(mkdirs() || isDirectory) }
        val tmp = File(home, "tmp").apply { check(mkdirs() || isDirectory) }
        val tools = File(home, "tools").apply { check(mkdirs() || isDirectory) }
        val launchers = File(home, "launchers").apply { check(mkdirs() || isDirectory) }
        env["KOREPLAY_NODE_RUNNER"] = files.runner.absolutePath
        env["KOREPLAY_NODE_LIBRARY"] = files.nodeLibrary.absolutePath
        env["KOREPLAY_OWNER_PID"] = android.os.Process.myPid().toString()
        env["KOREPLAY_PROJECT_DIRECTORY"] = projectDirectory.canonicalPath
        env["KOREPLAY_TOOL_CACHE"] = tools.absolutePath
        env["KOREPLAY_BIN_CACHE"] = launchers.absolutePath
        val dataDirectory = File(context.applicationInfo.dataDir).canonicalPath
        env["KOREPLAY_EXTERNAL_PROJECT"] = if (projectDirectory.canonicalPath.startsWith(dataDirectory + File.separator)) "0" else "1"
        env["LD_LIBRARY_PATH"] = listOf(files.nodeLibrary.parent, context.applicationInfo.nativeLibraryDir).distinct().joinToString(":")
        env["PATH"] = listOf(files.bin.absolutePath, File(workingDirectory, "node_modules/.bin").absolutePath,
            File(projectDirectory, "node_modules/.bin").absolutePath).distinct().joinToString(":") + ":" + (env["PATH"] ?: "/system/bin:/system/xbin")
        env["HOME"] = home.absolutePath
        env["TMPDIR"] = tmp.absolutePath
        env["npm_config_cache"] = cache.absolutePath
        env["npm_config_script_shell"] = files.shell.absolutePath
        env["npm_config_update_notifier"] = "false"
        env["npm_config_progress"] = "false"
        env.putIfAbsent("npm_config_loglevel", "info")
        env["npm_node_execpath"] = File(files.bin, "node").absolutePath
        env["NODE"] = File(files.bin, "node").absolutePath
        env["npm_execpath"] = files.npmCli.absolutePath
        val monitor = "--require=\"${files.monitor.absolutePath.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        env["NODE_OPTIONS"] = listOf(monitor, custom["NODE_OPTIONS"].orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun supportsSymlinks(directory: File): Boolean {
        val link = File(directory, ".koreplay-link-probe-${UUID.randomUUID()}")
        return try {
            Os.symlink(".koreplay-probe-target", link.absolutePath)
            true
        } catch (_: Exception) { false }
        finally { runCatching { Os.remove(link.absolutePath) } }
    }

    private fun validate(request: RuntimeRequest) {
        require(request.taskId.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) { "无效的任务 ID" }
        require(request.projectId.matches(Regex("[a-zA-Z0-9_-]{1,100}"))) { "无效的项目 ID" }
        require(File(request.workingDirectory).isDirectory) { "工作目录不存在：${request.workingDirectory}" }
        val project = File(request.projectDirectory).canonicalFile
        val working = File(request.workingDirectory).canonicalFile
        require(project.isDirectory) { "项目目录不存在：${request.projectDirectory}" }
        require(working.path == project.path || working.path.startsWith(project.path + File.separator)) { "工作目录必须位于原项目目录内" }
        require(request.executable in setOf("node", "npm", "shell")) { "不支持的执行器：${request.executable}" }
        require(request.executable != "shell" || request.arguments.size == 1) { "shell 执行需要一条完整命令" }
        require(request.expectedPort == null || request.expectedPort in 1..65535) { "端口必须为 1–65535" }
        require(request.startupTimeoutMs in 1_000..600_000) { "启动超时必须在 1–600 秒之间" }
        require(request.executionTimeoutMs >= 0) { "执行超时不能为负数" }
        require(request.arguments.none { '\u0000' in it }) { "参数包含无效字符" }
        require(request.environment.all { (key, value) -> key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value }) { "环境变量名称或值无效" }
    }

    private fun diagnose(stderr: String, code: Int): String {
        val detail = stderr.trim().ifBlank { "进程退出码 $code" }
        val hint = when {
            "node-gyp" in detail || "gyp ERR!" in detail -> "该依赖需要 node-gyp / 编译工具链，当前 Android 运行时不提供系统编译工具。可尝试跳过生命周期脚本，但需确认项目仍可运行。"
            ".node" in detail && ("dlopen" in detail || "ELF" in detail || "MODULE_NOT_FOUND" in detail) -> "该项目包含缺失或与 Android / 当前 CPU ABI 不兼容的原生 .node 模块。"
            "not found" in detail || "ENOENT" in detail -> "请检查命令及文件路径；Android sh 不包含完整 Linux/Windows 命令环境。"
            else -> ""
        }
        return if (hint.isBlank()) detail else "$hint\n$detail"
    }

    private fun elapsed(task: ActiveTask) = SystemClock.elapsedRealtime() - task.monotonicStart
    private fun actualAbi(): String = (if (android.os.Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS)
        .firstOrNull().orEmpty()
    private fun startForeground(context: Context) {
        context.startForegroundService(Intent(context, NodeProjectForegroundService::class.java))
    }
}

internal object NativeProjectSignals {
    private val loaded: Boolean by lazy {
        System.loadLibrary("node_project_bridge")
        true
    }
    fun ensureAvailable() { check(loaded) }
    fun signal(group: Int, signal: Int): Boolean {
        check(loaded)
        return nativeSignalGroup(group, signal)
    }
    private external fun nativeSignalGroup(group: Int, signal: Int): Boolean
}
