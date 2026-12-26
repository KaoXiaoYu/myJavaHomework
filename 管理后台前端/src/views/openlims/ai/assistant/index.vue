<template>
  <div class="app-container ol-ai-assistant">
    <!-- 账号 / 权限校验 -->
    <div v-if="accountLoading" class="ol-assistant-state">
      <el-skeleton :rows="6" animated />
    </div>
    <el-result v-else-if="accountError" icon="error" title="无法访问 AI 助手" :sub-title="accountError">
      <template #extra>
        <el-button type="primary" icon="Refresh" @click="init">重试</el-button>
      </template>
    </el-result>
    <el-result
      v-else-if="denied"
      icon="warning"
      title="无权访问 AI 助手"
      sub-title="当前账号未开通 AI_USE 权限，请联系管理员开通后再试。"
    >
      <template #extra>
        <el-button icon="Back" @click="goBack">返回上一页</el-button>
      </template>
    </el-result>

    <template v-else>
      <!-- 工作台头部：标题 / 入口 / 真实会话态势 -->
      <section class="ol-assistant-head ol-wb-hero" aria-label="AI 助手概览">
        <div class="ol-wb-hero-top">
          <div class="ol-wb-hero-main">
            <span class="ol-wb-emblem" aria-hidden="true">
              <el-icon :size="23"><MagicStick /></el-icon>
            </span>
            <div class="ol-wb-hero-copy">
              <div class="ol-wb-kicker">OpenLIMS · 实验室 AI 工作台</div>
              <div class="ol-wb-heading">
                <h2>AI 助手</h2>
                <el-tag size="small" effect="plain" type="primary">RAG · SOP · 工具调用</el-tag>
              </div>
              <p>基于实验室知识库、技能 SOP 与实时业务工具的智能助理；可查询设备 / 耗材，代建借用申请与维修工单。</p>
            </div>
          </div>
          <div class="ol-assistant-head-actions ol-wb-hero-actions">
            <el-button
              ref="mobileTriggerRef"
              class="ol-mobile-only"
              icon="ChatLineSquare"
              aria-controls="ai-session-side"
              @click="openMobileSessions"
            >
              会话
            </el-button>
            <el-button
              class="ol-rail-toggle"
              :icon="railOpen ? 'DArrowRight' : 'DArrowLeft'"
              :aria-pressed="railOpen ? 'true' : 'false'"
              aria-controls="ai-workbench-rail"
              :title="railOpen ? '收起工作台侧栏' : '展开工作台侧栏'"
              @click="railOpen = !railOpen"
            >
              {{ railOpen ? '收起侧栏' : '工作台侧栏' }}
            </el-button>
            <el-button icon="Refresh" :loading="sessionsLoading" @click="loadSessions(true)">刷新</el-button>
            <el-button type="primary" icon="Plus" :loading="creating" @click="handleNewSession()">新建会话</el-button>
          </div>
        </div>

        <div class="ol-wb-telemetry" role="group" aria-label="会话概览">
          <span class="ol-wb-stat">
            <span class="ol-wb-stat-label">会话总数</span>
            <span class="ol-wb-stat-value">{{ statsReady ? sessions.length : '—' }}</span>
          </span>
          <span class="ol-wb-stat">
            <span class="ol-wb-stat-label">今日更新</span>
            <span class="ol-wb-stat-value">{{ statsReady ? todayUpdatedCount : '—' }}</span>
          </span>
          <span class="ol-wb-stat">
            <span class="ol-wb-stat-label">业务覆盖</span>
            <span class="ol-wb-stat-value">
              {{ statsReady ? `${coveredTypeCount} / ${BUSINESS_TYPES.length}` : '—' }}<span v-if="statsReady" class="ol-wb-stat-unit"> 类</span>
            </span>
          </span>
          <span class="ol-wb-sync" :class="`is-${syncState}`" role="status" aria-live="polite">
            <span class="ol-wb-sync-dot" aria-hidden="true" />
            <span>{{ syncText }}</span>
          </span>
        </div>
      </section>

      <div class="ol-assistant-shell">
        <!-- 会话列表 -->
        <aside
          id="ai-session-side"
          class="ol-session-side"
          :class="{ 'is-mobile-open': mobileSessionsOpen }"
          :inert="isNarrow && !mobileSessionsOpen"
          :aria-hidden="isNarrow && !mobileSessionsOpen ? 'true' : undefined"
          :role="isNarrow && mobileSessionsOpen ? 'dialog' : undefined"
          :aria-modal="isNarrow && mobileSessionsOpen ? 'true' : undefined"
          aria-label="会话记录"
          @keydown="handleSideKeydown"
        >
          <div class="ol-session-side-head">
            <span class="ol-session-side-title">
              <el-icon><ChatLineSquare /></el-icon>
              会话记录
            </span>
            <span class="ol-side-head-right">
              <span class="ol-session-total" :title="`共 ${sessions.length} 个会话`">{{ sessions.length }}</span>
              <button
                ref="mobileCloseRef"
                type="button"
                class="ol-icon-btn ol-mobile-only"
                aria-label="关闭会话列表"
                @click="closeMobileSessions(true)"
              >
                <el-icon><Close /></el-icon>
              </button>
            </span>
          </div>

          <div class="ol-session-tools">
            <div class="ol-session-search">
              <el-icon class="ol-search-icon" aria-hidden="true"><Search /></el-icon>
              <input
                ref="searchInputRef"
                v-model="query"
                class="ol-search-input"
                type="search"
                placeholder="搜索标题、业务或绑定对象"
                aria-label="搜索会话"
                autocomplete="off"
                spellcheck="false"
                enterkeyhint="search"
                @keydown.esc.prevent.stop="handleSearchEsc"
              />
              <button
                v-if="query"
                type="button"
                class="ol-search-clear"
                aria-label="清空搜索"
                title="清空搜索（Esc）"
                @click="clearQuery"
              >
                <el-icon><CircleClose /></el-icon>
              </button>
              <kbd v-else class="ol-search-kbd" aria-hidden="true" title="按 / 聚焦搜索">/</kbd>
            </div>
            <div v-if="typeOptions.length > 1" class="ol-type-chips" role="group" aria-label="按业务类型筛选">
              <button
                type="button"
                class="ol-type-chip"
                :class="{ 'is-active': typeFilter === 'ALL' }"
                :aria-pressed="typeFilter === 'ALL' ? 'true' : 'false'"
                @click="typeFilter = 'ALL'"
              >
                全部<span class="ol-chip-count">{{ sessions.length }}</span>
              </button>
              <button
                v-for="opt in typeOptions"
                :key="opt.value"
                type="button"
                class="ol-type-chip"
                :class="{ 'is-active': typeFilter === opt.value }"
                :aria-pressed="typeFilter === opt.value ? 'true' : 'false'"
                @click="typeFilter = opt.value"
              >
                {{ opt.label }}<span class="ol-chip-count">{{ opt.count }}</span>
              </button>
            </div>
          </div>

          <div v-if="sessionsLoading && !sessions.length" class="ol-session-loading">
            <el-skeleton :rows="5" animated />
          </div>
          <el-alert
            v-else-if="sessionsError"
            class="ol-session-error"
            type="error"
            :closable="false"
            show-icon
            :title="sessionsError"
          >
            <template #default>
              <el-button link type="primary" icon="Refresh" @click="loadSessions(true)">重试</el-button>
            </template>
          </el-alert>
          <div v-else-if="!sessions.length" class="ol-session-empty">
            <el-icon :size="26"><ChatDotRound /></el-icon>
            <p>暂无会话记录</p>
            <span>点击右上角「新建会话」开始对话</span>
          </div>
          <div v-else-if="!visibleSessions.length" class="ol-session-empty ol-session-nomatch">
            <el-icon :size="24"><Search /></el-icon>
            <p>没有匹配的会话</p>
            <span>试试其他关键词或业务类型</span>
            <el-button class="ol-reset-btn" link type="primary" size="small" @click="resetFilters">重置筛选</el-button>
          </div>
          <div v-else ref="sessionListRef" class="ol-session-list" @keydown="handleSessionListKeydown">
            <section v-for="group in groupedSessions" :key="group.key" class="ol-session-group" :aria-label="group.label">
              <div class="ol-session-group-head">
                <span>{{ group.label }}</span>
                <span class="ol-group-count">{{ group.items.length }}</span>
              </div>
              <button
                v-for="s in group.items"
                :key="s.id"
                type="button"
                class="ol-session-item"
                :class="{ 'is-active': isActiveSession(s) }"
                :aria-current="isActiveSession(s) ? 'true' : undefined"
                :title="s.title || '未命名会话'"
                @click="selectSession(s)"
              >
                <span class="ol-session-title-row">
                  <span class="ol-session-title">{{ s.title || '未命名会话' }}</span>
                  <span v-if="isActiveSession(s)" class="ol-session-live" aria-hidden="true" />
                </span>
                <span class="ol-session-meta">
                  <el-tag size="small" effect="plain" :type="sessionTagType(s.businessType)">
                    {{ s.businessLabel || sessionTypeLabel(s) }}
                  </el-tag>
                  <span class="ol-session-time">{{ relativeTime(s.updatedAt) }}</span>
                </span>
              </button>
            </section>
          </div>

          <div v-if="sessions.length && !sessionsError" class="ol-session-foot">
            <span class="ol-session-foot-hint"><kbd>/</kbd>搜索会话</span>
            <span class="ol-session-foot-count">
              {{ filterActive ? `匹配 ${visibleSessions.length} / ${sessions.length}` : `共 ${sessions.length} 个会话` }}
            </span>
          </div>
        </aside>
        <div v-if="mobileSessionsOpen" class="ol-session-mask" aria-hidden="true" @click="closeMobileSessions(false)" />

        <!-- 对话区 -->
        <div class="ol-chat-area">
          <AiCopilotPanel
            v-if="activeSessionId"
            :key="activeSessionId"
            :session-id="activeSessionId"
            :session-meta="activeSession"
            height="100%"
            @session-bound="handleSessionBound"
            @mutated="handleMutated"
          />
          <div v-else-if="sessionsError" class="ol-chat-placeholder">
            <el-result icon="error" title="会话列表加载失败" :sub-title="sessionsError">
              <template #extra>
                <el-button type="primary" icon="Refresh" @click="loadSessions(true)">重试</el-button>
              </template>
            </el-result>
          </div>
          <div v-else class="ol-chat-placeholder">
            <el-empty description="暂无会话，点击「新建会话」开始对话">
              <el-button type="primary" icon="Plus" :loading="creating" @click="handleNewSession()">新建会话</el-button>
            </el-empty>
          </div>
        </div>

        <!-- 工作台侧栏：当前会话 / 可调用工具 / 快捷入口 -->
        <aside
          v-show="railOpen"
          id="ai-workbench-rail"
          class="ol-wb-rail"
          aria-label="工作台侧栏"
        >
          <div class="ol-wb-rail-head">
            <span class="ol-wb-rail-title">
              <el-icon><Operation /></el-icon>
              工作台
            </span>
            <button
              type="button"
              class="ol-icon-btn"
              aria-label="收起工作台侧栏"
              title="收起侧栏"
              @click="railOpen = false"
            >
              <el-icon><DArrowRight /></el-icon>
            </button>
          </div>

          <div class="ol-wb-rail-body">
            <section class="ol-rail-block" aria-label="当前会话">
              <div class="ol-rail-block-head">
                <span class="ol-rail-index" aria-hidden="true">01</span>
                <h3>当前会话</h3>
              </div>
              <template v-if="activeSession">
                <p class="ol-rail-session-title" :title="activeSession.title || '未命名会话'">{{ activeSession.title || '未命名会话' }}</p>
                <div class="ol-rail-session-meta">
                  <el-tag size="small" effect="plain" :type="sessionTagType(activeSession.businessType)">
                    {{ activeSession.businessLabel || sessionTypeLabel(activeSession) }}
                  </el-tag>
                  <span class="ol-rail-time">{{ relativeTime(activeSession.updatedAt) }}</span>
                </div>
                <dl class="ol-rail-facts">
                  <div>
                    <dt>业务场景</dt>
                    <dd>{{ sessionTypeLabel(activeSession) }}</dd>
                  </div>
                  <div>
                    <dt>绑定对象</dt>
                    <dd :class="{ 'is-muted': !activeSession.businessId }" :title="boundObjectLabel">
                      {{ boundObjectLabel }}
                    </dd>
                  </div>
                  <div>
                    <dt>最近更新</dt>
                    <dd :class="{ 'is-muted': !activeSession.updatedAt }">{{ activeSession.updatedAt ? relativeTime(activeSession.updatedAt) : '—' }}</dd>
                  </div>
                </dl>
              </template>
              <p v-else class="ol-rail-empty">尚未选择会话。从左侧会话记录开始，或新建一个会话。</p>
            </section>

            <section class="ol-rail-block" aria-label="可调用工具">
              <div class="ol-rail-block-head">
                <span class="ol-rail-index" aria-hidden="true">02</span>
                <h3>可调用工具</h3>
                <span class="ol-rail-badge">{{ toolTotal }}</span>
              </div>
              <div
                v-for="group in toolGroups"
                :key="group.key"
                class="ol-tool-group"
                :class="`is-${group.key}`"
              >
                <div class="ol-tool-group-head">
                  <span>{{ group.label }}</span>
                  <span>{{ group.tools.length }}</span>
                </div>
                <ul class="ol-tool-list">
                  <li v-for="key in group.tools" :key="key" class="ol-tool-row">
                    <span class="ol-tool-dot" aria-hidden="true" />
                    <span class="ol-tool-name">{{ toolLabel(key) }}</span>
                    <code class="ol-tool-code" :title="key">{{ key }}</code>
                  </li>
                </ul>
              </div>
              <p class="ol-rail-note">
                <el-icon aria-hidden="true"><InfoFilled /></el-icon>
                <span>代建借用申请、维修工单等操作完成后，本页会给出提示；可前往「设备与耗材」查看进度。</span>
              </p>
            </section>

            <section v-if="quickEntries.length" class="ol-rail-block" aria-label="快捷入口">
              <div class="ol-rail-block-head">
                <span class="ol-rail-index" aria-hidden="true">03</span>
                <h3>快捷入口</h3>
              </div>
              <button
                v-for="entry in quickEntries"
                :key="entry.path"
                type="button"
                class="ol-rail-link"
                @click="goEntry(entry)"
              >
                <span class="ol-rail-link-icon" aria-hidden="true">
                  <el-icon><component :is="entry.icon" /></el-icon>
                </span>
                <span class="ol-rail-link-text">
                  <strong>{{ entry.label }}</strong>
                  <small>{{ entry.desc }}</small>
                </span>
                <el-icon class="ol-rail-link-arrow" aria-hidden="true"><ArrowRight /></el-icon>
              </button>
            </section>
          </div>
        </aside>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import AiCopilotPanel from '@/views/openlims/components/AiCopilotPanel.vue'
