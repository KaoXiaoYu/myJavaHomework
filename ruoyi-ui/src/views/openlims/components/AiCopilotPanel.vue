<template>
  <div class="ol-copilot" :style="{ height: panelHeight }">
    <!-- 无权限 -->
    <div v-if="permissionDenied" class="ol-copilot-state">
      <el-result icon="warning" title="无 AI 助手使用权限" sub-title="当前账号未开通 AI_USE 权限，请联系管理员开通后再试。">
        <template #extra>
          <el-button type="primary" icon="Refresh" @click="init">重新检查</el-button>
        </template>
      </el-result>
    </div>

    <!-- 初始化失败 -->
    <div v-else-if="fatalError" class="ol-copilot-state">
      <el-result icon="error" title="AI 助手加载失败" :sub-title="fatalError">
        <template #extra>
          <el-button type="primary" icon="Refresh" @click="init">重试</el-button>
        </template>
      </el-result>
    </div>

    <template v-else>
      <!-- 头部：标题 / 绑定业务 / 模型选择 -->
      <header v-if="showHeader" class="ol-copilot-head">
        <div class="ol-copilot-head-main">
          <div class="ol-copilot-avatar">
            <el-icon :size="20"><MagicStick /></el-icon>
          </div>
          <div class="ol-copilot-titles">
            <div class="ol-copilot-title">实验室 AI 运维助手</div>
            <div class="ol-copilot-sub">
              <el-tag size="small" effect="plain" :type="businessTagType">{{ businessTypeLabel }}</el-tag>
              <span class="ol-copilot-bound" :title="boundLabel">{{ boundLabel }}</span>
            </div>
          </div>
        </div>
        <div class="ol-copilot-head-actions">
          <span v-if="streaming" class="ol-copilot-live"><i class="ol-live-dot" />生成中</span>
          <el-select
            v-model="selectedModelId"
            class="ol-model-select"
            placeholder="选择对话模型"
            :disabled="streaming || !llmModels.length"
            size="default"
          >
            <el-option
              v-for="m in llmModels"
              :key="m.id"
              :label="modelOptionLabel(m)"
              :value="m.id"
            >
              <div class="ol-model-option">
                <span class="ol-model-option-name">{{ m.name }}</span>
                <span class="ol-model-option-meta">
                  {{ m.modelName }}
                  <template v-if="!m.apiKeyConfigured"> · 未配 Key</template>
                  <template v-if="m.isDefault"> · 默认</template>
                </span>
              </div>
            </el-option>
          </el-select>
        </div>
      </header>

      <!-- 消息区 -->
      <div ref="bodyRef" class="ol-copilot-body" @scroll="onBodyScroll">
        <div v-if="conversationLoading" class="ol-copilot-loading">
          <el-skeleton :rows="5" animated />
        </div>
        <template v-else>
          <el-alert
            v-if="!llmModels.length"
            class="ol-copilot-alert"
            type="warning"
            :closable="false"
            show-icon
            title="暂无已启用的对话模型"
            description="请联系管理员在「AI 平台」配置并启用 LLM 对话模型后再试。"
          />
          <el-alert
            v-if="historyError"
            class="ol-copilot-alert"
            type="error"
            :closable="false"
            show-icon
            :title="'历史消息加载失败：' + historyError"
          >
            <template #default>
              <el-button link type="primary" icon="Refresh" @click="reloadHistory">重新加载</el-button>
            </template>
          </el-alert>

          <!-- 欢迎区 / 快捷问题 -->
          <div v-if="!messages.length && !historyError" class="ol-copilot-welcome">
            <div class="ol-welcome-icon">
              <el-icon :size="30"><ChatDotRound /></el-icon>
            </div>
            <h3>你好，我是实验室 AI 运维助手</h3>
            <p>可以直接让我查设备、查手册、按 SOP 初判故障，或代建借用申请与维修工单。</p>
            <div class="ol-welcome-feats">
              <span><el-icon><Collection /></el-icon>知识库 RAG 引用</span>
              <span><el-icon><Reading /></el-icon>技能 SOP 编排</span>
              <span><el-icon><Tools /></el-icon>业务工具调用</span>
            </div>
            <div v-if="quickPromptList.length && canSend" class="ol-quick-prompts">
              <button
                v-for="q in quickPromptList"
                :key="q"
                type="button"
                class="ol-quick-prompt"
                @click="sendMessage(q)"
              >
                <span>{{ q }}</span>
                <el-icon><Right /></el-icon>
              </button>
            </div>
            <button
              v-if="canSend"
              id="ol-welcome-presets"
              type="button"
              class="ol-welcome-presets"
              @click="openPresetPaletteFromButton"
            >
              <el-icon><MagicStick /></el-icon>
              <span>浏览 {{ SLASH_PRESETS.length }} 个预设对话</span>
              <span class="ol-welcome-presets-key" aria-hidden="true">/</span>
            </button>
          </div>

          <!-- 消息列表 -->
          <div v-else-if="messages.length" class="ol-messages">
            <div
              v-for="(msg, idx) in messages"
              :key="msg.id"
              class="ol-msg"
              :class="msg.role === 'user' ? 'is-user' : 'is-assistant'"
            >
              <div class="ol-msg-avatar">
                <el-icon v-if="msg.role === 'user'" :size="18"><User /></el-icon>
                <el-icon v-else :size="18"><MagicStick /></el-icon>
              </div>
              <div class="ol-msg-main">
                <div
                  class="ol-bubble"
                  :class="{
                    'is-error': msg.role === 'assistant' && msg.success === false,
                    'is-aborted': msg.aborted
                  }"
                >
                  <!-- 工具调用卡片 -->
                  <div v-if="msg.role === 'assistant' && msg.toolCalls && msg.toolCalls.length" class="ol-tools">
                    <div
                      v-for="(tc, ti) in msg.toolCalls"
                      :key="(tc.toolName || 'tool') + '-' + ti"
                      class="ol-tool-card"
                      :class="tc.success ? 'is-success' : 'is-failed'"
                    >
                      <button
                        type="button"
                        class="ol-tool-head"
                        :aria-expanded="expandedTools[msg.id + '-' + ti] ? 'true' : 'false'"
                        @click="toggleTool(msg.id + '-' + ti)"
                      >
                        <el-icon class="ol-tool-status">
                          <component :is="tc.success ? 'CircleCheckFilled' : 'CircleCloseFilled'" />
                        </el-icon>
                        <span class="ol-tool-title">{{ toolLabel(tc.toolName) }}</span>
                        <code class="ol-tool-name">{{ tc.toolName }}</code>
                        <span class="ol-tool-args">{{ summarizeToolArgs(tc.arguments) }}</span>
                        <el-tag size="small" :type="tc.success ? 'success' : 'danger'" effect="light">
                          {{ tc.success ? '成功' : '失败' }}
                        </el-tag>
                        <span v-if="tc.durationMs !== undefined && tc.durationMs !== null" class="ol-tool-time">
                          {{ tc.durationMs }} ms
                        </span>
                        <el-icon class="ol-tool-chevron" :class="{ 'is-open': expandedTools[msg.id + '-' + ti] }">
                          <ArrowDown />
                        </el-icon>
                      </button>
                      <div v-show="expandedTools[msg.id + '-' + ti]" class="ol-tool-body">
                        <div class="ol-tool-section">
                          <span class="ol-tool-label">关键参数</span>
                          <pre>{{ prettyJson(tc.arguments) || '—' }}</pre>
                        </div>
                        <div class="ol-tool-section">
                          <span class="ol-tool-label">执行结果</span>
                          <pre>{{ tc.resultSummary || '—' }}</pre>
                        </div>
                      </div>
                    </div>
                  </div>

                  <!-- 正在执行的工具 -->
                  <div v-if="msg.activeToolName" class="ol-tool-pending">
                    <span class="ol-spinner" />
                    <span>正在调用工具：{{ toolLabel(msg.activeToolName) }}</span>
                    <code>{{ msg.activeToolName }}</code>
                  </div>

                  <!-- 正文 -->
                  <div v-if="msg.content" class="ol-bubble-text">
                    <div class="ol-markdown" v-html="renderAssistantMarkdown(msg.content, msg.streaming)" />
                    <span v-if="msg.streaming" class="ol-cursor" />
                  </div>
                  <div v-else-if="msg.streaming && !msg.activeToolName" class="ol-thinking">
                    <span class="ol-dots"><i /><i /><i /></span>正在思考…
                  </div>

                  <div
                    v-if="msg.role === 'assistant' && msg.success === false && msg.errorMessage && msg.errorMessage !== msg.content"
                    class="ol-msg-error"
                  >
                    <el-icon><WarningFilled /></el-icon>
                    <span>{{ msg.errorMessage }}</span>
                  </div>
                  <div v-if="msg.role === 'assistant' && msg.aborted" class="ol-msg-note">已停止生成</div>
                </div>

                <!-- 知识库引用 -->
                <div v-if="msg.role === 'assistant' && msg.retrieved && msg.retrieved.length" class="ol-refs">
                  <button type="button" class="ol-refs-toggle" @click="toggleRefs(msg.id)">
                    <el-icon><Collection /></el-icon>
                    <span>参考知识库 {{ msg.retrieved.length }} 条</span>
                    <el-icon class="ol-refs-chevron" :class="{ 'is-open': expandedRefs[msg.id] }"><ArrowDown /></el-icon>
                  </button>
                  <div v-show="expandedRefs[msg.id]" class="ol-refs-list">
                    <div v-for="(r, ri) in msg.retrieved" :key="'ref-' + ri" class="ol-ref-item">
                      <div class="ol-ref-head">
                        <span class="ol-ref-doc">
                          <el-icon><Document /></el-icon>
                          {{ r.documentTitle || '知识库文档' }}
                        </span>
                        <span v-if="r.sectionTitle" class="ol-ref-section">{{ r.sectionTitle }}</span>
                        <el-tag
                          v-if="r.score !== undefined && r.score !== null"
                          size="small"
                          effect="plain"
                          type="info"
                        >
                          相似度 {{ formatScore(r.score) }}
                        </el-tag>
                      </div>
                      <p class="ol-ref-snippet">{{ r.snippet || '' }}</p>
                    </div>
                  </div>
                </div>

                <!-- 消息元信息 -->
                <div v-if="msg.role === 'assistant'" class="ol-msg-meta">
                  <template v-if="msg.streaming">
                    <span>生成中…</span>
                  </template>
                  <template v-else>
                    <span v-if="msg.modelName">{{ msg.modelName }}</span>
                    <span v-if="msg.latencyMs">{{ (Number(msg.latencyMs) / 1000).toFixed(1) }}s</span>
                    <el-button
                      v-if="msg.success === false && !streaming"
                      link
                      type="primary"
                      size="small"
                      icon="RefreshRight"
                      @click="retryMessage(idx)"
                    >
                      重新发送
                    </el-button>
                  </template>
                </div>
              </div>
            </div>
          </div>
        </template>
      </div>

      <!-- 输入区 -->
      <footer ref="footRef" class="ol-copilot-foot">
        <el-alert
          v-if="sendBlockedReason && !streaming"
          class="ol-foot-alert"
          :title="sendBlockedReason"
          type="warning"
          :closable="false"
          show-icon
        />
        <div class="ol-composer" :class="{ 'is-disabled': !canSend }">
          <el-input
            ref="composerInputRef"
            v-model="input"
            type="textarea"
            :autosize="{ minRows: 1, maxRows: 6 }"
            resize="none"
            :placeholder="composerPlaceholder"
            :disabled="!canSend"
            maxlength="4000"
            container-role="combobox"
            aria-autocomplete="list"
            aria-controls="ol-slash-palette"
            :aria-expanded="slashOpen && canSend ? 'true' : 'false'"
            :aria-activedescendant="slashActiveDescendant"
            @input="handleComposerInput"
            @focus="handleComposerFocus"
            @keydown="onKeydown"
          />
          <div class="ol-composer-actions">
            <div class="ol-composer-meta">
              <button
                type="button"
                class="ol-preset-trigger"
                :disabled="!canSend"
                aria-controls="ol-slash-palette"
                :aria-expanded="slashOpen && canSend ? 'true' : 'false'"
                title="浏览预设对话（也可以直接在输入框中键入 /）"
                @click="openPresetPaletteFromButton"
              >
                <el-icon><ChatLineSquare /></el-icon>
                <span>预设对话</span>
                <span class="ol-preset-key" aria-hidden="true">/</span>
              </button>
              <span class="ol-composer-hint">Enter 发送 · Shift + Enter 换行</span>
            </div>
            <div class="ol-composer-btns">
              <el-button v-if="streaming" type="danger" plain icon="VideoPause" @click="stopStreaming">停止生成</el-button>
              <el-button
                v-else
                type="primary"
                icon="Promotion"
                :disabled="!canSend || !input.trim()"
                @click="sendMessage()"
              >
                发送
              </el-button>
            </div>
          </div>
        </div>

        <transition name="ol-slash">
          <div
            v-if="slashOpen && canSend && !streaming"
            id="ol-slash-palette"
            class="ol-slash-palette"
            role="dialog"
            aria-label="预设对话"
            @keydown.esc.stop.prevent="dismissSlashPalette"
          >
            <div class="ol-slash-head">
              <div class="ol-slash-heading">
                <span class="ol-slash-badge" aria-hidden="true">/</span>
                <div class="ol-slash-heading-text">
                  <strong>预设对话</strong>
                  <small>选一条直接发送，或输入关键词筛选</small>
                </div>
              </div>
              <button
                type="button"
                class="ol-slash-close"
                aria-label="关闭预设对话"
                title="关闭（Esc）"
                @click="dismissSlashPalette"
              >
                <el-icon><Close /></el-icon>
              </button>
            </div>

            <div class="ol-slash-cats" role="group" aria-label="预设对话分类">
              <button
                v-for="cat in SLASH_PRESET_CATEGORIES"
                :key="cat.key"
                type="button"
                class="ol-slash-cat"
                :class="{ 'is-active': slashCategory === cat.key }"
                :aria-pressed="slashCategory === cat.key ? 'true' : 'false'"
                @click="selectSlashCategory(cat.key)"
              >
                <el-icon><component :is="cat.icon" /></el-icon>
                <span>{{ cat.label }}</span>
              </button>
            </div>

            <div ref="slashListRef" class="ol-slash-list" role="listbox" aria-label="预设对话列表">
              <template v-if="filteredSlashPresets.length">
                <button
                  v-for="(preset, index) in filteredSlashPresets"
                  :id="'ol-slash-option-' + preset.id"
                  :key="preset.id"
                  type="button"
                  role="option"
                  class="ol-slash-item"
                  :class="{ 'is-active': index === slashActiveIndex }"
                  :aria-selected="index === slashActiveIndex ? 'true' : 'false'"
                  :data-preset-index="index"
                  tabindex="-1"
                  @mouseenter="activateSlashPreset(index)"
                  @mousedown.prevent
                  @click="applySlashPreset(preset)"
                >
                  <span class="ol-slash-item-icon" aria-hidden="true">
                    <el-icon><component :is="getSlashCategory(preset.category).icon" /></el-icon>
                  </span>
                  <span class="ol-slash-item-main">
                    <span class="ol-slash-item-head">
                      <span class="ol-slash-item-title">{{ preset.title }}</span>
                      <span class="ol-slash-item-cat">{{ getSlashCategory(preset.category).label }}</span>
                    </span>
                    <span class="ol-slash-item-prompt">{{ preset.prompt }}</span>
                  </span>
                  <span class="ol-slash-item-go" aria-hidden="true">
                    <el-icon><Right /></el-icon>
                  </span>
                </button>
              </template>
              <div v-else class="ol-slash-empty">
                <span class="ol-slash-empty-icon" aria-hidden="true">
                  <el-icon><Search /></el-icon>
                </span>
                <strong>没有匹配的预设对话</strong>
                <p v-if="slashQuery.trim()">
                  按 Enter 会按原文发送「{{ slashQueryPreview }}」，也可以继续修改关键词或按 Esc 关闭。
                </p>
                <p v-else>当前分类下暂无预设，换个分类看看。</p>
                <button
                  type="button"
                  class="ol-slash-empty-action"
                  @mousedown.prevent
                  @click="resetSlashFilter"
                >
                  清空筛选，查看推荐
                </button>
              </div>
            </div>

            <div class="ol-slash-foot">
              <div class="ol-slash-foot-hints">
                <template v-if="filteredSlashPresets.length">
                  <span><kbd>↑</kbd><kbd>↓</kbd>选择</span>
                  <span><kbd>Enter</kbd>发送</span>
                  <span><kbd>Esc</kbd>关闭</span>
                </template>
                <template v-else>
                  <span><kbd>Enter</kbd>按原文发送</span>
                  <span><kbd>Esc</kbd>关闭</span>
                </template>
              </div>
              <span class="ol-slash-count">{{ slashCountLabel }}</span>
            </div>
          </div>
        </transition>
      </footer>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  bindAiSession,
  listAiModels,
  listAiSessionMessages,
  listAiSessions,
  streamAiChat
} from '@/api/openlims/ai'
import { ensureOpenLimsSession, isForbiddenError } from '@/api/openlims/request'
import {
  AI_TOOL_LABELS,
  BUSINESS_TYPES,
  formatScore,
  labelOf,
  prettyJson,
  summarizeToolArgs
} from '../utils/dict'
import { createMarkdownRenderer } from '../utils/markdown'
import {
  filterSlashPresets,
  getSlashCategory,
  SLASH_PRESET_CATEGORIES,
  SLASH_PRESETS
} from '../utils/aiPresets'

