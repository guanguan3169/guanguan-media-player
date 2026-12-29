#coding=utf-8
#!/usr/bin/python
import os
import requests
from importlib.machinery import SourceFileLoader  ### 导入这个模块
from urllib import parse
import json
import sys
import crypto_protocol_dh
sys.dont_write_bytecode = True

# Keep Python requests as the default and fall back to the app's configured
# Java HTTP client when an HTTPS endpoint rejects the embedded transport.
_session_request = requests.sessions.Session.request
try:
    from com.undcover.freedom.pyramid import PythonHttp as _PythonHttp
except Exception:
    _PythonHttp = None

class _JavaResponse:
    def __init__(self, payload):
        self.status_code = int(payload.get("status_code", 0))
        self.headers = payload.get("headers", {})
        self.text = payload.get("text", "")
        self.content = self.text.encode("utf-8")

    def json(self):
        return json.loads(self.text)

def _java_request(session, method, url, kwargs):
    params = kwargs.get("params")
    if params:
        query = parse.urlencode(params, doseq=True)
        url += ("&" if "?" in url else "?") + query
    headers = dict(session.headers)
    headers.update(kwargs.get("headers") or {})
    # Let OkHttp's transparent gzip interceptor decode the response.
    headers.pop("Accept-Encoding", None)
    cookies = getattr(session, "cookies", None)
    if cookies:
        cookie_header = "; ".join(str(key) + "=" + str(value) for key, value in cookies.items())
        if cookie_header:
            headers["Cookie"] = cookie_header
    body = kwargs.get("json")
    if body is not None:
        body = json.dumps(body, ensure_ascii=False)
        headers.setdefault("Content-Type", "application/json")
    elif kwargs.get("data") is not None:
        body = kwargs.get("data")
        if not isinstance(body, str):
            body = str(body)
    else:
        body = ""
    raw = _PythonHttp.request(
        method,
        url,
        json.dumps(headers, ensure_ascii=False),
        body,
        kwargs.get("allow_redirects", True),
    )
    payload = json.loads(str(raw))
    if "error" in payload:
        raise requests.RequestException(payload["error"])
    response = _JavaResponse(payload)
    set_cookie = response.headers.get("Set-Cookie") or response.headers.get("set-cookie")
    if set_cookie and cookies is not None:
        for item in str(set_cookie).split(","):
            pair = item.split(";", 1)[0].strip()
            if "=" in pair:
                key, value = pair.split("=", 1)
                cookies.set(key.strip(), value.strip())
    return response

_JAVA_FALLBACK_STATUS = (403, 429, 495, 496, 497, 525, 526, 527)

if not getattr(_session_request, "_tvbox_java_http_fallback", False):
    def _tvbox_session_request(self, method, url, **kwargs):
        if _PythonHttp is None or not str(url).lower().startswith("https://") or kwargs.get("stream"):
            return _session_request(self, method, url, **kwargs)
        try:
            response = _session_request(self, method, url, **kwargs)
            if response.status_code not in _JAVA_FALLBACK_STATUS:
                return response
        except requests.RequestException:
            response = None
        fallback = _java_request(self, method, url, kwargs)
        return fallback if response is None or fallback.status_code < response.status_code else response
    _tvbox_session_request._tvbox_java_http_fallback = True
    requests.sessions.Session.request = _tvbox_session_request

PLUGIN_DOWNLOAD_TIMEOUT = 20

def createFile(file_path):
    if os.path.exists(file_path) is False:
        os.makedirs(file_path)

_PLUGIN_UA = ('Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 '
              '(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36')

def redirectResponse(tUrl, _depth=0):
  # 带浏览器 UA：不少源站对 python-requests 默认 UA 直接回 403
  rsp = requests.get(tUrl, allow_redirects=False, verify=False,
                     timeout=PLUGIN_DOWNLOAD_TIMEOUT,
                     headers={'User-Agent': _PLUGIN_UA})
  if rsp.status_code in (301, 302, 303, 307, 308) and 'Location' in rsp.headers:
    if _depth >= 10:
        raise RuntimeError('插件下载重定向次数过多: ' + tUrl.split('?')[0])
    return redirectResponse(parse.urljoin(tUrl, rsp.headers['Location']), _depth + 1)
  return rsp

def downloadFile(name,url):
    # SYMPL 1.9：查状态码、失败显形。此前 403 错误页会被写进缓存 .py 当源，
    # 加载失败静默空；下载失败时旧缓存还会冒充新代码。现在非 2xx/空内容
    # 直接抛错，调用方走加载失败路径，不落错误页、不拿旧缓存顶替。
    rsp = redirectResponse(url)
    if not (200 <= rsp.status_code < 300):
        raise RuntimeError('插件下载失败 HTTP %s: %s' % (rsp.status_code, url.split('?')[0]))
    content = rsp.content
    if not content:
        raise RuntimeError('插件下载内容为空: ' + url.split('?')[0])
    tmp = name + '.tmp'
    with open(tmp,'wb') as f:
        f.write(content)
    os.replace(tmp, name)
    print(url.split('?')[0])

