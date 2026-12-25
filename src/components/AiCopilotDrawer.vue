<script setup>
import { Bot, BookOpen, Cpu, Send, Sparkles, Wrench, X } from '@lucide/vue'
import { computed, nextTick, ref, watch } from 'vue'
import { bindAiSession, listAiModels, listAiSessionMessages, streamAiChat } from '../services/equipmentAiApi'

const props = defineProps({
  open: { type: Boolean, default: false },
  businessType: { type: String, default: 'GENERAL' },
  businessId: { type: String, default: '' },
  businessLabel: { type: String, default: '' },
})

const emit = defineEmits(['close', 'mutated'])

const session = ref(null)
const messages = ref([])
const models = ref([])
const selectedModelId = ref('')
const inputText = ref('')
const streaming = ref(false)
const activeToolName = ref('')
const loadingSession = ref(false)
const errorBanner = ref('')
const scrollBox = ref(null)

const llmModels = computed(() => models.value.filter((item) => item.modelType === 'LLM' && item.enabled))

const quickPrompts = computed(() => {
  if (props.businessType === 'EQUIPMENT') {
    return [
      `查询 ${props.businessLabel || '该设备'} 当前状态和历史维修，按 SOP 评估是否可借用`,
      `这台设备出现异常报错，请先查操作手册做故障初判，必要时帮我创建维修工单`,
      `帮我提交这台设备的借用申请，用途为课程实验测试，预计 3 天后归还`,
    ]
  }
  if (props.businessType === 'CONSUMABLE') {
    return ['请调用工具盘点当前低库存耗材，并按实验室耗材规范输出补货优先级清单', '3D 打印机喷嘴和锂电池库存够用吗？']
  }
  return [
    '帮我查一下实验室现在哪些设备在库可借、哪些正在维修中',
    '4S 锂电池充电倍率上限、存储电压是多少？鼓包了怎么处理？',
    '盘点当前低于安全库存的耗材，按规范给出采购补货表',
  ]
})

async function scrollToBottom() {
  await nextTick()
  if (scrollBox.value) {
    scrollBox.value.scrollTop = scrollBox.value.scrollHeight
  }
}

async function initDrawer() {
  if (!props.open) return
  loadingSession.value = true
  errorBanner.value = ''
  try {
    const [loadedModels, bound] = await Promise.all([
      models.value.length ? Promise.resolve(models.value) : listAiModels(false),
      bindAiSession(props.businessType, props.businessId, props.businessLabel),
    ])
    models.value = loadedModels || []
    if (!selectedModelId.value) {
      const def = llmModels.value.find((m) => m.isDefault) || llmModels.value[0]
      if (def) selectedModelId.value = def.id
    }
    session.value = bound
    messages.value = await listAiSessionMessages(bound.id)
    await scrollToBottom()
  } catch (error) {
    errorBanner.value = error.message || '初始化智能体助手失败'
  } finally {
    loadingSession.value = false
  }
}

watch(
  () => [props.open, props.businessType, props.businessId],
  () => {
    if (props.open) initDrawer()
  },
  { immediate: true },
)