import { bindAiSession, listAiSessions } from '@/api/openlims/ai'
import {
  canAccessEquipment,
  canManageEquipment,
  canUseAi,
  ensureOpenLimsSession,
  isForbiddenError
} from '@/api/openlims/request'
import { AI_TOOL_LABELS, BUSINESS_TYPES, formatTime, labelOf, relativeTime } from '@/views/openlims/utils/dict'

defineOptions({ name: 'OpenLimsAiAssistant' })

const router = useRouter()

const accountLoading = ref(true)
const accountError = ref('')
const denied = ref(false)

const sessions = ref([])
const sessionsLoading = ref(false)
const sessionsError = ref('')
const creating = ref(false)
const activeSessionId = ref(null)
const activeSession = ref(null)
const mobileSessionsOpen = ref(false)

/* ---------- 工作台交互状态（仅前端） ---------- */
const query = ref('')
const typeFilter = ref('ALL')
const railOpen = ref(true)
const sessionsLoaded = ref(false)
const lastSyncedAt = ref(null)
const isNarrow = ref(false)
const searchInputRef = ref(null)
const mobileCloseRef = ref(null)
const mobileTriggerRef = ref(null)
const sessionListRef = ref(null)
let narrowMediaQuery = null

const BUSINESS_TAG_TYPES = {
  GENERAL: 'info',
  EQUIPMENT: 'primary',
  BORROWING: 'warning',
  MAINTENANCE: 'danger',
  CONSUMABLE: 'success'
}