def downloadPlugin(basePath,url):
    createFile(basePath)
    name = url.split('/')[-1].split('.')[0]
    pyName = ''
    if url.startswith('file://'):
        pyName = url.replace('file://','')
    else:
        pyName = basePath + name+'.py'
        downloadFile(pyName,url)
    sPath = gParam['SpiderPath']
    sPath[name] = pyName
    sParam = gParam['SpiderParam']
    paramList = parse.parse_qs(parse.urlparse(url).query).get('extend')
    if paramList == None:
        paramList = ['']
    sParam[name] = paramList[0]
    return pyName

def registerPluginAlias(alias,fileName):
    if alias == None or alias == '':
        return
    name = fileName.split('/')[-1].split('.')[0]
    sPath = gParam['SpiderPath']
    sPath[alias] = fileName
    sParam = gParam['SpiderParam']
    sParam[alias] = sParam[name] if name in sParam.keys() else ''

def loadFromDisk(fileName):
    name = fileName.split('/')[-1].split('.')[0]
    spList = gParam['SpiderList']
    # 插件文件被替换后要重新 import：不清 sys.modules 会一直拿到老代码
    sys.modules.pop(name, None)
    sp = SourceFileLoader(name, fileName).load_module().Spider()
    spList[name] = sp
    return spList[name]

def str2json(content):
    return json.loads(content)

def getDependenceList(ru):
    get_dependence = getattr(ru, 'getDependence', None)
    if callable(get_dependence):
        result = get_dependence()
        return result if result is not None else []
    return []

def setExtendInfo(ru, extend):
    setter = getattr(ru, 'setExtendInfo', None)
    if callable(setter):
        setter(extend)
    else:
        setattr(ru, 'extend', extend)

gParam = {
    "SpiderList":{},
    "SpiderPath":{},
    "SpiderParam":{}
}

def getDependence(ru):
    return getDependenceList(ru)

def isImportableModule(name):
    # getDependence 声明的是运行时可直接 import 的模块（标准库 json/re/time/
    # hashlib/urllib/concurrent.futures 或已装第三方库）时返回 True，
    # Java 侧据此跳过插件文件下载。05B 哔哩影视把标准库全列进
    # getDependence，此前 Java 白名单只有第三方库，json 被当 json.py
    # 插件去找、找不到提前返回，homeContent 空（原版同病）。
    try:
        import importlib.util
        mod = str(name).strip()
        if mod.endswith('.py'):
            mod = mod[:-3]
        if not mod or '/' in mod:
            return False
        return importlib.util.find_spec(mod.split('.')[0]) is not None
    except Exception:
        return False

def getName(ru):
    result = ru.getName()
    return result

def init(ru,extend):
    spoList = []
    spList = gParam['SpiderList']
    sPath = gParam['SpiderPath']
    sParam = gParam['SpiderParam']
    for key in getDependenceList(ru):
        # personal.33：依赖是运行时已内置、可直接 import 的模块（requests、
        # pycryptodome/Crypto 等）时跳过，不要按插件源文件去 loadFromDisk
        try:
            import importlib.util
            mod = str(key).strip()
            if mod.endswith('.py'):
                mod = mod[:-3]
            if mod and '/' not in mod and importlib.util.find_spec(mod.split('.')[0]) is not None:
                continue
        except Exception:
            pass
        sp = None
        if key in spList.keys():
            sp = spList[key]
        elif key in sPath.keys():
            sp = loadFromDisk(sPath[key])
        if sp != None:
            setExtendInfo(sp, sParam[key])
            spoList.append(sp)
    setExtendInfo(ru, extend)
    ru.init(spoList if len(spoList) > 0 else extend)

def homeContent(ru,filter):
    result = ru.homeContent(filter)
    formatJo = json.dumps(result,ensure_ascii=False)
    return formatJo

def homeVideoContent(ru):
    result = ru.homeVideoContent()
    formatJo = json.dumps(result,ensure_ascii=False)
    return formatJo

def categoryContent(ru,tid, pg, filter, extend):
    result = ru.categoryContent(tid, pg, filter, str2json(extend))
    formatJo = json.dumps(result,ensure_ascii=False)
    return formatJo

def detailContent(ru,array):
    result = ru.detailContent(str2json(array))
    formatJo = json.dumps(result,ensure_ascii=False)
    return formatJo

def callExtension(ru, method, args):
    payload = json.loads(args)
    target = getattr(ru, method)
    if method in ('commentContent', 'comment'):
        result = target(payload.get('ids', []), str(payload.get('pg', 1)))
    else:
        result = target(payload)
    return result if isinstance(result, str) else json.dumps(result, ensure_ascii=False)

def playerContent(ru,flag,id,vipFlags):
    result = ru.playerContent(flag,id,str2json(vipFlags))
    formatJo = json.dumps(result,ensure_ascii=False)
    return formatJo

def liveContent(ru,url):
    result = ru.liveContent(url)
    return result

def searchContent(ru,key,quick):
    result = ru.searchContent(key,quick)
    formatJo = json.dumps(result,ensure_ascii=False)
    return formatJo

def localProxy(ru,param):
    result = ru.localProxy(str2json(param))
    return result

def destroy(ru):
    ru.destroy()

def run():
    pass

if __name__ == '__main__':
    run()
