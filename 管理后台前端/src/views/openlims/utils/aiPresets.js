/**
 * AI 助手「/」预设对话目录。
 *
 * 这里只维护静态的对话引导，不携带任何业务数据；每一条都应能被现有的
 * 设备/耗材查询工具或知识库文档直接回答。selectedPreset 的完整原文会作为
 * 普通用户消息发送，未输入「/」或未匹配到预设时仍沿用原来的自由对话流程。
 */
export const SLASH_PRESET_CATEGORIES = [
  { key: 'all', label: '推荐', icon: 'Grid' },
  { key: 'borrow', label: '设备借用', icon: 'Box' },
  { key: 'consumable', label: '耗材库存', icon: 'Goods' },
  { key: 'maintenance', label: '故障维修', icon: 'Tools' },
  { key: 'guide', label: '操作与安全', icon: 'Reading' },
  { key: 'mine', label: '我的申请', icon: 'Tickets' }
]

export const SLASH_PRESETS = [
  {
    id: 'borrow-available',
    category: 'borrow',
    title: '查可借设备',
    prompt: '现在有哪些设备可以借用？请按设备类别列出名称、位置和当前状态。',
    keywords: ['可借', '设备清单', '库存', '空闲', '设备状态']
  },
  {
    id: 'borrow-drone',
    category: 'borrow',
    title: '查可借无人机',
    prompt: '目前有哪些多旋翼无人机及配套设备可以借用？',
    keywords: ['无人机', '四旋翼', '飞行平台', '配套']
  },
  {
    id: 'borrow-policy',
    category: 'borrow',
    title: '借用资格与期限',
    prompt: '实验室设备的借用资格、可借期限和续借规则是什么？',
    keywords: ['资格', '期限', '续借', '制度', '提前']
  },
  {
    id: 'borrow-flow',
    category: 'borrow',
    title: '借用与归还流程',
    prompt: '请说明从提交借用申请、审批到领用、归还的完整流程，以及各环节由谁负责。',
    keywords: ['流程', '审批', '领用', '归还', '步骤', '负责人']
  },
  {
    id: 'borrow-return',
    category: 'borrow',
    title: '归还验收与赔偿',
    prompt: '设备归还时如何验收？如果出现损坏或丢失，责任怎么认定？',
    keywords: ['验收', '损坏', '丢失', '赔偿', '责任']
  },
  {
    id: 'borrow-care',
    category: 'borrow',
    title: '借用期间注意事项',
    prompt: '借用精密仪器期间，使用、保管和交接方面有哪些注意事项？',
    keywords: ['精密仪器', '保管', '交接', '注意事项', '使用']
  },
  {
    id: 'consumable-low-stock',
    category: 'consumable',
    title: '低库存耗材',
    prompt: '哪些耗材库存低于安全线？请列出名称、当前库存、安全库存和存放位置。',
    keywords: ['低库存', '预警', '安全库存', '缺货', '库存', '阈值']
  },
  {
    id: 'consumable-lithium',
    category: 'consumable',
    title: '查锂电池库存',
    prompt: '帮我查一下 18650 锂电池和锂聚合物电池的库存及存放位置。',
    keywords: ['18650', '锂电池', '锂聚合物', 'LiPo', '电池', '库存', '位置']
  },
  {
    id: 'consumable-all',
    category: 'consumable',
    title: '耗材库存清单',
    prompt: '请列出当前所有耗材的库存清单，并标出库存偏低的品类。',
    keywords: ['清单', '库存', '全部', '耗材', '低库存']
  },
  {
    id: 'consumable-policy',
    category: 'consumable',
    title: '安全库存与预警分级',
    prompt: '实验室耗材的安全库存和低库存预警分级是怎么规定的？',
    keywords: ['安全库存', '预警分级', '制度', '阈值', '补货']
  },
  {
    id: 'consumable-flow',
    category: 'consumable',
    title: '领用与出库留痕',
    prompt: '耗材领用和出库需要哪些手续？领用记录会保留哪些信息？',
    keywords: ['领用', '出库', '手续', '留痕', '记录']
  },
  {
    id: 'consumable-shortage',
    category: 'consumable',
    title: '库存不足怎么办',
    prompt: '如果某种耗材库存不足，应该如何申请替代、补货或调整领用计划？',
    keywords: ['缺货', '替代', '补货', '库存不足', '申领']
  },
  {
    id: 'maintenance-triage',
    category: 'maintenance',
    title: '设备故障初判',
    prompt: '设备出现故障时，我应该先做哪些初步排查？什么情况下应该立即停止使用并报修？',
    keywords: ['故障', '初判', '排查', '初步', '报修', '停止使用']
  },
  {
    id: 'maintenance-fc-esc',
    category: 'maintenance',
    title: '飞控与电调报错',
    prompt: '飞控 LED 闪烁或电调发出异常蜂鸣，分别代表什么故障？应该怎样逐步排查？',
    keywords: ['飞控', '电调', 'Pixhawk', 'LED', '蜂鸣', '报错', 'ESC', '异常代码']
  },
  {
    id: 'maintenance-3d-printer',
    category: 'maintenance',
    title: '3D 打印机堵头',
    prompt: '3D 打印机挤出机打滑、喷嘴堵头应该怎么处理？',
    keywords: ['3D打印', '打印机', '挤出机', '打滑', '堵头', '喷嘴']
  },
  {
    id: 'maintenance-oscilloscope',
    category: 'maintenance',
    title: '示波器异常排查',
    prompt: '数字示波器探头补偿或波形异常时应该怎么排查？',
    keywords: ['示波器', '探头', '补偿', '波形', '校准']
  },
  {
    id: 'maintenance-lidar',
    category: 'maintenance',
    title: '雷达与相机连接异常',
    prompt: '激光雷达或深度相机无法连接、频繁掉线时，应该从哪些方面排查？',
    keywords: ['激光雷达', 'LiDAR', '深度相机', '无法连接', '掉线', '供电', '通信']
  },
  {
    id: 'maintenance-power',
    category: 'maintenance',
    title: '直流电源过流保护',
    prompt: '可编程直流稳压电源出现过流保护时，如何判断是操作问题还是设备故障？',
    keywords: ['直流电源', '稳压电源', '过流', '保护', '上电', '调试']
  },
  {
    id: 'maintenance-sla',
    category: 'maintenance',
    title: '维修响应与送修流程',
    prompt: '设备报修后多久会响应？校内自修和原厂送修分别需要怎样审批？',
    keywords: ['维修', 'SLA', '响应', '时效', '校内自修', '原厂送修', '审批', '送修']
  },
  {
    id: 'guide-drone-preflight',
    category: 'guide',
    title: '无人机起飞前检查',
    prompt: '多旋翼无人机起飞前必须完成哪些检查？遇到异常时应该怎样终止飞行或应急处置？',
    keywords: ['无人机', '起飞前', '检查', '飞行安全', '应急处置', '终止']
  },
  {
    id: 'guide-lipo',
    category: 'guide',
    title: '锂电池安全与鼓包处置',
    prompt: '锂聚合物电池鼓包了还能继续用吗？日常充电和存储要遵守哪些安全规范？',
    keywords: ['LiPo', '锂聚合物', '鼓包', '充电', '存储', '安全', '电池']
  },
  {
    id: 'guide-soldering',
    category: 'guide',
    title: '焊接与防静电规范',
    prompt: '焊接台的温度设置和防静电（ESD）要求有哪些？',
    keywords: ['焊接', '热风拆焊台', '温度', '防静电', 'ESD', 'Quick 861DW']
  },
  {
    id: 'guide-emergency',
    category: 'guide',
    title: '电气火灾与电池热失控',
    prompt: '实验室发生电气火灾或锂电池热失控时，应该如何断电、灭火和疏散？',
    keywords: ['电气火灾', '锂电池热失控', '起火', '灭火', '断电', '疏散', '应急']
  },
  {
    id: 'guide-inspection',
    category: 'guide',
    title: '每日闭馆巡检',
    prompt: '实验室每日闭馆巡检需要检查哪些项目？',
    keywords: ['闭馆', '巡检', '每日', '检查', '安全']
  },
  {
    id: 'guide-battery-charge',
    category: 'guide',
    title: '电池充电安全红线',
    prompt: '锂聚合物电池充电时有哪些安全红线？放电和存储电压应该控制在什么范围？',
    keywords: ['LiPo', '充电安全', '放电', '存储电压', '过充', '红线']
  },
  {
    id: 'mine-requests',
    category: 'mine',
    title: '查我的申请进展',
    prompt: '帮我查一下我提交的借用申请和维修工单，目前分别处理到哪一步了？',
    keywords: ['我的', '申请', '进度', '状态', '借用', '维修', '待审批']
  },
  {
    id: 'mine-pending',
    category: 'mine',
    title: '查我的待处理事项',
    prompt: '我现在有哪些待处理的借用或维修申请？',
    keywords: ['待办', '待处理', '我的', '待审批', '申请']
  },
  {
    id: 'mine-borrow-create',
    category: 'mine',
    title: '代建借用申请',
    prompt: '我想申请借用实验室设备，请先确认所需信息，再帮我代建借用申请。',
    keywords: ['代建', '新建', '借用申请', '申请借用', '提交']
  },
  {
    id: 'mine-ticket-create',
    category: 'mine',
    title: '代建维修工单',
    prompt: '我想为实验室设备报修，请先确认设备、故障现象和紧急程度，再帮我代建维修工单。',
    keywords: ['代建', '报修', '维修工单', '故障', '创建工单', '新建']
  }
]