/* 与 AI_TOOL_LABELS 对齐的只读 / 办理能力分组；新增工具时未列出的不会展示。 */
const TOOL_GROUPS = [
  {
    key: 'query',
    label: '查询与诊断',
    tools: ['query_equipment_status', 'get_equipment_detail', 'query_consumable_inventory', 'query_my_equipment_requests']
  },
  {
    key: 'action',
    label: '办理与编排',
    tools: ['create_borrow_request', 'create_maintenance_ticket', 'activate_skill']
  }
]

function normalizeSession(s) {
  if (!s || typeof s !== 'object' || !s.id) return null
  return {
    id: s.id,
    businessType: s.businessType || 'GENERAL',
    businessTypeLabel: s.businessTypeLabel || '',
    businessId: s.businessId || '',
    businessLabel: s.businessLabel || '',
    title: s.title || '',
    updatedAt: s.updatedAt || null
  }
}

function normalizeSessions(list) {
  return (Array.isArray(list) ? list : [])
    .map(normalizeSession)
    .filter(Boolean)
    .sort((a, b) => {
      const ta = a.updatedAt ? new Date(a.updatedAt).getTime() : 0
      const tb = b.updatedAt ? new Date(b.updatedAt).getTime() : 0
      return tb - ta
    })
}

function sessionTagType(type) {
  return BUSINESS_TAG_TYPES[type] || 'info'
}

function sessionTypeLabel(s) {
  return (s && s.businessTypeLabel) || labelOf(BUSINESS_TYPES, s && s.businessType, '通用助手')
}

function sessionTime(s) {
  if (!s || !s.updatedAt) return 0
  const t = new Date(s.updatedAt).getTime()
  return Number.isFinite(t) ? t : 0
}

function startOfDay(date) {
  return new Date(date.getFullYear(), date.getMonth(), date.getDate()).getTime()
}

function isActiveSession(s) {
  return !!s && String(s.id) === String(activeSessionId.value)
}

function goBack() {
  try {
    router.back()
  } catch (e) {
    /* ignore */
  }
}

/* ---------- 头部会话态势（全部取自 listAiSessions 的真实返回） ---------- */
const statsReady = computed(() => sessionsLoaded.value)

const todayUpdatedCount = computed(() => {
  const today = startOfDay(new Date())
  return sessions.value.filter((s) => sessionTime(s) && startOfDay(new Date(sessionTime(s))) === today).length
})

const coveredTypeCount = computed(() => {
  const known = new Set(BUSINESS_TYPES.map((t) => t.value))
  return new Set(sessions.value.map((s) => s.businessType).filter((t) => t && known.has(t))).size
})

const syncState = computed(() => {
  if (sessionsLoading.value) return 'loading'
  if (sessionsError.value) return 'error'
  if (lastSyncedAt.value) return 'ok'
  return 'idle'
})

const syncText = computed(() => {
  if (syncState.value === 'loading') return sessionsLoaded.value ? '正在刷新会话' : '正在同步会话'
  if (syncState.value === 'error') return '同步失败，请重试'
  if (lastSyncedAt.value) return `已同步 ${formatTime(lastSyncedAt.value) || '--:--'}`
  return '等待同步'
})

/* ---------- 会话检索 / 分组 ---------- */
const typeOptions = computed(() => {
  const counts = new Map()
  sessions.value.forEach((s) => {
    if (s.businessType) counts.set(s.businessType, (counts.get(s.businessType) || 0) + 1)
  })
  return BUSINESS_TYPES.map((t) => ({ value: t.value, label: t.label, count: counts.get(t.value) || 0 }))
    .filter((t) => t.count > 0)
})

watch(typeOptions, (opts) => {
  if (typeFilter.value !== 'ALL' && !opts.some((o) => o.value === typeFilter.value)) {
    typeFilter.value = 'ALL'
  }
})

const filterActive = computed(() => !!query.value.trim() || typeFilter.value !== 'ALL')

const visibleSessions = computed(() => {
  const q = query.value.trim().toLowerCase()
  return sessions.value.filter((s) => {
    if (typeFilter.value !== 'ALL' && s.businessType !== typeFilter.value) return false
    if (!q) return true
    return [s.title, s.businessLabel, s.businessTypeLabel, sessionTypeLabel(s), s.businessId]
      .filter(Boolean)
      .some((text) => String(text).toLowerCase().includes(q))
  })
})

const groupedSessions = computed(() => {
  const today = startOfDay(new Date())
  const groups = [
    { key: 'today', label: '今日', items: [] },
    { key: 'earlier', label: '更早', items: [] }
  ]
  visibleSessions.value.forEach((s) => {
    const t = sessionTime(s)
    if (t && startOfDay(new Date(t)) === today) groups[0].items.push(s)
    else groups[1].items.push(s)
  })
  return groups.filter((g) => g.items.length)
})

