<script setup>
import { Activity, Bot, Boxes, ClipboardList, Download, Plus, RefreshCw, Search, Wrench } from '@lucide/vue'
import { computed, onMounted, reactive, ref } from 'vue'
import AiCopilotDrawer from '../components/AiCopilotDrawer.vue'
import PortalShell from '../components/PortalShell.vue'
import { authState } from '../services/authApi'
import {
  adjustConsumableStock,
  cancelBorrow,
  checkoutBorrow,
  closeMaintenanceTicket,
  createBorrow,
  createConsumable,
  createEquipment,
  createMaintenanceTicket,
  getEquipmentStats,
  listBorrows,
  listConsumables,
  listEquipments,
  listMaintenanceTickets,
  resolveMaintenanceTicket,
  returnBorrow,
  reviewBorrow,
  reviewMaintenanceTicket,
  scrapEquipment,
  startMaintenanceTicket,
} from '../services/equipmentAiApi'
import { toast } from '../services/toast'

const isAdmin = computed(() => Boolean(authState.account?.systemAdmin))
const activeTab = ref('equipments')
const loading = ref(false)
const keyword = ref('')
const statusFilter = ref('')
const lowStockOnly = ref(false)

const equipments = ref([])
const borrows = ref([])
const tickets = ref([])
const consumables = ref([])
const stats = ref(null)

// 嵌入式 AI 助手状态（绑定业务对象）
const copilot = reactive({
  open: false,
  businessType: 'GENERAL',
  businessId: '',
  businessLabel: '',
})

function openCopilot(businessType, businessId = '', businessLabel = '') {
  copilot.businessType = businessType
  copilot.businessId = businessId
  copilot.businessLabel = businessLabel
  copilot.open = true
}

// 表单状态
const showAddEquipment = ref(false)
const newEquip = reactive({
  assetCode: '',
  name: '',
  model: '',
  category: 'INSTRUMENT',
  location: '',
  custodianName: '',
  manualHint: '',
  specs: '',
})

const borrowModal = reactive({ open: false, equipment: null, purpose: '', expectedReturnDate: '' })
const ticketModal = reactive({ open: false, equipment: null, title: '', faultDescription: '', urgency: 'MEDIUM' })
const showAddConsumable = ref(false)
const newConsumable = reactive({
  itemCode: '',
  name: '',
  specification: '',
  category: '电子耗材',
  unit: '个',
  quantity: 10,
  safetyStock: 5,
  location: '',
})
const stockModal = reactive({ open: false, item: null, logType: 'INBOUND', quantity: 5, reason: '' })
const resolveModal = reactive({
  open: false,
  ticket: null,
  resolutionNote: '',
  consumableId: '',
  consumableQuantity: 1,
})

async function loadAll() {
  loading.value = true
  try {
    const [eqList, brwList, tktList, conList, st] = await Promise.all([
      listEquipments({ keyword: keyword.value, status: statusFilter.value }),
      listBorrows(isAdmin.value),
      listMaintenanceTickets(isAdmin.value),
      listConsumables({ lowStockOnly: lowStockOnly.value }),
      getEquipmentStats(),
    ])
    equipments.value = eqList || []
    borrows.value = brwList || []
    tickets.value = tktList || []
    consumables.value = conList || []
    stats.value = st
  } catch (error) {
    toast.error(error.message || '加载设备与耗材数据失败')
  } finally {
    loading.value = false
  }
}

onMounted(loadAll)

