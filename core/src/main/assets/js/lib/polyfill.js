// QuickJS 缺的浏览器/Node 基础对象，JS 源会直接用
if (typeof globalThis.TextEncoder === 'undefined') {
    globalThis.TextEncoder = class TextEncoder {
        get encoding() { return 'utf-8' }
        encode(input) {
            const text = String(input === undefined ? '' : input)
            const out = []
            for (let i = 0; i < text.length; i++) {
                let code = text.charCodeAt(i)
                if (code >= 0xd800 && code <= 0xdbff && i + 1 < text.length) {
                    const next = text.charCodeAt(i + 1)
                    if (next >= 0xdc00 && next <= 0xdfff) {
                        code = 0x10000 + ((code - 0xd800) << 10) + (next - 0xdc00)
                        i++
                    }
                }
                if (code < 0x80) out.push(code)
                else if (code < 0x800) out.push(0xc0 | (code >> 6), 0x80 | (code & 0x3f))
                else if (code < 0x10000) out.push(0xe0 | (code >> 12), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f))
                else out.push(0xf0 | (code >> 18), 0x80 | ((code >> 12) & 0x3f), 0x80 | ((code >> 6) & 0x3f), 0x80 | (code & 0x3f))
            }
            return new Uint8Array(out)
        }
    }
}

if (typeof globalThis.TextDecoder === 'undefined') {
    globalThis.TextDecoder = class TextDecoder {
        constructor(label) { this.label = label ? String(label).toLowerCase() : 'utf-8' }
        get encoding() { return this.label }
        decode(input) {
            if (!input) return ''
            const bytes = input instanceof Uint8Array ? input : new Uint8Array(input)
            let out = ''
            for (let i = 0; i < bytes.length;) {
                const first = bytes[i]
                let code
                if (first < 0x80) { code = first; i += 1 }
                else if (first >= 0xf0) { code = ((first & 0x07) << 18) | ((bytes[i + 1] & 0x3f) << 12) | ((bytes[i + 2] & 0x3f) << 6) | (bytes[i + 3] & 0x3f); i += 4 }
                else if (first >= 0xe0) { code = ((first & 0x0f) << 12) | ((bytes[i + 1] & 0x3f) << 6) | (bytes[i + 2] & 0x3f); i += 3 }
                else { code = ((first & 0x1f) << 6) | (bytes[i + 1] & 0x3f); i += 2 }
                if (code > 0xffff) {
                    code -= 0x10000
                    out += String.fromCharCode(0xd800 + (code >> 10), 0xdc00 + (code & 0x3ff))
                } else {
                    out += String.fromCharCode(code)
                }
            }
            return out
        }
    }
}

const __B64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'

if (typeof globalThis.btoa === 'undefined') {
    globalThis.btoa = function (input) {
        const text = String(input)
        let out = ''
        for (let i = 0; i < text.length; i += 3) {
            const c1 = text.charCodeAt(i)
            const c2 = text.charCodeAt(i + 1)
            const c3 = text.charCodeAt(i + 2)
            out += __B64[c1 >> 2]
            out += __B64[((c1 & 3) << 4) | (isNaN(c2) ? 0 : c2 >> 4)]
            out += isNaN(c2) ? '=' : __B64[((c2 & 15) << 2) | (isNaN(c3) ? 0 : c3 >> 6)]
            out += isNaN(c3) ? '=' : __B64[c3 & 63]
        }
        return out
    }
}

if (typeof globalThis.atob === 'undefined') {
    globalThis.atob = function (input) {
        const text = String(input).replace(/[^A-Za-z0-9+/=]/g, '')
        let out = ''
        for (let i = 0; i < text.length; i += 4) {
            const n1 = __B64.indexOf(text[i])
            const n2 = __B64.indexOf(text[i + 1])
            const n3 = __B64.indexOf(text[i + 2])
            const n4 = __B64.indexOf(text[i + 3])
            if (n1 < 0 || n2 < 0) break
            out += String.fromCharCode((n1 << 2) | (n2 >> 4))
            if (n3 >= 0) out += String.fromCharCode(((n2 & 15) << 4) | (n3 >> 2))
            if (n4 >= 0) out += String.fromCharCode(((n3 & 3) << 6) | n4)
        }
        return out
    }
}