/* ---------- 右侧工作台侧栏 ---------- */
const boundObjectLabel = computed(() => {
  const s = activeSession.value
  if (!s || !s.businessId) return '未绑定业务对象'
  return s.businessLabel || String(s.businessId)
})

const toolGroups = computed(() =>
  TOOL_GROUPS.map((group) => ({
    ...group,
    tools: group.tools.filter((key) => !!AI_TOOL_LABELS[key])
  })).filter((group) => group.tools.length)
)

const toolTotal = computed(() => toolGroups.value.reduce((total, group) => total + group.tools.length, 0))

function toolLabel(key) {
  return AI_TOOL_LABELS[key] || key
}

const quickEntries = computed(() => {
  const entries = []
  let canOpenEquipment = false
  try {
    canOpenEquipment = !!(canAccessEquipment() || canManageEquipment())
  } catch (e) {
    canOpenEquipment = false
  }
  if (canOpenEquipment) {
    entries.push({
      path: '/openlims/equipment',
      label: '设备与耗材',
      desc: '台账 · 借用 · 维修 · 耗材',
      icon: 'Monitor'
    })
  }
  return entries
})

function goEntry(entry) {
  if (!entry || !entry.path) return
  try {
    const result = router.push(entry.path)
    if (result && typeof result.catch === 'function') result.catch(() => {})
  } catch (e) {
    /* ignore */
  }
}

/* ---------- 会话选择 / 移动端抽屉 ---------- */
function restoreMobileTriggerFocus() {
  nextTick(() => {
    const trigger = mobileTriggerRef.value
    const el = trigger && (trigger.$el || trigger)
    if (el && typeof el.focus === 'function') el.focus()
  })
}

function openMobileSessions() {
  mobileSessionsOpen.value = true
  nextTick(() => {
    if (mobileCloseRef.value && typeof mobileCloseRef.value.focus === 'function') mobileCloseRef.value.focus()
  })
}

function closeMobileSessions(restoreFocus = false) {
  const wasOpen = mobileSessionsOpen.value
  mobileSessionsOpen.value = false
  if (wasOpen && restoreFocus) restoreMobileTriggerFocus()
}

function setActive(s) {
  if (!s || !s.id) return
  const wasDrawerOpen = mobileSessionsOpen.value
  activeSessionId.value = s.id
  activeSession.value = { ...s }
  mobileSessionsOpen.value = false
  if (wasDrawerOpen) restoreMobileTriggerFocus()
}

function selectSession(s) {
  if (!s || !s.id) return
  if (String(s.id) === String(activeSessionId.value)) {
    if (mobileSessionsOpen.value) closeMobileSessions(true)
    else mobileSessionsOpen.value = false
    return
  }
  setActive(s)
}

function sessionButtons() {
  const root = sessionListRef.value
  return root ? Array.from(root.querySelectorAll('.ol-session-item')) : []
}

function moveSessionFocus(delta) {
  const items = sessionButtons()
  if (!items.length) return
  const current = items.indexOf(document.activeElement)
  let next = current < 0 ? (delta > 0 ? 0 : items.length - 1) : current + delta
  next = Math.min(items.length - 1, Math.max(0, next))
  items[next].focus()
}

function focusSessionEdge(edge) {
  const items = sessionButtons()
  if (!items.length) return
  const target = edge === 'last' ? items[items.length - 1] : items[0]
  target.focus()
}

function handleSessionListKeydown(event) {
  if (event.altKey || event.ctrlKey || event.metaKey) return
  if (event.key === 'ArrowDown') {
    event.preventDefault()
    moveSessionFocus(1)
  } else if (event.key === 'ArrowUp') {
    event.preventDefault()
    moveSessionFocus(-1)
  } else if (event.key === 'Home') {
    event.preventDefault()
    focusSessionEdge('first')
  } else if (event.key === 'End') {
    event.preventDefault()
    focusSessionEdge('last')
  }
}

/* 移动端会话抽屉是模态层：Tab / Shift+Tab 在抽屉内循环，避免焦点逃逸到遮罩后的页面。 */
function handleSideKeydown(event) {
  if (event.key !== 'Tab' || !isNarrow.value || !mobileSessionsOpen.value) return
  const root = event.currentTarget
  if (!(root instanceof HTMLElement)) return
  const nodes = Array.from(
    root.querySelectorAll('button:not([disabled]), input:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])')
  ).filter((el) => el.getClientRects().length > 0)
  if (!nodes.length) return
  const first = nodes[0]
  const last = nodes[nodes.length - 1]
  const active = document.activeElement
  if (event.shiftKey) {
    if (active === first || !root.contains(active)) {
      event.preventDefault()
      last.focus()
    }
  } else if (active === last) {
    event.preventDefault()
    first.focus()
  }
}

/* ---------- 搜索与快捷键 ---------- */
function clearQuery() {
  query.value = ''
  nextTick(() => {
    if (searchInputRef.value && typeof searchInputRef.value.focus === 'function') searchInputRef.value.focus()
  })
}

function resetFilters() {
  query.value = ''
  typeFilter.value = 'ALL'
}

function handleSearchEsc() {
  if (query.value) {
    query.value = ''
    return
  }
  if (isNarrow.value && mobileSessionsOpen.value) {
    closeMobileSessions(true)
    return
  }
  if (searchInputRef.value && typeof searchInputRef.value.blur === 'function') searchInputRef.value.blur()
}

function focusSearch() {
  if (isNarrow.value && !mobileSessionsOpen.value) mobileSessionsOpen.value = true
  nextTick(() => {
    const input = searchInputRef.value
    if (!input) return
    if (typeof input.focus === 'function') input.focus()
    if (typeof input.select === 'function' && query.value) input.select()
  })
}

function isEditableTarget(target) {
  if (!(target instanceof Element)) return false
  return !!target.closest('input, textarea, select, [contenteditable="true"], [contenteditable=""], [role="textbox"]')
}

function hasBlockingOverlay() {
  // RuoYi 移动端导航抽屉打开时，/ 不应越过它打开会话抽屉
  if (document.querySelector('.app-wrapper.mobile.openSidebar')) return true
  const overlays = document.querySelectorAll('.el-overlay, .el-message-box, .el-dialog, .el-drawer')
  for (const el of overlays) {
    if (!(el instanceof HTMLElement)) continue
    if (!el.getClientRects().length) continue
    const style = window.getComputedStyle(el)
    if (style.display !== 'none' && style.visibility !== 'hidden') return true
  }
  return false
}

function handleGlobalKeydown(event) {
  if (event.defaultPrevented || event.isComposing || event.repeat) return
  if (event.key === 'Escape') {
    if (isNarrow.value && mobileSessionsOpen.value && !isEditableTarget(event.target)) {
      closeMobileSessions(true)
    }
    return
  }
  if (event.key !== '/') return
  if (event.ctrlKey || event.metaKey || event.altKey) return
  if (accountLoading.value || accountError.value || denied.value) return
  if (isEditableTarget(event.target) || hasBlockingOverlay()) return
  event.preventDefault()
  focusSearch()
}