const props = defineProps({
  /** 受控会话 ID（AI 助手页使用）；为空时按业务上下文自动绑定（抽屉使用） */
  sessionId: { type: [String, Number], default: null },
  /** 受控会话元信息（ChatSessionView），用于展示业务类型/绑定对象 */
  sessionMeta: { type: Object, default: null },
  /** 业务上下文：GENERAL / EQUIPMENT / BORROWING / MAINTENANCE / CONSUMABLE */
  businessType: { type: String, default: 'GENERAL' },
  businessId: { type: [String, Number], default: '' },
  businessLabel: { type: String, default: '' },
  showHeader: { type: Boolean, default: true },
  height: { type: String, default: '' },
  quickPrompts: { type: Array, default: null }
})

const emit = defineEmits(['session-bound', 'mutated'])

const DEFAULT_PROMPTS = {
  GENERAL: [
    '现在有哪些设备可以借用？',
    '实验室耗材库存情况如何？有没有低库存预警？',
    '帮我查一下设备借用和维修的流程'
  ],
  EQUIPMENT: [
    '这台设备现在的状态和借用记录如何？',
    '这个设备出现故障时应该按什么 SOP 处理？',
    '帮我查一下同类型可借的替代设备'
  ],
  BORROWING: [
    '我的借用申请审批到哪一步了？',
    '借用设备需要提前多久申请？',
    '帮我查一下当前可借的设备'
  ],
  MAINTENANCE: [
    '请根据故障描述给出初步排查建议',
    '这个故障是否在保修范围内？',
    '相似历史工单是怎么解决的？'
  ],
  CONSUMABLE: [
    '哪些耗材库存低于安全线？',
    '帮我看看耗材的领用和入库记录',
    '某耗材不足时有哪些替代方案？'
  ]
}