if (typeof globalThis.sleep === 'undefined') {
    globalThis.sleep = function (ms) {
        return new Promise(resolve => setTimeout(resolve, ms || 0))
    }
}

if (typeof globalThis.URLSearchParams === 'undefined') {
    globalThis.URLSearchParams = class URLSearchParams {
        constructor(init) {
            this._pairs = []
            if (!init) return
            if (typeof init === 'string') {
                init.replace(/^\?/, '').split('&').forEach(part => {
                    if (!part) return
                    const idx = part.indexOf('=')
                    const key = idx < 0 ? part : part.slice(0, idx)
                    const value = idx < 0 ? '' : part.slice(idx + 1)
                    this._pairs.push([decodeURIComponent(key.replace(/\+/g, ' ')), decodeURIComponent(value.replace(/\+/g, ' '))])
                })
            } else if (Array.isArray(init)) {
                init.forEach(pair => this._pairs.push([String(pair[0]), String(pair[1])]))
            } else {
                Object.keys(init).forEach(key => this._pairs.push([key, String(init[key])]))
            }
        }
        append(key, value) { this._pairs.push([String(key), String(value)]) }
        set(key, value) {
            this.delete(key)
            this.append(key, value)
        }
        delete(key) { this._pairs = this._pairs.filter(pair => pair[0] !== String(key)) }
        get(key) {
            const hit = this._pairs.find(pair => pair[0] === String(key))
            return hit ? hit[1] : null
        }
        getAll(key) { return this._pairs.filter(pair => pair[0] === String(key)).map(pair => pair[1]) }
        has(key) { return this._pairs.some(pair => pair[0] === String(key)) }
        forEach(callback) { this._pairs.forEach(pair => callback(pair[1], pair[0], this)) }
        keys() { return this._pairs.map(pair => pair[0]).values() }
        values() { return this._pairs.map(pair => pair[1]).values() }
        entries() { return this._pairs.map(pair => [pair[0], pair[1]]).values() }
        toString() {
            return this._pairs.map(pair => encodeURIComponent(pair[0]) + '=' + encodeURIComponent(pair[1])).join('&')
        }
    }
}

if (typeof globalThis.localStorage === 'undefined') {
    globalThis.localStorage = {
        getItem(key) {
            try {
                const value = local.get('localStorage', String(key))
                return value ? value : null
            } catch (e) {
                return null
            }
        },
        setItem(key, value) {
            try { local.set('localStorage', String(key), String(value)) } catch (e) {}
        },
        removeItem(key) {
            try { local.delete('localStorage', String(key)) } catch (e) {}
        },
        clear() {},
    }
}

// new JSFile(path)：原生函数不能被 new，这里包一层把方法挂到实例上
if (typeof globalThis.JSFile === 'undefined' && typeof globalThis.__jsFile === 'function') {
    globalThis.JSFile = function (path) {
        const handle = globalThis.__jsFile(String(path))
        if (handle) Object.assign(this, handle)
    }
}

