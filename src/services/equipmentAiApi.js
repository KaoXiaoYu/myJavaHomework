import { apiBaseUrl, apiRequest, authState, formRequest } from './authApi'

// ---------- 设备台账 / 借用 / 维修 / 耗材 ----------

export function listEquipments(params = {}) {
  const query = new URLSearchParams()
  if (params.keyword) query.set('keyword', params.keyword)
  if (params.status) query.set('status', params.status)
  if (params.category) query.set('category', params.category)
  const suffix = query.toString() ? `?${query.toString()}` : ''
  return apiRequest(`/api/v1/equipment${suffix}`)
}

export function getEquipmentDetail(equipmentId) {
  return apiRequest(`/api/v1/equipment/${equipmentId}`)
}

export function getEquipmentStats() {
  return apiRequest('/api/v1/equipment/stats')
}

export function createEquipment(payload) {
  return apiRequest('/api/v1/admin/equipment', { method: 'POST', body: payload })
}

export function updateEquipment(equipmentId, payload) {
  return apiRequest(`/api/v1/admin/equipment/${equipmentId}`, { method: 'PUT', body: payload })
}

export function scrapEquipment(equipmentId, reason) {
  return apiRequest(`/api/v1/admin/equipment/${equipmentId}/scrap`, { method: 'POST', body: { reason } })
}

export function listBorrows(all = false) {
  return apiRequest(`/api/v1/equipment/borrows?all=${all ? 'true' : 'false'}`)
}

export function createBorrow(payload) {
  return apiRequest('/api/v1/equipment/borrows', { method: 'POST', body: payload })
}

export function cancelBorrow(borrowId) {
  return apiRequest(`/api/v1/equipment/borrows/${borrowId}/cancel`, { method: 'POST' })
}

export function reviewBorrow(borrowId, payload) {
  return apiRequest(`/api/v1/admin/equipment/borrows/${borrowId}/review`, { method: 'POST', body: payload })
}

export function checkoutBorrow(borrowId) {
  return apiRequest(`/api/v1/admin/equipment/borrows/${borrowId}/checkout`, { method: 'POST' })
}

export function returnBorrow(borrowId, payload) {
  return apiRequest(`/api/v1/admin/equipment/borrows/${borrowId}/return`, { method: 'POST', body: payload })
}

export function listMaintenanceTickets(all = false) {
  return apiRequest(`/api/v1/equipment/tickets?all=${all ? 'true' : 'false'}`)
}

export function createMaintenanceTicket(payload) {
  return apiRequest('/api/v1/equipment/tickets', { method: 'POST', body: payload })
}

export function reviewMaintenanceTicket(ticketId, payload) {
  return apiRequest(`/api/v1/admin/equipment/tickets/${ticketId}/review`, { method: 'POST', body: payload })
}

export function startMaintenanceTicket(ticketId, assigneeUsername) {
  const suffix = assigneeUsername ? `?assigneeUsername=${encodeURIComponent(assigneeUsername)}` : ''
  return apiRequest(`/api/v1/admin/equipment/tickets/${ticketId}/start${suffix}`, { method: 'POST' })
}

export function resolveMaintenanceTicket(ticketId, payload) {
  return apiRequest(`/api/v1/admin/equipment/tickets/${ticketId}/resolve`, { method: 'POST', body: payload })
}

export function closeMaintenanceTicket(ticketId, note) {
  return apiRequest(`/api/v1/admin/equipment/tickets/${ticketId}/close`, { method: 'POST', body: { note } })
}

export function listConsumables(params = {}) {
  const query = new URLSearchParams()
  if (params.keyword) query.set('keyword', params.keyword)
  if (params.lowStockOnly) query.set('lowStockOnly', 'true')
  const suffix = query.toString() ? `?${query.toString()}` : ''
  return apiRequest(`/api/v1/equipment/consumables${suffix}`)
}

export function createConsumable(payload) {
  return apiRequest('/api/v1/admin/equipment/consumables', { method: 'POST', body: payload })
}

export function adjustConsumableStock(consumableId, payload) {
  return apiRequest(`/api/v1/admin/equipment/consumables/${consumableId}/adjust`, { method: 'POST', body: payload })
}

export function listStockLogs(consumableId) {
  const suffix = consumableId ? `?consumableId=${consumableId}` : ''
  return apiRequest(`/api/v1/equipment/consumables/logs${suffix}`)
}

// ---------- AI 模型 / 知识库 / 技能 / 监控 ----------

export function listAiModels(admin = false) {
  return apiRequest(admin ? '/api/v1/admin/ai/models' : '/api/v1/ai/models')
}

