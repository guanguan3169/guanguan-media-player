package com.github.tvbox.osc.mobile.node.projects

import android.content.Context
import android.system.Os
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

internal data class PreparedProjectRuntime(
    val root: File,
    val runner: File,
    val nodeLibrary: File,
    val bin: File,
    val npmCli: File,
    val npmVersion: String,
    val monitor: File,
    val shell: File,
    val shellAdapter: File,
)

internal object ProjectRuntimeFiles {
    private val preparation = Mutex()
    private var prepared: PreparedProjectRuntime? = null

    suspend fun prepare(context: Context): PreparedProjectRuntime = preparation.withLock {
        prepared?.let { return@withLock it }
        val root = File(context.filesDir, "node_project_runtime").apply { check(mkdirs() || isDirectory) { "无法创建 Node.js 运行目录：$path" } }
        val runner = nativeFile(context, "node_runner")
        val library = nativeFile(context, "node")
        nativeFile(context, "node_project_bridge")
        NativeProjectSignals.ensureAvailable()
        check(runner.setExecutable(true, true) || runner.canExecute()) { "Node.js 执行器没有执行权限：${runner.path}" }
        val bin = File(root, "bin").apply { check(mkdirs() || isDirectory) }
        val node = File(bin, "node")
        if (runCatching { node.canonicalPath }.getOrNull() != runner.canonicalPath) {
            node.delete()
            Os.symlink(runner.absolutePath, node.absolutePath)
        }
        val monitor = File(root, "project-monitor.cjs")
        writeIfChanged(monitor, context.assets.open("nodejs/project-monitor.cjs").use { it.readBytes() })
        writeIfChanged(File(root, "project-exec-compat.cjs"), context.assets.open("nodejs/project-exec-compat.cjs").use { it.readBytes() })
        val shellAdapter = File(root, "project-shell.cjs")
        writeIfChanged(shellAdapter, context.assets.open("nodejs/project-shell.cjs").use { it.readBytes() })
        val shell = File(bin, "npm-shell")
        writeIfChanged(shell, ("#!/system/bin/sh\nexec \"\$KOREPLAY_NODE_RUNNER\" ${shellQuote(shellAdapter.absolutePath)} \"\$@\"\n").toByteArray())
        check(shell.setExecutable(true, true) || shell.canExecute()) { "无法设置 npm shell 的执行权限" }
        val npmDigest = context.assets.open("nodejs/npm.tgz").use { stream ->
            val digest = MessageDigest.getInstance("SHA-256")
            val block = ByteArray(64 * 1024)
            while (true) {
                val size = stream.read(block)
                if (size < 0) break
                digest.update(block, 0, size)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
        val npm = File(root, "npm-$npmDigest")
        val cli = File(npm, "package/bin/npm-cli.js")
        if (!File(npm, ".complete").isFile || !cli.isFile) {
            val staging = File(root, "npm-extracting")
            if (staging.exists()) check(staging.deleteRecursively()) { "无法清理 npm 临时目录" }
            check(staging.mkdirs()) { "无法创建 npm 临时目录" }
            try {
                context.assets.open("nodejs/npm.tgz").use { source ->
                    GZIPInputStream(source).use { unpackTar(it, staging) }
                }
                check(File(staging, "package/bin/npm-cli.js").isFile) { "内置 npm 安装包缺少 npm-cli.js" }
                File(staging, ".complete").writeText(npmDigest)
                if (npm.exists()) check(npm.deleteRecursively()) { "无法清理不完整的 npm 目录" }
                check(staging.renameTo(npm)) { "无法保存内置 npm" }
            } catch (error: Throwable) {
                staging.deleteRecursively()
                throw error
            }
        }
        val npmWrapper = "#!/system/bin/sh\nexec \"\$KOREPLAY_NODE_RUNNER\" ${shellQuote(cli.absolutePath)} \"\$@\"\n"
        File(bin, "npm").also {
            writeIfChanged(it, npmWrapper.toByteArray())
            check(it.setExecutable(true, true) || it.canExecute()) { "无法设置内置 npm 的执行权限" }
        }
        val npxCli = File(cli.parentFile, "npx-cli.js")
        check(npxCli.isFile) { "内置 npm 安装包缺少 npx-cli.js" }
        File(bin, "npx").also {
            writeIfChanged(it, ("#!/system/bin/sh\nexec \"\$KOREPLAY_NODE_RUNNER\" ${shellQuote(npxCli.absolutePath)} \"\$@\"\n").toByteArray())
            check(it.setExecutable(true, true) || it.canExecute()) { "无法设置内置 npx 的执行权限" }
        }
        val version = JSONObject(File(npm, "package/package.json").readText()).getString("version")
        PreparedProjectRuntime(root, runner, library, bin, cli, version, monitor, shell, shellAdapter).also { prepared = it }
    }

    private fun nativeFile(context: Context, name: String): File {
        val file = File(context.applicationInfo.nativeLibraryDir, System.mapLibraryName(name))
        check(file.isFile) { "Node.js 运行时缺少 ${file.name}（当前 ABI：${android.os.Build.SUPPORTED_ABIS.joinToString()}）。" }
        return file
    }

    private fun writeIfChanged(file: File, bytes: ByteArray) {
        if (file.isFile && file.readBytes().contentEquals(bytes)) return
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeBytes(bytes)
        check(temp.renameTo(file)) { "无法写入运行时文件：${file.name}" }
    }

    internal fun shellQuote(value: String) = "'" + value.replace("'", "'\\''") + "'"

    /** Minimal tar reader: no host executable, symlink, or archive path traversal is accepted. */
    internal fun unpackTar(input: InputStream, root: File) {
        val header = ByteArray(512)
        var total = 0L
        var count = 0
        fun readFully(bytes: ByteArray, amount: Int = bytes.size) {
            var offset = 0
            while (offset < amount) {
                val read = input.read(bytes, offset, amount - offset)
                check(read > 0) { "内置 npm 压缩包已截断" }
                offset += read
            }
        }
        val canonicalRoot = root.canonicalFile
        while (true) {
            readFully(header)
            if (header.all { it == 0.toByte() }) return
            check(++count <= 100_000) { "npm 压缩包文件数量超限" }
            fun field(start: Int, size: Int): String = String(header, start, size, Charsets.UTF_8).substringBefore('\u0000').trim()
            val name = listOf(field(345, 155), field(0, 100)).filter { it.isNotEmpty() }.joinToString("/")
            val size = field(124, 12).ifEmpty { "0" }.toLongOrNull(8) ?: error("npm 压缩包长度字段无效")
            check(size >= 0 && size <= 128L * 1024 * 1024) { "npm 压缩包条目过大" }
            total += size
            check(total <= 256L * 1024 * 1024) { "npm 解压大小超限" }
            val type = header[156].toInt().toChar()
            val target = File(root, name).canonicalFile
            check(!name.startsWith('/') && '\\' !in name && (target.path == canonicalRoot.path || target.path.startsWith(canonicalRoot.path + File.separator))) { "npm 压缩包包含不安全路径：$name" }
            when (type) {
                '5' -> check(target.mkdirs() || target.isDirectory) { "无法创建 npm 目录：$name" }
                '0', '\u0000' -> {
                    check(target.parentFile!!.mkdirs() || target.parentFile!!.isDirectory)
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var remaining = size
                        while (remaining > 0) {
                            val take = minOf(remaining, buffer.size.toLong()).toInt()
                            readFully(buffer, take)
                            output.write(buffer, 0, take)
                            remaining -= take
                        }
                    }
                }
                else -> error("内置 npm 压缩包包含不支持的条目类型：$type ($name)")
            }
            if (type == '5' && size != 0L) error("npm 目录条目长度无效")
            val padding = ((512 - size % 512) % 512).toInt()
            if (padding > 0) readFully(ByteArray(padding))
        }
    }
}
