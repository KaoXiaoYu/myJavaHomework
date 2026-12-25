/**
 * OpenLIMS 设备 / 借用 / 维修 / 耗材接口。
 * 覆盖旧门户 `src/services/equipmentAiApi.js` 中设备相关全部能力，
 * 并对接若依后端 `ruoyi-openlims` 的 EquipmentController / AdminEquipmentController。
 */
import { request } from './request'

const EQUIPMENT = '/api/v1/equipment'
const ADMIN_EQUIPMENT = '/api/v1/admin/equipment'

/* ---------------- 设备台账 ---------------- */

/** 设备台账列表：params { keyword, status, category } */
export function listEquipments(params = {}, options = {}) {
  return request(`${EQUIPMENT}`, {
    method: 'GET',
    query: {
      keyword: params.keyword || undefined,
      status: params.status || undefined,
      category: params.category || undefined
    },
    ...options
  })
}

/** 设备详情：{ equipment, recentBorrows, recentTickets, operationLogs } */
export function getEquipmentDetail(equipmentId, options = {}) {
  return request(`${EQUIPMENT}/${encodeURIComponent(equipmentId)}`, { method: 'GET', ...options })
}

/** 设备统计（Overview）：仪表盘/统计视图数据源 */
export function getEquipmentStats(options = {}) {
  return request(`${EQUIPMENT}/stats`, { method: 'GET', ...options })
}

/** 新增设备（管理员） */
export function createEquipment(payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}`, { method: 'POST', body: payload, ...options })
}

/** 编辑设备（管理员） */
export function updateEquipment(equipmentId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/${encodeURIComponent(equipmentId)}`, { method: 'PUT', body: payload, ...options })
}

/** 报废设备（管理员）：reason 为报废原因 */
export function scrapEquipment(equipmentId, reason, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/${encodeURIComponent(equipmentId)}/scrap`, { method: 'POST', body: { reason }, ...options })
}

/* ---------------- 借用 ---------------- */

/** 借用记录：all=false 仅本人的；all=true 全部（管理员审批视角） */
export function listBorrows(all = false, options = {}) {
  return request(`${EQUIPMENT}/borrows`, { method: 'GET', query: { all: all ? 'true' : 'false' }, ...options })
}

/** 提交借用申请：{ equipmentId, purpose, expectedReturnDate } */
export function createBorrow(payload, options = {}) {
  return request(`${EQUIPMENT}/borrows`, { method: 'POST', body: payload, ...options })
}

/** 撤回本人待审批的借用申请 */
export function cancelBorrow(borrowId, options = {}) {
  return request(`${EQUIPMENT}/borrows/${encodeURIComponent(borrowId)}/cancel`, { method: 'POST', ...options })
}

/** 管理员审批借用：{ approved: boolean, comment } */
export function reviewBorrow(borrowId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/borrows/${encodeURIComponent(borrowId)}/review`, { method: 'POST', body: payload, ...options })
}

/** 管理员发放设备（已通过 → 借出中） */
export function checkoutBorrow(borrowId, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/borrows/${encodeURIComponent(borrowId)}/checkout`, { method: 'POST', ...options })
}

/** 管理员登记归还：{ condition: 'INTACT' | 'ABNORMAL', note } */
export function returnBorrow(borrowId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/borrows/${encodeURIComponent(borrowId)}/return`, { method: 'POST', body: payload, ...options })
}

/* ---------------- 维修工单 ---------------- */

/** 维修工单：all=false 仅本人上报的；all=true 全部（管理员视角） */
export function listMaintenanceTickets(all = false, options = {}) {
  return request(`${EQUIPMENT}/tickets`, { method: 'GET', query: { all: all ? 'true' : 'false' }, ...options })
}

/** 提交维修工单：{ equipmentId, title, faultDescription, urgency, aiDiagnosis? } */
export function createMaintenanceTicket(payload, options = {}) {
  return request(`${EQUIPMENT}/tickets`, { method: 'POST', body: payload, ...options })
}

/** 管理员受理/驳回工单：{ approved: boolean, comment, assigneeUsername? } */
export function reviewMaintenanceTicket(ticketId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/tickets/${encodeURIComponent(ticketId)}/review`, { method: 'POST', body: payload, ...options })
}

/** 管理员开始维修：assigneeUsername 可选 */
export function startMaintenanceTicket(ticketId, assigneeUsername, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/tickets/${encodeURIComponent(ticketId)}/start`, {
    method: 'POST',
    query: { assigneeUsername: assigneeUsername || undefined },
    ...options
  })
}

/** 管理员登记维修结果：{ resolutionNote, consumableId?, consumableQuantity? } */
export function resolveMaintenanceTicket(ticketId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/tickets/${encodeURIComponent(ticketId)}/resolve`, { method: 'POST', body: payload, ...options })
}

/** 管理员验收关闭工单：note 为验收备注 */
export function closeMaintenanceTicket(ticketId, note, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/tickets/${encodeURIComponent(ticketId)}/close`, { method: 'POST', body: { note }, ...options })
}

/* ---------------- 耗材 ---------------- */

/** 耗材库存列表：params { keyword, lowStockOnly } */
export function listConsumables(params = {}, options = {}) {
  return request(`${EQUIPMENT}/consumables`, {
    method: 'GET',
    query: {
      keyword: params.keyword || undefined,
      lowStockOnly: params.lowStockOnly ? 'true' : undefined
    },
    ...options
  })
}

/** 新增耗材（管理员） */
export function createConsumable(payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/consumables`, { method: 'POST', body: payload, ...options })
}

/** 编辑耗材基础信息（管理员，不直接改库存数量） */
export function updateConsumable(consumableId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/consumables/${encodeURIComponent(consumableId)}`, { method: 'PUT', body: payload, ...options })
}

/**
 * 耗材库存变动（管理员）：
 * { logType: 'INBOUND' | 'OUTBOUND' | 'MAINTENANCE_USE' | 'ADJUSTMENT', quantity, reason, relatedTicketId? }
 */
export function adjustConsumableStock(consumableId, payload, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/consumables/${encodeURIComponent(consumableId)}/adjust`, {
    method: 'POST',
    body: payload,
    ...options
  })
}

/** 耗材流水：consumableId 可选，缺省查全部 */
export function listStockLogs(consumableId, options = {}) {
  return request(`${EQUIPMENT}/consumables/logs`, {
    method: 'GET',
    query: { consumableId: consumableId || undefined },
    ...options
  })
}

/* ---------------- 设备操作审计（管理员） ---------------- */

/** 设备/借用/维修/耗材全局操作日志（管理员） */
export function listEquipmentLogs(params = {}, options = {}) {
  return request(`${ADMIN_EQUIPMENT}/logs`, { method: 'GET', query: params || {}, ...options })
}

export default {
  listEquipments,
  getEquipmentDetail,
  getEquipmentStats,
  createEquipment,
  updateEquipment,
  scrapEquipment,
  listBorrows,
  createBorrow,
  cancelBorrow,
  reviewBorrow,
  checkoutBorrow,
  returnBorrow,
  listMaintenanceTickets,
  createMaintenanceTicket,
  reviewMaintenanceTicket,
  startMaintenanceTicket,
  resolveMaintenanceTicket,
  closeMaintenanceTicket,
  listConsumables,
  createConsumable,
  updateConsumable,
  adjustConsumableStock,
  listStockLogs,
  listEquipmentLogs
}
