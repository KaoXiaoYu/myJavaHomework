// 真实模型验收（非 Mock）：通过已启动的 OpenLIMS 后端与已配置的 DeepSeek Key 发起 3 次真实调用。
// 不打印、不落盘 API Key/令牌；输出只含脱敏的模型能力布尔值、回答、工具轨迹、Token 用量与耗时。
//
// 前置：后端已启动（默认 http://127.0.0.1:8080），且 项目配置/openlims-private.yml 或环境变量已配置
//       DeepSeek Key；教师账号密码从 OPENLIMS_TEACHER_PASSWORD 或私有配置文件读取。
// 用法：node 工程脚本/验收脚本/real-ai-smoke.mjs
// 可选环境变量：OPENLIMS_API_URL、OPENLIMS_TEACHER_PASSWORD、OPENLIMS_PRIVATE_FILE、OPENLIMS_ACCEPTANCE_OUT
// 说明：脚本只读设备/知识库，不创建或修改业务数据；但会产生 3 个 AI 验收会话记录（报告末尾列出 ID）。
import fs from 'node:fs'
import path from 'node:path'

const API = (process.env.OPENLIMS_API_URL || 'http://127.0.0.1:8080').replace(/\/+$/, '')
const OUT = path.resolve(process.env.OPENLIMS_ACCEPTANCE_OUT || '.codex-run/acceptance/real-ai')
const PRIVATE_FILE = process.env.OPENLIMS_PRIVATE_FILE || '项目配置/openlims-private.yml'
fs.mkdirSync(OUT, { recursive: true })

