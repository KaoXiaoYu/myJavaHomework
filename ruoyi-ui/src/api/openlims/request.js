/**
 * OpenLIMS 独立请求层（仅用于 /api/v1/** 接口）。
 *
 * 与若依自身的 `@/utils/request`（axios）完全隔离：
 *  1. 先用若依登录后的 token（cookie 中的 Admin-Token）调用
 *     POST {VITE_APP_BASE_API}/api/v1/auth/ruoyi-exchange 换取 OpenLIMS accessToken；
 *  2. 之后所有 /api/v1/** 请求携带 `Authorization: Bearer <accessToken>`；
 *  3. accessToken 缓存在 sessionStorage（按若依 token 绑定，重新登录/换账号自动失效）；
 *  4. accessToken 过期（expiresAt）或接口返回 401 时自动重新交换一次并重试原请求；
 *  5. 统一解包 ApiResponse（同时兼容 `{code,msg,data}` 与 `{data,meta}` 两种包体）；
 *  6. 统一错误提示（ElMessage，可用 silentError 关闭）与错误对象（OpenLimsError）；
 *  7. 支持 JSON / FormData 上传 / Blob 文本 / 以及 SSE（ReadableStream）流式读取。
 */
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { getToken } from '@/utils/auth'

const RAW_BASE = import.meta.env && import.meta.env.VITE_APP_BASE_API ? String(import.meta.env.VITE_APP_BASE_API) : ''
const API_BASE = RAW_BASE.replace(/\/+$/, '')
const API_PREFIX = '/api/v1'
const STORAGE_KEY = 'openlims:auth'
const EXPIRY_SKEW_MS = 30 * 1000

/** 当前 OpenLIMS 账号信息（响应式），exchange 成功后写入，退出登录/清除后为 null */
export const openLimsAccount = ref(null)
/** 会话状态：idle | loading | ready | error */
export const openLimsSessionState = ref('idle')

export class OpenLimsError extends Error {
  constructor(message, { status = 0, code = null, fields = null, payload = null } = {}) {
    super(message || '请求失败')
    this.name = 'OpenLimsError'
    this.status = status
    this.code = code
    this.fields = fields
    this.payload = payload
  }
}

export function isForbiddenError(err) {
  return Boolean(err && (err.status === 403 || err.code === 403))
}

export function isUnauthorizedError(err) {
  return Boolean(err && (err.status === 401 || err.code === 401))
}

/* ------------------------------------------------------------------ */
/* 会话缓存                                                            */
/* ------------------------------------------------------------------ */

function readStoredSession() {
  try {
    const raw = window.sessionStorage.getItem(STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw)
    if (!parsed || !parsed.accessToken || !parsed.ruoyiToken) return null
    return parsed
  } catch (e) {
    return null
  }
}

let session = readStoredSession()
let exchangePromise = null
openLimsAccount.value = session && session.account ? session.account : null

function writeSession(next) {
  session = next || null
  openLimsAccount.value = session && session.account ? session.account : null
  try {
    if (session) window.sessionStorage.setItem(STORAGE_KEY, JSON.stringify(session))
    else window.sessionStorage.removeItem(STORAGE_KEY)
  } catch (e) {
    /* sessionStorage 不可用时退化为模块内存缓存 */
  }
}

/** 主动让 OpenLIMS 会话失效（可挂到自定义退出逻辑上；不要求修改若依 logout） */
export function clearOpenLimsSession() {
  exchangePromise = null
  openLimsSessionState.value = 'idle'
  writeSession(null)
}

/** 读取缓存的 OpenLIMS 会话（不发起网络请求），无有效缓存返回 null */
export function getOpenLimsSession() {
  const token = getToken()
  if (!token || !session || session.ruoyiToken !== token || isExpired(session)) return null
  return session
}

/** 读取已交换得到的 OpenLIMS 账号（可能为 null，需先 ensureOpenLimsSession） */
export function getOpenLimsAccount() {
  return openLimsAccount.value || (session && session.account) || null
}

/* ------------------------------------------------------------------ */
/* 权限助手（基于 exchange 返回的 account，而非若依菜单权限）             */
/* ------------------------------------------------------------------ */

function permissionList(account) {
  if (!account) return []
  if (Array.isArray(account.permissions)) return account.permissions.map((p) => String(p))
  if (typeof account.permissions === 'string') {
    return account.permissions
      .split(/[,\s]+/)
      .map((p) => p.trim())
      .filter(Boolean)
  }
  return []
}