function handleNarrowChange(event) {
  isNarrow.value = !!(event && event.matches)
  if (!isNarrow.value && mobileSessionsOpen.value) mobileSessionsOpen.value = false
}

/* ---------- 会话请求（保持原有加载 / 新建 / 绑定逻辑） ---------- */
function handleSessionBound(s) {
  const normalized = normalizeSession(s)
  if (!normalized) return
  const idx = sessions.value.findIndex((x) => String(x.id) === String(normalized.id))
  if (idx >= 0) {
    sessions.value.splice(idx, 1, { ...sessions.value[idx], ...normalized })
  } else {
    sessions.value.unshift(normalized)
  }
  sessions.value.sort((a, b) => {
    const ta = a.updatedAt ? new Date(a.updatedAt).getTime() : 0
    const tb = b.updatedAt ? new Date(b.updatedAt).getTime() : 0
    return tb - ta
  })
  if (activeSession.value && String(activeSession.value.id) === String(normalized.id)) {
    activeSession.value = { ...activeSession.value, ...normalized }
  } else if (!activeSessionId.value) {
    setActive(normalized)
  }
  sessionsLoaded.value = true
  lastSyncedAt.value = new Date()
}

function handleMutated(payload) {
  const tools = (payload && payload.tools) || []
  const names = tools.map((t) => AI_TOOL_LABELS[t] || t).join('、') || '业务操作'
  ElMessage.success(`AI 已代为提交业务操作（${names}），可在「设备与耗材」页面查看进度`)
}

async function loadSessions(manual = false) {
  if (sessionsLoading.value) return
  sessionsLoading.value = true
  sessionsError.value = ''
  try {
    const list = await listAiSessions({ silentError: true })
    sessions.value = normalizeSessions(list)
    sessionsLoaded.value = true
    lastSyncedAt.value = new Date()
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
      return
    }
    sessionsError.value = (err && err.message) || '会话列表加载失败'
    return
  } finally {
    sessionsLoading.value = false
  }

  if (activeSessionId.value) {
    const hit = sessions.value.find((s) => String(s.id) === String(activeSessionId.value))
    if (hit) activeSession.value = { ...(activeSession.value || {}), ...hit }
    return
  }
  if (sessions.value.length) {
    setActive(sessions.value[0])
  } else {
    await handleNewSession(true)
  }
}

async function handleNewSession(auto = false) {
  if (creating.value) return
  if (
    !auto &&
    activeSession.value &&
    String(activeSession.value.title || '').startsWith('新对话')
  ) {
    ElMessage.info('当前已是新会话，直接开始提问即可')
    mobileSessionsOpen.value = false
    return
  }
  creating.value = true
  try {
    const res = await bindAiSession('GENERAL', null, null, { silentError: true })
    const normalized = normalizeSession(res)
    if (!normalized) {
      ElMessage.error('新建会话失败：响应格式异常')
      return
    }
    sessions.value = [normalized, ...sessions.value.filter((x) => String(x.id) !== String(normalized.id))]
    sessionsError.value = ''
    sessionsLoaded.value = true
    lastSyncedAt.value = new Date()
    setActive(normalized)
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      ElMessage.error((err && err.message) || '新建会话失败')
      if (!sessions.value.length) sessionsError.value = (err && err.message) || '新建会话失败'
    }
  } finally {
    creating.value = false
  }
}

async function init() {
  accountLoading.value = true
  accountError.value = ''
  denied.value = false
  sessionsError.value = ''
  sessionsLoaded.value = false
  lastSyncedAt.value = null
  try {
    await ensureOpenLimsSession()
  } catch (err) {
    accountError.value = (err && err.message) || '登录状态校验失败，请重新登录后再试'
    accountLoading.value = false
    return
  }
  accountLoading.value = false
  if (!canUseAi()) {
    denied.value = true
    return
  }
  await loadSessions()
}

onMounted(() => {
  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    narrowMediaQuery = window.matchMedia('(max-width: 900px)')
    isNarrow.value = narrowMediaQuery.matches
    if (typeof narrowMediaQuery.addEventListener === 'function') {
      narrowMediaQuery.addEventListener('change', handleNarrowChange)
    } else if (typeof narrowMediaQuery.addListener === 'function') {
      narrowMediaQuery.addListener(handleNarrowChange)
    }
  }
  window.addEventListener('keydown', handleGlobalKeydown)
  init()
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', handleGlobalKeydown)
  if (narrowMediaQuery) {
    if (typeof narrowMediaQuery.removeEventListener === 'function') {
      narrowMediaQuery.removeEventListener('change', handleNarrowChange)
    } else if (typeof narrowMediaQuery.removeListener === 'function') {
      narrowMediaQuery.removeListener(handleNarrowChange)
    }
  }
})
</script>

<style scoped>
.ol-ai-assistant {
  --ol-mono: 'Cascadia Code', 'JetBrains Mono', 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  --ol-accent-ink: color-mix(in srgb, var(--el-color-primary) 45%, var(--el-text-color-primary));
  --ol-danger-ink: color-mix(in srgb, var(--el-color-danger) 55%, var(--el-text-color-primary));
  --ol-placeholder-ink: color-mix(in srgb, var(--el-text-color-regular) 84%, var(--el-text-color-secondary));
  /*
   * 外观预设会把主色浅阶以内联变量固定为浅色，暗色模式下不会自动切换。
   * 本页的选中态 / 头部底纹改用按当前底色派生的局部 tint，明暗都能保持正确对比。
   */
  --ol-tint-5: color-mix(in srgb, var(--el-color-primary) 50%, var(--el-bg-color));
  --ol-tint-7: color-mix(in srgb, var(--el-color-primary) 28%, var(--el-bg-color));
  --ol-tint-8: color-mix(in srgb, var(--el-color-primary) 20%, var(--el-bg-color));
  --ol-tint-9: color-mix(in srgb, var(--el-color-primary) 10%, var(--el-bg-color));
  /* 语义标签文字：把品牌色与正文墨色混合，避免小字号纯色文字在浅色主题下对比不足 */
  --ol-tag-info-ink: color-mix(in srgb, var(--el-text-color-secondary) 40%, var(--el-text-color-primary));
  --ol-tag-success-ink: color-mix(in srgb, var(--el-color-success) 40%, var(--el-text-color-primary));
  --ol-tag-warning-ink: color-mix(in srgb, var(--el-color-warning) 40%, var(--el-text-color-primary));
  --ol-tag-danger-ink: color-mix(in srgb, var(--el-color-danger) 40%, var(--el-text-color-primary));
  display: flex;
  flex-direction: column;
  height: calc(100vh - 88px);
  min-height: 540px;
  box-sizing: border-box;
}

.ol-assistant-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px 16px;
}

/* ---------- 工作台头部 ---------- */
.ol-assistant-head.ol-wb-hero {
  position: relative;
  flex-shrink: 0;
  margin: 0 0 12px;
  padding: 12px 18px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  background:
    radial-gradient(120% 170% at 100% 0%, var(--ol-tint-8) 0%, transparent 48%),
    linear-gradient(120deg, var(--ol-tint-9) 0%, var(--el-bg-color) 64%);
  overflow: hidden;
  animation: ol-wb-rise 0.32s cubic-bezier(0.22, 0.8, 0.36, 1) both;
}