async function submitNewEquipment() {
  try {
    await createEquipment({ ...newEquip })
    toast.success('已新增设备台账')
    showAddEquipment.value = false
    Object.assign(newEquip, {
      assetCode: '',
      name: '',
      model: '',
      category: 'INSTRUMENT',
      location: '',
      custodianName: '',
      manualHint: '',
      specs: '',
    })
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

function openBorrowForm(eq) {
  const d = new Date()
  d.setDate(d.getDate() + 5)
  borrowModal.equipment = eq
  borrowModal.purpose = ''
  borrowModal.expectedReturnDate = d.toISOString().slice(0, 10)
  borrowModal.open = true
}

async function submitBorrow() {
  try {
    await createBorrow({
      equipmentId: borrowModal.equipment.id,
      purpose: borrowModal.purpose,
      expectedReturnDate: borrowModal.expectedReturnDate,
    })
    toast.success('借用申请已提交，等待管理员审批')
    borrowModal.open = false
    activeTab.value = 'borrows'
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleBorrowAction(borrow, action) {
  try {
    if (action === 'cancel') await cancelBorrow(borrow.id)
    else if (action === 'approve') await reviewBorrow(borrow.id, { approved: true, comment: '同意借用' })
    else if (action === 'reject') {
      const reason = window.prompt('请输入驳回理由：', '当前时段已排期')
      if (!reason) return
      await reviewBorrow(borrow.id, { approved: false, comment: reason })
    } else if (action === 'checkout') await checkoutBorrow(borrow.id)
    else if (action === 'return-intact') await returnBorrow(borrow.id, { condition: 'INTACT', note: '外观与功能正常' })
    else if (action === 'return-abnormal') {
      const note = window.prompt('请描述归还异常情况（将自动转维修工单）：', '归还检测存在功能异常')
      if (!note) return
      await returnBorrow(borrow.id, { condition: 'ABNORMAL', note })
    }
    toast.success('操作已完成')
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

function openTicketForm(eq) {
  ticketModal.equipment = eq
  ticketModal.title = ''
  ticketModal.faultDescription = ''
  ticketModal.urgency = 'MEDIUM'
  ticketModal.open = true
}

async function submitTicket() {
  try {
    await createMaintenanceTicket({
      equipmentId: ticketModal.equipment.id,
      title: ticketModal.title,
      faultDescription: ticketModal.faultDescription,
      urgency: ticketModal.urgency,
    })
    toast.success('维修工单已提交')
    ticketModal.open = false
    activeTab.value = 'tickets'
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleTicketAction(ticket, action) {
  try {
    if (action === 'confirm') await reviewMaintenanceTicket(ticket.id, { approved: true, comment: '确认受理' })
    else if (action === 'reject') {
      const reason = window.prompt('请输入驳回理由：', '误报或重复工单')
      if (!reason) return
      await reviewMaintenanceTicket(ticket.id, { approved: false, comment: reason })
    } else if (action === 'start') await startMaintenanceTicket(ticket.id)
    else if (action === 'resolve') {
      resolveModal.ticket = ticket
      resolveModal.resolutionNote = ''
      resolveModal.consumableId = ''
      resolveModal.consumableQuantity = 1
      resolveModal.open = true
      return
    } else if (action === 'close') await closeMaintenanceTicket(ticket.id, '验收通过恢复可用')
    toast.success('工单状态已更新')
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function submitResolveTicket() {
  try {
    await resolveMaintenanceTicket(resolveModal.ticket.id, {
      resolutionNote: resolveModal.resolutionNote,
      consumableId: resolveModal.consumableId || null,
      consumableQuantity: resolveModal.consumableId ? Number(resolveModal.consumableQuantity) : null,
    })
    toast.success('已提交维修结果并同步耗材出库')
    resolveModal.open = false
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function submitNewConsumable() {
  try {
    await createConsumable({
      ...newConsumable,
      quantity: Number(newConsumable.quantity),
      safetyStock: Number(newConsumable.safetyStock),
    })
    toast.success('已新增耗材')
    showAddConsumable.value = false
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

function openStockModal(item, type) {
  stockModal.item = item
  stockModal.logType = type
  stockModal.quantity = 5
  stockModal.reason = type === 'INBOUND' ? '常规采购入库' : '实验消耗领用'
  stockModal.open = true
}

async function submitStockAdjust() {
  try {
    await adjustConsumableStock(stockModal.item.id, {
      logType: stockModal.logType,
      quantity: Number(stockModal.quantity),
      reason: stockModal.reason,
    })
    toast.success('库存已更新')
    stockModal.open = false
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleScrap(eq) {
  const reason = window.prompt(`确认将设备 ${eq.assetCode}（${eq.name}）标记报废？请输入原因：`, '达到使用年限')
  if (!reason) return
  try {
    await scrapEquipment(eq.id, reason)
    toast.success('设备已报废')
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

function exportStatsCsv() {
  if (!equipments.value.length) return
  const headers = ['设备编号', '名称', '型号', '类别', '存放位置', '状态', '责任人']
  const rows = equipments.value.map((e) => [
    e.assetCode,
    e.name,
    e.model || '',
    e.categoryLabel,
    e.location,
    e.statusLabel,
    e.custodianName || '',
  ])
  const csv = [headers, ...rows].map((r) => r.map((v) => `"${String(v).replaceAll('"', '""')}"`).join(',')).join('\n')
  const blob = new Blob([`\uFEFF${csv}`], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `openlims-equipments-${new Date().toISOString().slice(0, 10)}.csv`
  link.click()
  URL.revokeObjectURL(url)
}
</script>

<template>
  <PortalShell
    title="实验室设备与耗材管理"
    description="设备台账、借用审批、维修工单、耗材库存及嵌入式 AI 智能运维助手。"
  >
    <template #actions>
      <button type="button" class="portal-secondary" @click="loadAll">
        <RefreshCw :size="15" aria-hidden="true" /> 刷新
      </button>
      <button type="button" class="portal-primary" @click="openCopilot('GENERAL', '', '实验室设备与耗材全局')">
        <Bot :size="16" aria-hidden="true" /> 打开 AI 运维助手
      </button>
    </template>

    <div class="eq-tabs" role="tablist">
      <button type="button" :class="{ active: activeTab === 'equipments' }" @click="activeTab = 'equipments'">
        <Wrench :size="15" /> 设备台账 ({{ equipments.length }})
      </button>
      <button type="button" :class="{ active: activeTab === 'borrows' }" @click="activeTab = 'borrows'">
        <ClipboardList :size="15" /> 借用审批 ({{ borrows.length }})
      </button>
      <button type="button" :class="{ active: activeTab === 'tickets' }" @click="activeTab = 'tickets'">
        <Activity :size="15" /> 维修工单 ({{ tickets.length }})
      </button>
      <button type="button" :class="{ active: activeTab === 'consumables' }" @click="activeTab = 'consumables'">
        <Boxes :size="15" /> 耗材库存 ({{ consumables.length }})
      </button>
      <button type="button" :class="{ active: activeTab === 'stats' }" @click="activeTab = 'stats'">
        <Download :size="15" /> 统计报表
      </button>
    </div>

    <!-- 1. 设备台账 -->
    <section v-if="activeTab === 'equipments'" class="eq-section">
      <div class="eq-bar">
        <label class="eq-search">
          <Search :size="15" />
          <input v-model="keyword" placeholder="搜索编号、名称、型号或存放位置…" @keyup.enter="loadAll" />
        </label>
        <select v-model="statusFilter" @change="loadAll">
          <option value="">全部状态</option>
          <option value="AVAILABLE">在库可借</option>
          <option value="BORROWED">借出中</option>
          <option value="MAINTENANCE">维修中</option>
          <option value="SCRAPPED">已报废</option>
        </select>
        <button type="button" class="portal-secondary" @click="loadAll">查询</button>
        <button v-if="isAdmin" type="button" class="portal-primary" @click="showAddEquipment = !showAddEquipment">
          <Plus :size="15" /> 新增设备
        </button>
      </div>

      <form v-if="showAddEquipment" class="eq-card eq-form-grid" @submit.prevent="submitNewEquipment">
        <input v-model="newEquip.assetCode" required placeholder="设备编号（如 EQ-INS-009）" />
        <input v-model="newEquip.name" required placeholder="设备名称" />
        <input v-model="newEquip.model" placeholder="型号规格" />
        <select v-model="newEquip.category">
          <option value="DRONE">无人机平台</option>
          <option value="INSTRUMENT">测试仪器</option>
          <option value="WORKBENCH">实验台/电源</option>
          <option value="SENSOR">传感器/相机</option>
          <option value="FABRICATION">3D打印/加工</option>
          <option value="GENERAL">通用设备</option>
        </select>
        <input v-model="newEquip.location" required placeholder="存放位置" />
        <input v-model="newEquip.custodianName" placeholder="责任人" />
        <input v-model="newEquip.manualHint" placeholder="关联知识库手册提示" class="span-2" />
        <button type="submit" class="portal-primary">保存设备</button>
      </form>

      <div class="eq-grid">
        <article v-for="eq in equipments" :key="eq.id" class="eq-card">
          <header class="eq-card-head">
            <div>
              <span class="eq-code">{{ eq.assetCode }}</span>
              <h3>{{ eq.name }}</h3>
            </div>
            <span class="eq-pill" :data-status="eq.status">{{ eq.statusLabel }}</span>
          </header>
          <p class="eq-meta">{{ eq.categoryLabel }} · {{ eq.model || '标准型号' }} · {{ eq.location }}</p>
          <p v-if="eq.specs" class="eq-desc">{{ eq.specs }}</p>
          <p v-if="eq.manualHint" class="eq-hint">{{ eq.manualHint }}</p>
          <div class="eq-actions">
            <button
              v-if="eq.status === 'AVAILABLE'"
              type="button"
              class="portal-primary sm"
              @click="openBorrowForm(eq)"
            >
              申请借用
            </button>
            <button
              v-if="eq.status !== 'SCRAPPED'"
              type="button"
              class="portal-secondary sm"
              @click="openTicketForm(eq)"
            >
              报修
            </button>
            <button
              type="button"
              class="eq-ai-btn"
              @click="openCopilot('EQUIPMENT', eq.assetCode, `${eq.assetCode} ${eq.name}`)"
            >
              <Bot :size="14" /> 问 AI
            </button>
            <button
              v-if="isAdmin && eq.status !== 'SCRAPPED' && eq.status !== 'BORROWED'"
              type="button"
              class="portal-secondary sm"
              @click="handleScrap(eq)"
            >
              报废
            </button>
          </div>
        </article>
      </div>
    </section>

    <!-- 2. 借用审批 -->
    <section v-if="activeTab === 'borrows'" class="eq-section">
      <div class="eq-table-wrap">
        <table class="eq-table">
          <thead>
            <tr>
              <th>申请单号</th>
              <th>设备</th>
              <th>借用人</th>
              <th>用途与预计归还</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="b in borrows" :key="b.id">
              <td>
                <code>{{ b.requestNo }}</code>
                <span v-if="b.createdByAgent" class="eq-ai-tag">AI 代建</span>
              </td>
              <td>{{ b.assetCode }} {{ b.equipmentName }}</td>
              <td>{{ b.borrowerName }}</td>
              <td>
                {{ b.purpose }}
                <div class="eq-sub">
                  预计归还：{{ b.expectedReturnDate }} <strong v-if="b.overdue">（已逾期）</strong>
                </div>
              </td>
              <td>
                <span class="eq-pill" :data-status="b.status">{{ b.statusLabel }}</span>
              </td>
              <td class="eq-row-ops">
                <button
                  v-if="b.status === 'SUBMITTED'"
                  type="button"
                  class="portal-secondary sm"
                  @click="handleBorrowAction(b, 'cancel')"
                >
                  撤回
                </button>
                <template v-if="isAdmin">
                  <button
                    v-if="b.status === 'SUBMITTED'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleBorrowAction(b, 'approve')"
                  >
                    审批通过
                  </button>
                  <button
                    v-if="b.status === 'SUBMITTED'"
                    type="button"
                    class="portal-secondary sm"
                    @click="handleBorrowAction(b, 'reject')"
                  >
                    驳回
                  </button>
                  <button
                    v-if="b.status === 'APPROVED'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleBorrowAction(b, 'checkout')"
                  >
                    确认领用
                  </button>
                  <button
                    v-if="b.status === 'BORROWED' || b.status === 'APPROVED'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleBorrowAction(b, 'return-intact')"
                  >
                    完好归还
                  </button>
                  <button
                    v-if="b.status === 'BORROWED' || b.status === 'APPROVED'"
                    type="button"
                    class="portal-secondary sm"
                    @click="handleBorrowAction(b, 'return-abnormal')"
                  >
                    异常转报修
                  </button>
                </template>
                <button
                  type="button"
                  class="eq-ai-btn"
                  @click="openCopilot('BORROWING', b.requestNo, `${b.requestNo} ${b.equipmentName}`)"
                >
                  <Bot :size="13" /> AI
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 3. 维修工单 -->
    <section v-if="activeTab === 'tickets'" class="eq-section">
      <div class="eq-table-wrap">
        <table class="eq-table">
          <thead>
            <tr>
              <th>工单号</th>
              <th>设备与故障</th>
              <th>紧急度</th>
              <th>状态</th>
              <th>AI 初判 / 处理记录</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="t in tickets" :key="t.id">
              <td>
                <code>{{ t.ticketNo }}</code>
                <span v-if="t.createdByAgent" class="eq-ai-tag">AI 代建</span>
              </td>
              <td>
                <strong>{{ t.assetCode }} {{ t.equipmentName }}</strong>
                <div>{{ t.title }}</div>
                <div class="eq-sub">{{ t.faultDescription }}</div>
              </td>
              <td>
                <span class="eq-pill" :data-status="t.urgency">{{ t.urgencyLabel }}</span>
              </td>
              <td>
                <span class="eq-pill" :data-status="t.status">{{ t.statusLabel }}</span>
              </td>
              <td class="eq-sub">
                <div v-if="t.aiDiagnosis">AI初判：{{ t.aiDiagnosis }}</div>
                <div v-if="t.resolutionNote">处理：{{ t.resolutionNote }}</div>
              </td>
              <td class="eq-row-ops">
                <template v-if="isAdmin">
                  <button
                    v-if="t.status === 'PENDING_REVIEW'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleTicketAction(t, 'confirm')"
                  >
                    确认受理
                  </button>
                  <button
                    v-if="t.status === 'PENDING_REVIEW'"
                    type="button"
                    class="portal-secondary sm"
                    @click="handleTicketAction(t, 'reject')"
                  >
                    驳回
                  </button>
                  <button
                    v-if="t.status === 'OPEN'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleTicketAction(t, 'start')"
                  >
                    开始维修
                  </button>
                  <button
                    v-if="t.status === 'OPEN' || t.status === 'IN_PROGRESS'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleTicketAction(t, 'resolve')"
                  >
                    提交修复
                  </button>
                  <button
                    v-if="t.status === 'RESOLVED'"
                    type="button"
                    class="portal-primary sm"
                    @click="handleTicketAction(t, 'close')"
                  >
                    验收关闭
                  </button>
                </template>
                <button
                  type="button"
                  class="eq-ai-btn"
                  @click="openCopilot('MAINTENANCE', t.ticketNo, `${t.ticketNo} ${t.equipmentName}`)"
                >
                  <Bot :size="13" /> AI
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 4. 耗材库存 -->
    <section v-if="activeTab === 'consumables'" class="eq-section">
      <div class="eq-bar">
        <label class="eq-check">
          <input v-model="lowStockOnly" type="checkbox" @change="loadAll" /> 仅看低库存预警
        </label>
        <button type="button" class="eq-ai-btn" @click="openCopilot('CONSUMABLE', 'LOW_STOCK', '耗材低库存预警盘点')">
          <Bot :size="14" /> AI 生成补货建议
        </button>
        <button v-if="isAdmin" type="button" class="portal-primary" @click="showAddConsumable = !showAddConsumable">
          <Plus :size="15" /> 新增耗材
        </button>
      </div>

      <form v-if="showAddConsumable" class="eq-card eq-form-grid" @submit.prevent="submitNewConsumable">
        <input v-model="newConsumable.itemCode" required placeholder="耗材编码（如 CON-XXX-01）" />
        <input v-model="newConsumable.name" required placeholder="耗材名称" />
        <input v-model="newConsumable.specification" placeholder="规格参数" />
        <input v-model="newConsumable.category" required placeholder="分类" />
        <input v-model="newConsumable.unit" required placeholder="单位（个/卷/块）" />
        <input v-model.number="newConsumable.quantity" type="number" min="0" required placeholder="当前库存" />
        <input v-model.number="newConsumable.safetyStock" type="number" min="0" required placeholder="安全库存" />
        <input v-model="newConsumable.location" required placeholder="存放位置" />
        <button type="submit" class="portal-primary">保存耗材</button>
      </form>

      <div class="eq-table-wrap">
        <table class="eq-table">
          <thead>
            <tr>
              <th>编码</th>
              <th>名称与规格</th>
              <th>分类</th>
              <th>库存 / 安全阈值</th>
              <th>位置</th>
              <th v-if="isAdmin">出入库</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="c in consumables" :key="c.id">
              <td>
                <code>{{ c.itemCode }}</code>
              </td>
              <td>
                <strong>{{ c.name }}</strong>
                <div class="eq-sub">{{ c.specification }}</div>
              </td>
              <td>{{ c.category }}</td>
              <td>
                <strong>{{ c.quantity }} {{ c.unit }}</strong> / {{ c.safetyStock }}
                <span v-if="c.lowStock" class="eq-pill" data-status="URGENT">低库存预警</span>
              </td>
              <td>{{ c.location }}</td>
              <td v-if="isAdmin" class="eq-row-ops">
                <button type="button" class="portal-primary sm" @click="openStockModal(c, 'INBOUND')">入库</button>
                <button type="button" class="portal-secondary sm" @click="openStockModal(c, 'OUTBOUND')">出库</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>

    <!-- 5. 统计报表 -->
    <section v-if="activeTab === 'stats' && stats" class="eq-section">
      <div class="eq-bar">
        <button type="button" class="portal-primary" @click="exportStatsCsv">
          <Download :size="15" /> 导出设备台账 CSV
        </button>
      </div>
      <div class="eq-kpi-grid">
        <div class="eq-kpi">
          <span>设备总数</span><strong>{{ stats.totalEquipments }}</strong>
        </div>
        <div class="eq-kpi">
          <span>在库可借</span><strong>{{ stats.availableEquipments }}</strong>
        </div>
        <div class="eq-kpi">
          <span>借出中 / 逾期</span><strong>{{ stats.borrowedEquipments }} / {{ stats.overdueBorrowCount }}</strong>
        </div>
        <div class="eq-kpi">
          <span>维修中 / 待审工单</span
          ><strong>{{ stats.maintenanceEquipments }} / {{ stats.pendingReviewTicketCount }}</strong>
        </div>
        <div class="eq-kpi">
          <span>工单完成率</span><strong>{{ stats.ticketCompletionRate }}%</strong>
        </div>
        <div class="eq-kpi">
          <span>低库存耗材预警</span><strong>{{ stats.lowStockConsumables }} / {{ stats.totalConsumables }}</strong>
        </div>
      </div>

      <div class="eq-card" style="margin-top: 16px">
        <h3>设备分类分布</h3>
        <div class="eq-bars">
          <div v-for="(count, label) in stats.categoryCounts" :key="label" class="eq-bar-row">
            <span>{{ label }}</span>
            <div class="eq-bar-track">
              <div
                class="eq-bar-fill"
                :style="{ width: `${Math.max(8, (count / Math.max(1, stats.totalEquipments)) * 100)}%` }"
              />
            </div>
            <strong>{{ count }} 台</strong>
          </div>
        </div>
      </div>
    </section>

    <!-- 借用弹窗 -->
    <div v-if="borrowModal.open" class="eq-modal-backdrop" @click.self="borrowModal.open = false">
      <form class="eq-modal" @submit.prevent="submitBorrow">
        <h3>申请借用：{{ borrowModal.equipment?.assetCode }} {{ borrowModal.equipment?.name }}</h3>
        <label
          >借用用途<textarea v-model="borrowModal.purpose" required rows="3" placeholder="请说明实验内容与使用场景" />
        </label>
        <label>预计归还日期<input v-model="borrowModal.expectedReturnDate" type="date" required /></label>
        <div class="eq-actions">
          <button type="button" class="portal-secondary" @click="borrowModal.open = false">取消</button>
          <button type="submit" class="portal-primary">提交借用申请</button>
        </div>
      </form>
    </div>

    <!-- 报修弹窗 -->
    <div v-if="ticketModal.open" class="eq-modal-backdrop" @click.self="ticketModal.open = false">
      <form class="eq-modal" @submit.prevent="submitTicket">
        <h3>提交报修：{{ ticketModal.equipment?.assetCode }} {{ ticketModal.equipment?.name }}</h3>
        <label>故障标题<input v-model="ticketModal.title" required placeholder="简述故障现象" /></label>
        <label
          >详细描述<textarea
            v-model="ticketModal.faultDescription"
            required
            rows="3"
            placeholder="报错码、异常声音、已做排查等"
          />
        </label>
        <label
          >紧急程度
          <select v-model="ticketModal.urgency">
            <option value="LOW">低</option>
            <option value="MEDIUM">中</option>
            <option value="HIGH">高</option>
            <option value="URGENT">紧急</option>
          </select>
        </label>
        <div class="eq-actions">
          <button type="button" class="portal-secondary" @click="ticketModal.open = false">取消</button>
          <button type="submit" class="portal-primary">提交工单</button>
        </div>
      </form>
    </div>

    <!-- 提交修复弹窗（可选关联耗材领用） -->
    <div v-if="resolveModal.open" class="eq-modal-backdrop" @click.self="resolveModal.open = false">
      <form class="eq-modal" @submit.prevent="submitResolveTicket">
        <h3>提交维修结果：{{ resolveModal.ticket?.ticketNo }}</h3>
        <label
          >处理说明<textarea
            v-model="resolveModal.resolutionNote"
            required
            rows="3"
            placeholder="填写故障根因与修复措施"
          />
        </label>
        <label
          >领用耗材（可选，自动扣减库存）
          <select v-model="resolveModal.consumableId">
            <option value="">不领用耗材</option>
            <option v-for="c in consumables" :key="c.id" :value="c.id">
              {{ c.itemCode }} {{ c.name }}（余 {{ c.quantity }}）
            </option>
          </select>
        </label>
        <label v-if="resolveModal.consumableId"
          >领用数量<input v-model.number="resolveModal.consumableQuantity" type="number" min="1" required
        /></label>
        <div class="eq-actions">
          <button type="button" class="portal-secondary" @click="resolveModal.open = false">取消</button>
          <button type="submit" class="portal-primary">提交修复</button>
        </div>
      </form>
    </div>

    <!-- 出入库弹窗 -->
    <div v-if="stockModal.open" class="eq-modal-backdrop" @click.self="stockModal.open = false">
      <form class="eq-modal" @submit.prevent="submitStockAdjust">
        <h3>{{ stockModal.logType === 'INBOUND' ? '耗材入库' : '耗材出库' }}：{{ stockModal.item?.name }}</h3>
        <label>数量<input v-model.number="stockModal.quantity" type="number" min="1" required /></label>
        <label>原因说明<input v-model="stockModal.reason" required /></label>
        <div class="eq-actions">
          <button type="button" class="portal-secondary" @click="stockModal.open = false">取消</button>
          <button type="submit" class="portal-primary">确认</button>
        </div>
      </form>
    </div>

    <AiCopilotDrawer
      :open="copilot.open"
      :business-type="copilot.businessType"
      :business-id="copilot.businessId"
      :business-label="copilot.businessLabel"
      @close="copilot.open = false"
      @mutated="loadAll"
    />
  </PortalShell>
</template>

<style scoped>
.eq-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}
.eq-tabs button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 9px 14px;
  border-radius: 10px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
  color: inherit;
  cursor: pointer;
  font-weight: 500;
}
.eq-tabs button.active {
  background: var(--accent, #2563eb);
  color: #fff;
  border-color: var(--accent, #2563eb);
}
.eq-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-bottom: 14px;
}
.eq-search {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border: 1px solid var(--border, #cbd5e1);
  border-radius: 8px;
  background: var(--surface, #fff);
  flex: 1;
  min-width: 220px;
}
.eq-search input {
  border: none;
  outline: none;
  background: transparent;
  color: inherit;
  width: 100%;
}
.eq-bar select {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface, #fff);
  color: inherit;
}
.eq-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(300px, 1fr));
  gap: 14px;
}
.eq-card {
  padding: 16px;
  border-radius: 14px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
}
.eq-card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 8px;
}
.eq-card-head h3 {
  margin: 4px 0 0;
  font-size: 1rem;
}
.eq-code {
  font-family: monospace;
  font-size: 0.78rem;
  color: var(--muted, #64748b);
}
.eq-meta,
.eq-desc,
.eq-hint,
.eq-sub {
  font-size: 0.84rem;
  color: var(--muted, #64748b);
  margin: 6px 0 0;
}
.eq-hint {
  color: var(--accent, #2563eb);
}
.eq-pill {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 0.75rem;
  font-weight: 600;
  background: var(--surface-alt, #f1f5f9);
  white-space: nowrap;
}
.eq-pill[data-status='AVAILABLE'],
.eq-pill[data-status='CLOSED'],
.eq-pill[data-status='RETURNED'] {
  background: #dcfce7;
  color: #166534;
}
.eq-pill[data-status='BORROWED'],
.eq-pill[data-status='IN_PROGRESS'],
.eq-pill[data-status='APPROVED'] {
  background: #dbeafe;
  color: #1d4ed8;
}
.eq-pill[data-status='MAINTENANCE'],
.eq-pill[data-status='HIGH'],
.eq-pill[data-status='PENDING_REVIEW'],
.eq-pill[data-status='SUBMITTED'] {
  background: #fef3c7;
  color: #92400e;
}
.eq-pill[data-status='URGENT'],
.eq-pill[data-status='REJECTED'],
.eq-pill[data-status='SCRAPPED'] {
  background: #fee2e2;
  color: #991b1b;
}
.eq-actions,
.eq-row-ops {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
}
.eq-row-ops {
  margin-top: 0;
}
.eq-ai-btn {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 10px;
  border-radius: 8px;
  border: 1px solid color-mix(in srgb, var(--accent, #2563eb) 45%, transparent);
  background: color-mix(in srgb, var(--accent, #2563eb) 10%, transparent);
  color: var(--accent, #2563eb);
  font-size: 0.82rem;
  font-weight: 600;
  cursor: pointer;
}
.eq-ai-tag {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 6px;
  background: #ede9fe;
  color: #5b21b6;
  font-size: 0.72rem;
  font-weight: 600;
}
.sm {
  padding: 5px 10px;
  font-size: 0.82rem;
}
.eq-table-wrap {
  overflow-x: auto;
  border-radius: 12px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
}
.eq-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.86rem;
}
.eq-table th,
.eq-table td {
  text-align: left;
  padding: 10px 12px;
  border-bottom: 1px solid var(--border, #e2e8f0);
  vertical-align: top;
}
.eq-form-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 10px;
  margin-bottom: 14px;
}
.eq-form-grid input,
.eq-form-grid select {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface-alt, #f8fafc);
  color: inherit;
}
.eq-form-grid .span-2 {
  grid-column: span 2;
}
.eq-kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 12px;
}
.eq-kpi {
  padding: 16px;
  border-radius: 12px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.eq-kpi span {
  font-size: 0.82rem;
  color: var(--muted, #64748b);
}
.eq-kpi strong {
  font-size: 1.45rem;
}
.eq-bars {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 12px;
}
.eq-bar-row {
  display: grid;
  grid-template-columns: 110px 1fr 60px;
  align-items: center;
  gap: 10px;
  font-size: 0.86rem;
}
.eq-bar-track {
  height: 10px;
  border-radius: 999px;
  background: var(--surface-alt, #e2e8f0);
  overflow: hidden;
}
.eq-bar-fill {
  height: 100%;
  background: var(--accent, #2563eb);
  border-radius: 999px;
}
.eq-modal-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1100;
  background: rgba(15, 23, 42, 0.45);
  display: grid;
  place-items: center;
  padding: 16px;
}
.eq-modal {
  width: min(460px, 100%);
  padding: 20px;
  border-radius: 14px;
  background: var(--surface, #fff);
  border: 1px solid var(--border, #e2e8f0);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.eq-modal label {
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 0.86rem;
}
.eq-modal input,
.eq-modal textarea,
.eq-modal select {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface-alt, #f8fafc);
  color: inherit;
  font: inherit;
}
</style>