function isAdminAccount(account) {
  if (!account) return false
  if (account.systemAdmin === true) return true
  const perms = permissionList(account)
  if (perms.includes('*:*:*') || perms.includes('SYSTEM_ADMIN')) return true
  const role = String(account.role || '').toUpperCase()
  return ['TEACHER', 'CORE_STUDENT', 'ADMIN', 'SUPER_ADMIN'].includes(role)
}

/** 是否拥有某个 OpenLIMS 权限（管理员恒为 true） */
export function hasOpenLimsPermission(permission) {
  const account = getOpenLimsAccount()
  if (!account) return false
  if (isAdminAccount(account)) return true
  if (!permission) return true
  return permissionList(account).includes(permission)
}

export function isOpenLimsAdmin() {
  return isAdminAccount(getOpenLimsAccount())
}

export function canManageEquipment() {
  return hasOpenLimsPermission('EQUIPMENT_MANAGE')
}

export function canAccessEquipment() {
  return hasOpenLimsPermission('EQUIPMENT_ACCESS')
}

export function canManageAi() {
  return hasOpenLimsPermission('AI_MANAGE')
}

export function canUseAi() {
  return hasOpenLimsPermission('AI_USE')
}

/* ------------------------------------------------------------------ */
/* 工具函数                                                            */
/* ------------------------------------------------------------------ */

function normalizeExpiry(value) {
  if (value === null || value === undefined || value === '') return null
  if (typeof value === 'number') return value < 1e12 ? value * 1000 : value
  const asNumber = Number(value)
  if (value !== '' && !Number.isNaN(asNumber)) return asNumber < 1e12 ? asNumber * 1000 : asNumber
  const parsed = Date.parse(String(value))
  return Number.isNaN(parsed) ? null : parsed
}

function isExpired(s) {
  return Boolean(s && s.expiresAt && Date.now() + EXPIRY_SKEW_MS >= s.expiresAt)
}

/** 构造完整 URL：{VITE_APP_BASE_API}/api/v1/...?... */
export function buildOpenLimsUrl(path, query) {
  let url = /^https?:\/\//i.test(path) ? path : `${API_BASE}${path}`
  if (query && typeof query === 'object') {
    const search = new URLSearchParams()
    Object.keys(query).forEach((key) => {
      const value = query[key]
      if (value === undefined || value === null || value === '') return
      if (Array.isArray(value)) {
        value.forEach((item) => {
          if (item !== undefined && item !== null && item !== '') search.append(key, String(item))
        })
      } else {
        search.append(key, String(value))
      }
    })
    const qs = search.toString()
    if (qs) url += (url.indexOf('?') >= 0 ? '&' : '?') + qs
  }
  return url
}

/**
 * 从后端错误包体中提取可读中文提示。兼容：
 *  - 旧门户 `{message, fields}` / 校验 `{message, fields:{field:'...'}}`
 *  - 若依式 `{code, msg}` / `{msg}`
 *  - Spring 默认 `{error, message, path}` / 纯文本
 */
export function extractErrorMessage(payload, status) {
  if (payload === null || payload === undefined) {
    return status ? `请求失败（HTTP ${status}）` : '请求失败'
  }
  if (typeof payload === 'string') {
    const text = payload.trim()
    if (text && !/^<(!doctype|html)/i.test(text) && text.length <= 300) return text
    return status ? `请求失败（HTTP ${status}）` : '请求失败'
  }
  if (typeof payload !== 'object') return String(payload)
  const base = payload.message || payload.msg || payload.error || payload.detail || payload.title
  let message = typeof base === 'string' && base.trim() ? base.trim() : ''
  const fields = payload.fields && typeof payload.fields === 'object' ? payload.fields : null
  if (fields) {
    const first = Object.keys(fields)
      .map((k) => fields[k])
      .filter((v) => typeof v === 'string' && v.trim())[0]
    if (first && message.indexOf(first) === -1) message = message ? `${message}：${first}` : first
  }
  if (!message) message = status ? `请求失败（HTTP ${status}）` : '请求失败'
  return message
}

function notifyError(message) {
  if (!message) return
  try {
    ElMessage.error({ message, grouping: true })
  } catch (e) {
    /* 非组件上下文忽略 */
  }
}