.ol-wb-hero-top {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px 20px;
  flex-wrap: wrap;
}

.ol-wb-hero-main {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  min-width: 0;
  flex: 1 1 360px;
}

.ol-wb-emblem {
  flex-shrink: 0;
  width: 44px;
  height: 44px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 12px;
  color: var(--ol-accent-ink);
  background: var(--ol-tint-8);
  border: 1px solid var(--ol-tint-7);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.35);
}

.ol-wb-hero-copy {
  min-width: 0;
}

.ol-wb-kicker {
  font-size: 10.5px;
  font-weight: 600;
  line-height: 1.5;
  letter-spacing: 0.08em;
  color: var(--ol-accent-ink);
}

.ol-wb-heading {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 1px;
}

.ol-wb-heading h2 {
  margin: 0;
  font-size: 19px;
  font-weight: 650;
  line-height: 1.35;
  letter-spacing: 0.01em;
  color: var(--el-text-color-primary);
}

.ol-wb-hero-copy p {
  margin: 3px 0 0;
  max-width: 680px;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--el-text-color-regular);
}

.ol-assistant-head-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
  margin-left: auto;
}

.ol-assistant-head-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.ol-rail-toggle {
  color: var(--el-text-color-regular);
}

.ol-rail-toggle:hover {
  color: var(--ol-accent-ink);
  background: var(--ol-tint-9);
}

/* 实时会话态势条 */
.ol-wb-telemetry {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 18px;
  margin-top: 8px;
  padding-top: 7px;
  border-top: 1px dashed var(--el-border-color);
}

.ol-wb-stat {
  display: inline-flex;
  align-items: baseline;
  gap: 6px;
  white-space: nowrap;
}

.ol-wb-stat-label {
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-wb-stat-value {
  font-family: var(--ol-mono);
  font-size: 12.5px;
  font-weight: 600;
  line-height: 1.5;
  letter-spacing: 0.01em;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.ol-wb-stat-unit {
  font-family: inherit;
  font-size: 11px;
  font-weight: 400;
  color: var(--el-text-color-regular);
}

.ol-wb-sync {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-left: auto;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
  white-space: nowrap;
}

.ol-wb-sync-dot {
  width: 6px;
  height: 6px;
  flex-shrink: 0;
  border-radius: 50%;
  background: var(--el-color-info);
}

.ol-wb-sync.is-ok .ol-wb-sync-dot {
  background: var(--el-color-success);
}

.ol-wb-sync.is-loading .ol-wb-sync-dot {
  background: var(--el-color-primary);
  animation: ol-wb-pulse 1.1s ease-in-out infinite;
}

.ol-wb-sync.is-error {
  color: var(--ol-danger-ink);
}

.ol-wb-sync.is-error .ol-wb-sync-dot {
  background: var(--el-color-danger);
}

/* ---------- 主体三栏 ---------- */
.ol-assistant-shell {
  flex: 1;
  min-height: 0;
  display: flex;
  align-items: stretch;
  gap: 14px;
}

.ol-mobile-only {
  display: none !important;
}

/* ---------- 会话侧栏 ---------- */
.ol-session-side {
  width: 268px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
  margin: 0;
  padding: 0;
  box-sizing: border-box;
  font-family: inherit;
  font-size: 14px;
  line-height: normal;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  overflow: hidden;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.02);
}

.ol-session-side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 11px 10px 10px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-extra-light);
  flex-shrink: 0;
}

.ol-session-side-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.ol-session-side-title .el-icon {
  font-size: 16px;
  color: var(--ol-accent-ink);
}

.ol-side-head-right {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ol-session-total {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 24px;
  height: 20px;
  padding: 0 7px;
  border-radius: 10px;
  background: var(--el-fill-color);
  font-family: var(--ol-mono);
  font-size: 11px;
  font-weight: 500;
  line-height: 1;
  color: var(--el-text-color-regular);
  font-variant-numeric: tabular-nums;
}

.ol-icon-btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--el-text-color-regular);
  font-size: 15px;
  cursor: pointer;
  transition: background-color 0.18s ease, color 0.18s ease;
}

.ol-icon-btn:hover {
  background: var(--el-fill-color);
  color: var(--el-text-color-primary);
}

.ol-icon-btn:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}

.ol-session-tools {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex-shrink: 0;
  padding: 10px 10px 8px;
}

.ol-session-search {
  position: relative;
  display: flex;
  align-items: center;
  height: 34px;
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  background: var(--el-fill-color-blank);
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.ol-session-search:hover {
  border-color: var(--el-border-color-darker);
}

.ol-session-search:focus-within {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--ol-tint-8);
}

.ol-search-icon {
  position: absolute;
  left: 9px;
  font-size: 14px;
  color: var(--el-text-color-secondary);
  pointer-events: none;
}

.ol-search-input {
  flex: 1;
  min-width: 0;
  width: 100%;
  height: 100%;
  padding: 0 30px 0 29px;
  border: 0;
  outline: none;
  border-radius: 8px;
  background: transparent;
  font-family: inherit;
  font-size: 12.5px;
  line-height: 1.4;
  color: var(--el-text-color-primary);
  appearance: none;
  -webkit-appearance: none;
}

.ol-search-input::placeholder {
  color: var(--ol-placeholder-ink);
  opacity: 1;
}

.ol-search-input::-webkit-search-cancel-button,
.ol-search-input::-webkit-search-decoration {
  -webkit-appearance: none;
  appearance: none;
  display: none;
}

.ol-search-clear {
  position: absolute;
  right: 5px;
  top: 50%;
  transform: translateY(-50%);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: var(--el-text-color-regular);
  font-size: 14px;
  cursor: pointer;
  transition: background-color 0.18s ease, color 0.18s ease;
}

.ol-search-clear:hover {
  background: var(--el-fill-color);
  color: var(--el-text-color-primary);
}

.ol-search-clear:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 0;
}

.ol-search-kbd {
  position: absolute;
  right: 7px;
  top: 50%;
  transform: translateY(-50%);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-fill-color-light);
  font-family: var(--ol-mono);
  font-size: 10.5px;
  line-height: 1;
  color: var(--el-text-color-regular);
  pointer-events: none;
}

.ol-type-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ol-type-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  height: 26px;
  padding: 0 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: transparent;
  font-family: inherit;
  font-size: 12px;
  font-weight: 400;
  line-height: 1;
  color: var(--el-text-color-regular);
  white-space: nowrap;
  cursor: pointer;
  transition: background-color 0.18s ease, border-color 0.18s ease, color 0.18s ease;
}

.ol-type-chip:hover {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color);
  color: var(--el-text-color-primary);
}

.ol-type-chip:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}

.ol-type-chip.is-active {
  background: var(--ol-tint-9);
  border-color: var(--ol-tint-5);
  color: var(--ol-accent-ink);
  font-weight: 600;
}