async function sendPrompt(overrideText) {
  const content = (overrideText ?? inputText.value).trim()
  if (!content || streaming.value) return
  inputText.value = ''
  errorBanner.value = ''
  streaming.value = true
  activeToolName.value = ''

  messages.value.push({
    id: `local-user-${Date.now()}`,
    role: 'user',
    content,
    retrieved: [],
    toolCalls: [],
    success: true,
  })
  const assistantMsg = {
    id: `local-ai-${Date.now()}`,
    role: 'assistant',
    content: '',
    retrieved: [],
    toolCalls: [],
    success: true,
  }
  messages.value.push(assistantMsg)
  const targetIndex = messages.value.length - 1
  await scrollToBottom()

  let mutatedBusiness = false
  try {
    await streamAiChat(
      {
        sessionId: session.value?.id || null,
        businessType: props.businessType,
        businessId: props.businessId || null,
        businessLabel: props.businessLabel || null,
        modelId: selectedModelId.value || null,
        message: content,
      },
      {
        onEvent(event, data) {
          const target = messages.value[targetIndex]
          if (!target) return
          if (event === 'session' && data?.id) {
            session.value = data
          } else if (event === 'retrieved' && Array.isArray(data)) {
            target.retrieved = data
          } else if (event === 'tool_call') {
            activeToolName.value = data?.toolName || ''
          } else if (event === 'tool_called') {
            activeToolName.value = ''
            target.toolCalls = [...(target.toolCalls || []), data]
            if (['create_maintenance_ticket', 'create_borrow_request'].includes(data?.toolName) && data?.success) {
              mutatedBusiness = true
            }
          } else if (event === 'msg') {
            target.content += data?.delta || ''
            scrollToBottom()
          } else if (event === 'error') {
            target.success = false
            target.content = data?.message || '智能体调用失败，请稍后重试。'
            activeToolName.value = ''
          } else if (event === 'done') {
            activeToolName.value = ''
            if (data?.modelName) target.modelName = data.modelName
            if (data?.latencyMs != null) target.latencyMs = data.latencyMs
          }
        },
      },
    )
    if (mutatedBusiness) {
      emit('mutated')
    }
  } catch (error) {
    const target = messages.value[targetIndex]
    if (target) {
      target.success = false
      target.content = `请求异常：${error.message}。请检查 AI 模型配置或直接使用业务页面操作。`
    }
  } finally {
    streaming.value = false
    activeToolName.value = ''
    await scrollToBottom()
  }
}
</script>

