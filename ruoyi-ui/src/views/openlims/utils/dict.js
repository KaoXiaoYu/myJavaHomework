/**
 * OpenLIMS 前端通用字典 / 格式化工具（仅被 views/openlims 下页面使用）。
 * 枚举值以后端 EquipmentEnums / AiEnums 为准，此处的 label 与旧门户保持一致。
 */

/* ------------------------------ 设备 / 借用 / 维修 / 耗材 ------------------------------ */

export const EQUIPMENT_CATEGORIES = [
  { value: 'DRONE', label: '无人机平台', tagType: 'primary' },
  { value: 'INSTRUMENT', label: '测试仪器', tagType: 'success' },
  { value: 'WORKBENCH', label: '实验台·电源', tagType: 'info' },
  { value: 'SENSOR', label: '传感器·相机', tagType: 'warning' },
  { value: 'FABRICATION', label: '3D打印·加工', tagType: 'danger' },
  { value: 'GENERAL', label: '通用设备', tagType: 'info' }
]

export const EQUIPMENT_STATUSES = [
  { value: 'AVAILABLE', label: '在库可借', tagType: 'success' },
  { value: 'BORROWED', label: '借出中', tagType: 'warning' },
  { value: 'MAINTENANCE', label: '维修中', tagType: 'danger' },
  { value: 'SCRAPPED', label: '已报废', tagType: 'info' }
]

export const BORROW_STATUSES = [
  { value: 'SUBMITTED', label: '待审批', tagType: 'warning' },
  { value: 'APPROVED', label: '已通过待领用', tagType: 'primary' },
  { value: 'BORROWED', label: '已领用', tagType: 'warning' },
  { value: 'RETURNED', label: '已归还', tagType: 'success' },
  { value: 'REJECTED', label: '已驳回', tagType: 'danger' },
  { value: 'CANCELLED', label: '已撤回', tagType: 'info' }
]

export const RETURN_CONDITIONS = [
  { value: 'INTACT', label: '完好归还', tagType: 'success' },
  { value: 'ABNORMAL', label: '异常需维修', tagType: 'danger' }
]

export const MAINTENANCE_STATUSES = [
  { value: 'PENDING_REVIEW', label: '待确认', tagType: 'warning' },
  { value: 'OPEN', label: '待维修', tagType: 'danger' },
  { value: 'IN_PROGRESS', label: '维修中', tagType: 'primary' },
  { value: 'RESOLVED', label: '已修复待验收', tagType: 'success' },
  { value: 'CLOSED', label: '已验收关闭', tagType: 'info' },
  { value: 'REJECTED', label: '已驳回', tagType: 'info' }
]

export const MAINTENANCE_URGENCIES = [
  { value: 'LOW', label: '低', tagType: 'info' },
  { value: 'MEDIUM', label: '中', tagType: 'primary' },
  { value: 'HIGH', label: '高', tagType: 'warning' },
  { value: 'URGENT', label: '紧急', tagType: 'danger' }
]

export const STOCK_LOG_TYPES = [
  { value: 'INBOUND', label: '入库', tagType: 'success' },
  { value: 'OUTBOUND', label: '出库', tagType: 'warning' },
  { value: 'MAINTENANCE_USE', label: '维修领用', tagType: 'primary' },
  { value: 'ADJUSTMENT', label: '盘点调整', tagType: 'info' }
]

/** 手工调整库存时可选的动作类型（维修领用由工单解决流程自动产生） */
export const STOCK_ADJUST_TYPES = [
  { value: 'INBOUND', label: '入库' },
  { value: 'OUTBOUND', label: '出库' },
  { value: 'ADJUSTMENT', label: '盘点调整（正数盘盈 / 负数盘亏）' }
]

export const CONSUMABLE_CATEGORIES = ['电子耗材', '机械耗材', '工具耗材', '实验耗材', '防护耗材', '其他']

/* ------------------------------ AI 平台 ------------------------------ */