let teacherPassword = process.env.OPENLIMS_TEACHER_PASSWORD || ''
if (!teacherPassword) {
  const cfg = fs.readFileSync(PRIVATE_FILE, 'utf8')
  teacherPassword = (cfg.match(/^[ \t]*teacher-password:[ \t]*["']?([^"'\r\n]+)/m) || [])[1]?.trim() || ''
}
if (!teacherPassword) throw new Error('未找到教师密码：请配置 OPENLIMS_TEACHER_PASSWORD 或私有配置文件')

const report = {
  startedAt: new Date().toISOString(),
  api: API,
  checks: [],
  tests: [],
  modelTest: null,
  modelList: null,
  monitor: null,
  failures: [],
}
const pass = (name, ok, detail = '') => {
  report.checks.push({ name, ok: !!ok, detail: String(detail).slice(0, 1200) })
  console.log(`${ok ? 'PASS' : 'FAIL'} | ${name}${detail ? ' | ' + String(detail).slice(0, 400) : ''}`)
}

async function jsonReq(url, { method = 'GET', token, body } = {}) {
  const res = await fetch(API + url, {
    method,
    headers: {
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(token ? { Authorization: 'Bearer ' + token } : {}),
    },
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
    signal: AbortSignal.timeout(60000),
  })
  const text = await res.text()
  let json
  try {
    json = JSON.parse(text)
  } catch {
    json = null
  }
  return { status: res.status, json, text }
}

function parseSse(sseText) {
  const events = []
  for (const block of sseText.split(/\r?\n\r?\n+/)) {
    const lines = block.split(/\r?\n/).filter(Boolean)
    if (!lines.length) continue
    const ev =
      lines
        .find((l) => l.startsWith('event:'))
        ?.slice(6)
        .trim() || 'message'
    const raw = lines
      .filter((l) => l.startsWith('data:'))
      .map((l) => l.slice(5).trim())
      .join('\n')
    let data = raw
    try {
      data = JSON.parse(raw)
    } catch {
      /* keep raw */
    }
    events.push({ event: ev, data })
  }
  return events
}

const login = await jsonReq('/api/v1/auth/login', {
  method: 'POST',
  body: { username: 'teacher', password: teacherPassword },
})
if (login.status !== 200 || !login.json?.data?.accessToken) {
  console.error('LOGIN FAILED', login.status, login.text.slice(0, 400))
  process.exit(1)
}
const token = login.json.data.accessToken
pass('教师账号通过 OpenLIMS 主登录接口登录', true, `account=${login.json.data.account?.username}`)

const models = await jsonReq('/api/v1/ai/models', { token })
const llm = (models.json?.data || []).find((m) => m.modelType === 'LLM' && m.isDefault)
report.modelList = (models.json?.data || []).map((m) => ({
  name: m.name,
  provider: m.provider,
  modelName: m.modelName,
  modelType: m.modelType,
  apiKeyConfigured: m.apiKeyConfigured,
  enabled: m.enabled,
  isDefault: m.isDefault,
}))
pass('默认 LLM 模型处于启用状态', models.status === 200 && !!llm && llm.enabled === true, `model=${llm?.modelName}`)
if (!llm || llm.enabled !== true) {
  console.error('No enabled default LLM; cannot run real-model smoke. See report.')
  report.finishedAt = new Date().toISOString()
  report.failures = report.checks.filter((c) => !c.ok)
  fs.writeFileSync(path.join(OUT, 'real-ai-smoke-report.json'), JSON.stringify(report, null, 2), 'utf8')
  process.exit(1)
}
pass(
  '后端解析到真实 LLM Key（apiKeyConfigured=true，不输出明文）',
  llm?.apiKeyConfigured === true,
  `configured=${llm?.apiKeyConfigured}`,
)
if (llm?.apiKeyConfigured !== true) {
  console.error('Default LLM has no API key configured; configure openlims-private.yml and restart backend.')
  report.finishedAt = new Date().toISOString()
  report.failures = report.checks.filter((c) => !c.ok)
  fs.writeFileSync(path.join(OUT, 'real-ai-smoke-report.json'), JSON.stringify(report, null, 2), 'utf8')
  process.exit(1)
}

const mt = await jsonReq(`/api/v1/admin/ai/models/${llm.id}/test`, { method: 'POST', token })
report.modelTest = { status: mt.status, data: mt.json?.data || null }
pass(
  '管理端“测试连通”调用真实模型成功',
  mt.status === 200 && mt.json?.data?.ok === true,
  `${mt.json?.data?.message} (${mt.json?.data?.latencyMs}ms)`,
)

async function chat(label, message, sessionId = null, businessLabel = '真实模型验收') {
  const started = Date.now()
  const res = await fetch(`${API}/api/v1/ai/chat/stream`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'text/event-stream', Authorization: 'Bearer ' + token },
    body: JSON.stringify({ sessionId, businessType: 'GENERAL', businessId: null, businessLabel, message }),
    signal: AbortSignal.timeout(180000),
  })
  const sseText = await res.text()
  const events = parseSse(sseText)
  fs.writeFileSync(path.join(OUT, `real-ai-smoke-${label}.sse.log`), `HTTP ${res.status}\n${sseText}`, 'utf8')
  const sid = events.find((e) => e.event === 'session')?.data?.id || null
  const toolCalls = events.filter((e) => e.event === 'tool_called').map((e) => e.data)
  const toolRequests = events.filter((e) => e.event === 'tool_call').map((e) => e.data)
  const retrieved = events.find((e) => e.event === 'retrieved')?.data || []
  const done = events.find((e) => e.event === 'done')?.data || null
  const errors = events.filter((e) => e.event === 'error').map((e) => e.data)
  const answer = events
    .filter((e) => e.event === 'msg')
    .map((e) => e.data?.delta || '')
    .join('')
  let persistedAssistant = null
  if (sid) {
    const history = await jsonReq(`/api/v1/ai/sessions/${sid}/messages`, { token })
    const saved = (history.json?.data || []).filter((m) => m.role === 'assistant')
    const last = saved[saved.length - 1]
    if (last) {
      persistedAssistant = {
        promptTokens: last.promptTokens,
        completionTokens: last.completionTokens,
        latencyMs: last.latencyMs,
        modelName: last.modelName,
        contentLength: String(last.content || '').length,
        toolCallNames: (last.toolCalls || []).map((t) => t.toolName),
      }
    }
  }
  const test = {
    label,
    message,
    sessionIdProvided: sessionId,
    returnedSessionId: sid,
    httpStatus: res.status,
    durationMs: Date.now() - started,
    eventNames: events.map((e) => e.event),
    answer,
    retrieved: retrieved.map((r) => ({
      documentTitle: r.documentTitle,
      sectionTitle: r.sectionTitle,
      score: r.score,
      snippet: String(r.snippet || '').slice(0, 240),
    })),
    toolRequests,
    toolCalls: toolCalls.map((t) => ({
      ...t,
      arguments: String(t.arguments || '').slice(0, 500),
      resultSummary: String(t.resultSummary || '').slice(0, 700),
    })),
    done,
    errors,
    persistedAssistant,
  }
  report.tests.push(test)
  console.log(`\n=== ${label} | HTTP ${res.status} | ${test.durationMs}ms | session=${sid} ===`)
  console.log('events:', test.eventNames.join(','))
  console.log(
    'retrieved:',
    test.retrieved.length,
    test.retrieved.map((r) => `${r.documentTitle}#${r.sectionTitle}(${r.score})`).join(' | '),
  )
  console.log('tools:', test.toolCalls.map((t) => `${t.toolName} success=${t.success}`).join(' ; '))
  console.log('answer:', answer.slice(0, 900))
  console.log('persisted:', JSON.stringify(persistedAssistant))
  if (errors.length) console.log('errors:', JSON.stringify(errors).slice(0, 500))
  return test
}

// 1) 普通真实 LLM 对话（SSE）。
const t1 = await chat(
  'chat',
  '你好，你是 OpenLIMS 的实验室智能助手。请用一句简洁中文说明你能帮我做什么，不要调用工具。',
)
pass(
  'SSE 普通对话 HTTP 200 且以 session/done 正常结束',
  t1.httpStatus === 200 && !!t1.returnedSessionId && !!t1.done && t1.errors.length === 0,
  `done latency=${t1.done?.latencyMs}ms`,
)
pass('真实模型返回非空文本回答', t1.answer.trim().length > 10, `chars=${t1.answer.trim().length}`)
pass(
  '真实调用返回的 token 用量已持久化到消息记录',
  Number(t1.persistedAssistant?.promptTokens) > 0 && Number(t1.persistedAssistant?.completionTokens) > 0,
  `prompt=${t1.persistedAssistant?.promptTokens} completion=${t1.persistedAssistant?.completionTokens}`,
)

// 2) 同一会话内真实工具调用（只读设备查询）。
const t2 = await chat(
  'tool',
  '请调用 query_equipment_status 工具查询当前全部设备，然后用中文简洁告诉我：设备总数、可用/借出/维修/报废各有多少台。请不要编造数据，要基于工具结果。',
  t1.returnedSessionId,
  '真实模型工具验收',
)
const calledNames = t2.toolCalls.map((t) => t.toolName)
pass(
  '真实模型发起工具调用',
  t2.toolRequests.length > 0 && calledNames.length > 0,
  `tool_call=${t2.toolRequests.map((t) => t.toolName).join(',')} | tool_called=${calledNames.join(',')}`,
)
pass(
  'query_equipment_status 执行成功',
  t2.toolCalls.some((t) => t.toolName === 'query_equipment_status' && t.success === true),
  t2.toolCalls.map((t) => `${t.toolName}:${t.success}`).join(','),
)
pass(
  '工具调用后模型返回最终文本',
  t2.answer.trim().length > 10 && t2.errors.length === 0,
  `chars=${t2.answer.trim().length} prompt=${t2.done?.promptTokens} completion=${t2.done?.completionTokens}`,
)
pass(
  '工具轮次返还的 token 用量已持久化到消息记录',
  Number(t2.persistedAssistant?.promptTokens) > 0 && Number(t2.persistedAssistant?.completionTokens) > 0,
  `prompt=${t2.persistedAssistant?.promptTokens} completion=${t2.persistedAssistant?.completionTokens}`,
)
// 设备总数随业务数据变化（验收数据会新增测试设备），因此从模型回答中解析数量，不硬编码 8/9。
const countMatch = t2.answer.match(/设备总数[^0-9]{0,12}(\d+)/)
const mentioned = ['可用', '借出', '维修', '报废'].filter((k) => t2.answer.includes(k))
pass(
  '最终回答基于实时台账给出设备总数与状态统计',
  !!countMatch && Number(countMatch[1]) >= 1 && mentioned.length >= 3,
  `count=${countMatch?.[1] || 'n/a'} matched=${mentioned.join(',')}`,
)

// 3) 真实知识库问答；未配置向量模型 Key 时走词项降级召回。
const t3 = await chat(
  'kb',
  '根据实验室知识库，4S 锂电池在最大充电倍率、充电上限电压、以及存放超过 48 小时后的存储电压分别是多少？请引用文档名称回答。',
  null,
  '真实模型知识库验收',
)
pass(
  '知识库问题触发检索事件（无向量 Key 时走词项降级）',
  t3.httpStatus === 200 && t3.retrieved.length > 0,
  `retrieved=${t3.retrieved.length}: ${t3.retrieved.map((r) => r.documentTitle).join(' | ')}`,
)
pass(
  '知识库问答返回非空回答且无错误事件',
  t3.answer.trim().length > 10 && t3.errors.length === 0,
  `chars=${t3.answer.trim().length}`,
)
pass(
  '知识库轮次返还的 token 用量已持久化到消息记录',
  Number(t3.persistedAssistant?.promptTokens) > 0 && Number(t3.persistedAssistant?.completionTokens) > 0,
  `prompt=${t3.persistedAssistant?.promptTokens} completion=${t3.persistedAssistant?.completionTokens}`,
)

const monitor = await jsonReq('/api/v1/admin/ai/monitor', { token })
const m = monitor.json?.data || {}
report.monitor = m
pass(
  '管理端 AI 监控统计到真实调用、token 与工具/知识库命中',
  monitor.status === 200 &&
    m.totalCalls >= 3 &&
    m.failedCalls === 0 &&
    m.totalPromptTokens > 0 &&
    m.totalCompletionTokens > 0 &&
    m.totalToolInvocations >= 1 &&
    m.totalKbInvocations >= 2,
  `calls=${m.totalCalls} success=${m.successCalls} prompt=${m.totalPromptTokens} completion=${m.totalCompletionTokens} tools=${m.totalToolInvocations} kb=${m.totalKbInvocations} avg=${m.avgLatencyMs}ms`,
)

report.finishedAt = new Date().toISOString()
report.failures = report.checks.filter((c) => !c.ok)
report.sessionsToClean = report.tests.map((t) => t.returnedSessionId).filter(Boolean)
fs.writeFileSync(path.join(OUT, 'real-ai-smoke-report.json'), JSON.stringify(report, null, 2), 'utf8')
console.log(
  `\nSUMMARY total=${report.checks.length} passed=${report.checks.length - report.failures.length} failed=${report.failures.length}`,
)
console.log('REPORT=' + path.join(OUT, 'real-ai-smoke-report.json'))
console.log('SESSIONS_TO_CLEAN=' + report.sessionsToClean.join(','))
if (report.failures.length) process.exitCode = 2