/**
 * 解包 ApiResponse：
 *  - `{code, msg, data}`：code 为 200/0 时取 data，否则抛出 OpenLimsError；
 *  - `{data, meta}`（当前 OpenLIMS 实际包体）：取 data；
 *  - 其他：原样返回。
 */
function unwrapEnvelope(payload) {
  if (payload && typeof payload === 'object' && !Array.isArray(payload)) {
    const hasOwn = Object.prototype.hasOwnProperty
    if (hasOwn.call(payload, 'code') && (typeof payload.code === 'number' || typeof payload.code === 'string')) {
      const code = Number(payload.code)
      if (code === 200 || code === 0) {
        return hasOwn.call(payload, 'data') ? payload.data : null
      }
      throw new OpenLimsError(extractErrorMessage(payload, 0), {
        code: Number.isNaN(code) ? null : code,
        fields: payload.fields || null,
        payload
      })
    }
    if (hasOwn.call(payload, 'data')) {
      const keys = Object.keys(payload)
      const looksLikeEnvelope = hasOwn.call(payload, 'meta') || keys.every((k) => ['data', 'meta', 'success', 'message', 'msg'].includes(k))
      if (looksLikeEnvelope) return payload.data
    }
  }
  return payload
}

/* ------------------------------------------------------------------ */
/* Token 交换                                                          */
/* ------------------------------------------------------------------ */