.ol-chip-count {
  font-family: var(--ol-mono);
  font-size: 10px;
  font-weight: 500;
  line-height: 1;
  opacity: 0.9;
  font-variant-numeric: tabular-nums;
}

.ol-session-loading {
  padding: 14px;
}

.ol-session-error {
  margin: 4px 12px 12px;
  width: auto;
}

.ol-session-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  padding: 28px 18px;
  color: var(--el-text-color-secondary);
  text-align: center;
}

.ol-session-empty p {
  margin: 8px 0 0;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-session-empty span {
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}

.ol-reset-btn {
  margin-top: 4px;
}

.ol-session-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 8px 8px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  scrollbar-width: thin;
  scrollbar-color: var(--el-border-color) transparent;
  overscroll-behavior: contain;
}

.ol-session-group {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.ol-session-group + .ol-session-group {
  margin-top: 6px;
}

.ol-session-group-head {
  position: sticky;
  top: 0;
  z-index: 2;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 6px 4px;
  background: var(--el-bg-color);
  font-size: 11px;
  font-weight: 600;
  line-height: 1.5;
  letter-spacing: 0.04em;
  color: var(--el-text-color-regular);
}

.ol-group-count {
  display: inline-flex;
  align-items: center;
  height: 16px;
  padding: 0 5px;
  border-radius: 8px;
  background: var(--el-fill-color);
  font-family: var(--ol-mono);
  font-size: 10px;
  font-weight: 500;
  letter-spacing: 0;
}

.ol-session-item {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 6px;
  width: 100%;
  padding: 9px 10px 9px 12px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  font-family: inherit;
  text-align: left;
  color: var(--el-text-color-primary);
  cursor: pointer;
  transition: background-color 0.18s ease, border-color 0.18s ease;
}

.ol-session-item:hover {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color-extra-light);
}

.ol-session-item:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.ol-session-item.is-active {
  background: var(--ol-tint-9);
  border-color: var(--ol-tint-7);
}

.ol-session-item.is-active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  width: 3px;
  height: 18px;
  margin-top: -9px;
  border-radius: 0 3px 3px 0;
  background: var(--el-color-primary);
}

.ol-session-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  width: 100%;
}

.ol-session-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.5;
  color: var(--el-text-color-primary);
}

.ol-session-item.is-active .ol-session-title {
  color: var(--ol-accent-ink);
  font-weight: 600;
}

.ol-session-live {
  flex-shrink: 0;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--el-color-primary);
  box-shadow: 0 0 0 3px var(--ol-tint-8);
}

.ol-session-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-width: 0;
}

.ol-session-meta :deep(.el-tag) {
  max-width: 148px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ol-session-time {
  flex-shrink: 0;
  white-space: nowrap;
  font-size: 11.5px;
  line-height: 1.4;
  color: var(--el-text-color-regular);
  font-variant-numeric: tabular-nums;
}

.ol-session-foot {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-extra-light);
  font-size: 11.5px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-session-foot-hint {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
}

.ol-session-foot kbd {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-bg-color);
  font-family: var(--ol-mono);
  font-size: 10px;
  line-height: 1;
  color: var(--el-text-color-regular);
}

.ol-session-foot-count {
  margin-left: auto;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.ol-session-mask {
  display: none;
}

/* ---------- 对话区 ---------- */
.ol-chat-area {
  flex: 1;
  min-width: 0;
  min-height: 0;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  overflow: hidden;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.025);
  animation: ol-wb-fade 0.3s ease 0.05s both;
}

.ol-chat-placeholder {
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}

/* ---------- 右侧工作台侧栏 ---------- */
.ol-wb-rail {
  width: 264px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  min-height: 0;
  margin: 0;
  padding: 0;
  box-sizing: border-box;
  font-family: inherit;
  font-size: 14px;
  line-height: normal;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  overflow: hidden;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.02);
  animation: ol-wb-fade 0.3s ease 0.08s both;
}

.ol-wb-rail-head {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 11px 8px 10px 14px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-extra-light);
}

.ol-wb-rail-title {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.ol-wb-rail-title .el-icon {
  font-size: 16px;
  color: var(--ol-accent-ink);
}

.ol-wb-rail-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 10px 8px;
  scrollbar-width: thin;
  scrollbar-color: var(--el-border-color) transparent;
  overscroll-behavior: contain;
}

.ol-rail-block {
  padding: 8px 0 7px;
}

.ol-rail-block + .ol-rail-block {
  border-top: 1px solid var(--el-border-color-lighter);
}

.ol-rail-block-head {
  display: flex;
  align-items: baseline;
  gap: 7px;
  margin-bottom: 6px;
}

.ol-rail-index {
  font-family: var(--ol-mono);
  font-size: 10px;
  font-weight: 600;
  line-height: 1;
  letter-spacing: 0.04em;
  color: var(--ol-accent-ink);
}

.ol-rail-block-head h3 {
  margin: 0;
  font-size: 12.5px;
  font-weight: 600;
  line-height: 1.4;
  letter-spacing: 0.01em;
  color: var(--el-text-color-primary);
}

.ol-rail-badge {
  margin-left: auto;
  padding: 0 6px;
  border-radius: 8px;
  background: var(--el-fill-color);
  font-family: var(--ol-mono);
  font-size: 10.5px;
  line-height: 17px;
  color: var(--el-text-color-regular);
}

.ol-rail-session-title {
  margin: 0 0 5px;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-primary);
  overflow-wrap: anywhere;
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.ol-rail-session-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  margin-bottom: 6px;
  font-size: 11.5px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-rail-session-meta :deep(.el-tag) {
  max-width: 150px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ol-rail-time {
  color: var(--el-text-color-regular);
  font-variant-numeric: tabular-nums;
}

/* 标签文字统一使用随明暗自适应的语义墨色（保留各业务类型的色相区分） */
.ol-wb-heading :deep(.el-tag--primary),
.ol-session-meta :deep(.el-tag--primary),
.ol-rail-session-meta :deep(.el-tag--primary) {
  color: var(--ol-accent-ink);
}

.ol-session-meta :deep(.el-tag--info),
.ol-rail-session-meta :deep(.el-tag--info) {
  color: var(--ol-tag-info-ink);
}

.ol-session-meta :deep(.el-tag--success),
.ol-rail-session-meta :deep(.el-tag--success) {
  color: var(--ol-tag-success-ink);
}

.ol-session-meta :deep(.el-tag--warning),
.ol-rail-session-meta :deep(.el-tag--warning) {
  color: var(--ol-tag-warning-ink);
}

.ol-session-meta :deep(.el-tag--danger),
.ol-rail-session-meta :deep(.el-tag--danger) {
  color: var(--ol-tag-danger-ink);
}

.ol-rail-facts {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.ol-rail-facts > div {
  display: flex;
  align-items: baseline;
  gap: 8px;
  font-size: 12px;
  line-height: 1.5;
}

.ol-rail-facts dt {
  flex-shrink: 0;
  width: 54px;
  color: var(--el-text-color-regular);
}

.ol-rail-facts dd {
  flex: 1;
  min-width: 0;
  margin: 0;
  color: var(--el-text-color-primary);
  overflow-wrap: anywhere;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.ol-rail-facts dd.is-muted {
  color: var(--el-text-color-regular);
}

.ol-rail-empty {
  margin: 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--el-text-color-regular);
}

.ol-tool-group + .ol-tool-group {
  margin-top: 4px;
}

.ol-tool-group-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding-bottom: 2px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-tool-group-head span:last-child {
  font-family: var(--ol-mono);
  font-size: 10px;
  font-weight: 500;
}

.ol-tool-list {
  margin: 0;
  padding: 0;
  list-style: none;
  display: flex;
  flex-direction: column;
}

.ol-tool-row {
  display: flex;
  align-items: center;
  gap: 6px;
  height: 21px;
  min-width: 0;
}

.ol-tool-dot {
  flex-shrink: 0;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--el-color-primary);
}

.ol-tool-group.is-action .ol-tool-dot {
  border-radius: 1.5px;
  background: var(--ol-accent-ink);
}

.ol-tool-name {
  flex-shrink: 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-primary);
  white-space: nowrap;
}