export const MODEL_PROVIDERS = [
  { value: 'DEEPSEEK', label: 'DeepSeek' },
  { value: 'QWEN', label: '通义千问 (DashScope)' },
  { value: 'OPENAI_COMPATIBLE', label: 'OpenAI 兼容接口' }
]

export const MODEL_TYPES = [
  { value: 'LLM', label: '对话模型 (LLM)' },
  { value: 'EMBEDDING', label: '向量模型 (Embedding)' }
]

export const SKILL_SOURCES = [
  { value: 'FILE', label: '文件导入' },
  { value: 'MANUAL', label: '手工维护' }
]

export const BUSINESS_TYPES = [
  { value: 'GENERAL', label: '通用助手' },
  { value: 'EQUIPMENT', label: '设备台账' },
  { value: 'BORROWING', label: '借用申请' },
  { value: 'MAINTENANCE', label: '维修工单' },
  { value: 'CONSUMABLE', label: '耗材库存' }
]

export const AI_TOOL_LABELS = {
  activate_skill: '激活技能 SOP',
  query_equipment_status: '查询设备状态',
  get_equipment_detail: '查看设备详情',
  query_consumable_inventory: '查询耗材库存',
  create_maintenance_ticket: '代建维修工单',
  create_borrow_request: '代建借用申请',
  query_my_equipment_requests: '查询我的申请'
}

/** 模型供应商预设 */
export const MODEL_PRESETS = {
  DEEPSEEK: {
    name: 'DeepSeek 自定义配置',
    provider: 'DEEPSEEK',
    modelType: 'LLM',
    baseUrl: 'https://api.deepseek.com/v1',
    modelName: 'deepseek-chat',
    envKeyName: 'DEEPSEEK_API_KEY',
    temperature: 0.3,
    maxTokens: 2048
  },
  QWEN: {
    name: '通义千问自定义配置',
    provider: 'QWEN',
    modelType: 'LLM',
    baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
    modelName: 'qwen-plus',
    envKeyName: 'DASHSCOPE_API_KEY',
    temperature: 0.3,
    maxTokens: 2048
  }
}

/** 模型表单默认值 */
export function defaultModelForm() {
  return {
    name: '',
    provider: 'DEEPSEEK',
    modelType: 'LLM',
    baseUrl: 'https://api.deepseek.com/v1',
    modelName: 'deepseek-chat',
    apiKey: '',
    envKeyName: 'DEEPSEEK_API_KEY',
    temperature: 0.3,
    maxTokens: 2048,
    enabled: true
  }
}

/** 技能表单默认值 */
export function defaultSkillForm() {
  return {
    skillName: '',
    displayTitle: '',
    description: '',
    content: '',
    enabled: true
  }
}

/* ------------------------------ 查询工具 ------------------------------ */

export function labelOf(options, value, fallback = '—') {
  if (value === null || value === undefined || value === '') return fallback
  const hit = (options || []).find((o) => o.value === value)
  return hit ? hit.label : String(value)
}

export function tagTypeOf(options, value, fallback = 'info') {
  const hit = (options || []).find((o) => o.value === value)
  return hit && hit.tagType ? hit.tagType : fallback
}

/* ------------------------------ 日期 / 时间 ------------------------------ */

function pad2(n) {
  return n < 10 ? `0${n}` : `${n}`
}

function toDate(value) {
  if (value === null || value === undefined || value === '') return null
  if (value instanceof Date) return Number.isNaN(value.getTime()) ? null : value
  if (Array.isArray(value)) {
    // 兼容 Jackson 数组形式 [year, month(1-12), day, hour, minute, second, nano]
    const [y, mo, d, h = 0, mi = 0, s = 0] = value
    if (!y || !mo || !d) return null
    const date = new Date(y, mo - 1, d, h, mi, s)
    return Number.isNaN(date.getTime()) ? null : date
  }
  if (typeof value === 'number') {
    const ms = value < 1e12 ? value * 1000 : value
    const date = new Date(ms)
    return Number.isNaN(date.getTime()) ? null : date
  }
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? null : date
}

