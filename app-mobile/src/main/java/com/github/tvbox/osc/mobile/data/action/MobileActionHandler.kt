package com.github.tvbox.osc.mobile.data.action

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl

data class ActionDialogState(
    val id: Long,
    val type: String,
    val config: JsonObject,
)

/**
 * 首页/动作卡片的 TVBox action 协议：
 * action 是 JSON 时弹交互框，是普通字符串时调爬虫的 action；
 * 返回 JSON 里的 toast/actionId 再决定刷新、跳详情、跳搜索或继续弹下一层。
 */
object MobileActionHandler {

    private data class ActionContext(
        val sourceKey: String,
        val sourceBean: SourceBean,
        val onRefresh: () -> Unit,
        val onOpenWebview: (String, String?) -> Unit,
        val onNavigateDetail: (String, String?) -> Unit,
        val onNavigateSearch: (String, String?) -> Unit,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _dialog = kotlinx.coroutines.flow.MutableStateFlow<ActionDialogState?>(null)
    val dialog: kotlinx.coroutines.flow.StateFlow<ActionDialogState?> = _dialog

    private var context: ActionContext? = null
    private val pollJobs = HashMap<Long, Job>()
    private var nextId = 0L

    private val actionApis = setOf("csp_Introduce", "csp_Config", "csp_Push")

    internal fun isActionApi(api: String?) = api in actionApis

    fun isActionItem(item: VodItem, source: SourceBean?): Boolean =
        !item.action.isNullOrBlank() || item.tag == "action" || isActionApi(source?.api)

    fun handle(
        item: VodItem,
        source: SourceBean,
        onRefresh: () -> Unit,
        onOpenWebview: (String, String?) -> Unit,
        onNavigateDetail: (String, String?) -> Unit,
        onNavigateSearch: (String, String?) -> Unit,
    ) {
        context = ActionContext(
            sourceKey = source.key,
            sourceBean = source,
            onRefresh = onRefresh,
            onOpenWebview = onOpenWebview,
            onNavigateDetail = onNavigateDetail,
            onNavigateSearch = onNavigateSearch,
        )
        val action = item.action?.takeIf { it.isNotBlank() } ?: item.id
        if (action.isBlank()) return
        val config = parseObject(action)
        if (config != null) {
            present(config)
            return
        }
        scope.launch {
            try {
                val result = callAction(action, null)
                if (isEmptyResult(result) && isActionSource() && item.id.isNotBlank()) {
                    callDetailContent(item.id)
                    return@launch
                }
                handleResult(result)
            } catch (error: Throwable) {
                toast("调用失败: ${error.message.orEmpty()}")
            }
        }
    }

    fun dismiss(id: Long) {
        pollJobs.remove(id)?.cancel()
        if (_dialog.value?.id == id) _dialog.value = null
    }

    fun cancel(id: Long) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        dismiss(id)
        val action = config.str("cancelAction")
        if (action.isBlank()) return
        scope.launch { runCatching { callAction(action, config.str("cancelValue")) } }
    }

