package com.github.tvbox.osc.mobile.ui.local

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.util.LocalConfigSources
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.util.UUID
import java.util.zip.ZipInputStream
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Imports SAF documents as durable local packages consumed by the existing clan file server. */
class LocalConfigImporter(
    private val context: Context,
    private val limits: Limits = Limits(),
) {
    enum class Mode { LINK, COPY }

    data class Limits(
        val maxFiles: Int = 4096,
        val maxEntries: Int = 8192,
        val maxDepth: Int = 32,
        val maxFileBytes: Long = 64L * 1024 * 1024,
        val maxTotalBytes: Long = 256L * 1024 * 1024,
        val maxConfigBytes: Long = 8L * 1024 * 1024,
    )

    data class Config(
        val api: String,
        val name: String,
        val copied: Boolean,
        val packageRoot: File?,
        val relativePath: String,
        val linked: Boolean = false,
    )

    data class ImportedPackage(val root: File, val candidates: List<Config>)

    data class ScriptImport(val config: Config, val total: Int, val skipped: Int)

    class NeedDirectoryException(message: String) : IOException(message)

    /** Every selected source is registered so LINK reads and source failures bypass stale caches. */
    suspend fun importFile(uri: Uri, mode: Mode = Mode.COPY): Config = importIo { committed ->
        requireLocalUri(uri)
        val name = displayName(uri)
        requireName(name)
        managedPackage(committed, uri, tree = false, entryName = name, mode = mode) { staging, destination ->
            val copied = File(staging, name)
            copyFile(uri, copied, Budget())
            val references = localReferences(copied)
            if (references.isNotEmpty()) {
                throw NeedDirectoryException("配置引用了本地配套文件（${references.first().take(120)}），单选文件无法读取同目录依赖。请选择“配置文件夹”并包含 jar、py 等全部配套文件；绝对本地路径需先改成相对路径。")
            }
            config(File(destination, name), copied = true, root = destination, relative = name, linked = mode == Mode.LINK)
        }
    }

    /** Copies the selected tree before returning candidates; callers choose which configuration to use. */
    suspend fun importTree(uri: Uri, mode: Mode = Mode.COPY): ImportedPackage = importIo { committed ->
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || !DocumentsContract.isTreeUri(uri)) {
            throw IOException("请选择包含配置和配套文件的文件夹")
        }
        val rootId = DocumentsContract.getTreeDocumentId(uri)
        val document = DocumentsContract.buildDocumentUriUsingTree(uri, rootId)
        if (!isDirectory(document)) throw IOException("所选项目不是可读取的文件夹")
        managedPackage(committed, uri, tree = true, entryName = "", mode = mode) { staging, destination ->
            val candidates = mutableListOf<String>()
            val budget = Budget()
            copyDirectory(document, staging, staging, "", 0, budget, mutableSetOf(), candidates)
            if (candidates.isEmpty()) throw IOException("所选文件夹当前层没有可选配置，请选择配置入口所在的文件夹（Node.js 包入口为 index.js.md5）")
            ImportedPackage(destination, candidates.sorted().map { relative ->
                config(File(destination, relative), copied = true, root = destination, relative = relative, linked = mode == Mode.LINK)
            })
        }
    }


    /** 压缩包直读：解到应用私有目录，包内相对引用的 jar/py/js 随包一起可用，不用用户先解压。 */
    suspend fun importZip(uri: Uri): ImportedPackage = importIo { committed ->
        requireLocalUri(uri)
        val name = displayName(uri)
        if (!name.endsWith(".zip", true)) throw IOException("请选择 .zip 压缩包")
        managedPackage(committed, uri, tree = false, entryName = name, mode = Mode.COPY) { staging, destination ->
            // 包内中文文件名常见 GBK 编码且无 UTF-8 标记（样本 SS.zip 实测），
            // ZipInputStream 默认 UTF-8 严格解码会抛 MALFORMED。先 UTF-8，失败清掉半成品回退 GB18030/GBK 重读条目名。
            val charsets = listOf(Charsets.UTF_8, Charset.forName("GB18030"), Charset.forName("GBK"))
            var lastError: Exception? = null
            var extracted = false
            for ((index, charset) in charsets.withIndex()) {
                try {
                    extractZip(uri, staging, charset)
                    extracted = true
                    break
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    val malformed = error is CharacterCodingException ||
                        error is IllegalArgumentException ||
                        (error.message?.contains("MALFORMED", true) == true)
                    if (!malformed || index == charsets.lastIndex) {
                        if (malformed) throw IOException("压缩包内文件名编码无法识别（已试 UTF-8、GB18030、GBK），请在电脑上重新打包为 UTF-8 文件名后再导入", error)
                        throw error
                    }
                    lastError = error
                    staging.listFiles()?.forEach { deleteTree(it) }
                }
            }
            if (!extracted) throw IOException("压缩包解包失败：文件名编码无法识别", lastError)
            val candidates = findConfigCandidates(staging)
            if (candidates.isEmpty()) throw IOException("压缩包里没有找到配置 json/txt（需含 sites 站点列表）")
            ImportedPackage(destination, candidates.map { relative ->
                config(File(destination, relative), copied = true, root = destination, relative = relative)
            })
        }
    }

    private suspend fun extractZip(uri: Uri, staging: File, charset: Charset) {
        val budget = Budget()
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IOException("文件提供方无法打开所选压缩包")
        ZipInputStream(input.buffered(), charset).use { zip ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val entry = zip.nextEntry ?: break
                budget.entries++
                if (budget.entries > limits.maxEntries) throw IOException("压缩包条目超过 ${limits.maxEntries} 项上限")
                val decoded = decodeHashU(entry.name.replace('\\', '/'))
                val parts = decoded.split('/').filter { it.isNotEmpty() && it != "." }
                if (parts.any { it == ".." }) throw IOException("压缩包包含越界路径：${decoded.take(120)}")
                if (parts.isEmpty()) continue
                parts.forEach { requireName(it) }
                val target = File(staging, parts.joinToString("/"))
                if (!target.canonicalFile.toPath().startsWith(staging.canonicalFile.toPath())) {
                    throw IOException("压缩包包含越界路径：${decoded.take(120)}")
                }
                if (entry.isDirectory || decoded.endsWith("/")) {
                    makeDirectory(target)
                } else {
                    target.parentFile?.let { makeDirectory(it) }
                    if (target.exists()) throw IOException("压缩包包含重复文件：$decoded")
                    if (++budget.files > limits.maxFiles) throw IOException("压缩包文件数量超过 ${limits.maxFiles} 个上限")
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var bytes = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val count = zip.read(buffer)
                            if (count < 0) break
                            if (count == 0) continue
                            bytes += count
                            budget.bytes += count
                            if (bytes > limits.maxFileBytes) throw IOException("压缩包中的文件超过 ${limits.maxFileBytes / (1024 * 1024)} MB 上限：${target.name}")
                            if (budget.bytes > limits.maxTotalBytes) throw IOException("压缩包解压后超过 ${limits.maxTotalBytes / (1024 * 1024)} MB 上限")
                            output.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
    }

    /** 已保存的本地压缩包接口（clan/本地路径指向 .zip）切换时解包直读。 */
    suspend fun importZipFile(file: File): ImportedPackage {
        if (!file.isFile || !file.canRead()) throw IOException("压缩包文件不存在或无法读取：${file.name}")
        return importZip(Uri.fromFile(file))
    }

    /**
     * 扫描文件夹（直读原文件，像微光）：不复制源文件、不生成脚本副本。
     * 只写一份引用清单配置，站点 api 指向原文件 clan 路径，原文件改了跟着变。
     * 同一文件夹重复扫描覆盖同一份清单，不留附加物。
     */
    suspend fun importScriptTree(uri: Uri): ScriptImport = importIo {
        if (!LocalConfig.hasStoragePermission(context)) {
            throw IOException("直读原文件需要所有文件访问权限，请在系统设置里给羊壳开启后重试")
        }
        val directory = LocalConfig.fromTreeUri(context, uri)
            ?: throw IOException("读不到这个文件夹的真实路径，请从手机存储里选择文件夹")
        val scripts = mutableListOf<File>()
        var skipped = 0
        directory.walkTopDown().maxDepth(limits.maxDepth).forEach { file ->
            if (!file.isFile) return@forEach
            val ext = file.extension.lowercase(java.util.Locale.ROOT)
            when {
                ext in setOf("py", "js") && file.length() > 0 -> scripts += file
                ext in setOf("py", "js", "php") -> skipped++
            }
        }
        if (scripts.isEmpty()) throw IOException("没有找到可用的 .py/.js 文件源" + if (skipped > 0) "（跳过 $skipped 个空文件/php 文件）" else "")
        if (scripts.size > limits.maxFiles) throw IOException("文件夹里文件源超过 ${limits.maxFiles} 个上限")
        scripts.sortBy { it.absolutePath }
        buildDirectConfig(scripts, directory.name.ifBlank { "扫描文件夹" }, SCAN_GENERATED_CONFIG, "scan-" + md5(directory.canonicalPath), skipped)
    }

    /** 单文件导入（直读原文件）：只写引用清单，站点指向原文件路径，不复制。 */
    suspend fun importSingleScript(uri: Uri): ScriptImport = importIo {
        requireLocalUri(uri)
        val name = displayName(uri)
        requireName(name)
        val ext = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        if (ext == "php") throw IOException("羊壳没有 PHP 运行时，php 文件源暂时用不了，请选 py/js 文件")
        if (ext !in setOf("py", "js")) throw IOException("请选择单个 .py 或 .js 文件源")
        if (!LocalConfig.hasStoragePermission(context)) {
            throw IOException("直读原文件需要所有文件访问权限，请在系统设置里给羊壳开启后重试")
        }
        val path = LocalConfig.fromContentUri(context, uri)
            ?: throw IOException("读不到这个文件的真实路径，请从手机存储里选择文件")
        val file = File(path)
        if (!file.isFile || file.length() == 0L) throw IOException("所选文件不存在或是空的：$name")
        buildDirectConfig(listOf(file), file.nameWithoutExtension, SINGLE_GENERATED_CONFIG, "single-" + md5(file.canonicalPath), 0)
    }

    data class ExternalImport(val config: Config, val message: String)

    /**
     * 外部应用打开/分享进来的文件（微信、QQ 收到的源）：content URI 只是临时
     * 授权、没有可长期直读的原路径，py/js 落一份到原版目录
     * Koreplay/peekpro_sources（还没改名字，先不换目录）才能长期用。
     * 只落这一份必要副本，同名文件重复打开覆盖更新，不累积附加物；
     * 归类到单文件导入分类。json/txt 配置与 zip 压缩包走现有常规导入。
     */
    suspend fun importExternalFile(uri: Uri): ExternalImport {
        requireLocalUri(uri)
        val name = displayName(uri)
        requireName(name)
        val ext = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return when (ext) {
            "py", "js" -> importIo {
                val dir = File(Environment.getExternalStorageDirectory(), "Koreplay/peekpro_sources")
                try {
                    makeDirectory(dir)
                } catch (error: Exception) {
                    throw IOException("无法写入保存目录 Koreplay/peekpro_sources，请给羊壳开启所有文件访问权限后重试", error)
                }
                val target = File(dir, name)
                // 先写临时文件再改名覆盖，中途失败不毁掉已导入的同名源
                val staging = File(dir, ".$name.tmp")
                try {
                    copyFile(uri, staging, Budget())
                    if (staging.length() == 0L) throw IOException("打开的文件是空的：$name")
                    if (!staging.renameTo(target)) {
                        staging.copyTo(target, overwrite = true)
                        staging.delete()
                    }
                } catch (error: Exception) {
                    staging.delete()
                    throw error
                }
                val result = buildDirectConfig(
                    listOf(target), target.nameWithoutExtension,
                    SINGLE_GENERATED_CONFIG, "single-" + md5(target.canonicalPath), 0,
                )
                ExternalImport(result.config, "已单文件导入「${target.nameWithoutExtension}」并切换")
            }
            "php" -> throw IOException("羊壳没有 PHP 运行时，php 文件源暂时用不了")
            "json", "txt" -> ExternalImport(importFile(uri, Mode.COPY), "配置接口已导入并切换")
            "zip" -> {
                val pkg = importZip(uri)
                val cfg = validateSelection(pkg.candidates.first())
                ExternalImport(cfg.copy(name = name.substringBeforeLast('.')), "压缩包接口已导入并切换")
            }
            else -> throw IOException("不支持打开这种文件：$name（只支持 py/js 源、json/txt 配置、zip 压缩包）")
        }
    }

    /** 引用清单：sites 的 api 是原文件 clan 路径；清单本身按来源路径定名覆盖，不累积。 */
    private fun buildDirectConfig(
        scripts: List<File>, displayName: String, generatedName: String, identity: String, skipped: Int,
    ): ScriptImport {
        val sites = JSONArray()
        scripts.forEach { file ->
            if (LocalConfig.toApi(file) == null) throw IOException("源文件不在手机存储目录中，无法直读：${file.name}")
            // 直读原文件：PY 运行时认 file:// 原始路径直接 loadFromDisk（不下载副本）；
            // JS 走 file:// 编码路径经本机服务直读（不走 http 缓存）。相对 ./ 路径不解析，禁用。
            val api = if (file.extension.equals("py", true)) {
                "file://" + file.absolutePath
            } else {
                "file://" + Uri.encode(file.absolutePath, "/")
            }
            sites.put(JSONObject().apply {
                put("key", "local_" + md5(file.canonicalPath).take(12))
                put("name", file.nameWithoutExtension)
                put("type", 3)
                put("api", api)
                put("searchable", 1)
                put("quickSearch", 1)
                put("changeable", 1)
            })
        }
        val external = context.getExternalFilesDir(null) ?: throw IOException("应用存储不可用")
        val dir = File(File(external, "generated_configs"), identity)
        makeDirectory(dir)
        val target = File(dir, generatedName)
        target.writeText(JSONObject().put("sites", sites).toString(), Charsets.UTF_8)
        val cfg = config(target, copied = false, root = dir, relative = generatedName, linked = true)
        return ScriptImport(cfg.copy(name = displayName), scripts.size, skipped)
    }

    private fun findConfigCandidates(staging: File): List<String> {
        val found = mutableListOf<Pair<Int, String>>()
        staging.walkTopDown().forEach { file ->
            if (!file.isFile) return@forEach
            val ext = file.extension.lowercase(java.util.Locale.ROOT)
            if (ext !in setOf("json", "txt", "json5", "conf", "cfg")) return@forEach
            if (file.length() !in 1..limits.maxConfigBytes) return@forEach
            val relative = file.relativeTo(staging).path.replace(File.separatorChar, '/')
            val parsed = runCatching {
                JSONTokener(file.readText(Charsets.UTF_8).removePrefix("\uFEFF")).nextValue()
            }.getOrNull()
            val isConfig = (parsed is JSONObject && (parsed.has("sites") || parsed.has("spider") || parsed.has("lives"))) ||
                file.name.equals("index.js.md5", true)
            if (isConfig) found += relative.count { it == '/' } to relative
        }
        // 压缩包就是未解压的本地包：配置常在包内一层子文件夹（如 SS/wo.txt、pro/demo.json），
        // 相对引用按配置所在目录解析。候选排序：层级浅优先，常见配置名优先，避免选到数据 json。
        fun nameRank(relative: String): Int = when (relative.substringAfterLast('/').lowercase(java.util.Locale.ROOT)) {
            "wo.txt" -> 0
            "demo.json" -> 1
            "config.json", "config.txt" -> 2
            "index.js.md5" -> 3
            else -> 4
        }
        return found.sortedWith(compareBy({ it.first }, { nameRank(it.second) }, { it.second })).map { it.second }
    }

    private fun decodeHashU(name: String): String =
        HASH_U.replace(name) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** Validate only the chosen entry: other JSON/TXT files may be data or alternative configurations. */
    suspend fun validateSelection(selected: Config): Config = withContext(Dispatchers.IO) {
        val coroutine = currentCoroutineContext()
        coroutine.ensureActive()
        if (!selected.copied) return@withContext selected
        val root = selected.packageRoot ?: throw IOException("配置副本缺少所属文件夹，请重新导入")
        requireOwnedPackage(root)
        synchronized(LocalConfigSources.IO_LOCK) {
            coroutine.ensureActive()
            val file = File(root, selected.relativePath).canonicalFile
            if (!root.isDirectory || !file.isFile || file == root.canonicalFile ||
                !file.toPath().startsWith(root.canonicalFile.toPath()) ||
                config(file, copied = true, root = root, relative = selected.relativePath).api != selected.api
            ) throw IOException("配置副本已不存在或路径无效，请重新导入")
            validatePackageReferences(root, file, selected.relativePath)
            coroutine.ensureActive()
            val source = LocalConfigSources.find(context, selected.api)
            if (source != null && source.tree) {
                LocalConfigSources.register(context, root, source.uri, true, selected.relativePath, source.readThrough)
            }
        }
        selected
    }

    /** Only a complete UUID package owned by this importer can be removed after selection is cancelled. */
    suspend fun discard(root: File) = withContext(Dispatchers.IO) {
        requireOwnedPackage(root)
        synchronized(LocalConfigSources.IO_LOCK) {
            LocalConfigSources.unregister(context, root)
            deleteTree(root)
        }
    }

    /** Backup LINK packages from their current sources; COPY packages retain their saved snapshot. */
    suspend fun snapshotLinkedPackages(targetRoot: File): Set<String> {
        val created = mutableListOf<File>()
        try {
            return withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val active = managedRoot().canonicalFile
                if (targetRoot.canonicalFile.toPath().startsWith(active.toPath())) {
                    throw IOException("备份临时目录不能位于正在使用的配置目录内")
                }
                makeDirectory(targetRoot)
                val sources = LocalConfigSources.list(context).filter { source ->
                    source.readThrough && source.root.isDirectory && source.root.canonicalFile.parentFile == active
                }
                val ids = linkedSetOf<String>()
                for (source in sources) {
                    currentCoroutineContext().ensureActive()
                    requireOwnedPackage(source.root)
                    val destination = File(targetRoot, source.root.name)
                    if (destination.exists()) throw IOException("备份配置快照目录已存在：${source.root.name}")
                    created += destination
                    copySource(source, destination)
                    validateSourceEntry(source, destination)
                    ids += source.root.name
                }
                ids
            }
        } catch (error: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { created.forEach { runCatching { deleteTree(it) } } }
            when (error) {
                is CancellationException -> throw error
                is IOException -> throw error
                is Exception -> throw IOException("无法读取关联配置的原文件，请检查文件和授权后重试备份", error)
                else -> throw error
            }
        }
    }

    /** Refresh a saved package transactionally; no partial source read can replace the previous copy. */
    suspend fun refreshPackage(root: File) = withContext(Dispatchers.IO) {
        requireOwnedPackage(root)
        val source = LocalConfigSources.list(context).firstOrNull { it.root.canonicalFile == root.canonicalFile }
            ?: throw IOException("该配置没有保存来源，请重新选择原文件或文件夹")
        val stagingRoot = File(managedRoot().parentFile, ".local_config_imports")
        makeDirectory(stagingRoot)
        val token = UUID.randomUUID().toString()
        val staging = File(stagingRoot, "$token-refresh")
        val rollback = File(stagingRoot, "$token-previous")
        var installed = false
        try {
            copySource(source, staging)
            validateSourceEntry(source, staging)
            val coroutine = currentCoroutineContext()
            coroutine.ensureActive()
            synchronized(LocalConfigSources.IO_LOCK) {
                coroutine.ensureActive()
                val current = LocalConfigSources.list(context).firstOrNull { it.root.canonicalFile == root.canonicalFile }
                if (current == null || current.uri != source.uri || current.tree != source.tree ||
                    current.entryName != source.entryName || current.readThrough != source.readThrough || !root.isDirectory
                ) throw IOException("配置来源已变更，请重新刷新")
                if (!root.renameTo(rollback)) throw IOException("无法保留现有配置副本，刷新未生效")
                try {
                    if (!staging.renameTo(root)) throw IOException("无法保存新配置副本")
                    installed = true
                } catch (error: Throwable) {
                    if (!rollback.renameTo(root)) throw IOException("新配置未保存，旧副本保留在 ${rollback.absolutePath}", error)
                    throw error
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: IOException) {
            throw error
        } catch (error: Exception) {
            throw IOException("无法读取原配置，已保留现有副本，请检查文件和授权", error)
        } finally {
            runCatching { deleteTree(staging) }
            if (installed) runCatching { deleteTree(rollback) }
        }
    }

    private suspend fun copySource(source: LocalConfigSources.Source, destination: File) {
        makeDirectory(destination)
        if (source.tree) {
            val document = DocumentsContract.buildDocumentUriUsingTree(source.uri, DocumentsContract.getTreeDocumentId(source.uri))
            if (!isDirectory(document)) throw IOException("原配置文件夹已不存在或无权读取，请重新授权")
            copyDirectory(document, destination, destination, "", 0, Budget(), mutableSetOf(), mutableListOf())
        } else {
            requireName(source.entryName)
            copyFile(source.uri, File(destination, source.entryName), Budget())
        }
    }

    /** An incomplete or newly invalid entry must never replace a working copy or become a backup. */
    private fun validateSourceEntry(source: LocalConfigSources.Source, directory: File) {
        if (source.entryName.isBlank()) throw IOException("配置文件夹尚未选择入口，请先选择要使用的配置")
        val root = directory.canonicalFile
        val entry = File(root, source.entryName).canonicalFile
        if (entry == root || !entry.toPath().startsWith(root.toPath()) || !entry.isFile) {
            throw IOException("原配置入口已不存在或路径无效：${source.entryName}，已保留现有副本")
        }
        if (source.tree) {
            validatePackageReferences(root, entry, source.entryName)
        } else {
            val references = localReferences(entry)
            if (references.isNotEmpty()) {
                throw NeedDirectoryException("原配置新增了本地配套文件引用（${references.first().take(120)}），请重新选择包含全部依赖的“配置文件夹”；已保留现有副本。")
            }
        }
    }

    private fun requireOwnedPackage(root: File) {
        val owned = managedRoot()
        if (root.name != runCatching { UUID.fromString(root.name).toString() }.getOrNull() ||
            root.absoluteFile.parentFile?.canonicalFile != owned.canonicalFile ||
            root.canonicalFile.parentFile != owned.canonicalFile || Files.isSymbolicLink(root.toPath())
        ) throw IOException("不能删除导入目录之外的文件")
    }

    private suspend fun <T> importIo(action: suspend ((File) -> Unit) -> T): T {
        var newlyCommitted: File? = null
        try {
            // The outer catch also handles prompt cancellation when returning from the IO dispatcher.
            return withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                action { newlyCommitted = it }
            }
        } catch (error: Throwable) {
            newlyCommitted?.let { root ->
                withContext(NonCancellable + Dispatchers.IO) {
                    synchronized(LocalConfigSources.IO_LOCK) {
                        runCatching { LocalConfigSources.unregister(context, root) }
                        runCatching { deleteTree(root) }
                    }
                }
            }
            when (error) {
                is CancellationException -> throw error
                is IOException -> throw error
                is SecurityException -> throw IOException("没有读取所选文件的权限，请重新选择", error)
                is Exception -> throw IOException(
                    if (error.message?.contains("MALFORMED", true) == true)
                        "本地配置导入失败：文件或压缩包内文件名编码无法识别，请确认文件完整后重试"
                    else "本地配置导入失败：${error.message ?: "文件提供方不可用"}", error)
                else -> throw error
            }
        }
    }

    private suspend fun <T> managedPackage(committed: (File) -> Unit, uri: Uri, tree: Boolean, entryName: String,
        mode: Mode, build: suspend (File, File) -> T): T {
        val root = managedRoot()
        val stagingRoot = File(root.parentFile, ".local_config_imports")
        makeDirectory(root)
        makeDirectory(stagingRoot)
        val id = UUID.randomUUID().toString()
        val staging = File(stagingRoot, id)
        val destination = File(root, id)
        if (staging.exists() || destination.exists()) throw IOException("导入目录已存在，请重试")
        makeDirectory(staging)
        try {
            val result = build(staging, destination)
            val coroutine = currentCoroutineContext()
            coroutine.ensureActive()
            synchronized(LocalConfigSources.IO_LOCK) {
                coroutine.ensureActive()
                if (!staging.renameTo(destination)) throw IOException("无法保存配置副本，请检查存储空间")
                committed(destination)
                LocalConfigSources.register(context, destination, uri, tree, entryName, mode == Mode.LINK)
            }
            return result
        } finally {
            // Staging is outside local_configs so backups can never capture an incomplete package.
            runCatching { deleteTree(staging) }
        }
    }

    private fun managedRoot(): File {
        val external = context.getExternalFilesDir(null) ?: throw IOException("应用存储不可用，暂时无法导入本地配置")
        val primary = Environment.getExternalStorageDirectory().canonicalFile
        if (!external.canonicalFile.toPath().startsWith(primary.toPath())) {
            throw IOException("应用存储不在主存储卷，无法通过本地配置服务读取")
        }
        return File(external, "local_configs")
    }

    private fun config(file: File, copied: Boolean, root: File?, relative: String, linked: Boolean = false): Config {
        val storage = Environment.getExternalStorageDirectory().canonicalFile
        val canonical = file.canonicalFile
        if (canonical == storage || !canonical.toPath().startsWith(storage.toPath())) throw IOException("本地配置路径不在主存储卷内")
        val path = storage.toPath().relativize(canonical.toPath()).toString().replace(File.separatorChar, '/')
        return Config("clan://localhost/" + Uri.encode(path, "/"), file.nameWithoutExtension, copied, root, relative, linked)
    }

    private fun requireLocalUri(uri: Uri) {
        if (uri.scheme !in setOf(ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_FILE) ||
            (uri.scheme == ContentResolver.SCHEME_CONTENT && uri.authority.isNullOrBlank()) ||
            (uri.scheme == ContentResolver.SCHEME_FILE && uri.path.isNullOrBlank())
        ) throw IOException("请选择本地配置文件")
    }

    private fun displayName(uri: Uri): String {
        if (uri.scheme == ContentResolver.SCHEME_FILE) return File(requireNotNull(uri.path)).name
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst() && !cursor.isNull(column)) return cursor.getString(column)
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // Opaque document IDs are not filenames. A safe name is sufficient for a standalone copy.
        }
        val segment = uri.lastPathSegment?.substringAfterLast('/')?.let { Uri.decode(it) }
        if (!segment.isNullOrBlank() && segment.contains('.')) return segment
        return "config.json"
    }

    private fun isDirectory(uri: Uri): Boolean = context.contentResolver.query(uri,
        arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
        val column = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
        column >= 0 && cursor.moveToFirst() && cursor.getString(column) == DocumentsContract.Document.MIME_TYPE_DIR
    } ?: false

    private data class Child(val uri: Uri, val name: String, val directory: Boolean)

    private fun children(uri: Uri, budget: Budget): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(uri, DocumentsContract.getDocumentId(uri))
        val cursor = context.contentResolver.query(childrenUri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)
            ?: throw IOException("文件提供方无法读取所选文件夹")
        return cursor.use {
            val idColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeColumn = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val names = hashSetOf<String>()
            val result = mutableListOf<Child>()
            while (it.moveToNext()) {
                budget.entries++
                if (budget.entries > limits.maxEntries) throw IOException("配置包文件和目录数量超过 ${limits.maxEntries} 项上限")
                val id = it.getString(idColumn) ?: throw IOException("文件提供方返回了空文档 ID")
                val name = it.getString(nameColumn) ?: throw IOException("文件提供方返回了空文件名")
                requireName(name)
                // Case-insensitive duplicates cannot be represented reliably on shared storage.
                if (!names.add(name.lowercase(java.util.Locale.ROOT))) throw IOException("配置包包含重复文件名：$name")
                result += Child(DocumentsContract.buildDocumentUriUsingTree(uri, id), name,
                    it.getString(mimeColumn) == DocumentsContract.Document.MIME_TYPE_DIR)
            }
            result
        }
    }

    private suspend fun copyDirectory(uri: Uri, output: File, staging: File, relative: String, depth: Int,
        budget: Budget, ancestors: MutableSet<String>, candidates: MutableList<String>) {
        currentCoroutineContext().ensureActive()
        if (depth > limits.maxDepth) throw IOException("配置包目录嵌套超过 ${limits.maxDepth} 层上限")
        val id = DocumentsContract.getDocumentId(uri)
        if (!ancestors.add(id)) throw IOException("文件提供方返回了循环目录")
        try {
            makeDirectory(output)
            for (child in children(uri, budget)) {
                currentCoroutineContext().ensureActive()
                val childRelative = if (relative.isEmpty()) child.name else "$relative/${child.name}"
                val target = File(output, child.name)
                if (!target.canonicalFile.toPath().startsWith(staging.canonicalFile.toPath()) || target.exists()) {
                    throw IOException("配置包包含越界或重复路径：$childRelative")
                }
                if (child.directory) copyDirectory(child.uri, target, staging, childRelative, depth + 1, budget, ancestors, candidates)
                else {
                    copyFile(child.uri, target, budget)
                    // Empty/large .txt files can be package resources without being selectable configs.
                    if (depth == 0 && LocalConfig.isConfigEntry(target.name) &&
                        target.length() in 1..limits.maxConfigBytes) candidates += childRelative
                }
            }
        } finally {
            ancestors.remove(id)
        }
    }

    private class Budget(var files: Int = 0, var entries: Int = 0, var bytes: Long = 0)

    private suspend fun copyFile(uri: Uri, target: File, budget: Budget) {
        currentCoroutineContext().ensureActive()
        if (++budget.files > limits.maxFiles) throw IOException("配置包文件数量超过 ${limits.maxFiles} 个上限")
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("文件提供方无法打开所选文件")
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var bytes = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    bytes += count
                    budget.bytes += count
                    if (bytes > limits.maxFileBytes) throw IOException("配置包中的文件超过 ${limits.maxFileBytes / (1024 * 1024)} MB 上限：${target.name}")
                    if (budget.bytes > limits.maxTotalBytes) throw IOException("配置包大小超过 ${limits.maxTotalBytes / (1024 * 1024)} MB 上限")
                    output.write(buffer, 0, count)
                }
            }
        }
    }

    private fun localReferences(file: File): List<String> {
        if (LocalConfig.isNodePackageFile(file.name)) {
            throw NeedDirectoryException("这是 Node.js 接口包，请选择包含 index.js.md5、index.js 和配套文件的完整文件夹。")
        }
        if (file.length() == 0L) throw IOException("所选配置文件为空：${file.name}")
        if (file.length() > limits.maxConfigBytes) throw IOException("配置文本超过 ${limits.maxConfigBytes / (1024 * 1024)} MB 上限：${file.name}")
        val content = file.readText(Charsets.UTF_8).removePrefix("\uFEFF")
        val references = linkedSetOf<String>()
        fun addReference(value: String) {
            val trimmed = value.trim()
            if (isLocalReference(trimmed)) references += trimmed
        }
        fun collect(value: Any?, readStrings: Boolean = false, depth: Int = 0) {
            if (depth > 64) throw IOException("配置字段嵌套过深：${file.name}")
            when (value) {
                is String -> if (readStrings) {
                    addReference(value)
                    // ext may contain a serialized object; its resource fields still need a whole package.
                    val nested = value.trim()
                    if (nested.startsWith('{') || nested.startsWith('[')) {
                        val parsed = runCatching { JSONTokener(nested).nextValue() }.getOrNull()
                        if (parsed is JSONObject || parsed is JSONArray) collect(parsed, true, depth + 1)
                    }
                }
                is JSONArray -> for (index in 0 until value.length()) collect(value.opt(index), readStrings, depth + 1)
                is JSONObject -> value.keys().forEach { key ->
                    val normalized = key.lowercase(java.util.Locale.ROOT)
                    if (normalized !in DESCRIPTIVE_FIELDS) {
                        collect(value.opt(key), normalized in RESOURCE_FIELDS || readStrings, depth + 1)
                    }
                }
            }
        }
        val parsed = runCatching { JSONTokener(content).nextValue() }.getOrNull()
        if (parsed is JSONObject || parsed is JSONArray) {
            // Names, explanations, matching rules and other free text are not resource paths.
            collect(parsed)
        } else {
            // Playlist bodies and name,url live lists contain URLs on their own lines. Avoid scanning prose.
            content.lineSequence().forEach { line ->
                val text = line.trim()
                if (!text.startsWith('#')) {
                    addReference(text.trim('"', '\''))
                    if (',' in text) addReference(text.substringAfter(',').trim())
                    if ('=' in text && text.substringBefore('=').trim().lowercase(java.util.Locale.ROOT) in RESOURCE_FIELDS) {
                        addReference(text.substringAfter('=').trim().trim('"', '\''))
                    }
                } else {
                    PLAYLIST_RESOURCE.findAll(text).forEach { addReference(it.groupValues[1]) }
                }
            }
            // Keep explicit loader fields in commented or nonstandard JSON detectable without treating
            // every quoted value (such as a description of /storage/) as a dependency.
            RESOURCE_FIELD_TEXT.findAll(content.replace("\\/", "/")).forEach { addReference(it.groupValues[1]) }
        }
        return references.toList()
    }

    private fun validatePackageReferences(root: File, file: File, relative: String) {
        if (LocalConfig.isNodeEntry(file.name)) {
            NodeJsApiStore.validateLocalPackage(file)
            return
        }
        for (reference in localReferences(file)) {
            if (!reference.startsWith("./") && !reference.startsWith("../")) {
                throw IOException("$relative 使用绝对本地路径（${reference.take(120)}），无法保证依赖位于授权文件夹内。请将配置改为 ./ 或 ../ 相对路径后重新导入，或在已有存储权限下原地打开。")
            }
            val path = Uri.decode(reference.substringBefore('?').substringBefore('#').substringBefore(';'))
            val target = File(file.parentFile, path).canonicalFile
            if (!target.toPath().startsWith(root.canonicalFile.toPath())) {
                throw IOException("$relative 引用了所选文件夹之外的文件（${reference.take(120)}），请选择同时包含配置和依赖的上级文件夹")
            }
        }
    }

    private fun isLocalReference(value: String): Boolean = value.startsWith("./") || value.startsWith("../") ||
        value.startsWith("file:", true) || value.startsWith("clan://localhost", true) ||
        value.startsWith("/storage/", true) || value.startsWith("/sdcard/", true) ||
        value.startsWith("/mnt/", true) || value.startsWith("/data/", true) ||
        value.startsWith("content://", true)

    private fun requireName(name: String) {
        if (name.isBlank() || name == "." || name == ".." || name.toByteArray(Charsets.UTF_8).size > 240 ||
            name.any { it == '/' || it == '\\' || it == ':' || it.isISOControl() }
        ) throw IOException("文件提供方返回了无效文件名：${name.take(80)}")
    }

    private fun makeDirectory(directory: File) {
        if (Files.isSymbolicLink(directory.toPath()) || (!directory.isDirectory && !directory.mkdirs())) {
            throw IOException("无法创建配置导入目录")
        }
    }

    private fun deleteTree(file: File) {
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return
        if (!Files.isSymbolicLink(file.toPath()) && file.isDirectory) {
            val children = file.listFiles() ?: throw IOException("无法清理配置导入目录")
            children.forEach(::deleteTree)
        }
        Files.delete(file.toPath())
    }

    private companion object {
        const val GENERATED_CONFIG = "koreplay-generated.json"
        const val SCAN_GENERATED_CONFIG = "koreplay-scan-generated.json"
        const val SINGLE_GENERATED_CONFIG = "koreplay-single-generated.json"
        val HASH_U = Regex("#U([0-9a-fA-F]{4})")
        val RESOURCE_FIELDS = setOf("spider", "api", "jar", "ext", "url", "urls", "playurl", "epg", "logo",
            "wallpaper", "danmaku", "script", "file", "path", "uri", "src", "source", "catchup-source")
        val DESCRIPTIVE_FIELDS = setOf("name", "key", "description", "desc", "note", "notes", "remark", "remarks",
            "comment", "comments", "header", "headers", "ua", "user-agent", "referer", "cookie", "regex", "rule", "filter")
        val RESOURCE_FIELD_TEXT = Regex("[\\\"'](?:" + RESOURCE_FIELDS.joinToString("|") +
            ")[\\\"']\\s*:\\s*[\\\"']([^\\\"'\\r\\n]*)", RegexOption.IGNORE_CASE)
        val PLAYLIST_RESOURCE = Regex("(?:URI|tvg-logo|url-tvg|x-tvg-url|catchup-source)\\s*=\\s*[\\\"']([^\\\"']*)", RegexOption.IGNORE_CASE)
    }
}