<template>
  <Teleport to="body">
    <div v-if="open" class="copilot-backdrop" @click.self="emit('close')">
      <aside class="copilot-drawer" role="dialog" aria-label="实验室 AI 运维助手">
        <header class="copilot-head">
          <div class="copilot-title-row">
            <span class="copilot-icon"><Bot :size="20" aria-hidden="true" /></span>
            <div>
              <h2>实验室 AI 运维助手</h2>
              <p class="copilot-sub">
                已绑定对象：<strong>{{ businessLabel || '实验室全局助手' }}</strong>
                <span v-if="businessId" class="copilot-badge">{{ businessId }}</span>
              </p>
            </div>
          </div>
          <button class="copilot-close" type="button" aria-label="关闭助手" @click="emit('close')">
            <X :size="18" />
          </button>
        </header>

        <div class="copilot-toolbar">
          <label class="copilot-model-pick">
            <Cpu :size="14" aria-hidden="true" />
            <span>对话模型</span>
            <select v-model="selectedModelId" :disabled="streaming">
              <option v-for="m in llmModels" :key="m.id" :value="m.id">
                {{ m.name }}{{ m.apiKeyConfigured ? '' : '（未配 Key）' }}
              </option>
            </select>
          </label>
          <span class="copilot-cap-hint">知识库 RAG + Skill SOP + 实时读写工具</span>
        </div>

        <div v-if="errorBanner" class="copilot-alert">{{ errorBanner }}</div>

        <div ref="scrollBox" class="copilot-messages">
          <div v-if="loadingSession" class="copilot-empty">正在加载绑定会话历史…</div>
          <div v-else-if="!messages.length" class="copilot-welcome">
            <Sparkles :size="22" aria-hidden="true" />
            <h3>可以直接让我查设备、查手册、按 SOP 初判或代建工单</h3>
            <p>当前会话已与该业务对象绑定，工具写库记录均可追溯。</p>
            <div class="copilot-chips">
              <button
                v-for="(q, idx) in quickPrompts"
                :key="idx"
                type="button"
                class="copilot-chip"
                @click="sendPrompt(q)"
              >
                {{ q }}
              </button>
            </div>
          </div>

          <article
            v-for="msg in messages"
            :key="msg.id"
            class="copilot-msg"
            :class="[msg.role, { error: msg.success === false }]"
          >
            <div class="copilot-msg-role">
              {{ msg.role === 'user' ? '我' : 'OpenLIMS 智能体' }}
              <span v-if="msg.modelName" class="copilot-meta">{{ msg.modelName }} · {{ msg.latencyMs }}ms</span>
            </div>

            <details v-if="msg.retrieved?.length" class="copilot-panel">
              <summary>
                <BookOpen :size="14" aria-hidden="true" />
                参考资料（命中 {{ msg.retrieved.length }} 条知识库片段）
              </summary>
              <ul class="copilot-refs">
                <li v-for="(refItem, rIdx) in msg.retrieved" :key="rIdx">
                  <strong>《{{ refItem.documentTitle }}》· {{ refItem.sectionTitle }}</strong>
                  <span class="copilot-score">相关度 {{ (refItem.score * 100).toFixed(0) }}%</span>
                  <p>{{ refItem.snippet }}</p>
                </li>
              </ul>
            </details>

            <div v-if="msg.toolCalls?.length" class="copilot-tools">
              <details v-for="(tc, tIdx) in msg.toolCalls" :key="tIdx" class="copilot-tool-card">
                <summary>
                  <Wrench :size="13" aria-hidden="true" />
                  <span>{{ tc.toolName === 'activate_skill' ? '激活技能 SOP' : `调用工具：${tc.toolName}` }}</span>
                  <span class="copilot-tool-status" :class="{ ok: tc.success, fail: !tc.success }">
                    {{ tc.success ? `成功 · ${tc.durationMs}ms` : '失败' }}
                  </span>
                </summary>
                <pre class="copilot-pre">参数：{{ tc.arguments }}&#10;结果：{{ tc.resultSummary }}</pre>
              </details>
            </div>

            <div class="copilot-text">{{ msg.content || (streaming ? '思考中…' : '') }}</div>
          </article>

          <div v-if="activeToolName" class="copilot-running-tool">
            <Wrench :size="14" aria-hidden="true" />
            正在执行：<code>{{ activeToolName }}</code
            >…
          </div>
        </div>

        <form class="copilot-input-bar" @submit.prevent="sendPrompt()">
          <textarea
            v-model="inputText"
            rows="2"
            placeholder="输入设备问题、查询库存或让智能体按 SOP 代建报修/借用单（Enter 发送）…"
            :disabled="streaming"
            @keydown.enter.exact.prevent="sendPrompt()"
          />
          <button type="submit" class="copilot-send" :disabled="streaming || !inputText.trim()">
            <Send :size="16" aria-hidden="true" />
            <span>{{ streaming ? '执行中' : '发送' }}</span>
          </button>
        </form>
      </aside>
    </div>
  </Teleport>
</template>

