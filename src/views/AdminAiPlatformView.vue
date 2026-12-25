<script setup>
import { Activity, BookOpen, Cpu, Plus, RefreshCw, Search, Sparkles, Upload } from '@lucide/vue'
import { onMounted, reactive, ref } from 'vue'
import PortalShell from '../components/PortalShell.vue'
import {
  addKbDocument,
  createAiModel,
  createAiSkill,
  deleteKbDocument,
  getAiMonitor,
  listAiModels,
  listAiSkills,
  listKbDocuments,
  listKnowledgeBases,
  searchKnowledgeBase,
  setDefaultAiModel,
  testAiModel,
  toggleKbDocument,
  updateAiModel,
  updateAiSkill,
  uploadKbDocument,
} from '../services/equipmentAiApi'
import { toast } from '../services/toast'

const activeTab = ref('models')
const models = ref([])
const kbs = ref([])
const selectedKbId = ref('')
const documents = ref([])
const skills = ref([])
const monitor = ref(null)

// 模型编辑表单
const editingModel = ref(null)
const modelForm = reactive({
  name: '',
  provider: 'DEEPSEEK',
  modelType: 'LLM',
  baseUrl: 'https://api.deepseek.com/v1',
  modelName: 'deepseek-chat',
  apiKey: '',
  envKeyName: 'DEEPSEEK_API_KEY',
  temperature: 0.3,
  maxTokens: 2048,
  enabled: true,
})
const testResult = ref(null)

// 知识库新增与命中测试
const newDoc = reactive({ title: '', content: '' })
const searchQuery = ref('锂电池充电倍率 4.20V 防爆存储电压')
const searchHits = ref([])

// 技能编辑
const editingSkill = ref(null)
const skillForm = reactive({
  skillName: '',
  displayTitle: '',
  description: '',
  content: '',
  enabled: true,
})

async function loadAll() {
  try {
    const [m, k, s, mon] = await Promise.all([
      listAiModels(true),
      listKnowledgeBases(true),
      listAiSkills(true),
      getAiMonitor(),
    ])
    models.value = m || []
    kbs.value = k || []
    skills.value = s || []
    monitor.value = mon
    if (kbs.value.length && !selectedKbId.value) {
      selectedKbId.value = kbs.value[0].id
    }
    if (selectedKbId.value) {
      documents.value = (await listKbDocuments(selectedKbId.value)) || []
    }
  } catch (error) {
    toast.error(error.message || '加载 AI 管理台失败')
  }
}

onMounted(loadAll)

function applyPreset(provider) {
  editingModel.value = null
  if (provider === 'DEEPSEEK') {
    Object.assign(modelForm, {
      name: 'DeepSeek 自定义配置',
      provider: 'DEEPSEEK',
      modelType: 'LLM',
      baseUrl: 'https://api.deepseek.com/v1',
      modelName: 'deepseek-chat',
      apiKey: '',
      envKeyName: 'DEEPSEEK_API_KEY',
      temperature: 0.3,
      maxTokens: 2048,
      enabled: true,
    })
  } else {
    Object.assign(modelForm, {
      name: '通义千问自定义配置',
      provider: 'QWEN',
      modelType: 'LLM',
      baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1',
      modelName: 'qwen-plus',
      apiKey: '',
      envKeyName: 'DASHSCOPE_API_KEY',
      temperature: 0.3,
      maxTokens: 2048,
      enabled: true,
    })
  }
}

function startEditModel(m) {
  editingModel.value = m.id
  Object.assign(modelForm, {
    name: m.name,
    provider: m.provider,
    modelType: m.modelType,
    baseUrl: m.baseUrl,
    modelName: m.modelName,
    apiKey: '',
    envKeyName: m.envKeyName || '',
    temperature: m.temperature,
    maxTokens: m.maxTokens,
    enabled: m.enabled,
  })
}