const BUSINESS_TAG_TYPES = {
  GENERAL: 'info',
  EQUIPMENT: 'primary',
  BORROWING: 'warning',
  MAINTENANCE: 'danger',
  CONSUMABLE: 'success'
}

/* ------------------------------ 状态 ------------------------------ */
const models = ref([])
const llmModels = ref([])
const selectedModelId = ref(null)
const session = ref(null)
const messages = ref([])
const input = ref('')

const initializing = ref(false)
const sessionLoading = ref(false)
const historyLoading = ref(false)
const streaming = ref(false)
const permissionDenied = ref(false)
const fatalError = ref('')
const historyError = ref('')

const bodyRef = ref(null)
const footRef = ref(null)
const composerInputRef = ref(null)
const slashListRef = ref(null)
const slashOpen = ref(false)
const slashQuery = ref('')
const slashCategory = ref('all')
const slashActiveIndex = ref(0)
const expandedTools = reactive({})
const expandedRefs = reactive({})

let abortController = null
let stickToBottom = true
let uidSeq = 0
let startedAt = 0
// 用户按 Esc / 关闭按钮收起面板后，仅聚焦输入框不应立刻重新弹出；
// 下一次输入或主动点击「预设对话」时再恢复。
let slashFocusDismissed = false

const uid = (prefix) => `${prefix}-${Date.now().toString(36)}-${++uidSeq}`
const renderAssistantMarkdown = createMarkdownRenderer()

/* ------------------------------ 计算属性 ------------------------------ */
const panelHeight = computed(() => props.height || '100%')

const fixedSessionId = computed(() => props.sessionId !== null && props.sessionId !== undefined && props.sessionId !== '')

const currentSessionId = computed(() => {
  if (fixedSessionId.value) return props.sessionId
  return (session.value && session.value.id) || null
})

const conversationLoading = computed(() => initializing.value || sessionLoading.value || historyLoading.value)

const displayBusinessType = computed(() => {
  const fromSession = (session.value && session.value.businessType) || (props.sessionMeta && props.sessionMeta.businessType)
  return fromSession || props.businessType || 'GENERAL'
})

const businessTypeLabel = computed(() => labelOf(BUSINESS_TYPES, displayBusinessType.value, '通用助手'))
const businessTagType = computed(() => BUSINESS_TAG_TYPES[displayBusinessType.value] || 'info')

const boundLabel = computed(() => {
  return (
    props.businessLabel ||
    (session.value && session.value.businessLabel) ||
    (props.sessionMeta && props.sessionMeta.businessLabel) ||
    '实验室全局助手'
  )
})

const quickPromptList = computed(() => {
  if (Array.isArray(props.quickPrompts) && props.quickPrompts.length) return props.quickPrompts
  return DEFAULT_PROMPTS[displayBusinessType.value] || DEFAULT_PROMPTS.GENERAL
})

const filteredSlashPresets = computed(() =>
  filterSlashPresets({ query: slashQuery.value, category: slashCategory.value })
)

const slashActiveDescendant = computed(() => {
  if (!slashOpen.value) return undefined
  const list = filteredSlashPresets.value
  if (!list.length) return undefined
  const preset = list[Math.max(0, Math.min(slashActiveIndex.value, list.length - 1))]
  return preset ? `ol-slash-option-${preset.id}` : undefined
})

const slashQueryPreview = computed(() => {
  const raw = input.value.trim()
  return raw.length > 26 ? `${raw.slice(0, 26)}…` : raw
})

const slashCountLabel = computed(() => {
  const count = filteredSlashPresets.value.length
  if (!count) return '0 条匹配'
  const keyword = slashQuery.value.trim().replace(/^\/+/, '').trim()
  if (slashCategory.value === 'all' && !keyword) return `推荐 ${count} / 共 ${SLASH_PRESETS.length} 条`
  return `显示 ${count} / 共 ${SLASH_PRESETS.length} 条`
})

const canSend = computed(() => {
  if (permissionDenied.value || fatalError.value || streaming.value) return false
  if (!llmModels.value.length) return false
  if (conversationLoading.value) return false
  return Boolean(currentSessionId.value)
})

const sendBlockedReason = computed(() => {
  if (!llmModels.value.length) return '暂无已启用的对话模型，请联系管理员在「AI 平台」配置并启用。'
  if (conversationLoading.value) return '正在准备会话…'
  if (!currentSessionId.value) return '会话尚未就绪，请稍后重试。'
  return ''
})

const composerPlaceholder = computed(() => {
  if (!llmModels.value.length) return '暂无可用模型，无法发送'
  if (conversationLoading.value) return '正在准备会话…'
  return '输入问题，或键入 / 浏览预设对话…'
})

/* ------------------------------ 工具函数 ------------------------------ */
function modelOptionLabel(m) {
  const name = (m && m.name) || '未命名模型'
  return m && m.apiKeyConfigured === false ? `${name}（未配 Key）` : name
}

function toolLabel(toolName) {
  if (!toolName) return '工具调用'
  return AI_TOOL_LABELS[toolName] || toolName
}

function normalizeToolCall(tc) {
  const rec = tc && typeof tc === 'object' ? (tc.record || tc) : {}
  return {
    toolName: rec.toolName || rec.name || 'unknown_tool',
    arguments: rec.arguments !== undefined ? rec.arguments : rec.argumentsJson !== undefined ? rec.argumentsJson : '',
    resultSummary: rec.resultSummary !== undefined ? rec.resultSummary : rec.result || '',
    success: rec.success !== false,
    durationMs: rec.durationMs !== undefined && rec.durationMs !== null ? Number(rec.durationMs) || 0 : null
  }
}

function normalizeRetrieved(list) {
  if (Array.isArray(list)) return list.filter((r) => r && typeof r === 'object')
  if (list && Array.isArray(list.chunks)) return list.chunks.filter((r) => r && typeof r === 'object')
  if (list && Array.isArray(list.items)) return list.items.filter((r) => r && typeof r === 'object')
  return []
}

function normalizeHistoryMessage(m) {
  const isUser = String((m && m.role) || '').toLowerCase() === 'user'
  const role = isUser ? 'user' : 'assistant'
  const success = m.success !== false
  const errorMessage = m.errorMessage || ''
  let content = m.content || ''
  if (role === 'assistant' && !success && !content) content = errorMessage || '本次回复生成失败，请稍后重试'
  return {
    id: m.id || uid('hist'),
    role,
    content,
    retrieved: role === 'assistant' ? normalizeRetrieved(m.retrieved) : [],
    toolCalls: role === 'assistant' && Array.isArray(m.toolCalls) ? m.toolCalls.map(normalizeToolCall) : [],
    modelName: m.modelName || '',
    latencyMs: Number(m.latencyMs) || 0,
    success,
    errorMessage,
    streaming: false,
    aborted: false,
    activeToolName: '',
    createdAt: m.createdAt || null
  }
}