<style scoped>
.copilot-backdrop {
  position: fixed;
  inset: 0;
  z-index: 1200;
  background: rgba(15, 23, 42, 0.45);
  display: flex;
  justify-content: flex-end;
}
.copilot-drawer {
  width: min(560px, 100vw);
  height: 100vh;
  background: var(--surface, #fff);
  color: var(--text, #0f172a);
  display: flex;
  flex-direction: column;
  border-left: 1px solid var(--border, #e2e8f0);
  box-shadow: -12px 0 36px rgba(15, 23, 42, 0.18);
}
.copilot-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid var(--border, #e2e8f0);
}
.copilot-title-row {
  display: flex;
  align-items: center;
  gap: 12px;
}
.copilot-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: var(--accent, #2563eb);
  color: #fff;
  display: grid;
  place-items: center;
}
.copilot-head h2 {
  margin: 0;
  font-size: 1rem;
}
.copilot-sub {
  margin: 2px 0 0;
  font-size: 0.82rem;
  color: var(--muted, #64748b);
}
.copilot-badge {
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--surface-alt, #f1f5f9);
  font-family: monospace;
  font-size: 0.75rem;
}
.copilot-close {
  width: 36px;
  height: 36px;
  border-radius: 8px;
  border: 1px solid var(--border, #e2e8f0);
  background: transparent;
  color: inherit;
  cursor: pointer;
  display: grid;
  place-items: center;
}
.copilot-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 20px;
  background: var(--surface-alt, #f8fafc);
  border-bottom: 1px solid var(--border, #e2e8f0);
  font-size: 0.82rem;
}
.copilot-model-pick {
  display: flex;
  align-items: center;
  gap: 6px;
}
.copilot-model-pick select {
  padding: 4px 8px;
  border-radius: 6px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface, #fff);
  color: inherit;
}
.copilot-cap-hint {
  color: var(--muted, #64748b);
  font-size: 0.78rem;
}
.copilot-alert {
  margin: 12px 20px 0;
  padding: 10px 12px;
  border-radius: 8px;
  background: #fef2f2;
  color: #b91c1c;
  font-size: 0.85rem;
}
.copilot-messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.copilot-welcome {
  text-align: center;
  padding: 20px 10px;
  color: var(--muted, #475569);
}
.copilot-welcome h3 {
  margin: 8px 0 4px;
  color: var(--text, #0f172a);
  font-size: 0.98rem;
}
.copilot-chips {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 14px;
}
.copilot-chip {
  text-align: left;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface-alt, #f8fafc);
  color: inherit;
  cursor: pointer;
  font-size: 0.86rem;
}
.copilot-chip:hover {
  border-color: var(--accent, #2563eb);
}
.copilot-msg {
  padding: 12px 14px;
  border-radius: 12px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface-alt, #f8fafc);
}
.copilot-msg.user {
  background: color-mix(in srgb, var(--accent, #2563eb) 10%, var(--surface, #fff));
  border-color: color-mix(in srgb, var(--accent, #2563eb) 30%, var(--border, #e2e8f0));
}
.copilot-msg.error {
  border-color: #fca5a5;
}
.copilot-msg-role {
  font-size: 0.78rem;
  font-weight: 600;
  color: var(--muted, #64748b);
  margin-bottom: 6px;
  display: flex;
  justify-content: space-between;
}
.copilot-text {
  white-space: pre-wrap;
  line-height: 1.6;
  font-size: 0.9rem;
}
.copilot-panel,
.copilot-tool-card {
  margin-bottom: 8px;
  border-radius: 8px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface, #fff);
  padding: 6px 10px;
  font-size: 0.82rem;
}
.copilot-panel summary,
.copilot-tool-card summary {
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
}
.copilot-refs {
  margin: 8px 0 0;
  padding-left: 16px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.copilot-refs p {
  margin: 4px 0 0;
  color: var(--muted, #475569);
  white-space: pre-wrap;
}
.copilot-score {
  margin-left: 6px;
  font-size: 0.75rem;
  color: var(--accent, #2563eb);
}
.copilot-tool-status {
  margin-left: auto;
  font-size: 0.75rem;
}
.copilot-tool-status.ok {
  color: #15803d;
}
.copilot-tool-status.fail {
  color: #b91c1c;
}
.copilot-pre {
  margin: 6px 0 0;
  padding: 8px;
  border-radius: 6px;
  background: var(--surface-alt, #f1f5f9);
  overflow-x: auto;
  white-space: pre-wrap;
  font-size: 0.78rem;
}
.copilot-running-tool {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 0.84rem;
  color: var(--accent, #2563eb);
}
.copilot-input-bar {
  display: flex;
  gap: 10px;
  padding: 12px 16px;
  border-top: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
}
.copilot-input-bar textarea {
  flex: 1;
  resize: none;
  border-radius: 10px;
  border: 1px solid var(--border, #cbd5e1);
  padding: 8px 10px;
  background: var(--surface-alt, #f8fafc);
  color: inherit;
  font: inherit;
  font-size: 0.9rem;
}
.copilot-send {
  min-width: 84px;
  border: none;
  border-radius: 10px;
  background: var(--accent, #2563eb);
  color: #fff;
  font-weight: 600;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
.copilot-send:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}
</style>