async function saveModel() {
  try {
    const payload = { ...modelForm }
    if (editingModel.value && !payload.apiKey) delete payload.apiKey
    if (editingModel.value) await updateAiModel(editingModel.value, payload)
    else await createAiModel(payload)
    toast.success('模型配置已保存')
    editingModel.value = null
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleSetDefault(id) {
  try {
    await setDefaultAiModel(id)
    toast.success('已设为默认模型')
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleTestModel(m) {
  testResult.value = { name: m.name, ok: null, message: '正在测试连通性…' }
  try {
    const res = await testAiModel(m.id)
    testResult.value = { name: m.name, ...res }
  } catch (error) {
    testResult.value = { name: m.name, ok: false, message: error.message }
  }
}

async function handleToggleDoc(doc) {
  try {
    await toggleKbDocument(doc.id, !doc.enabled)
    toast.success(doc.enabled ? '已下线该文档（立即退出检索）' : '已重新启用该文档')
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleDeleteDoc(doc) {
  if (!window.confirm(`确认删除文档《${doc.title}》？`)) return
  try {
    await deleteKbDocument(doc.id)
    toast.success('已删除文档')
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function handleUploadFile(event) {
  const file = event.target.files?.[0]
  if (!file || !selectedKbId.value) return
  try {
    await uploadKbDocument(selectedKbId.value, file)
    toast.success(`已解析并向量化入库：${file.name}`)
    event.target.value = ''
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function submitNewDoc() {
  if (!selectedKbId.value) return
  try {
    await addKbDocument(selectedKbId.value, { ...newDoc })
    toast.success('文档已分段入库')
    newDoc.title = ''
    newDoc.content = ''
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}

async function runKbSearch() {
  try {
    searchHits.value =
      (await searchKnowledgeBase({
        query: searchQuery.value,
        kbId: selectedKbId.value || null,
        topK: 5,
        minScore: 0.12,
      })) || []
  } catch (error) {
    toast.error(error.message)
  }
}

function startEditSkill(s) {
  editingSkill.value = s.id
  Object.assign(skillForm, {
    skillName: s.skillName,
    displayTitle: s.displayTitle,
    description: s.description,
    content: s.content,
    enabled: s.enabled,
  })
}

async function saveSkill() {
  try {
    if (editingSkill.value) await updateAiSkill(editingSkill.value, { ...skillForm })
    else await createAiSkill({ ...skillForm })
    toast.success('技能已保存')
    editingSkill.value = null
    Object.assign(skillForm, { skillName: '', displayTitle: '', description: '', content: '', enabled: true })
    await loadAll()
  } catch (error) {
    toast.error(error.message)
  }
}
</script>

<template>
  <PortalShell
    title="AI 智能体平台管理"
    description="配置 DeepSeek / 通义千问模型、管理实验室知识库与技能 SOP、查看调用监控看板。"
  >
    <template #actions>
      <button type="button" class="portal-secondary" @click="loadAll"><RefreshCw :size="15" /> 刷新</button>
    </template>

    <div class="ai-tabs">
      <button type="button" :class="{ active: activeTab === 'models' }" @click="activeTab = 'models'">
        <Cpu :size="15" /> 模型配置 ({{ models.length }})
      </button>
      <button type="button" :class="{ active: activeTab === 'kb' }" @click="activeTab = 'kb'">
        <BookOpen :size="15" /> 知识库管理 ({{ documents.length }} 篇)
      </button>
      <button type="button" :class="{ active: activeTab === 'skills' }" @click="activeTab = 'skills'">
        <Sparkles :size="15" /> 技能 SOP ({{ skills.length }})
      </button>
      <button type="button" :class="{ active: activeTab === 'monitor' }" @click="activeTab = 'monitor'">
        <Activity :size="15" /> 调用监控看板
      </button>
    </div>

    <!-- 1. 模型配置 -->
    <section v-if="activeTab === 'models'" class="ai-sec">
      <div class="ai-banner">
        <strong>支持 DeepSeek 与通义千问（DashScope）</strong>：API Key 可直接在此处配置保存，或通过环境变量
        <code>DEEPSEEK_API_KEY</code> / <code>DASHSCOPE_API_KEY</code> 注入，绝不硬编码进代码库。
      </div>

      <div v-if="testResult" class="ai-test-box" :class="{ ok: testResult.ok === true, fail: testResult.ok === false }">
        <strong>{{ testResult.name }}</strong
        >：{{ testResult.message }}
        <span v-if="testResult.latencyMs != null">（{{ testResult.latencyMs }}ms）</span>
      </div>

      <div class="ai-grid">
        <article v-for="m in models" :key="m.id" class="ai-card">
          <div class="ai-card-head">
            <div>
              <h3>{{ m.name }}</h3>
              <p class="ai-sub">
                {{ m.providerLabel }} · {{ m.modelTypeLabel }} · <code>{{ m.modelName }}</code>
              </p>
            </div>
            <span v-if="m.isDefault" class="ai-pill ok">默认</span>
          </div>
          <p class="ai-sub">
            Endpoint：<code>{{ m.baseUrl }}</code>
          </p>
          <p class="ai-sub">
            API Key：
            <strong v-if="m.apiKeyConfigured">{{ m.maskedApiKey }}（已就绪）</strong>
            <span v-else
              >未配置（环境变量：<code>{{ m.envKeyName || '无' }}</code
              >）</span
            >
          </p>
          <div class="ai-ops">
            <button type="button" class="portal-secondary sm" @click="startEditModel(m)">编辑 / 填 Key</button>
            <button v-if="!m.isDefault" type="button" class="portal-secondary sm" @click="handleSetDefault(m.id)">
              设为默认
            </button>
            <button type="button" class="portal-primary sm" @click="handleTestModel(m)">连通性测试</button>
          </div>
        </article>
      </div>

      <form class="ai-card ai-form" style="margin-top: 16px" @submit.prevent="saveModel">
        <div class="ai-card-head">
          <h3>{{ editingModel ? '编辑模型配置' : '新增 OpenAI 兼容模型' }}</h3>
          <div class="ai-ops">
            <button type="button" class="portal-secondary sm" @click="applyPreset('DEEPSEEK')">
              填充 DeepSeek 预设
            </button>
            <button type="button" class="portal-secondary sm" @click="applyPreset('QWEN')">填充通义千问预设</button>
          </div>
        </div>
        <div class="ai-form-grid">
          <input v-model="modelForm.name" required placeholder="配置名称" />
          <select v-model="modelForm.provider">
            <option value="DEEPSEEK">DeepSeek</option>
            <option value="QWEN">通义千问 (DashScope)</option>
            <option value="OPENAI_COMPATIBLE">OpenAI 兼容接口</option>
          </select>
          <select v-model="modelForm.modelType">
            <option value="LLM">对话模型 (LLM)</option>
            <option value="EMBEDDING">向量模型 (Embedding)</option>
          </select>
          <input v-model="modelForm.baseUrl" required placeholder="Base URL（如 https://api.deepseek.com/v1）" />
          <input v-model="modelForm.modelName" required placeholder="模型名（如 deepseek-chat / qwen-plus）" />
          <input v-model="modelForm.apiKey" type="password" placeholder="API Key（留空则沿用原值或环境变量）" />
          <input v-model="modelForm.envKeyName" placeholder="环境变量名（如 DEEPSEEK_API_KEY）" />
          <input
            v-model.number="modelForm.temperature"
            type="number"
            step="0.1"
            min="0"
            max="2"
            placeholder="Temperature"
          />
        </div>
        <div class="ai-ops">
          <button type="submit" class="portal-primary">保存模型配置</button>
          <button v-if="editingModel" type="button" class="portal-secondary" @click="editingModel = null">
            取消编辑
          </button>
        </div>
      </form>
    </section>

    <!-- 2. 知识库管理 -->
    <section v-if="activeTab === 'kb'" class="ai-sec">
      <div class="ai-card" style="margin-bottom: 14px">
        <div class="ai-card-head">
          <h3>文档上传即解析入库 & 命中测试</h3>
          <label class="portal-primary sm ai-upload-btn">
            <Upload :size="14" /> 上传文档 (.md/.txt/.docx/.pdf)
            <input type="file" accept=".md,.txt,.docx,.pdf,.csv" hidden @change="handleUploadFile" />
          </label>
        </div>
        <div class="ai-search-row">
          <input
            v-model="searchQuery"
            placeholder="输入问题测试知识库召回（下线文档后可立即验证抽验 #3）…"
            @keyup.enter="runKbSearch"
          />
          <button type="button" class="portal-primary" @click="runKbSearch"><Search :size="14" /> 命中测试</button>
        </div>
        <ul v-if="searchHits.length" class="ai-hits">
          <li v-for="(h, i) in searchHits" :key="i">
            <strong>《{{ h.documentTitle }}》· {{ h.sectionTitle }}</strong>
            <span class="ai-pill ok">相关度 {{ (h.score * 100).toFixed(1) }}%</span>
            <p>{{ h.snippet }}</p>
          </li>
        </ul>
      </div>

      <div class="ai-table-wrap">
        <table class="ai-table">
          <thead>
            <tr>
              <th>文档标题</th>
              <th>文件名 / 类型</th>
              <th>切片数</th>
              <th>检索状态（支持现场抽验启停）</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="doc in documents" :key="doc.id">
              <td>
                <strong>{{ doc.title }}</strong>
              </td>
              <td>
                <code>{{ doc.fileName }}</code> · {{ doc.sourceType }}
              </td>
              <td>{{ doc.segmentCount }} 段</td>
              <td>
                <span class="ai-pill" :class="doc.enabled ? 'ok' : 'off'">{{ doc.enabled ? '已启用' : '已下线' }}</span>
              </td>
              <td class="ai-ops">
                <button type="button" class="portal-secondary sm" @click="handleToggleDoc(doc)">
                  {{ doc.enabled ? '临时下线' : '重新启用' }}
                </button>
                <button type="button" class="portal-secondary sm" @click="handleDeleteDoc(doc)">删除</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <form class="ai-card ai-form" style="margin-top: 14px" @submit.prevent="submitNewDoc">
        <h3>快速录入 Markdown 知识文档</h3>
        <input v-model="newDoc.title" required placeholder="文档标题" />
        <textarea
          v-model="newDoc.content"
          required
          rows="4"
          placeholder="粘贴 Markdown 正文，提交后自动分段并参与检索…"
        />
        <button type="submit" class="portal-primary"><Plus :size="14" /> 录入并分段</button>
      </form>
    </section>

    <!-- 3. 技能 SOP 管理 -->
    <section v-if="activeTab === 'skills'" class="ai-sec">
      <div class="ai-grid">
        <article v-for="s in skills" :key="s.id" class="ai-card">
          <div class="ai-card-head">
            <div>
              <code>{{ s.skillName }}</code>
              <h3>{{ s.displayTitle }}</h3>
            </div>
            <span class="ai-pill ok">{{ s.source === 'FILE' ? 'skills/ 目录' : '管理台' }}</span>
          </div>
          <p class="ai-sub">触发条件：{{ s.description }}</p>
          <pre class="ai-skill-preview">{{ s.content.slice(0, 260) }}{{ s.content.length > 260 ? '…' : '' }}</pre>
          <button type="button" class="portal-secondary sm" @click="startEditSkill(s)">查看 / 编辑 SOP</button>
        </article>
      </div>

      <form class="ai-card ai-form" style="margin-top: 14px" @submit.prevent="saveSkill">
        <h3>{{ editingSkill ? '编辑技能 SOP' : '新建业务技能' }}</h3>
        <div class="ai-form-grid">
          <input
            v-model="skillForm.skillName"
            :disabled="Boolean(editingSkill)"
            required
            placeholder="技能标识（英文连字符）"
          />
          <input v-model="skillForm.displayTitle" required placeholder="技能名称" />
        </div>
        <input v-model="skillForm.description" required placeholder="触发描述（决定大模型何时调用 activate_skill）" />
        <textarea
          v-model="skillForm.content"
          required
          rows="6"
          placeholder="SOP 正文：适用条件、步骤、输出格式、禁止事项…"
        />
        <div class="ai-ops">
          <button type="submit" class="portal-primary">保存技能</button>
          <button v-if="editingSkill" type="button" class="portal-secondary" @click="editingSkill = null">取消</button>
        </div>
      </form>
    </section>

    <!-- 4. 调用监控看板 -->
    <section v-if="activeTab === 'monitor' && monitor" class="ai-sec">
      <div class="ai-kpi-grid">
        <div class="ai-kpi">
          <span>智能体总调用</span><strong>{{ monitor.totalCalls }}</strong>
        </div>
        <div class="ai-kpi">
          <span>成功率</span><strong>{{ monitor.successRate }}%</strong>
        </div>
        <div class="ai-kpi">
          <span>平均耗时</span><strong>{{ monitor.avgLatencyMs }} ms</strong>
        </div>
        <div class="ai-kpi">
          <span>Token 消耗 (入/出)</span
          ><strong>{{ monitor.totalPromptTokens }} / {{ monitor.totalCompletionTokens }}</strong>
        </div>
        <div class="ai-kpi">
          <span>工具/技能调用次数</span><strong>{{ monitor.totalToolInvocations }}</strong>
        </div>
        <div class="ai-kpi">
          <span>知识库召回次数</span><strong>{{ monitor.totalKbInvocations }}</strong>
        </div>
      </div>

      <div class="ai-table-wrap" style="margin-top: 14px">
        <table class="ai-table">
          <thead>
            <tr>
              <th>时间</th>
              <th>工具 / 技能名</th>
              <th>操作人</th>
              <th>耗时</th>
              <th>结果摘要</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="t in monitor.recentTools" :key="t.id">
              <td>{{ new Date(t.createdAt).toLocaleString('zh-CN') }}</td>
              <td>
                <code>{{ t.toolName }}</code>
              </td>
              <td>{{ t.operatorName }}</td>
              <td>{{ t.durationMs }}ms</td>
              <td class="ai-sub">{{ t.resultSummary }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  </PortalShell>
</template>

<style scoped>
.ai-tabs {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}
.ai-tabs button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 9px 14px;
  border-radius: 10px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
  color: inherit;
  cursor: pointer;
}
.ai-tabs button.active {
  background: var(--accent, #2563eb);
  color: #fff;
  border-color: var(--accent, #2563eb);
}
.ai-banner {
  padding: 12px 14px;
  border-radius: 10px;
  background: color-mix(in srgb, var(--accent, #2563eb) 8%, var(--surface, #fff));
  border: 1px solid color-mix(in srgb, var(--accent, #2563eb) 25%, var(--border, #e2e8f0));
  margin-bottom: 14px;
  font-size: 0.88rem;
}
.ai-test-box {
  padding: 10px 14px;
  border-radius: 10px;
  margin-bottom: 14px;
  font-size: 0.88rem;
  border: 1px solid var(--border, #cbd5e1);
}
.ai-test-box.ok {
  background: #dcfce7;
  color: #166534;
}
.ai-test-box.fail {
  background: #fee2e2;
  color: #991b1b;
}
.ai-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 14px;
}
.ai-card {
  padding: 16px;
  border-radius: 14px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
}
.ai-card-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 10px;
}
.ai-card-head h3 {
  margin: 2px 0 4px;
  font-size: 1rem;
}
.ai-sub {
  font-size: 0.84rem;
  color: var(--muted, #64748b);
  margin: 4px 0;
}
.ai-pill {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 0.74rem;
  font-weight: 600;
}
.ai-pill.ok {
  background: #dcfce7;
  color: #166534;
}
.ai-pill.off {
  background: #fee2e2;
  color: #991b1b;
}
.ai-ops {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}
.sm {
  padding: 5px 10px;
  font-size: 0.82rem;
}
.ai-form {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.ai-form-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 10px;
}
.ai-form input,
.ai-form select,
.ai-form textarea,
.ai-search-row input {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--border, #cbd5e1);
  background: var(--surface-alt, #f8fafc);
  color: inherit;
  font: inherit;
  font-size: 0.88rem;
}
.ai-search-row {
  display: flex;
  gap: 10px;
  margin-top: 10px;
}
.ai-search-row input {
  flex: 1;
}
.ai-upload-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
}
.ai-hits {
  margin: 12px 0 0;
  padding-left: 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  font-size: 0.86rem;
}
.ai-hits p {
  margin: 4px 0 0;
  color: var(--muted, #475569);
}
.ai-table-wrap {
  overflow-x: auto;
  border-radius: 12px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
}
.ai-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.86rem;
}
.ai-table th,
.ai-table td {
  text-align: left;
  padding: 10px 12px;
  border-bottom: 1px solid var(--border, #e2e8f0);
}
.ai-skill-preview {
  padding: 10px;
  border-radius: 8px;
  background: var(--surface-alt, #f8fafc);
  white-space: pre-wrap;
  font-size: 0.8rem;
  max-height: 150px;
  overflow: auto;
}
.ai-kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 12px;
}
.ai-kpi {
  padding: 16px;
  border-radius: 12px;
  border: 1px solid var(--border, #e2e8f0);
  background: var(--surface, #fff);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.ai-kpi span {
  font-size: 0.82rem;
  color: var(--muted, #64748b);
}
.ai-kpi strong {
  font-size: 1.4rem;
}
</style>