function normalizeSessionView(s) {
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

function toggleTool(key) {
  expandedTools[key] = !expandedTools[key]
}

function toggleRefs(key) {
  expandedRefs[key] = !expandedRefs[key]
}

/* ------------------------------ 滚动 ------------------------------ */
function onBodyScroll() {
  const el = bodyRef.value
  if (!el) return
  stickToBottom = el.scrollHeight - el.scrollTop - el.clientHeight < 140
}

async function scrollToBottom(force = false) {
  await nextTick()
  const el = bodyRef.value
  if (!el) return
  if (force || stickToBottom) el.scrollTop = el.scrollHeight
}

/* ------------------------------ 加载 ------------------------------ */
async function loadModels() {
  const list = await listAiModels(false, { silentError: true })
  models.value = Array.isArray(list) ? list : []
  // 仅启用且为 LLM 的模型可用于对话
  llmModels.value = models.value.filter((m) => m && m.enabled !== false && (!m.modelType || m.modelType === 'LLM'))
  if (!llmModels.value.some((m) => m.id === selectedModelId.value)) {
    const def = llmModels.value.find((m) => m.isDefault) || llmModels.value[0]
    selectedModelId.value = def ? def.id : null
  }
}

async function fetchHistory(sessionId) {
  if (sessionId === null || sessionId === undefined || sessionId === '') return
  historyLoading.value = true
  historyError.value = ''
  try {
    const list = await listAiSessionMessages(sessionId, { silentError: true })
    messages.value = (Array.isArray(list) ? list : [])
      .filter((m) => m && ['user', 'assistant'].includes(String(m.role || '').toLowerCase()))
      .map(normalizeHistoryMessage)
    await scrollToBottom(true)
  } catch (err) {
    if (isForbiddenError(err)) {
      historyError.value = (err && err.message) || '无权查看该会话'
    } else {
      historyError.value = (err && err.message) || '加载失败'
    }
  } finally {
    historyLoading.value = false
  }
}

async function reloadHistory() {
  const id = currentSessionId.value
  if (id) await fetchHistory(id)
}

/** 抽屉模式：按业务上下文绑定（GENERAL 无业务 ID 时优先复用最近一个通用会话，避免每次打开都新建空会话） */
async function bindContextSession() {
  if (sessionLoading.value) return
  sessionLoading.value = true
  historyError.value = ''
  try {
    const type = props.businessType || 'GENERAL'
    const bizId = props.businessId === null || props.businessId === undefined ? '' : String(props.businessId).trim()
    let bound = null
    if (!bizId && type === 'GENERAL') {
      try {
        const list = await listAiSessions({ silentError: true })
        if (Array.isArray(list)) {
          bound = list.find((s) => s && (!s.businessType || s.businessType === 'GENERAL') && !s.businessId) || null
        }
      } catch (e) {
        if (isForbiddenError(e)) throw e
        bound = null
      }
    }
    if (!bound) {
      bound = await bindAiSession(type, bizId || null, props.businessLabel || null, { silentError: true })
    }
    const normalized = normalizeSessionView(bound)
    session.value = normalized
    messages.value = []
    if (normalized) {
      emit('session-bound', normalized)
      await fetchHistory(normalized.id)
    }
  } catch (err) {
    if (isForbiddenError(err)) permissionDenied.value = true
    else fatalError.value = (err && err.message) || '会话初始化失败'
  } finally {
    sessionLoading.value = false
  }
}

async function init() {
  if (initializing.value) return
  initializing.value = true
  permissionDenied.value = false
  fatalError.value = ''
  historyError.value = ''
  messages.value = []
  session.value = null

  try {
    await ensureOpenLimsSession()
  } catch (err) {
    fatalError.value = (err && err.message) || '登录状态校验失败，请重新登录后再试'
    initializing.value = false
    return
  }

  try {
    await loadModels()
  } catch (err) {
    initializing.value = false
    if (isForbiddenError(err)) permissionDenied.value = true
    else fatalError.value = (err && err.message) || 'AI 模型列表加载失败'
    return
  }

  try {
    if (fixedSessionId.value) {
      session.value = { ...(props.sessionMeta || {}), id: props.sessionId }
      await fetchHistory(props.sessionId)
    } else if (llmModels.value.length) {
      await bindContextSession()
    }
  } finally {
    initializing.value = false
  }
}

/* ------------------------------ 发送 / 流式 ------------------------------ */
/* ------------------------------ 预设对话 ------------------------------ */
function focusComposerInput() {
  nextTick(() => {
    const instance = composerInputRef.value
    if (instance && typeof instance.focus === 'function') instance.focus()
  })
}

function scrollSlashActiveIntoView() {
  const list = slashListRef.value
  if (!list) return
  const active = list.querySelector('.ol-slash-item.is-active')
  if (active && typeof active.scrollIntoView === 'function') active.scrollIntoView({ block: 'nearest' })
}

function closeSlashPalette() {
  slashOpen.value = false
  slashQuery.value = ''
  slashCategory.value = 'all'
  slashActiveIndex.value = 0
}

function dismissSlashPalette() {
  slashFocusDismissed = true
  closeSlashPalette()
  focusComposerInput()
}

function syncSlashFromInput(value) {
  if (streaming.value || !canSend.value) {
    closeSlashPalette()
    return
  }
  const raw = String(value === undefined || value === null ? '' : value)
  const match = /^\s*\/([\s\S]*)$/.exec(raw)
  if (!match) {
    closeSlashPalette()
    return
  }
  slashOpen.value = true
  slashQuery.value = match[1]
  slashActiveIndex.value = filteredSlashPresets.value.length ? 0 : -1
}

function handleComposerInput(value) {
  slashFocusDismissed = false
  syncSlashFromInput(value)
}

function handleComposerFocus() {
  if (slashFocusDismissed) return
  if (!canSend.value || streaming.value || slashOpen.value) return
  if (/^\s*\//.test(input.value)) syncSlashFromInput(input.value)
}

function openPresetPaletteFromButton() {
  if (!canSend.value || streaming.value) return
  slashFocusDismissed = false
  if (slashOpen.value) {
    focusComposerInput()
    return
  }
  if (!/^\s*\//.test(input.value) && input.value.trim()) {
    ElMessage.info('请先清空输入框，或直接输入 / 选择预设对话')
    focusComposerInput()
    return
  }
  if (!/^\s*\//.test(input.value)) input.value = '/'
  slashCategory.value = 'all'
  syncSlashFromInput(input.value)
  focusComposerInput()
  nextTick(() => {
    if (slashListRef.value) slashListRef.value.scrollTop = 0
  })
}

function selectSlashCategory(key) {
  slashFocusDismissed = false
  slashCategory.value = getSlashCategory(key).key
  slashActiveIndex.value = 0
  focusComposerInput()
  nextTick(() => {
    if (slashListRef.value) slashListRef.value.scrollTop = 0
  })
}

function activateSlashPreset(index) {
  if (slashOpen.value && index >= 0 && index < filteredSlashPresets.value.length) slashActiveIndex.value = index
}

function moveSlashActive(delta) {
  const list = filteredSlashPresets.value
  if (!list.length) return
  const current = slashActiveIndex.value
  const next = current < 0 ? (delta > 0 ? 0 : list.length - 1) : (current + delta + list.length) % list.length
  slashActiveIndex.value = next
  nextTick(scrollSlashActiveIntoView)
}

function applySlashPreset(preset) {
  if (!preset || !canSend.value || streaming.value) return
  closeSlashPalette()
  sendMessage(preset.prompt)
}

function resetSlashFilter() {
  slashCategory.value = 'all'
  slashQuery.value = ''
  if (/^\s*\//.test(input.value)) input.value = '/'
  slashOpen.value = true
  slashActiveIndex.value = 0
  focusComposerInput()
}

function handleDocumentPointerDown(event) {
  if (!slashOpen.value) return
  const foot = footRef.value
  if (foot && event.target instanceof Node && foot.contains(event.target)) return
  closeSlashPalette()
}

function onKeydown(e) {
  if (e.isComposing || e.keyCode === 229) return
  if (slashOpen.value) {
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      if (!filteredSlashPresets.value.length) return
      e.preventDefault()
      moveSlashActive(e.key === 'ArrowDown' ? 1 : -1)
      return
    }
    if (e.key === 'Escape') {
      e.preventDefault()
      dismissSlashPalette()
      return
    }
    if (e.key === 'Tab') {
      // Tab 正常进入面板内的分类与预设按钮；Shift+Tab 离开输入区时收起面板
      if (e.shiftKey) closeSlashPalette()
      return
    }
    if (e.key === 'Enter' && e.shiftKey) {
      closeSlashPalette()
      return
    }
    if (e.key === 'Enter' && !e.ctrlKey && !e.metaKey && !e.altKey) {
      e.preventDefault()
      if (streaming.value || !canSend.value) return
      if (filteredSlashPresets.value.length) {
        const preset = filteredSlashPresets.value[slashActiveIndex.value] || filteredSlashPresets.value[0]
        if (preset) {
          applySlashPreset(preset)
          return
        }
      }
      sendMessage()
      return
    }
    return
  }
  if (e.key !== 'Enter' || e.shiftKey || e.ctrlKey || e.metaKey || e.altKey) return
  e.preventDefault()
  if (!streaming.value && canSend.value) sendMessage()
}

function stopStreaming() {
  if (abortController) {
    try {
      abortController.abort()
    } catch (e) {
      /* ignore */
    }
  }
}

async function sendMessage(text) {
  const raw = text !== undefined ? text : input.value
  const message = String(raw === undefined || raw === null ? '' : raw).trim()
  if (!message || !canSend.value) return
  if (message.length > 4000) {
    ElMessage.warning('消息过长，请控制在 4000 字以内')
    return
  }

  closeSlashPalette()
  input.value = ''
  stickToBottom = true
  startedAt = Date.now()

  const userMsg = {
    id: uid('u'),
    role: 'user',
    content: message,
    retrieved: [],
    toolCalls: [],
    modelName: '',
    latencyMs: 0,
    success: true,
    errorMessage: '',
    streaming: false,
    aborted: false,
    activeToolName: '',
    createdAt: new Date().toISOString()
  }
  const assistantMsg = {
    id: uid('a'),
    role: 'assistant',
    content: '',
    retrieved: [],
    toolCalls: [],
    modelName: '',
    latencyMs: 0,
    success: true,
    errorMessage: '',
    streaming: true,
    aborted: false,
    activeToolName: '',
    createdAt: new Date().toISOString()
  }
  messages.value.push(userMsg)
  messages.value.push(assistantMsg)
  // 通过响应式数组取回代理对象，保证后续增量写入可触发视图更新
  const targetIndex = messages.value.length - 1
  const target = messages.value[targetIndex]
  const chosenModelId = selectedModelId.value
  const modelMeta = llmModels.value.find((m) => m.id === chosenModelId)
  if (modelMeta && modelMeta.modelName) target.modelName = modelMeta.modelName

  streaming.value = true
  const controller = new AbortController()
  abortController = controller
  const mutatedTools = []
  let gotDone = false
  let gotError = false

  await scrollToBottom(true)

  const payload = { message, modelId: chosenModelId || null }
  const sid = currentSessionId.value
  if (sid) {
    payload.sessionId = sid
  } else {
    payload.businessType = props.businessType || 'GENERAL'
    payload.businessId = props.businessId ? String(props.businessId) : null
    payload.businessLabel = props.businessLabel || null
  }

  const applySession = (rawSession) => {
    const normalized = normalizeSessionView(rawSession)
    if (!normalized) return
    session.value = { ...(session.value || {}), ...normalized }
    emit('session-bound', session.value)
  }

  try {
    const result = await streamAiChat(
      payload,
      {
        onEvent: async (event, data) => {
          switch (event) {
            case 'session': {
              applySession(data)
              break
            }
            case 'retrieved': {
              const refs = normalizeRetrieved(data)
              if (refs.length) target.retrieved = refs
              break
            }
            case 'tool_call': {
              const name = (data && (data.toolName || data.name)) || ''
              if (name) target.activeToolName = name
              break
            }
            case 'tool_called': {
              const record = normalizeToolCall(data)
              target.toolCalls.push(record)
              target.activeToolName = ''
              if (record.success && ['create_maintenance_ticket', 'create_borrow_request'].includes(record.toolName)) {
                mutatedTools.push(record.toolName)
              }
              break
            }
            case 'msg': {
              let delta = ''
              if (typeof data === 'string') delta = data
              else if (data && typeof data === 'object') {
                delta = data.delta !== undefined ? data.delta : data.content !== undefined ? data.content : ''
              }
              if (delta !== undefined && delta !== null && delta !== '') {
                target.content += String(delta)
              }
              break
            }
            case 'done': {
              gotDone = true
              if (data && typeof data === 'object') {
                if (data.modelName) target.modelName = data.modelName
                if (data.latencyMs !== undefined && data.latencyMs !== null) target.latencyMs = Number(data.latencyMs) || 0
                else target.latencyMs = Math.max(0, Date.now() - startedAt)
                if (data.sessionId && !(session.value && session.value.id)) {
                  applySession({ ...(session.value || {}), id: data.sessionId })
                }
              }
              break
            }
            case 'error': {
              gotError = true
              const errMsg = typeof data === 'string' ? data : (data && (data.message || data.msg)) || '智能体处理失败'
              target.success = false
              target.errorMessage = errMsg
              if (!target.content) target.content = errMsg
              break
            }
            default:
              break
          }
          await scrollToBottom(false)
        }
      },
      { signal: controller.signal, silentError: true }
    )

    if (result && result.aborted) {
      target.aborted = true
    } else if (!gotError) {
      if (!target.content && !(target.toolCalls && target.toolCalls.length)) {
        target.success = false
        target.errorMessage = '智能体未返回内容，请稍后重试，或直接使用业务页面操作。'
        target.content = target.errorMessage
      } else if (!gotDone && !target.latencyMs) {
        target.latencyMs = Math.max(0, Date.now() - startedAt)
      }
    }
  } catch (err) {
    if (err && (err.name === 'AbortError' || err.code === 20)) {
      target.aborted = true
    } else {
      const errMsg = (err && err.message) || '请求失败，请稍后重试'
      target.success = false
      target.errorMessage = errMsg
      if (target.content) {
        target.content = `${target.content}\n\n（生成中断：${errMsg}）`
      } else {
        target.content = `请求异常：${errMsg}。请检查 AI 模型配置，或直接使用业务页面操作。`
      }
      if (isForbiddenError(err)) target.errorMessage = errMsg
    }
  } finally {
    target.streaming = false
    target.activeToolName = ''
    streaming.value = false
    if (abortController === controller) abortController = null
    if (mutatedTools.length) {
      emit('mutated', { tools: Array.from(new Set(mutatedTools)) })
    }
    await scrollToBottom(true)
  }
}

function retryMessage(index) {
  if (streaming.value) return
  const msg = messages.value[index]
  if (!msg || msg.role !== 'assistant' || msg.success !== false) return
  let userIdx = index - 1
  while (userIdx >= 0 && messages.value[userIdx].role !== 'user') userIdx--
  if (userIdx < 0) return
  const text = messages.value[userIdx].content
  messages.value.splice(userIdx, index - userIdx + 1)
  sendMessage(text)
}

/* ------------------------------ 监听 ------------------------------ */
watch(filteredSlashPresets, (list) => {
  if (!slashOpen.value) return
  slashActiveIndex.value = list.length ? 0 : -1
  nextTick(scrollSlashActiveIntoView)
})

watch(
  () => props.sessionId,
  async (id) => {
    if (id === null || id === undefined || id === '') return
    if (session.value && String(session.value.id) === String(id) && !historyError.value && messages.value.length >= 0 && !historyLoading.value) {
      // 同一会话（例如页面把面板刚上报的绑定会话写回）：不重复拉取
      return
    }
    session.value = { ...(props.sessionMeta || {}), id }
    messages.value = []
    await fetchHistory(id)
  }
)

watch(
  () => props.sessionMeta,
  (meta) => {
    if (!meta || !meta.id) return
    if (fixedSessionId.value && session.value && String(session.value.id) === String(meta.id)) {
      session.value = { ...session.value, ...meta }
    }
  }
)

watch(
  () => [props.businessType, props.businessId, props.businessLabel],
  async () => {
    if (fixedSessionId.value || initializing.value) return
    const type = props.businessType || 'GENERAL'
    const biz = props.businessId === null || props.businessId === undefined ? '' : String(props.businessId).trim()
    if (session.value) {
      const currentType = session.value.businessType || 'GENERAL'
      const currentBiz = session.value.businessId ? String(session.value.businessId) : ''
      if (currentType === type && currentBiz === biz) return
    }
    messages.value = []
    await bindContextSession()
  }
)

onMounted(() => {
  document.addEventListener('pointerdown', handleDocumentPointerDown)
  init()
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', handleDocumentPointerDown)
  if (abortController) {
    try {
      abortController.abort()
    } catch (e) {
      /* ignore */
    }
    abortController = null
  }
})
</script>

<style scoped>
.ol-copilot {
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  overflow: hidden;
  font-size: 14px;
}

.ol-copilot-state {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  overflow: auto;
}

/* ---------- 头部 ---------- */
.ol-copilot-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 18px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
  flex-shrink: 0;
}

.ol-copilot-head-main {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  flex: 1 1 220px;
}

.ol-copilot-avatar {
  width: 38px;
  height: 38px;
  flex-shrink: 0;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border: 1px solid var(--el-color-primary-light-7);
}

.ol-copilot-titles {
  min-width: 0;
}

.ol-copilot-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.ol-copilot-sub {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 3px;
  min-width: 0;
}

.ol-copilot-bound {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 240px;
}

.ol-copilot-head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.ol-copilot-live {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--el-color-primary);
  white-space: nowrap;
}

.ol-live-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--el-color-primary);
  animation: ol-pulse 1.2s ease-in-out infinite;
}

