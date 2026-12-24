package com.github.tvbox.osc.mobile.extension

import com.github.tvbox.osc.mobile.ext.nodeprojects.PluginEntry as NodeProjectsEntry
import com.github.tvbox.osc.mobile.ext.webpages.PluginEntry as WebPagesEntry

/**
 * 全内置扩展登记：Node 项目管理器与网页 tab 直接实例化注册，不再反射加载插件包。
 * demo / zhuiju 已于 personal.16 彻底剔除。
 */
object MobileExtensions {
    private val failureMap = LinkedHashMap<String, String>()

    /** 加载失败的扩展：id → 原因 */
    val failures: Map<String, String> @Synchronized get() = LinkedHashMap(failureMap)

    val registry: ExtensionRegistry by lazy { load() }

    @Synchronized
    private fun load(): ExtensionRegistry {
        val result = ExtensionRegistry()
        // 一个扩展坏了只丢它自己的入口，不连累界面和其它扩展
        for ((id, extension) in listOf(
            "nodeprojects" to NodeProjectsEntry(),
            "webpages" to WebPagesEntry(),
        )) {
            val own = ExtensionRegistry()
            try {
                extension.register(own)
                result.addAll(own)
            } catch (error: Throwable) {
                if (error is VirtualMachineError && error !is InternalError) throw error
                android.util.Log.e("MobileExtensions", "Extension $id failed to load", error)
                failureMap[id] = "扩展加载失败"
            }
        }
        return result
    }
}