/**
 * 打开「/」面板但尚未输入关键词时只展示这一组常用入口，其余预设通过
 * 关键词或分类查看，避免一次把全部条目铺满对话区。
 */
export const FEATURED_SLASH_PRESET_IDS = [
  'borrow-available',
  'consumable-low-stock',
  'maintenance-triage',
  'guide-drone-preflight',
  'mine-requests',
  'borrow-policy'
]

export function getSlashCategory(key) {
  return SLASH_PRESET_CATEGORIES.find((item) => item.key === key) || SLASH_PRESET_CATEGORIES[0]
}

function categoryLabel(key) {
  const category = SLASH_PRESET_CATEGORIES.find((item) => item.key === key)
  return category ? category.label : ''
}

/**
 * 按输入框中的关键词与选中的分类筛选预设。
 *
 * - 关键词为空、分类为推荐：返回 `FEATURED_SLASH_PRESET_IDS` 对应的常用预设；
 * - 关键词为空、指定分类：返回该分类全部预设；
 * - 有关键词：在（当前分类内的）全部预设中搜索标题、关键词、分类名和问题正文，
 *   多个以空格分隔的词需要同时命中；标题/关键词命中的条目排在前列。
 * - 没有任何命中时返回空数组，由调用方继续按原文发送。
 */