.ol-model-select {
  width: 210px;
}

.ol-model-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  min-width: 0;
}

.ol-model-option-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ol-model-option-meta {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  flex-shrink: 0;
}

/* ---------- 消息区 ---------- */
.ol-copilot-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 20px 8px;
  background: var(--el-fill-color-lighter);
  scrollbar-width: thin;
}

.ol-copilot-loading {
  padding: 8px 4px;
}

.ol-copilot-alert {
  margin-bottom: 12px;
}

.ol-copilot-welcome {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 30px 12px 20px;
}

.ol-welcome-icon {
  width: 62px;
  height: 62px;
  border-radius: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-color-primary);
  background: linear-gradient(145deg, var(--el-color-primary-light-8), var(--el-color-primary-light-9));
  border: 1px solid var(--el-color-primary-light-6);
  margin-bottom: 16px;
}

.ol-copilot-welcome h3 {
  margin: 0 0 8px;
  font-size: 18px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-copilot-welcome p {
  margin: 0;
  max-width: 520px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  font-size: 13px;
}

.ol-welcome-feats {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 8px 14px;
  margin: 16px 0 22px;
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.ol-welcome-feats span {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.ol-quick-prompts {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
  max-width: 560px;
}

.ol-quick-prompt {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  padding: 11px 14px;
  border: 1px solid var(--el-border-color-light);
  border-radius: 10px;
  background: var(--el-bg-color);
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.5;
  text-align: left;
  cursor: pointer;
  transition: border-color 0.2s, color 0.2s, box-shadow 0.2s, background-color 0.2s;
}

.ol-quick-prompt > span {
  flex: 1;
  min-width: 0;
}

.ol-quick-prompt .el-icon {
  color: var(--el-text-color-placeholder);
  flex-shrink: 0;
  transition: color 0.2s, transform 0.2s;
}

.ol-quick-prompt:hover,
.ol-quick-prompt:focus-visible {
  border-color: var(--el-color-primary-light-5);
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  outline: none;
  box-shadow: 0 2px 10px rgba(64, 158, 255, 0.1);
}

.ol-quick-prompt:hover .el-icon,
.ol-quick-prompt:focus-visible .el-icon {
  color: var(--el-color-primary);
  transform: translateX(2px);
}

.ol-welcome-presets {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-height: 38px;
  margin-top: 14px;
  padding: 8px 14px;
  border: 1px dashed var(--el-border-color);
  border-radius: 999px;
  background: var(--el-bg-color);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.4;
  cursor: pointer;
  transition: border-color 0.2s, color 0.2s, background-color 0.2s, box-shadow 0.2s;
}

.ol-welcome-presets .el-icon {
  color: var(--el-color-primary);
  font-size: 14px;
}

.ol-welcome-presets:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
  box-shadow: 0 2px 10px var(--el-color-primary-light-8);
}

.ol-welcome-presets:focus-visible {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.ol-welcome-presets-key {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-primary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  font-weight: 600;
  line-height: 1;
}

/* ---------- 消息气泡 ---------- */
.ol-messages {
  display: flex;
  flex-direction: column;
  gap: 18px;
  padding-bottom: 8px;
}

.ol-msg {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  max-width: 100%;
}

.ol-msg.is-user {
  flex-direction: row-reverse;
}

.ol-msg-avatar {
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-light);
  color: var(--el-text-color-secondary);
}

.ol-msg.is-assistant .ol-msg-avatar {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border-color: var(--el-color-primary-light-7);
}

.ol-msg.is-user .ol-msg-avatar {
  color: var(--el-text-color-primary);
  background: var(--el-fill-color);
}

.ol-msg-main {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  max-width: calc(100% - 52px);
}

.ol-msg.is-user .ol-msg-main {
  align-items: flex-end;
}

.ol-msg.is-assistant .ol-msg-main {
  flex: 1;
  max-width: calc(100% - 52px);
}

.ol-bubble {
  min-width: 0;
  max-width: 100%;
  padding: 10px 14px;
  border-radius: 12px;
  line-height: 1.7;
  font-size: 14px;
  word-break: break-word;
  overflow-wrap: anywhere;
}

.ol-msg.is-user .ol-bubble {
  background: var(--el-color-primary);
  color: #ffffff;
  border-top-right-radius: 4px;
  white-space: pre-wrap;
}

.ol-msg.is-assistant .ol-bubble {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-top-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.02);
  width: 100%;
}

.ol-bubble.is-error {
  border-color: var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
}

.ol-bubble.is-aborted {
  border-style: dashed;
}

.ol-bubble-text {
  word-break: break-word;
  overflow-wrap: anywhere;
}

.ol-markdown {
  min-width: 0;
  max-width: 100%;
  line-height: 1.78;
  color: var(--el-text-color-primary);
}

.ol-markdown :deep(> :first-child) {
  margin-top: 0;
}

.ol-markdown :deep(> :last-child) {
  margin-bottom: 0;
}

.ol-markdown :deep(p) {
  margin: 0 0 10px;
}

.ol-markdown :deep(h1),
.ol-markdown :deep(h2),
.ol-markdown :deep(h3),
.ol-markdown :deep(h4) {
  margin: 18px 0 9px;
  color: var(--el-text-color-primary);
  font-weight: 700;
  line-height: 1.4;
  letter-spacing: 0.01em;
}

.ol-markdown :deep(h1) {
  padding-bottom: 7px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  font-size: 19px;
}

.ol-markdown :deep(h2) {
  position: relative;
  padding-left: 11px;
  font-size: 17px;
}

.ol-markdown :deep(h2)::before {
  position: absolute;
  left: 0;
  top: 0.28em;
  bottom: 0.28em;
  width: 3px;
  border-radius: 3px;
  background: var(--el-color-primary);
  content: '';
}

.ol-markdown :deep(h3) {
  font-size: 15px;
}

.ol-markdown :deep(h4) {
  font-size: 14px;
}

.ol-markdown :deep(strong) {
  color: var(--el-text-color-primary);
  font-weight: 700;
  background: linear-gradient(transparent 62%, var(--el-color-primary-light-8) 62%);
  padding: 0 1px;
}

.ol-markdown :deep(em) {
  font-style: italic;
  color: var(--el-text-color-regular);
}

.ol-markdown :deep(del) {
  color: var(--el-text-color-secondary);
}

.ol-markdown :deep(a) {
  color: var(--el-color-primary);
  text-decoration: underline;
  text-underline-offset: 2px;
}

.ol-markdown :deep(a:hover) {
  color: var(--el-color-primary-light-3);
}

.ol-markdown :deep(ul),
.ol-markdown :deep(ol) {
  margin: 6px 0 10px;
  padding-left: 22px;
}

.ol-markdown :deep(li) {
  margin: 4px 0;
}

.ol-markdown :deep(li > p) {
  margin: 0 0 4px;
}

.ol-markdown :deep(li::marker) {
  color: var(--el-color-primary);
  font-weight: 600;
}

.ol-markdown :deep(blockquote) {
  margin: 10px 0;
  padding: 8px 13px;
  border-left: 3px solid var(--el-color-primary-light-5);
  border-radius: 0 8px 8px 0;
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-regular);
}