async function performExchange(ruoyiToken) {
  openLimsSessionState.value = 'loading'
  const url = buildOpenLimsUrl(`${API_PREFIX}/auth/ruoyi-exchange`)
  let response
  try {
    response = await fetch(url, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${ruoyiToken}`,
        Accept: 'application/json'
      },
      credentials: 'same-origin'
    })
  } catch (e) {
    openLimsSessionState.value = 'error'
    throw new OpenLimsError('无法连接 OpenLIMS 认证服务，请稍后重试', { status: 0 })
  }

  const text = await response.text().catch(() => '')
  let body = null
  if (text) {
    try {
      body = JSON.parse(text)
    } catch (e) {
      body = text
    }
  }

  if (!response.ok) {
    openLimsSessionState.value = 'error'
    throw new OpenLimsError(extractErrorMessage(body, response.status), {
      status: response.status,
      fields: body && body.fields ? body.fields : null,
      payload: body
    })
  }

  let data
  try {
    data = unwrapEnvelope(body)
  } catch (err) {
    openLimsSessionState.value = 'error'
    throw err
  }
  const exchange = data && typeof data === 'object' ? (data.accessToken ? data : data.data || data) : null
  const accessToken = exchange && (exchange.accessToken || exchange.token)
  if (!accessToken) {
    openLimsSessionState.value = 'error'
    throw new OpenLimsError('登录交换失败：响应中缺少 accessToken', { status: 0, payload: body })
  }
  const next = {
    ruoyiToken,
    accessToken,
    tokenType: exchange.tokenType || 'Bearer',
    expiresAt: normalizeExpiry(exchange.expiresAt),
    account: exchange.account || {},
    updatedAt: Date.now()
  }
  writeSession(next)
  openLimsSessionState.value = 'ready'
  return next
}

/**
 * 确保存在可用的 OpenLIMS 会话。并发调用只会触发一次交换。
 * @param {{force?: boolean}} options
 */
export async function ensureOpenLimsSession(options = {}) {
  const ruoyiToken = getToken()
  if (!ruoyiToken) {
    clearOpenLimsSession()
    openLimsSessionState.value = 'error'
    throw new OpenLimsError('未检测到登录凭证，请先登录系统', { status: 401 })
  }
  if (!options.force && session && session.ruoyiToken === ruoyiToken && !isExpired(session)) {
    openLimsAccount.value = session.account || null
    openLimsSessionState.value = 'ready'
    return session
  }
  if (exchangePromise) return exchangePromise
  exchangePromise = performExchange(ruoyiToken)
    .then((next) => {
      exchangePromise = null
      return next
    })
    .catch((err) => {
      exchangePromise = null
      throw err
    })
  return exchangePromise
}

/** 401 后重新交换：若其他并发请求已刷新过 token，则直接复用新 token */
async function refreshAccessToken(failedToken) {
  const ruoyiToken = getToken()
  if (session && session.ruoyiToken === ruoyiToken && session.accessToken !== failedToken && !isExpired(session)) {
    return session
  }
  if (session && session.accessToken === failedToken) writeSession(null)
  if (!ruoyiToken) {
    openLimsSessionState.value = 'error'
    throw new OpenLimsError('未检测到登录凭证，请先登录系统', { status: 401 })
  }
  return ensureOpenLimsSession({ force: true })
}

/* ------------------------------------------------------------------ */
/* 基础 fetch                                                          */
/* ------------------------------------------------------------------ */

function isFormDataBody(body) {
  return typeof FormData !== 'undefined' && body instanceof FormData
}

function isBlobBody(body) {
  return typeof Blob !== 'undefined' && body instanceof Blob
}

function isAbortError(err) {
  return Boolean(err && (err.name === 'AbortError' || err.code === 20))
}

async function doFetch(url, init) {
  try {
    return await fetch(url, init)
  } catch (err) {
    if (isAbortError(err)) throw err
    throw new OpenLimsError('网络异常，无法连接 OpenLIMS 服务，请稍后重试', { status: 0 })
  }
}

/**
 * 携带 OpenLIMS accessToken 发起 fetch；401 时重新交换一次并重试原请求。
 * @returns {Promise<Response>}
 */
async function fetchAuthorized(path, { method = 'GET', body, query, headers = {}, signal, retryOn401 = true, extraHeaders = {} } = {}) {
  const url = buildOpenLimsUrl(path, query)
  const formBody = isFormDataBody(body)
  const blobBody = isBlobBody(body)

  const buildInit = (accessToken) => {
    const finalHeaders = {
      Accept: 'application/json',
      ...extraHeaders,
      ...headers,
      Authorization: `${(session && session.tokenType) || 'Bearer'} ${accessToken}`
    }
    let requestBody
    if (body !== undefined && body !== null) {
      if (formBody || blobBody) {
        requestBody = body
      } else if (typeof body === 'string') {
        finalHeaders['Content-Type'] = finalHeaders['Content-Type'] || 'application/json'
        requestBody = body
      } else {
        finalHeaders['Content-Type'] = finalHeaders['Content-Type'] || 'application/json'
        requestBody = JSON.stringify(body)
      }
    }
    return { method, headers: finalHeaders, body: requestBody, signal, credentials: 'same-origin' }
  }

  let auth = await ensureOpenLimsSession()
  let response = await doFetch(url, buildInit(auth.accessToken))
  if (response.status === 401 && retryOn401) {
    let refreshed = null
    try {
      refreshed = await refreshAccessToken(auth.accessToken)
    } catch (e) {
      refreshed = null
    }
    if (refreshed && refreshed.accessToken) {
      response = await doFetch(url, buildInit(refreshed.accessToken))
    }
  }
  if (response.status === 401) {
    clearOpenLimsSession()
  }
  return response
}

async function readBody(response) {
  const text = await response.text().catch(() => '')
  if (!text) return null
  const contentType = (response.headers && response.headers.get && response.headers.get('content-type')) || ''
  const trimmed = text.trim()
  if (contentType.indexOf('json') >= 0 || trimmed.startsWith('{') || trimmed.startsWith('[')) {
    try {
      return JSON.parse(text)
    } catch (e) {
      return text
    }
  }
  return text
}

/* ------------------------------------------------------------------ */
/* 普通请求                                                            */
/* ------------------------------------------------------------------ */

/**
 * 发起 OpenLIMS 请求并返回已解包的 data。
 *
 * @param {string} path 以 /api/v1 开头的路径
 * @param {object} [options]
 * @param {string} [options.method='GET']
 * @param {object|FormData|string} [options.body]
 * @param {object} [options.query]
 * @param {object} [options.headers]
 * @param {AbortSignal} [options.signal]
 * @param {boolean} [options.silentError=false] 为 true 时不弹全局错误提示（由调用方展示）
 * @param {boolean} [options.raw=false] 为 true 时不显式解包（返回原始包体）
 * @param {boolean} [options.retryOn401=true]
 */
export async function request(path, options = {}) {
  const { silentError = false, raw = false, retryOn401 = true, ...rest } = options
  let response
  try {
    response = await fetchAuthorized(path, { ...rest, retryOn401 })
  } catch (err) {
    const wrapped = err instanceof OpenLimsError ? err : new OpenLimsError((err && err.message) || '请求失败', { status: 0 })
    if (!silentError) notifyError(wrapped.message)
    throw wrapped
  }

  let payload = null
  try {
    payload = await readBody(response)
  } catch (err) {
    if (isAbortError(err)) throw err
    payload = null
  }

  if (!response.ok) {
    const error = new OpenLimsError(extractErrorMessage(payload, response.status), {
      status: response.status,
      code: payload && typeof payload === 'object' && payload.code !== undefined ? Number(payload.code) : response.status,
      fields: payload && payload.fields ? payload.fields : null,
      payload
    })
    if (!silentError) notifyError(error.message)
    throw error
  }

  try {
    if (raw) return payload
    if (response.status === 204 || payload === null || payload === undefined) return payload
    return unwrapEnvelope(payload)
  } catch (err) {
    const error = err instanceof OpenLimsError ? err : new OpenLimsError((err && err.message) || '请求失败', { status: response.status, payload })
    if (!error.status) error.status = response.status
    if (!error.code) error.code = Number(payload && payload.code) || error.status
    if (!silentError) notifyError(error.message)
    throw error
  }
}

export const get = (path, query, options = {}) => request(path, { ...options, method: 'GET', query })
export const post = (path, body, options = {}) => request(path, { ...options, method: 'POST', body })
export const put = (path, body, options = {}) => request(path, { ...options, method: 'PUT', body })
export const patch = (path, body, options = {}) => request(path, { ...options, method: 'PATCH', body })
export const del = (path, options = {}) => request(path, { ...options, method: 'DELETE' })

/**
 * 上传 FormData（multipart/form-data，不手工设置 Content-Type 以便浏览器生成 boundary）。
 * @param {string} path
 * @param {FormData} formData
 * @param {object} [options]
 */
export function upload(path, formData, options = {}) {
  return request(path, { ...options, method: options.method || 'POST', body: formData })
}

/* ------------------------------------------------------------------ */
/* SSE（ReadableStream）流式读取                                       */
/* ------------------------------------------------------------------ */

/**
 * 解析一段完整的 SSE 文本（导出以便复用/单测）。
 * @param {string} text
 * @param {{ onEvent?: (event: string, data: any) => any, onDone?: () => any }} handlers
 */
export async function parseSseText(text, handlers = {}) {
  let eventName = ''
  let dataLines = []
  const reset = () => {
    eventName = ''
    dataLines = []
  }
  const dispatch = async () => {
    if (!dataLines.length) {
      reset()
      return false
    }
    const raw = dataLines.join('\n')
    const name = eventName || 'message'
    reset()
    if (raw.trim() === '[DONE]') {
      if (handlers.onDone) await handlers.onDone()
      return true
    }
    let parsed = raw
    try {
      parsed = JSON.parse(raw)
    } catch (e) {
      parsed = raw
    }
    if (handlers.onEvent) await handlers.onEvent(name, parsed)
    return false
  }
  const handleLine = async (rawLine) => {
    let line = rawLine
    if (line.endsWith('\r')) line = line.slice(0, -1)
    if (line === '') return dispatch()
    if (line.startsWith(':')) return false
    const idx = line.indexOf(':')
    const field = idx === -1 ? line : line.slice(0, idx)
    let value = idx === -1 ? '' : line.slice(idx + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    if (field === 'event') eventName = value
    else if (field === 'data') dataLines.push(value)
    return false
  }
  const lines = String(text || '').split(/\r\n|\r|\n/)
  for (const line of lines) {
    const stopped = await handleLine(line)
    if (stopped) return true
  }
  return dispatch()
}

/**
 * POST 并读取 SSE 流（text/event-stream）。
 *
 * 兼容：`event:` 命名的自定义事件、默认 message 事件、`data:` 多行拼接、
 * `data: [DONE]` 结束标记、CRLF/LF/CR 换行、流末尾未以空行结束的残留帧。
 *
 * @param {string} path
 * @param {object} payload JSON 请求体
 * @param {{onEvent?: (event: string, data: any) => any, onOpen?: () => any, onDone?: () => any, onComplete?: (info: {aborted: boolean, done: boolean}) => any}} handlers
 * @param {{signal?: AbortSignal, silentError?: boolean, method?: string, retryOn401?: boolean}} [options]
 * @returns {Promise<{aborted: boolean, done: boolean}>}
 */
export async function streamRequest(path, payload, handlers = {}, options = {}) {
  const { signal, silentError = true, method = 'POST', retryOn401 = true } = options
  let response
  try {
    response = await fetchAuthorized(path, {
      method,
      body: payload,
      signal,
      retryOn401,
      extraHeaders: { Accept: 'text/event-stream' }
    })
  } catch (err) {
    if (isAbortError(err)) return { aborted: true, done: false }
    const wrapped = err instanceof OpenLimsError ? err : new OpenLimsError((err && err.message) || '智能体请求失败', { status: 0 })
    if (!silentError) notifyError(wrapped.message)
    throw wrapped
  }

  if (!response.ok) {
    const errPayload = await readBody(response).catch(() => null)
    const error = new OpenLimsError(extractErrorMessage(errPayload, response.status), {
      status: response.status,
      code: response.status,
      fields: errPayload && errPayload.fields ? errPayload.fields : null,
      payload: errPayload
    })
    if (!silentError) notifyError(error.message)
    throw error
  }

  if (handlers.onOpen) await handlers.onOpen()

  // 极端环境不支持流式读取时退化为整段解析
  if (!response.body || typeof response.body.getReader !== 'function') {
    const text = await response.text().catch(() => '')
    const done = await parseSseText(text, handlers)
    const info = { aborted: false, done }
    if (handlers.onComplete) await handlers.onComplete(info)
    return info
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let eventName = ''
  let dataLines = []
  let stopped = false
  let aborted = false

  const reset = () => {
    eventName = ''
    dataLines = []
  }
  const dispatch = async () => {
    if (!dataLines.length) {
      reset()
      return
    }
    const raw = dataLines.join('\n')
    const name = eventName || 'message'
    reset()
    if (raw.trim() === '[DONE]') {
      stopped = true
      if (handlers.onDone) await handlers.onDone()
      return
    }
    let parsed = raw
    try {
      parsed = JSON.parse(raw)
    } catch (e) {
      parsed = raw
    }
    if (handlers.onEvent) await handlers.onEvent(name, parsed)
  }
  const handleLine = async (rawLine) => {
    let line = rawLine
    if (line.endsWith('\r')) line = line.slice(0, -1)
    if (line === '') {
      await dispatch()
      return
    }
    if (line.startsWith(':')) return
    const idx = line.indexOf(':')
    const field = idx === -1 ? line : line.slice(0, idx)
    let value = idx === -1 ? '' : line.slice(idx + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    if (field === 'event') eventName = value
    else if (field === 'data') dataLines.push(value)
    // id / retry 字段忽略
  }
  const feed = async (text) => {
    buffer += text
    let nl = buffer.indexOf('\n')
    while (nl !== -1) {
      const line = buffer.slice(0, nl)
      buffer = buffer.slice(nl + 1)
      await handleLine(line)
      if (stopped) return
      nl = buffer.indexOf('\n')
    }
  }

  try {
    while (!stopped) {
      let chunk
      try {
        chunk = await reader.read()
      } catch (err) {
        if (isAbortError(err) || (signal && signal.aborted)) {
          aborted = true
          break
        }
        throw new OpenLimsError('智能体连接中断，请稍后重试', { status: 0 })
      }
      if (chunk.done) break
      if (chunk.value && chunk.value.length) {
        await feed(decoder.decode(chunk.value, { stream: true }))
      }
    }
    if (!stopped && !aborted) {
      const tail = decoder.decode()
      if (tail) await feed(tail)
      // 处理流末尾没有换行符的残留行与未以空行结束的帧
      if (buffer) {
        const rest = buffer
        buffer = ''
        const tailLines = rest.split('\n')
        for (const line of tailLines) {
          await handleLine(line)
          if (stopped) break
        }
      }
      if (!stopped) await dispatch()
    }
  } finally {
    try {
      await reader.cancel()
    } catch (e) {
      /* 已关闭的流忽略 */
    }
    try {
      reader.releaseLock()
    } catch (e) {
      /* ignore */
    }
  }

  const info = { aborted, done: stopped }
  if (handlers.onComplete) await handlers.onComplete(info)
  return info
}

export default {
  request,
  get,
  post,
  put,
  patch,
  del,
  upload,
  streamRequest,
  ensureOpenLimsSession,
  clearOpenLimsSession,
  getOpenLimsSession,
  getOpenLimsAccount,
  hasOpenLimsPermission,
  isOpenLimsAdmin,
  canManageEquipment,
  canAccessEquipment,
  canManageAi,
  canUseAi,
  buildOpenLimsUrl,
  extractErrorMessage,
  parseSseText,
  openLimsAccount,
  openLimsSessionState,
  OpenLimsError
}