.ol-tool-code {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  text-align: right;
  font-family: var(--ol-mono);
  font-size: 10px;
  line-height: 1.5;
  letter-spacing: -0.01em;
  color: var(--el-text-color-regular);
}

.ol-rail-note {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin: 7px 0 0;
  padding: 6px 8px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--el-text-color-regular);
}

.ol-rail-note .el-icon {
  flex-shrink: 0;
  margin-top: 2px;
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.ol-rail-link {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 6px 8px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
  font-family: inherit;
  text-align: left;
  color: var(--el-text-color-primary);
  cursor: pointer;
  transition: background-color 0.18s ease, border-color 0.18s ease;
}

.ol-rail-link:hover {
  background: var(--el-fill-color-light);
  border-color: var(--el-border-color);
}

.ol-rail-link:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}

.ol-rail-link-icon {
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: 7px;
  background: var(--ol-tint-9);
  color: var(--ol-accent-ink);
  font-size: 15px;
}

.ol-rail-link-text {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.ol-rail-link-text strong {
  font-size: 12.5px;
  font-weight: 600;
  line-height: 1.45;
  color: var(--el-text-color-primary);
}

.ol-rail-link-text small {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 11px;
  line-height: 1.45;
  color: var(--el-text-color-regular);
}

.ol-rail-link-arrow {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--el-text-color-regular);
}

/* ---------- 动效 ---------- */
@keyframes ol-wb-rise {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: none;
  }
}

@keyframes ol-wb-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.35;
    transform: scale(0.78);
  }
}

@keyframes ol-wb-fade {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

/* ---------- 响应式 ---------- */
@media (max-width: 1399.98px) {
  .ol-wb-rail {
    display: none !important;
  }

  .ol-rail-toggle {
    display: none !important;
  }
}

@media (max-width: 1199.98px) {
  .ol-assistant-head.ol-wb-hero {
    padding: 10px 16px 9px;
  }

  .ol-wb-telemetry {
    margin-top: 7px;
    padding-top: 6px;
  }
}

@media (max-width: 900px) {
  .ol-ai-assistant {
    height: calc(100vh - 92px);
    min-height: 480px;
  }

  .ol-assistant-head.ol-wb-hero {
    padding: 10px 14px 9px;
    margin-bottom: 10px;
  }

  .ol-wb-hero-top {
    gap: 8px 20px;
  }

  .ol-wb-emblem {
    width: 40px;
    height: 40px;
    border-radius: 10px;
  }

  .ol-wb-heading h2 {
    font-size: 18px;
  }

  .ol-wb-hero-copy p {
    font-size: 12.5px;
  }

  .ol-assistant-head-actions {
    width: 100%;
    flex-wrap: wrap;
  }

  .ol-assistant-head-actions :deep(.el-button) {
    flex: 1 1 auto;
  }

  .ol-mobile-only {
    display: inline-flex !important;
  }

  .ol-wb-telemetry {
    gap: 4px 14px;
  }

  .ol-wb-sync {
    margin-left: 0;
  }

  .ol-session-side {
    position: fixed;
    top: 0;
    bottom: 0;
    left: 0;
    z-index: 2400;
    width: 292px;
    max-width: 86vw;
    border-radius: 0;
    border: 0;
    transform: translateX(-105%);
    transition: transform 0.24s ease;
    box-shadow: 4px 0 24px rgba(0, 0, 0, 0.16);
  }

  .ol-session-side.is-mobile-open {
    transform: translateX(0);
  }

  .ol-session-side-head {
    padding: 14px 10px 12px 16px;
  }

  .ol-session-side-title {
    font-size: 15px;
  }

  .ol-session-tools {
    padding: 12px 12px 10px;
  }

  .ol-session-search {
    height: 40px;
  }

  .ol-search-input {
    font-size: 13.5px;
  }

  .ol-search-kbd {
    display: none;
  }

  .ol-type-chip {
    height: 34px;
    padding: 0 11px;
    font-size: 12.5px;
  }

  .ol-session-list {
    padding: 0 10px 10px;
  }

  .ol-session-item {
    padding: 10px 10px 10px 12px;
  }

  .ol-session-title {
    font-size: 13.5px;
  }

  .ol-session-time {
    font-size: 12px;
  }

  .ol-session-foot {
    padding: 9px 14px;
  }

  .ol-session-foot-hint {
    display: none;
  }

  .ol-session-mask {
    display: block;
    position: fixed;
    inset: 0;
    z-index: 2399;
    background: rgba(0, 0, 0, 0.38);
    animation: ol-wb-fade 0.2s ease both;
  }
}

@media (max-width: 600px) {
  .ol-assistant-head.ol-wb-hero {
    padding: 10px 12px 8px;
  }

  .ol-wb-hero-main {
    gap: 9px;
    flex-basis: 100%;
  }

  .ol-wb-emblem {
    width: 36px;
    height: 36px;
    border-radius: 9px;
  }

  .ol-wb-kicker {
    font-size: 10px;
    letter-spacing: 0.05em;
  }

  .ol-wb-heading h2 {
    font-size: 17px;
  }

  /* 窄屏优先保证对话区高度：说明文案在桌面与平板保留，手机端省略 */
  .ol-wb-hero-copy p {
    display: none;
  }

  .ol-assistant-head-actions {
    gap: 6px;
  }

  .ol-wb-telemetry {
    margin-top: 8px;
    padding-top: 7px;
    gap: 3px 12px;
  }

  .ol-wb-stat-label {
    font-size: 11.5px;
  }

  .ol-wb-sync {
    font-size: 11.5px;
  }

  .ol-wb-hero-copy .el-tag {
    height: 20px;
    padding: 0 6px;
    font-size: 11px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ol-assistant-head.ol-wb-hero,
  .ol-chat-area,
  .ol-wb-rail,
  .ol-session-mask,
  .ol-wb-sync-dot {
    animation: none !important;
  }

  .ol-session-side,
  .ol-session-item,
  .ol-type-chip,
  .ol-rail-link,
  .ol-icon-btn,
  .ol-search-clear,
  .ol-session-search,
  .ol-rail-toggle {
    transition: none !important;
  }
}
</style>