export function createAiModel(payload) {
  return apiRequest('/api/v1/admin/ai/models', { method: 'POST', body: payload })
}

export function updateAiModel(modelId, payload) {
  return apiRequest(`/api/v1/admin/ai/models/${modelId}`, { method: 'PUT', body: payload })
}

export function setDefaultAiModel(modelId) {
  return apiRequest(`/api/v1/admin/ai/models/${modelId}/default`, { method: 'POST' })
}

export function testAiModel(modelId) {
  return apiRequest(`/api/v1/admin/ai/models/${modelId}/test`, { method: 'POST' })
}

export function listKnowledgeBases(admin = true) {
  return apiRequest(admin ? '/api/v1/admin/ai/knowledge-bases' : '/api/v1/ai/knowledge-bases')
}

export function createKnowledgeBase(payload) {
  return apiRequest('/api/v1/admin/ai/knowledge-bases', { method: 'POST', body: payload })
}

export function listKbDocuments(kbId) {
  return apiRequest(`/api/v1/admin/ai/knowledge-bases/${kbId}/documents`)
}

export function listDocumentSegments(documentId) {
  return apiRequest(`/api/v1/admin/ai/documents/${documentId}/segments`)
}

export function addKbDocument(kbId, payload) {
  return apiRequest(`/api/v1/admin/ai/knowledge-bases/${kbId}/documents`, { method: 'POST', body: payload })
}

export function uploadKbDocument(kbId, file, title) {
  const body = new FormData()
  body.append('file', file)
  if (title) body.append('title', title)
  return formRequest(`/api/v1/admin/ai/knowledge-bases/${kbId}/documents/upload`, { method: 'POST', body })
}

export function toggleKbDocument(documentId, enabled) {
  return apiRequest(`/api/v1/admin/ai/documents/${documentId}/enabled`, { method: 'PATCH', body: { enabled } })
}

export function deleteKbDocument(documentId) {
  return apiRequest(`/api/v1/admin/ai/documents/${documentId}`, { method: 'DELETE' })
}

export function searchKnowledgeBase(payload) {
  return apiRequest('/api/v1/ai/knowledge-bases/search', { method: 'POST', body: payload })
}

export function listAiSkills(admin = false) {
  return apiRequest(admin ? '/api/v1/admin/ai/skills' : '/api/v1/ai/skills')
}

export function createAiSkill(payload) {
  return apiRequest('/api/v1/admin/ai/skills', { method: 'POST', body: payload })
}

export function updateAiSkill(skillId, payload) {
  return apiRequest(`/api/v1/admin/ai/skills/${skillId}`, { method: 'PUT', body: payload })
}

export function deleteAiSkill(skillId) {
  return apiRequest(`/api/v1/admin/ai/skills/${skillId}`, { method: 'DELETE' })
}

export function getAiMonitor() {
  return apiRequest('/api/v1/admin/ai/monitor')
}

// ---------- AI 业务绑定会话与 SSE 流式对话 ----------

export function bindAiSession(businessType, businessId, businessLabel) {
  const query = new URLSearchParams()
  query.set('businessType', businessType || 'GENERAL')
  if (businessId) query.set('businessId', businessId)
  if (businessLabel) query.set('businessLabel', businessLabel)
  return apiRequest(`/api/v1/ai/sessions/bind?${query.toString()}`, { method: 'POST' })
}

export function listAiSessionMessages(sessionId) {
  return apiRequest(`/api/v1/ai/sessions/${sessionId}/messages`)
}

export async function streamAiChat(payload, handlers = {}) {
  const response = await fetch(`${apiBaseUrl}/api/v1/ai/chat/stream`, {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
      ...(authState.token ? { Authorization: `Bearer ${authState.token}` } : {}),
    },
    body: JSON.stringify(payload),
  })
  if (!response.ok || !response.body) {
    const err = await response.json().catch(() => null)
    throw new Error(err?.message || `智能体请求失败（HTTP ${response.status}）`)
  }

  const reader = response.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let currentEvent = 'message'

  while (true) {
    const { done, value } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true })
    const lines = buffer.split(/\r?\n/)
    buffer = lines.pop() ?? ''

    for (const rawLine of lines) {
      const line = rawLine.trimEnd()
      if (!line) {
        currentEvent = 'message'
        continue
      }
      if (line.startsWith('event:')) {
        currentEvent = line.slice(6).trim()
      } else if (line.startsWith('data:')) {
        const rawData = line.slice(5).trim()
        if (!rawData) continue
        try {
          const parsed = JSON.parse(rawData)
          handlers.onEvent?.(currentEvent, parsed)
        } catch {
          handlers.onEvent?.(currentEvent, rawData)
        }
      }
    }
  }
}