    fun confirmInput(id: Long, inputId: String, text: String) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        val action = config.str("actionId")
        val keep = config.bool("keep")
        if (!keep) dismiss(id)
        if (action.isBlank()) return
        val value = JsonObject().apply { addProperty(inputId.ifBlank { "value" }, text) }
        submit(action, value.toString())
    }

    fun confirmMultiInput(id: Long, values: Map<String, String>) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        val action = config.str("actionId")
        dismiss(id)
        if (action.isBlank()) return
        val value = JsonObject().apply { values.forEach { (key, text) -> addProperty(key, text) } }
        submit(action, value.toString())
    }

    fun confirmMenu(id: Long, optionIndex: Int) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        val options = parseMenuOptions(config.getAsJsonArray("option"))
        val option = options.getOrNull(optionIndex) ?: return
        dismiss(id)
        if (option.action.isBlank()) return
        submit(option.action, null)
    }

    fun confirmSelect(id: Long, selectedActions: List<String>) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        val action = config.str("actionId")
        dismiss(id)
        if (action.isBlank()) return
        val array = JsonArray().apply { selectedActions.forEach { add(it) } }
        val value = JsonObject().apply { add("selected", array) }
        submit(action, value.toString())
    }

    fun confirmMsgBox(id: Long) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        val action = config.str("actionId")
        dismiss(id)
        if (action.isBlank()) return
        submit(action, null)
    }

    /** 扫码/登录类动作：打开就带 initAction，结果回来后替换当前弹窗。 */
    fun startPolling(id: Long) {
        val config = _dialog.value?.takeIf { it.id == id }?.config ?: return
        val action = config.str("initAction")
        if (action.isBlank()) return
        pollJobs.remove(id)?.cancel()
        pollJobs[id] = scope.launch {
            try {
                val result = callAction(action, config.str("initValue"))
                if (_dialog.value?.id == id) {
                    dismiss(id)
                    handleResult(result)
                }
            } catch (error: Throwable) {
                toast("轮询失败: ${error.message.orEmpty()}")
            }
        }
    }

    fun copy(text: String) {
        if (text.isEmpty()) return
        val manager = App.getInstance().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        manager.setPrimaryClip(ClipData.newPlainText("", text))
        toast("已复制")
    }

    fun showToast(text: String) = toast(text)

    private fun submit(action: String, value: String?) {
        scope.launch {
            val result = runCatching { callAction(action, value) }
            result.getOrNull()?.let { handleResult(it) }
            result.exceptionOrNull()?.let { toast("调用失败: ${it.message.orEmpty()}") }
        }
    }

    private fun present(config: JsonObject) {
        val type = config.str("type").ifEmpty { "input" }
        if (type == "browser") {
            val url = config.str("url")
            if (url.isBlank()) {
                toast("URL 为空")
                return
            }
            context?.onOpenWebview(url, config.str("title").takeIf { it.isNotEmpty() })
            return
        }
        val id = ++nextId
        pollJobs.remove(_dialog.value?.id)?.cancel()
        _dialog.value = ActionDialogState(id, type, config)
    }

    private suspend fun handleResult(result: String) {
        if (result.isBlank()) return
        val json = parseObject(result)
        if (json == null) {
            toast(result)
            return
        }
        val toastText = json.str("toast")
        if (toastText.isNotEmpty()) toast(toastText)

        val actionData = json.get("action")
        val actionMap = when {
            actionData != null && actionData.isJsonObject -> actionData.asJsonObject
            actionData != null && actionData.isJsonPrimitive -> parseObject(actionData.asString)
            json.has("type") || json.has("actionId") -> json
            else -> null
        } ?: return

        when (val actionId = actionMap.str("actionId")) {
            "__keep__" -> {
                val message = actionMap.str("msg")
                if (message.isNotEmpty()) {
                    present(JsonObject().apply {
                        addProperty("type", "input")
                        addProperty("title", "消息")
                        addProperty("msg", message)
                        addProperty("button", 1)
                    })
                }
            }
            "__detail__" -> {
                val ids = actionMap.str("ids")
                if (ids.isNotEmpty()) context?.onNavigateDetail(ids, actionMap.str("skey"))
            }
            "__self_search__" -> {
                val keyword = actionMap.str("tid")
                if (keyword.isNotEmpty()) context?.onNavigateSearch(keyword, actionMap.str("skey"))
            }
            "__refresh__" -> context?.onRefresh?.invoke()
            "__copy__" -> copy(actionMap.str("text"))
            else -> if (actionMap.has("type")) present(actionMap)
        }
    }

    private suspend fun callAction(action: String, value: String?): String = withContext(Dispatchers.IO) {
        val source = ApiConfig.get().getSource(context?.sourceKey.orEmpty()) ?: context?.sourceBean
            ?: return@withContext ""
        when {
            ApiConfig.isNodeJsSource(source) -> {
                val result = NodeJsSpiderService.callSpider(
                    key = source.key,
                    type = source.type,
                    method = "action",
                    args = mapOf("action" to action, "value" to value.orEmpty()),
                    api = source.api,
                )
                val body = result.get("result")
                when {
                    body == null -> result.toString()
                    body.isJsonPrimitive -> body.asString
                    else -> body.toString()
                }
            }
            source.type == 3 -> ApiConfig.get().getCSP(source)?.action(action).orEmpty()
            else -> httpAction(source, action, value)
        }
    }

    private fun httpAction(source: SourceBean, action: String, value: String?): String {
        val url = HttpUrl.parse(source.api)?.newBuilder()
            ?.addQueryParameter("ac", "action")
            ?.addQueryParameter("action", action)
            ?.apply {
                if (!value.isNullOrEmpty()) addQueryParameter("value", value)
                val ext = source.ext
                if (!ext.isNullOrEmpty()) addQueryParameter("extend", ext)
            }
            ?.build() ?: return ""
        return com.github.catvod.net.OkHttp.string(url.toString())
    }

    private suspend fun callDetailContent(vodId: String) = withContext(Dispatchers.IO) {
        val source = ApiConfig.get().getSource(context?.sourceKey.orEmpty()) ?: context?.sourceBean ?: return@withContext
        runCatching {
            if (ApiConfig.isNodeJsSource(source)) {
                NodeJsSpiderService.callSpider(source.key, source.type, "detail", mapOf("id" to vodId), source.api)
            } else {
                ApiConfig.get().getCSP(source)?.detailContent(listOf(vodId))
            }
        }
    }

    private fun isActionSource(): Boolean =
        (ApiConfig.get().getSource(context?.sourceKey.orEmpty()) ?: context?.sourceBean)?.api in actionApis

    private fun isEmptyResult(result: String): Boolean {
        if (result.isBlank()) return true
        return parseObject(result)?.entrySet()?.isEmpty() == true
    }

    private fun parseObject(text: String): JsonObject? = runCatching {
        JsonParser.parseString(text).takeIf { it.isJsonObject }?.asJsonObject
    }.getOrNull()

    private fun toast(text: String) {
        if (text.isBlank()) return
        Toast.makeText(App.getInstance(), text, Toast.LENGTH_SHORT).show()
    }

    private fun JsonObject.str(key: String): String =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

    private fun JsonObject.bool(key: String): Boolean =
        runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false }.getOrDefault(false)

    data class MenuOption(val name: String, val action: String, val selected: Boolean)

    private fun parseMenuOptions(array: JsonArray?): List<MenuOption> {
        if (array == null) return emptyList()
        return array.mapNotNull { element ->
            when {
                element.isJsonObject -> {
                    val obj = element.asJsonObject
                    MenuOption(
                        name = obj.str("name"),
                        action = obj.str("action"),
                        selected = runCatching { obj.get("selected")?.asBoolean ?: false }.getOrDefault(false),
                    )
                }
                element.isJsonPrimitive -> {
                    val text = element.asString
                    val index = text.indexOf('$')
                    if (index >= 0) MenuOption(text.substring(0, index), text.substring(index + 1), false)
                    else MenuOption(text, text, false)
                }
                else -> null
            }
        }
    }
}
