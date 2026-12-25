/**
 * OpenLIMS AI 能力接口。
 * 覆盖旧门户 `src/services/equipmentAiApi.js` 中 AI 相关全部能力：
 * 模型 / 知识库 / 文档 / 技能 / 检索 / 监控 / 会话绑定 / 消息 / SSE 流式对话。
 */
import { request, streamRequest } from './request'

const AI = '/api/v1/ai'
const ADMIN_AI = '/api/v1/admin/ai'

/* ---------------- 模型 ---------------- */

/** 模型列表：admin=false 取启用模型（助手用），admin=true 取全部（管理台用） */
export function listAiModels(admin = false, options = {}) {
  return request(admin ? `${ADMIN_AI}/models` : `${AI}/models`, { method: 'GET', ...options })
}

export function createAiModel(payload, options = {}) {
  return request(`${ADMIN_AI}/models`, { method: 'POST', body: payload, ...options })
}

export function updateAiModel(modelId, payload, options = {}) {
  return request(`${ADMIN_AI}/models/${encodeURIComponent(modelId)}`, { method: 'PUT', body: payload, ...options })
}

export function setDefaultAiModel(modelId, options = {}) {
  return request(`${ADMIN_AI}/models/${encodeURIComponent(modelId)}/default`, { method: 'POST', ...options })
}

/** 测试模型连通性（后端使用已保存的 Key/环境变量，不需要前端填写 Key） */
export function testAiModel(modelId, options = {}) {
  return request(`${ADMIN_AI}/models/${encodeURIComponent(modelId)}/test`, { method: 'POST', ...options })
}

/* ---------------- 知识库 ---------------- */

export function listKnowledgeBases(admin = true, options = {}) {
  return request(admin ? `${ADMIN_AI}/knowledge-bases` : `${AI}/knowledge-bases`, { method: 'GET', ...options })
}

export function createKnowledgeBase(payload, options = {}) {
  return request(`${ADMIN_AI}/knowledge-bases`, { method: 'POST', body: payload, ...options })
}

export function listKbDocuments(kbId, options = {}) {
  return request(`${ADMIN_AI}/knowledge-bases/${encodeURIComponent(kbId)}/documents`, { method: 'GET', ...options })
}

export function listDocumentSegments(documentId, options = {}) {
  return request(`${ADMIN_AI}/documents/${encodeURIComponent(documentId)}/segments`, { method: 'GET', ...options })
}

/** 快速录入 Markdown 文本文档：{ title, fileName?, content } */
export function addKbDocument(kbId, payload, options = {}) {
  return request(`${ADMIN_AI}/knowledge-bases/${encodeURIComponent(kbId)}/documents`, { method: 'POST', body: payload, ...options })
}

/** 上传文件文档（multipart）：file + 可选 title */
export function uploadKbDocument(kbId, file, title, options = {}) {
  const formData = new FormData()
  formData.append('file', file)
  if (title) formData.append('title', title)
  return request(`${ADMIN_AI}/knowledge-bases/${encodeURIComponent(kbId)}/documents/upload`, {
    method: 'POST',
    body: formData,
    ...options
  })
}

/** 启用/下线文档：enabled=true 上线，false 下线（下线后立即退出检索） */
export function toggleKbDocument(documentId, enabled, options = {}) {
  return request(`${ADMIN_AI}/documents/${encodeURIComponent(documentId)}/enabled`, {
    method: 'PATCH',
    body: { enabled: Boolean(enabled) },
    ...options
  })
}

export function deleteKbDocument(documentId, options = {}) {
  return request(`${ADMIN_AI}/documents/${encodeURIComponent(documentId)}`, { method: 'DELETE', ...options })
}

/** 知识库命中测试：{ query, kbId?, topK?, minScore? } → RetrievedChunk[] */
export function searchKnowledgeBase(payload, options = {}) {
  return request(`${AI}/knowledge-bases/search`, { method: 'POST', body: payload, ...options })
}

/* ---------------- 技能 ---------------- */

export function listAiSkills(admin = false, options = {}) {
  return request(admin ? `${ADMIN_AI}/skills` : `${AI}/skills`, { method: 'GET', ...options })
}

/** 技能 SOP：{ skillName, displayTitle, description, content, enabled? } */
export function createAiSkill(payload, options = {}) {
  return request(`${ADMIN_AI}/skills`, { method: 'POST', body: payload, ...options })
}

export function updateAiSkill(skillId, payload, options = {}) {
  return request(`${ADMIN_AI}/skills/${encodeURIComponent(skillId)}`, { method: 'PUT', body: payload, ...options })
}

export function deleteAiSkill(skillId, options = {}) {
  return request(`${ADMIN_AI}/skills/${encodeURIComponent(skillId)}`, { method: 'DELETE', ...options })
}

/* ---------------- 监控 ---------------- */

export function getAiMonitor(options = {}) {
  return request(`${ADMIN_AI}/monitor`, { method: 'GET', ...options })
}

/* ---------------- 会话 / 消息 / SSE ---------------- */

/** 我的会话列表（按更新时间倒序） */
export function listAiSessions(options = {}) {
  return request(`${AI}/sessions`, { method: 'GET', ...options })
}

/**
 * 绑定业务会话：
 * - businessId 非空：复用同 owner + 业务类型 + businessId 的最近会话；
 * - businessId 为空（GENERAL）：每次新建一个 GENERAL 会话。
 */
export function bindAiSession(businessType, businessId, businessLabel, options = {}) {
  return request(`${AI}/sessions/bind`, {
    method: 'POST',
    query: {
      businessType: businessType || 'GENERAL',
      businessId: businessId || undefined,
      businessLabel: businessLabel || undefined
    },
    ...options
  })
}

/** 会话历史消息（ChatMessageView[]） */
export function listAiSessionMessages(sessionId, options = {}) {
  return request(`${AI}/sessions/${encodeURIComponent(sessionId)}/messages`, { method: 'GET', ...options })
}

/**
 * SSE 流式对话。后端事件（named SSE events）：
 *  - session     ChatSessionView
 *  - retrieved   RetrievedChunk[]
 *  - tool_call   { toolName, arguments(JSON 字符串) }
 *  - tool_called ToolCallRecord { toolName, arguments, resultSummary, success, durationMs }
 *  - msg         { delta }
 *  - done        { sessionId, messageId, modelName, latencyMs }
 *  - error       { message }
 *
 * @param {object} payload { sessionId?, businessType?, businessId?, businessLabel?, modelId?, message }
 * @param {{onEvent?: Function, onOpen?: Function, onDone?: Function, onComplete?: Function}} handlers
 * @param {{signal?: AbortSignal, silentError?: boolean}} [options]
 */
export function streamAiChat(payload, handlers = {}, options = {}) {
  return streamRequest(`${AI}/chat/stream`, payload, handlers, { silentError: true, ...options })
}

export default {
  listAiModels,
  createAiModel,
  updateAiModel,
  setDefaultAiModel,
  testAiModel,
  listKnowledgeBases,
  createKnowledgeBase,
  listKbDocuments,
  listDocumentSegments,
  addKbDocument,
  uploadKbDocument,
  toggleKbDocument,
  deleteKbDocument,
  searchKnowledgeBase,
  listAiSkills,
  createAiSkill,
  updateAiSkill,
  deleteAiSkill,
  getAiMonitor,
  listAiSessions,
  bindAiSession,
  listAiSessionMessages,
  streamAiChat
}