.ol-markdown :deep(blockquote p:last-child) {
  margin-bottom: 0;
}

.ol-markdown :deep(hr) {
  height: 1px;
  margin: 16px 0;
  border: none;
  background: var(--el-border-color-lighter);
}

.ol-markdown :deep(code) {
  padding: 2px 6px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 5px;
  background: var(--el-fill-color-light);
  color: var(--el-color-danger);
  font-family: 'JetBrains Mono', 'Cascadia Code', Consolas, monospace;
  font-size: 0.9em;
}

.ol-markdown :deep(pre) {
  max-width: 100%;
  margin: 10px 0;
  padding: 12px 14px;
  overflow-x: auto;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 9px;
  background: var(--el-fill-color-light);
  line-height: 1.6;
  white-space: pre;
}

.ol-markdown :deep(pre code) {
  padding: 0;
  border: none;
  border-radius: 0;
  background: transparent;
  color: var(--el-text-color-primary);
  font-size: 12.5px;
  white-space: pre;
}

.ol-markdown :deep(table) {
  display: block;
  width: max-content;
  max-width: 100%;
  margin: 10px 0 12px;
  overflow-x: auto;
  border-collapse: separate;
  border-spacing: 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 9px;
  font-size: 13px;
}

.ol-markdown :deep(th),
.ol-markdown :deep(td) {
  min-width: 84px;
  padding: 8px 12px;
  border-right: 1px solid var(--el-border-color-lighter);
  border-bottom: 1px solid var(--el-border-color-lighter);
  text-align: left;
  vertical-align: top;
  white-space: normal;
}