/** 格式化为 YYYY-MM-DD HH:mm（本地时区），无效值原样返回或 '—' */
export function formatDateTime(value, fallback = '—') {
  const date = toDate(value)
  if (!date) return value ? String(value) : fallback
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())} ${pad2(date.getHours())}:${pad2(date.getMinutes())}`
}

/** 格式化为 YYYY-MM-DD */
export function formatDate(value, fallback = '—') {
  const date = toDate(value)
  if (!date) return value ? String(value) : fallback
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
}

/** 格式化为 HH:mm */
export function formatTime(value, fallback = '') {
  const date = toDate(value)
  if (!date) return fallback
  return `${pad2(date.getHours())}:${pad2(date.getMinutes())}`
}

/** 今天往后 n 天的本地日期 YYYY-MM-DD */
export function dateAfterDays(days = 0) {
  const date = new Date()
  date.setDate(date.getDate() + days)
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`
}

/** 相对时间（会话列表用）：刚刚 / x 分钟前 / x 小时前 / 昨天 / MM-DD HH:mm */
export function relativeTime(value) {
  const date = toDate(value)
  if (!date) return ''
  const diff = Date.now() - date.getTime()
  if (diff < 0) return formatDateTime(value)
  const minute = 60 * 1000
  const hour = 60 * minute
  const day = 24 * hour
  if (diff < minute) return '刚刚'
  if (diff < hour) return `${Math.floor(diff / minute)} 分钟前`
  if (diff < day) return `${Math.floor(diff / hour)} 小时前`
  if (diff < 2 * day) return `昨天 ${formatTime(value)}`
  if (date.getFullYear() === new Date().getFullYear()) {
    return `${pad2(date.getMonth() + 1)}-${pad2(date.getDate())} ${formatTime(value)}`
  }
  return formatDateTime(value)
}

/* ------------------------------ 其他 ------------------------------ */

/** 得分展示：RetrievedChunk.score / KbInvocationView.score 为 0~1 相似度 */
export function formatScore(score) {
  const n = Number(score)
  if (Number.isNaN(n)) return '—'
  return `${(n * 100).toFixed(1)}%`
}

/** 安全 JSON 格式化（工具调用 arguments 字符串） */
export function prettyJson(value) {
  if (value === null || value === undefined || value === '') return ''
  if (typeof value === 'object') {
    try {
      return JSON.stringify(value, null, 2)
    } catch (e) {
      return String(value)
    }
  }
  const text = String(value)
  try {
    return JSON.stringify(JSON.parse(text), null, 2)
  } catch (e) {
    return text
  }
}

/** 工具参数的简短中文摘要（用于工具调用卡片标题行） */
export function summarizeToolArgs(args) {
  let obj = args
  if (typeof args === 'string') {
    try {
      obj = JSON.parse(args)
    } catch (e) {
      return args.length > 60 ? `${args.slice(0, 60)}…` : args
    }
  }
  if (!obj || typeof obj !== 'object') return obj === undefined || obj === null ? '' : String(obj)
  const parts = []
  const mapping = [
    ['skillName', '技能'],
    ['keyword', '关键词'],
    ['codeOrId', '设备'],
    ['equipmentId', '设备ID'],
    ['status', '状态'],
    ['lowStockOnly', '仅低库存'],
    ['title', '标题'],
    ['urgency', '紧急度'],
    ['purpose', '用途'],
    ['expectedReturnDate', '预计归还']
  ]
  mapping.forEach(([key, label]) => {
    const v = obj[key]
    if (v !== undefined && v !== null && v !== '') parts.push(`${label}：${typeof v === 'boolean' ? (v ? '是' : '否') : v}`)
  })
  if (!parts.length) {
    return Object.keys(obj)
      .slice(0, 3)
      .map((k) => `${k}：${typeof obj[k] === 'object' ? JSON.stringify(obj[k]) : obj[k]}`)
      .join('；')
  }
  return parts.join('；')
}
