package com.github.tvbox.osc.mobile.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.github.tvbox.osc.mobile.bootstrap.StartupFailure
import com.github.tvbox.osc.mobile.BuildConfig
import org.json.JSONObject
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/** Authenticates the running issuer and the exact capability files sealed by the release build. */
object ReleaseIntegrity {
    private lateinit var context: Context
    private var manifest: JSONObject? = null
    private val verified = ConcurrentHashMap.newKeySet<String>()
    @Volatile internal var startupFailure: StartupFailure? = null
        private set
    val failure: String? get() = startupFailure?.message

    @Synchronized
    fun initialize(application: Context): Boolean {
        context = application.applicationContext
        return try {
            if (!BuildConfig.DEBUG) {
                require(context.packageName == BuildConfig.APPLICATION_ID) { "应用身份不匹配" }
                require(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) { "发行包状态不匹配" }
                require(NativeIdentity.verify(context)) { "发行签名校验失败" }
                val certificate = currentCertificate(context)
                require(hex(MessageDigest.getInstance("SHA-256").digest(certificate.encoded)) == BuildConfig.RELEASE_CERTIFICATE_SHA256) { "发行证书不匹配" }
                ZipFile(context.applicationInfo.sourceDir).use { zip ->
                    val payload = zip.getInputStream(zip.getEntry(MANIFEST) ?: error("缺少能力包清单")).use { it.readBytes() }
                    require(payload.size <= 4 * 1024 * 1024) { "能力包清单过大" }
                    val signature = zip.getInputStream(zip.getEntry(SIGNATURE) ?: error("缺少能力包签名")).use { it.readBytes() }
                    val verifier = Signature.getInstance(if (certificate.publicKey.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
                    verifier.initVerify(certificate)
                    verifier.update(payload)
                    require(verifier.verify(signature)) { "能力包签名无效" }
                    val parsed = JSONObject(String(payload, Charsets.UTF_8))
                    require(parsed.getInt("schema") == 1 && parsed.getString("applicationId") == BuildConfig.APPLICATION_ID &&
                        parsed.getLong("versionCode") == BuildConfig.VERSION_CODE.toLong() &&
                        parsed.getString("signerSha256") == BuildConfig.RELEASE_CERTIFICATE_SHA256) { "能力包版本不匹配" }
                    val listed = HashSet<String>()
                    val files = parsed.getJSONArray("files")
                    for (index in 0 until files.length()) require(listed.add(files.getJSONObject(index).getString("path"))) { "能力包清单重复" }
                    val actual = HashSet<String>()
                    zip.entries().asSequence().filterNot { it.isDirectory || isSignature(it.name) || it.name == MANIFEST || it.name == SIGNATURE }.forEach {
                        require(actual.add(it.name)) { "安装包条目重复" }
                    }
                    require(actual == listed) { "安装包文件已改变" }
                    manifest = parsed
                }
                requireCapability("host")
            }
            true
        } catch (error: Exception) {
            recordFailure("校验本体完整性", "软件完整性校验失败，请安装官方原版。", error)
            false
        } catch (error: LinkageError) {
            recordFailure("加载本体原生组件", "软件组件无法加载，请重新安装适合此设备的官方版本。", error)
            false
        }
    }

    @JvmStatic
    fun requireCapability(capability: String) {
        if (BuildConfig.DEBUG) return
        check(failure == null) { failure ?: "发行身份无效" }
        check(NativeIdentity.verify(context)) { "发行签名校验失败" }
        if (verified.contains(capability)) return
        synchronized(verified) {
            if (verified.contains(capability)) return
            if (capability == "host") {
                val descriptor = manifest ?: error("发行清单尚未验证")
                ZipFile(context.applicationInfo.sourceDir).use { zip ->
                    val files = descriptor.getJSONArray("files")
                    for (index in 0 until files.length()) {
                        val file = files.getJSONObject(index)
                        if (file.getString("capability") != capability) continue
                        val entry = zip.getEntry(file.getString("path")) ?: error("本体文件缺失")
                        check(entry.size == file.getLong("size")) { "本体文件大小不匹配" }
                        val digest = MessageDigest.getInstance("SHA-256")
                        zip.getInputStream(entry).use { stream ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                val count = stream.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                            }
                        }
                        check(hex(digest.digest()) == file.getString("sha256")) { "本体文件完整性校验失败" }
                    }
                }
            }
            verified.add(capability)
        }
    }

    fun uiEntry(): String {
        requireCapability("ui")
        return if (BuildConfig.DEBUG) "com.github.tvbox.osc.mobile.plugins.BuiltinMobileUiPlugin"
        else NativeIdentity.uiEntry(context) ?: manifest!!.getString("uiEntry")
    }

    fun releaseVersion(): String = if (BuildConfig.DEBUG) BuildConfig.VERSION_NAME
        else manifest?.optString("releaseVersion")?.takeIf { it.isNotBlank() } ?: "unknown"

    fun rejectUi(error: Throwable) = recordFailure("加载界面插件", "界面组件加载失败", error)

    internal fun recordFailure(stage: String, message: String, error: Throwable) {
        android.util.Log.e("ReleaseIntegrity", stage, error)
        startupFailure = StartupFailure(stage, message, error)
    }

    internal fun currentCertificate(context: Context): X509Certificate {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners
        } else manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!!
        require(signatures.size == 1) { "不支持的发行签名数量" }
        return CertificateFactory.getInstance("X.509").generateCertificate(signatures[0].toByteArray().inputStream()) as X509Certificate
    }

    internal fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    private fun isSignature(path: String) = path == "META-INF/MANIFEST.MF" ||
        (path.startsWith("META-INF/") && Regex(".*\\.(SF|RSA|DSA|EC)", RegexOption.IGNORE_CASE).matches(path))
    private const val MANIFEST = "assets/koreplay/protection.json"
    private const val SIGNATURE = "assets/koreplay/protection.sig"
}