.ol-markdown :deep(th) {
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
  font-weight: 700;
  white-space: nowrap;
}

.ol-markdown :deep(th:last-child),
.ol-markdown :deep(td:last-child) {
  border-right: none;
}

.ol-markdown :deep(tbody tr:last-child td) {
  border-bottom: none;
}

.ol-markdown :deep(tbody tr:nth-child(even) td) {
  background: var(--el-fill-color-lighter);
}

.ol-markdown :deep(tbody tr:hover td) {
  background: var(--el-color-primary-light-9);
}

.ol-markdown :deep(img) {
  max-width: 100%;
  height: auto;
  border-radius: 8px;
}

.ol-cursor {
  display: inline-block;
  width: 6px;
  height: 15px;
  margin-left: 2px;
  vertical-align: -2px;
  background: var(--el-color-primary);
  border-radius: 1px;
  animation: ol-blink 1s steps(2, start) infinite;
}

.ol-thinking {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--el-text-color-secondary);
  font-size: 13px;
}

.ol-dots {
  display: inline-flex;
  gap: 3px;
  align-items: center;
}

.ol-dots i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: var(--el-color-primary);
  animation: ol-bounce 1.2s ease-in-out infinite;
}

.ol-dots i:nth-child(2) {
  animation-delay: 0.15s;
}

.ol-dots i:nth-child(3) {
  animation-delay: 0.3s;
}

.ol-msg-error {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px dashed var(--el-color-danger-light-5);
  color: var(--el-color-danger);
  font-size: 13px;
  line-height: 1.6;
}

.ol-msg-error .el-icon {
  margin-top: 3px;
  flex-shrink: 0;
}

.ol-msg-note {
  margin-top: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-msg-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 10px;
  padding: 0 2px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  min-height: 18px;
}

/* ---------- 工具调用卡片 ---------- */
.ol-tools {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 10px;
}

.ol-tool-card {
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
  overflow: hidden;
}

.ol-tool-card.is-failed {
  border-color: var(--el-color-danger-light-5);
  background: var(--el-color-danger-light-9);
}

.ol-tool-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  width: 100%;
  padding: 8px 10px;
  border: 0;
  background: transparent;
  color: var(--el-text-color-primary);
  font-size: 13px;
  line-height: 1.5;
  text-align: left;
  cursor: pointer;
}

.ol-tool-head:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.ol-tool-status {
  font-size: 15px;
  flex-shrink: 0;
}

.ol-tool-card.is-success .ol-tool-status {
  color: var(--el-color-success);
}

.ol-tool-card.is-failed .ol-tool-status {
  color: var(--el-color-danger);
}

.ol-tool-title {
  font-weight: 600;
  flex-shrink: 0;
}

.ol-tool-name {
  font-size: 11px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  padding: 1px 6px;
  border-radius: 4px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-dark);
  flex-shrink: 0;
}

.ol-tool-args {
  flex: 1 1 120px;
  min-width: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ol-tool-time {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

.ol-tool-chevron {
  margin-left: auto;
  color: var(--el-text-color-secondary);
  transition: transform 0.2s;
  flex-shrink: 0;
}

.ol-tool-chevron.is-open {
  transform: rotate(180deg);
}

.ol-tool-body {
  padding: 2px 12px 10px;
  border-top: 1px dashed var(--el-border-color-light);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ol-tool-section {
  min-width: 0;
}

.ol-tool-label {
  display: block;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--el-text-color-secondary);
  margin: 8px 0 4px;
}

.ol-tool-section pre {
  margin: 0;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  font-size: 12px;
  line-height: 1.6;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  white-space: pre-wrap;
  word-break: break-word;
  overflow-wrap: anywhere;
  max-height: 220px;
  overflow-y: auto;
  color: var(--el-text-color-regular);
}

.ol-tool-pending {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
  padding: 7px 10px;
  border-radius: 8px;
  font-size: 12px;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  border: 1px dashed var(--el-color-primary-light-5);
}

.ol-tool-pending code {
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.ol-spinner {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  border: 2px solid var(--el-color-primary-light-7);
  border-top-color: var(--el-color-primary);
  animation: ol-spin 0.8s linear infinite;
  flex-shrink: 0;
}

/* ---------- 引用 ---------- */
.ol-refs {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-bg-color);
  overflow: hidden;
  max-width: 100%;
}

.ol-refs-toggle {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 6px 10px;
  border: 0;
  background: transparent;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  cursor: pointer;
  text-align: left;
}

.ol-refs-toggle:hover,
.ol-refs-toggle:focus-visible {
  color: var(--el-color-primary);
  outline: none;
}

.ol-refs-chevron {
  margin-left: auto;
  transition: transform 0.2s;
}

.ol-refs-chevron.is-open {
  transform: rotate(180deg);
}

.ol-refs-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 4px 10px 10px;
  border-top: 1px dashed var(--el-border-color-lighter);
}

.ol-ref-item {
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
}

.ol-ref-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 8px;
  font-size: 12px;
}

.ol-ref-doc {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-ref-section {
  color: var(--el-text-color-secondary);
}

.ol-ref-snippet {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
  overflow-wrap: anywhere;
  max-height: 120px;
  overflow-y: auto;
}

/* ---------- 输入区 ---------- */
.ol-copilot-foot {
  position: relative;
  flex-shrink: 0;
  padding: 10px 16px 12px;
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
}

.ol-foot-alert {
  margin-bottom: 8px;
}

.ol-composer {
  border: 1px solid var(--el-border-color);
  border-radius: 10px;
  padding: 8px 10px 6px;
  background: var(--el-bg-color);
  transition: border-color 0.2s, box-shadow 0.2s;
}

.ol-composer:focus-within {
  border-color: var(--el-color-primary);
  box-shadow: 0 0 0 2px var(--el-color-primary-light-8);
}

.ol-composer.is-disabled {
  background: var(--el-fill-color-light);
}

.ol-composer :deep(.el-textarea__inner) {
  box-shadow: none !important;
  padding: 0;
  background: transparent;
  font-size: 14px;
  line-height: 1.6;
  color: var(--el-text-color-primary);
  resize: none;
}

.ol-composer :deep(.el-textarea.is-disabled .el-textarea__inner) {
  background: transparent;
  color: var(--el-text-color-secondary);
  cursor: not-allowed;
}

.ol-composer-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 6px;
}

.ol-composer-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 10px;
  min-width: 0;
}

.ol-preset-trigger {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 30px;
  padding: 4px 8px 4px 7px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 999px;
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.4;
  cursor: pointer;
  transition: border-color 0.18s, background-color 0.18s, color 0.18s;
}

.ol-preset-trigger .el-icon {
  color: var(--el-color-primary);
  font-size: 13px;
}

.ol-preset-trigger:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
}

.ol-preset-trigger:focus-visible {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.ol-preset-trigger:disabled {
  cursor: not-allowed;
  opacity: 0.55;
}

.ol-preset-key {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  border: 1px solid var(--el-border-color);
  border-radius: 5px;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
}

.ol-composer-hint {
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.ol-composer-btns {
  display: flex;
  gap: 8px;
  margin-left: auto;
}

/* ---------- 「/」预设对话面板 ---------- */
.ol-slash-enter-active,
.ol-slash-leave-active {
  transition: opacity 0.16s ease, transform 0.16s ease;
}

.ol-slash-enter-from,
.ol-slash-leave-to {
  opacity: 0;
  transform: translateY(6px);
}

.ol-slash-palette {
  position: absolute;
  left: 16px;
  right: 16px;
  bottom: calc(100% + 2px);
  z-index: 20;
  display: flex;
  flex-direction: column;
  max-height: min(460px, 60vh);
  border: 1px solid var(--el-border-color-light);
  border-radius: 14px;
  background: var(--el-bg-color-overlay);
  color: var(--el-text-color-primary);
  box-shadow: var(--el-box-shadow-light);
  overflow: hidden;
}

.ol-slash-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-shrink: 0;
  padding: 13px 14px 10px;
}

.ol-slash-heading {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.ol-slash-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 34px;
  height: 34px;
  border: 1px solid var(--el-color-primary-light-7);
  border-radius: 10px;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 18px;
  font-weight: 700;
  line-height: 1;
}

.ol-slash-heading-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.ol-slash-heading-text strong {
  font-size: 14px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.ol-slash-heading-text small {
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-slash-close {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--el-text-color-regular);
  cursor: pointer;
  transition: background-color 0.16s, color 0.16s;
}

.ol-slash-close:hover {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
}

.ol-slash-close:focus-visible {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-primary);
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}

.ol-slash-cats {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
  padding: 0 14px 10px;
  overflow-x: auto;
  scrollbar-width: none;
}

.ol-slash-cats::-webkit-scrollbar {
  display: none;
}

.ol-slash-cat {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
  min-height: 32px;
  padding: 0 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 999px;
  background: var(--el-bg-color);
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
  transition: border-color 0.16s, background-color 0.16s, color 0.16s;
}

.ol-slash-cat .el-icon {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.ol-slash-cat:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-primary);
}