// 同步/异步都能用的最小 XHR，压在 req/http 上
if (typeof globalThis.XMLHttpRequest === 'undefined') {
    globalThis.XMLHttpRequest = class XMLHttpRequest {
        constructor() {
            this.readyState = 0
            this.status = 0
            this.responseText = ''
            this.response = ''
            this.responseType = ''
            this.timeout = 0
            this._headers = {}
            this._method = 'GET'
            this._url = ''
            this._async = true
            this._options = {}
            this.onreadystatechange = null
            this.onload = null
            this.onerror = null
        }
        open(method, url, async) {
            this._method = String(method || 'GET')
            this._url = String(url)
            this._async = async !== false
            this.readyState = 1
        }
        setRequestHeader(key, value) { this._headers[key] = value }
        getAllResponseHeaders() { return '' }
        getResponseHeader(key) { return this._responseHeaders ? this._responseHeaders[key] : null }
        abort() {}
        _optionsFor() {
            const options = { method: this._method.toLowerCase(), headers: this._headers }
            if (this.timeout) options.timeout = this.timeout
            return options
        }
        _finish(res) {
            this.status = 200
            this.readyState = 4
            const content = res && res.content !== undefined && res.content !== null ? res.content : ''
            this.responseText = content
            this.response = this.responseType === 'arraybuffer' ? content : content
            this._responseHeaders = res ? res.headers : {}
            if (typeof this.onreadystatechange === 'function') this.onreadystatechange()
            if (typeof this.onload === 'function') this.onload()
        }
        send(body) {
            const options = this._optionsFor()
            if (body !== undefined && body !== null) {
                options.body = body
                options.data = body
                if (this._method.toUpperCase() === 'POST') options.postType = 'form'
            }
            try {
                if (this._async) {
                    http(this._url, options).then(res => this._finish(res)).catch(() => {
                        this.status = 0
                        this.readyState = 4
                        if (typeof this.onerror === 'function') this.onerror()
                    })
                } else {
                    options.async = false
                    this._finish(req(this._url, options))
                }
            } catch (e) {
                this.status = 0
                this.readyState = 4
                if (typeof this.onerror === 'function') this.onerror()
            }
        }
    }
}

// local 双签名兼容：CatVod 标准是 local.get(命名空间,键)/set(命名空间,键,值)，
// 一些模板源（smtv）先探签名再决定单参/双参；这里统一包一层，单参走默认命名空间，
// 并补 getItem/setItem/removeItem。探针 local.get(k,k) 返回空串，源会正确走双参。
if (typeof local !== 'undefined' && local && typeof local.get === 'function' && !local.__symplWrapped) {
    const __nativeLocal = local
    globalThis.local = {
        __symplWrapped: true,
        get(a, b) {
            try { return b === undefined ? __nativeLocal.get('', String(a)) : __nativeLocal.get(String(a), String(b)) }
            catch (e) { return '' }
        },
        set(a, b, c) {
            try {
                if (c === undefined) __nativeLocal.set('', String(a), String(b))
                else __nativeLocal.set(String(a), String(b), String(c))
            } catch (e) {}
        },
        delete(a, b) {
            try { __nativeLocal.delete(b === undefined ? '' : String(a), String(b === undefined ? a : b)) } catch (e) {}
        },
        getItem(key) { const v = this.get('', String(key)); return v ? v : null },
        setItem(key, value) { this.set('', String(key), String(value)) },
        removeItem(key) { this.delete('', String(key)) },
    }
}

// fetch 最小实现，压在 http 上：模板源家族有的用 fetch 代替 req
if (typeof globalThis.fetch === 'undefined' && typeof http === 'function') {
    globalThis.fetch = function (url, options) {
        const opts = Object.assign({}, options || {})
        if (opts.method) opts.method = String(opts.method).toLowerCase()
        if (opts.body !== undefined && opts.data === undefined) {
            opts.data = opts.body
            if (typeof opts.body === 'string' && !opts.postType) opts.postType = 'form'
        }
        return http(String(url), opts).then(res => {
            const content = res && res.content !== undefined && res.content !== null ? res.content : ''
            const text = typeof content === 'string' ? content : String(content)
            const headers = (res && res.headers) || {}
            return {
                ok: !!(res && res.ok),
                status: (res && res.code) || 0,
                url: (res && res.url) || String(url),
                headers: {
                    get(name) {
                        const target = String(name).toLowerCase()
                        for (const k in headers) if (String(k).toLowerCase() === target) {
                            const v = headers[k]
                            return Array.isArray(v) ? v[0] : v
                        }
                        return null
                    },
                    has(name) { return this.get(name) !== null },
                },
                text() { return Promise.resolve(text) },
                json() { return Promise.resolve(JSON.parse(text)) },
                arrayBuffer() {
                    const bytes = new Uint8Array(text.length)
                    for (let i = 0; i < text.length; i++) bytes[i] = text.charCodeAt(i) & 0xff
                    return Promise.resolve(bytes.buffer)
                },
            }
        })
    }
}