export function filterSlashPresets({ query = '', category = 'all' } = {}) {
  const text = String(query === null || query === undefined ? '' : query)
    .trim()
    .replace(/^\/+/, '')
    .trim()
    .toLowerCase()
  const categoryKey = SLASH_PRESET_CATEGORIES.some((item) => item.key === category) ? category : 'all'
  const scoped = categoryKey === 'all' ? SLASH_PRESETS : SLASH_PRESETS.filter((item) => item.category === categoryKey)

  if (!text) {
    if (categoryKey !== 'all') return scoped
    return FEATURED_SLASH_PRESET_IDS.map((id) => SLASH_PRESETS.find((item) => item.id === id)).filter(Boolean)
  }

  const tokens = text.split(/\s+/).filter(Boolean)
  if (!tokens.length) return []

  const ranked = []
  scoped.forEach((preset, index) => {
    const title = preset.title.toLowerCase()
    const prompt = preset.prompt.toLowerCase()
    const keywords = preset.keywords.join(' ').toLowerCase()
    const label = categoryLabel(preset.category).toLowerCase()
    const haystack = `${title} ${keywords} ${label} ${prompt}`
    if (!tokens.every((token) => haystack.includes(token))) return

    let score = 0
    tokens.forEach((token) => {
      if (title.includes(token)) score += 6
      if (keywords.includes(token)) score += 3
      if (label.includes(token)) score += 2
      if (prompt.includes(token)) score += 1
    })
    ranked.push({ preset, index, score })
  })

  ranked.sort((a, b) => b.score - a.score || a.index - b.index)
  return ranked.map((entry) => entry.preset)
}