.ol-slash-cat.is-active {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
  font-weight: 600;
}

.ol-slash-cat.is-active .el-icon {
  color: var(--el-color-primary);
}

.ol-slash-cat:focus-visible {
  border-color: var(--el-color-primary);
  color: var(--el-text-color-primary);
  outline: 2px solid var(--el-color-primary);
  outline-offset: 1px;
}

.ol-slash-list {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(280px, 100%), 1fr));
  align-content: start;
  gap: 7px;
  flex: 1 1 auto;
  min-height: 0;
  padding: 0 12px 12px;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
}

.ol-slash-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  min-width: 0;
  padding: 10px 11px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  text-align: left;
  cursor: pointer;
  transition: border-color 0.16s, background-color 0.16s, box-shadow 0.16s;
}

.ol-slash-item:hover {
  border-color: var(--el-border-color);
  background: var(--el-fill-color-lighter);
}

.ol-slash-item.is-active {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  box-shadow: inset 0 0 0 1px var(--el-color-primary-light-8);
}

.ol-slash-item:focus-visible {
  border-color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.ol-slash-item-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  width: 30px;
  height: 30px;
  border-radius: 9px;
  background: var(--el-fill-color-light);
  color: var(--el-color-primary);
}

.ol-slash-item.is-active .ol-slash-item-icon {
  background: var(--el-bg-color);
}

.ol-slash-item-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
  flex: 1;
  min-width: 0;
}

.ol-slash-item-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 6px;
}

.ol-slash-item-title {
  font-size: 13px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.ol-slash-item-cat {
  display: inline-flex;
  align-items: center;
  padding: 0 6px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 999px;
  background: var(--el-fill-color-lighter);
  color: var(--el-text-color-regular);
  font-size: 11px;
  line-height: 1.6;
  white-space: nowrap;
}

.ol-slash-item-prompt {
  display: -webkit-box;
  overflow: hidden;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  font-size: 12px;
  line-height: 1.55;
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;
}

.ol-slash-item-go {
  display: inline-flex;
  align-items: center;
  align-self: center;
  flex-shrink: 0;
  color: var(--el-color-primary);
  opacity: 0;
  transform: translateX(-2px);
  transition: opacity 0.16s, transform 0.16s;
}

.ol-slash-item:hover .ol-slash-item-go,
.ol-slash-item.is-active .ol-slash-item-go,
.ol-slash-item:focus-visible .ol-slash-item-go {
  opacity: 1;
  transform: translateX(0);
}

.ol-slash-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
  grid-column: 1 / -1;
  padding: 22px 16px 20px;
  border: 1px dashed var(--el-border-color-light);
  border-radius: 10px;
  background: var(--el-fill-color-lighter);
  text-align: center;
}

.ol-slash-empty-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  margin-bottom: 2px;
  border-radius: 50%;
  background: var(--el-fill-color);
  color: var(--el-text-color-regular);
}

.ol-slash-empty strong {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-slash-empty p {
  max-width: 360px;
  margin: 0;
  font-size: 12px;
  line-height: 1.65;
  color: var(--el-text-color-regular);
  overflow-wrap: anywhere;
}

.ol-slash-empty-action {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 30px;
  margin-top: 4px;
  padding: 4px 12px;
  border: 1px solid var(--el-border-color);
  border-radius: 999px;
  background: var(--el-bg-color);
  color: var(--el-text-color-regular);
  font-size: 12px;
  cursor: pointer;
  transition: border-color 0.16s, color 0.16s, background-color 0.16s;
}

.ol-slash-empty-action:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-primary);
}

.ol-slash-empty-action:focus-visible {
  border-color: var(--el-color-primary);
  color: var(--el-text-color-primary);
  outline: 2px solid var(--el-color-primary);
  outline-offset: 2px;
}

.ol-slash-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 5px 12px;
  flex-shrink: 0;
  padding: 8px 14px 9px;
  border-top: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-lighter);
  font-size: 11px;
  line-height: 1.5;
  color: var(--el-text-color-regular);
}

.ol-slash-foot-hints {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 11px;
  min-width: 0;
}

.ol-slash-foot-hints span {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  white-space: nowrap;
}

.ol-slash-foot kbd {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 18px;
  height: 18px;
  padding: 0 4px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-bg-color);
  color: var(--el-text-color-regular);
  font-family: inherit;
  font-size: 10px;
  line-height: 1;
}

.ol-slash-count {
  margin-left: auto;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

/*
 * 若依的 dark 主题会动态生成偏亮的 primary-light-* 混色，本面板的选中/悬停
 * 表面若继续使用 light-9 作为底色，白色文字会落在浅底上。这里只针对本面板的
 * 深色交互态改用深色强调底，保持标题、提示与图标的可读性。
 */
html.dark .ol-preset-trigger:hover,
html.dark .ol-preset-trigger:focus-visible,
html.dark .ol-slash-cat.is-active,
html.dark .ol-slash-item.is-active,
html.dark .ol-slash-item:focus-visible,
html.dark .ol-slash-empty-action:hover {
  border-color: var(--el-color-primary-light-5);
  background: var(--primary-bg, #18212b);
  color: var(--el-text-color-primary);
}

html.dark .ol-preset-trigger:hover .el-icon,
html.dark .ol-preset-trigger:focus-visible .el-icon,
html.dark .ol-slash-cat.is-active .el-icon,
html.dark .ol-slash-item.is-active .ol-slash-item-go,
html.dark .ol-slash-item:focus-visible .ol-slash-item-go {
  color: var(--el-color-primary-light-3);
}

html.dark .ol-slash-badge {
  border-color: var(--el-color-primary-light-7);
  background: var(--primary-bg, #18212b);
  color: var(--el-color-primary-light-5);
}

html.dark .ol-slash-item.is-active .ol-slash-item-icon {
  background: var(--el-bg-color);
  color: var(--el-color-primary-light-3);
}

/* ---------- 动画 ---------- */
@keyframes ol-blink {
  0%,
  100% {
    opacity: 1;
  }
  50% {
    opacity: 0;
  }
}

@keyframes ol-spin {
  to {
    transform: rotate(360deg);
  }
}

@keyframes ol-pulse {
  0%,
  100% {
    opacity: 1;
    transform: scale(1);
  }
  50% {
    opacity: 0.35;
    transform: scale(0.8);
  }
}

@keyframes ol-bounce {
  0%,
  60%,
  100% {
    transform: translateY(0);
    opacity: 0.45;
  }
  30% {
    transform: translateY(-4px);
    opacity: 1;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ol-live-dot,
  .ol-cursor,
  .ol-dots i,
  .ol-spinner {
    animation: none;
  }
  .ol-quick-prompt,
  .ol-quick-prompt .el-icon,
  .ol-tool-chevron,
  .ol-refs-chevron,
  .ol-slash-enter-active,
  .ol-slash-leave-active,
  .ol-slash-item,
  .ol-slash-item-go,
  .ol-slash-cat,
  .ol-slash-close,
  .ol-preset-trigger,
  .ol-welcome-presets,
  .ol-slash-empty-action {
    transition: none;
  }
}

@media (max-width: 768px) {
  .ol-copilot-head {
    padding: 10px 12px;
  }
  .ol-copilot-head-actions {
    width: 100%;
    justify-content: space-between;
  }
  .ol-model-select {
    flex: 1;
    width: auto;
    min-width: 0;
  }
  .ol-copilot-body {
    padding: 14px 12px 6px;
  }
  .ol-copilot-foot {
    padding: 8px 10px 10px;
  }
  .ol-slash-palette {
    left: 10px;
    right: 10px;
    max-height: min(440px, 62vh);
  }
  .ol-slash-head {
    padding: 12px 12px 8px;
  }
  .ol-slash-close {
    width: 44px;
    height: 44px;
  }
  .ol-slash-cats {
    padding: 0 12px 8px;
  }
  .ol-slash-cat {
    min-height: 44px;
    padding: 0 12px;
  }
  .ol-slash-list {
    padding: 0 10px 10px;
  }
  .ol-slash-item {
    padding: 11px 12px;
  }
  .ol-slash-foot {
    padding: 8px 12px 10px;
  }
  .ol-preset-trigger {
    min-height: 44px;
  }
  .ol-welcome-presets {
    min-height: 44px;
  }
  .ol-slash-empty-action {
    min-height: 44px;
  }
  .ol-msg-avatar {
    width: 30px;
    height: 30px;
  }
  .ol-msg-main,
  .ol-msg.is-assistant .ol-msg-main {
    max-width: calc(100% - 42px);
  }
  .ol-welcome-feats {
    margin-bottom: 16px;
  }
}
</style>
