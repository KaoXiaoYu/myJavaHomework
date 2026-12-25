<template>
  <div class="app-container ol-ai-platform">
    <!-- 账号 / 权限校验 -->
    <div v-if="accountLoading" class="ol-platform-state">
      <el-skeleton :rows="6" animated />
    </div>
    <el-result v-else-if="accountError" icon="error" title="无法访问 AI 平台" :sub-title="accountError">
      <template #extra>
        <el-button type="primary" icon="Refresh" @click="init">重试</el-button>
      </template>
    </el-result>
    <el-result
      v-else-if="denied"
      icon="warning"
      title="无权访问 AI 平台"
      sub-title="AI 平台仅对拥有 AI_MANAGE 权限的管理员开放；当前账号无权访问或后端校验未通过（403）。"
    >
      <template #extra>
        <el-button icon="Back" @click="goBack">返回上一页</el-button>
        <el-button type="primary" icon="Refresh" @click="init">重新检查权限</el-button>
      </template>
    </el-result>

    <template v-else>
      <div class="ol-platform-head">
        <div class="ol-platform-head-main">
          <div class="ol-platform-heading">
            <h2>AI 平台管理</h2>
            <el-tag size="small" effect="plain" type="danger" round>管理员</el-tag>
          </div>
          <p>管理大模型配置、知识库文档、技能 SOP 与调用监控。所有变更即时生效；API Key 仅写入后端，界面不回显明文。</p>
        </div>
        <div class="ol-platform-head-actions">
          <el-button icon="Refresh" :loading="activeLoading || loading" @click="refreshActive">刷新当前页签</el-button>
        </div>
      </div>

      <el-alert v-if="loadErrors.length" class="ol-load-alert" type="error" :closable="false" show-icon title="部分数据加载失败">
        <template #default>
          <div class="ol-load-error-body">
            <span v-for="e in loadErrors" :key="e" class="ol-load-error-item">{{ e }}</span>
            <el-button link type="primary" icon="Refresh" @click="loadAll">全部重试</el-button>
          </div>
        </template>
      </el-alert>

      <el-tabs v-model="activeTab" class="ol-platform-tabs">
        <!-- ==================== 模型配置 ==================== -->
        <el-tab-pane name="models">
          <template #label>
            <span class="ol-tab-label"><el-icon><Cpu /></el-icon>模型配置</span>
          </template>

          <div class="ol-pane">
            <div class="ol-pane-toolbar">
              <div class="ol-pane-info">
                <div class="ol-pane-title">大模型配置</div>
                <div class="ol-pane-desc">
                  支持 DeepSeek、通义千问与 OpenAI 兼容接口，分「对话 LLM」与「向量 Embedding」两类。API Key 可在此录入（仅保存到后端），也可留空由环境变量提供。
                </div>
              </div>
              <div class="ol-pane-actions">
                <el-button type="primary" icon="Plus" @click="openCreateModel">新增模型配置</el-button>
              </div>
            </div>

            <el-alert
              v-if="testResult"
              class="ol-test-result"
              :type="testResult.ok ? 'success' : 'error'"
              show-icon
              :title="testAlertTitle"
              :description="testResult.message"
              @close="testResult = null"
            />

            <el-alert
              v-if="modelError"
              class="ol-section-alert"
              type="error"
              :closable="false"
              show-icon
              :title="'模型配置加载失败：' + modelError"
            >
              <template #default>
                <el-button link type="primary" icon="Refresh" @click="loadModels">重试</el-button>
              </template>
            </el-alert>

            <el-table
              v-loading="modelLoading"
              :data="models"
              border
              stripe
              row-key="id"
              class="ol-table"
              empty-text="暂无模型配置，点击右上角「新增模型配置」创建"
            >
              <el-table-column label="配置名称" min-width="190">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <span class="ol-cell-title">{{ row.name }}</span>
                    <el-tag v-if="row.isDefault" size="small" type="success" effect="light">默认</el-tag>
                  </div>
                  <div class="ol-cell-sub ol-mono">{{ row.id }}</div>
                </template>
              </el-table-column>

              <el-table-column label="供应商 / 类型" min-width="150">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <el-tag size="small" effect="plain" type="primary">
                      {{ row.providerLabel || labelOf(MODEL_PROVIDERS, row.provider, row.provider) }}
                    </el-tag>
                  </div>
                  <div class="ol-cell-sub">{{ row.modelTypeLabel || labelOf(MODEL_TYPES, row.modelType, row.modelType) }}</div>
                </template>
              </el-table-column>

              <el-table-column label="模型 / 接口地址" min-width="240">
                <template #default="{ row }">
                  <div class="ol-cell-title ol-mono">{{ row.modelName }}</div>
                  <el-tooltip :content="row.baseUrl" placement="top" :show-after="300">
                    <div class="ol-cell-sub ol-ellipsis">{{ row.baseUrl }}</div>
                  </el-tooltip>
                </template>
              </el-table-column>

              <el-table-column label="API Key" min-width="160">
                <template #default="{ row }">
                  <el-tag v-if="row.apiKeyConfigured" size="small" type="success" effect="light">已配置</el-tag>
                  <el-tag v-else size="small" type="warning" effect="light">未配置</el-tag>
                  <div class="ol-cell-sub">{{ row.apiKeyConfigured ? row.maskedApiKey || '******' : row.envKeyName ? '使用环境变量' : '未设置' }}</div>
                  <div v-if="row.envKeyName" class="ol-cell-sub ol-mono">env: {{ row.envKeyName }}</div>
                </template>
              </el-table-column>

              <el-table-column label="参数" min-width="130">
                <template #default="{ row }">
                  <div class="ol-cell-sub">温度：{{ row.temperature ?? '—' }}</div>
                  <div class="ol-cell-sub">最大 Token：{{ row.maxTokens ?? '—' }}</div>
                </template>
              </el-table-column>

              <el-table-column label="状态" width="90" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.enabled ? 'success' : 'info'" effect="light">
                    {{ row.enabled ? '已启用' : '已停用' }}
                  </el-tag>
                </template>
              </el-table-column>

              <el-table-column label="更新时间" width="150">
                <template #default="{ row }">
                  <span class="ol-time">{{ formatDateTime(row.updatedAt) }}</span>
                </template>
              </el-table-column>

              <el-table-column label="操作" width="255" fixed="right">
                <template #default="{ row }">
                  <div class="ol-row-actions">
                    <el-button link type="primary" icon="Edit" @click="openEditModel(row)">编辑</el-button>
                    <el-button
                      link
                      type="primary"
                      icon="Star"
                      :disabled="row.isDefault"
                      :loading="defaultingId === row.id"
                      @click="handleSetDefault(row)"
                    >
                      {{ row.isDefault ? '已默认' : '设默认' }}
                    </el-button>
                    <el-button
                      link
                      type="warning"
                      icon="Connection"
                      :loading="testingId === row.id"
                      :disabled="testingId !== null && testingId !== row.id"
                      @click="handleTestModel(row)"
                    >
                      {{ testingId === row.id ? '测试中…' : '测试连接' }}
                    </el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>

        <!-- ==================== 知识库 ==================== -->
        <el-tab-pane name="kb">
          <template #label>
            <span class="ol-tab-label"><el-icon><Collection /></el-icon>知识库</span>
          </template>

          <div class="ol-pane">
            <div class="ol-pane-toolbar">
              <div class="ol-pane-info">
                <div class="ol-pane-title">知识库与文档</div>
                <div class="ol-pane-desc">
                  上传 Markdown / TXT / CSV / JSON / DOCX / PDF 文档后会自动清洗、分段并向量化入库；下线文档后立即退出检索（原分段保留，重新上线即可恢复）。
                </div>
              </div>
              <div class="ol-pane-actions">
                <el-button icon="Search" :disabled="!kbs.length && !kbLoading" @click="openSearch">命中测试</el-button>
                <el-button type="primary" icon="Plus" @click="openCreateKb">新建知识库</el-button>
              </div>
            </div>

            <el-alert
              v-if="kbError"
              class="ol-section-alert"
              type="error"
              :closable="false"
              show-icon
              :title="'知识库加载失败：' + kbError"
            >
              <template #default>
                <el-button link type="primary" icon="Refresh" @click="loadKbs()">重试</el-button>
              </template>
            </el-alert>

            <div class="ol-kb-layout">
              <!-- 左侧：知识库列表 -->
              <aside class="ol-kb-side">
                <div class="ol-kb-side-head">
                  <span>知识库列表</span>
                  <span class="ol-kb-count">{{ kbs.length }} 个</span>
                </div>
                <div v-if="kbLoading && !kbs.length" class="ol-kb-side-loading">
                  <el-skeleton :rows="4" animated />
                </div>
                <el-empty v-else-if="!kbs.length" description="暂无知识库" :image-size="70">
                  <el-button type="primary" size="small" icon="Plus" @click="openCreateKb">创建知识库</el-button>
                </el-empty>
                <div v-else class="ol-kb-list">
                  <button
                    v-for="kb in kbs"
                    :key="kb.id"
                    type="button"
                    class="ol-kb-item"
                    :class="{ 'is-active': String(kb.id) === String(selectedKbId) }"
                    @click="selectKb(kb)"
                  >
                    <div class="ol-kb-item-top">
                      <span class="ol-kb-name" :title="kb.name">{{ kb.name }}</span>
                      <el-icon v-if="String(kb.id) === String(selectedKbId)" class="ol-kb-check"><CircleCheckFilled /></el-icon>
                    </div>
                    <p class="ol-kb-desc">{{ kb.description || '暂无描述' }}</p>
                    <div class="ol-kb-stats">
                      <span><el-icon><Document /></el-icon>{{ kb.enabledDocumentCount ?? 0 }} / {{ kb.documentCount ?? 0 }} 文档</span>
                      <span><el-icon><Files /></el-icon>{{ kb.segmentCount ?? 0 }} 分段</span>
                      <span>块 {{ kb.chunkSize ?? '—' }} / 叠 {{ kb.chunkOverlap ?? '—' }}</span>
                    </div>
                    <div class="ol-kb-updated">更新于 {{ formatDateTime(kb.updatedAt) }}</div>
                  </button>
                </div>
              </aside>

              <!-- 右侧：文档列表 -->
              <section class="ol-kb-main">
                <template v-if="selectedKb">
                  <div class="ol-kb-main-head">
                    <div class="ol-kb-main-title-wrap">
                      <div class="ol-kb-main-title">{{ selectedKb.name }}</div>
                      <div class="ol-kb-main-desc">{{ selectedKb.description || '暂无描述' }}</div>
                    </div>
                    <div class="ol-kb-main-actions">
                      <input
                        ref="fileInputRef"
                        type="file"
                        class="ol-hidden-file"
                        accept=".md,.markdown,.txt,.csv,.json,.docx,.pdf"
                        @change="handleFileChange"
                      />
                      <el-button
                        type="primary"
                        icon="Upload"
                        :loading="uploading"
                        :disabled="uploading || mdSaving"
                        @click="triggerUpload"
                      >
                        {{ uploading ? '上传解析中…' : '上传文档' }}
                      </el-button>
                      <el-button icon="EditPen" :disabled="uploading" @click="openAddMarkdown">录入 Markdown</el-button>
                      <el-button icon="Refresh" :loading="docsLoading" title="刷新文档" @click="loadDocuments(selectedKbId)" />
                    </div>
                  </div>

                  <div class="ol-kb-hint">
                    <el-icon><InfoFilled /></el-icon>
                    <span>支持 .md / .markdown / .txt / .csv / .json / .docx / .pdf（单文件 ≤ 10MB）；扫描版 PDF 建议先转 Markdown 再上传。上传后自动分段并向量化，耗时取决于文档长度。</span>
                  </div>

                  <el-alert
                    v-if="docsError"
                    class="ol-section-alert"
                    type="error"
                    :closable="false"
                    show-icon
                    :title="'文档列表加载失败：' + docsError"
                  >
                    <template #default>
                      <el-button link type="primary" icon="Refresh" @click="loadDocuments(selectedKbId)">重试</el-button>
                    </template>
                  </el-alert>

                  <el-table
                    v-loading="docsLoading"
                    :data="documents"
                    border
                    stripe
                    row-key="id"
                    class="ol-table"
                    empty-text="该知识库暂无文档，点击右上角「上传文档」或「录入 Markdown」添加"
                  >
                    <el-table-column label="文档标题" min-width="230">
                      <template #default="{ row }">
                        <div class="ol-cell-main">
                          <el-icon class="ol-doc-icon"><Document /></el-icon>
                          <span class="ol-cell-title">{{ row.title }}</span>
                        </div>
                        <div class="ol-cell-sub ol-mono">{{ row.fileName || row.id }}</div>
                      </template>
                    </el-table-column>
                    <el-table-column label="来源" width="100" align="center">
                      <template #default="{ row }">
                        <el-tag size="small" effect="plain" type="info">{{ sourceTypeLabel(row.sourceType) }}</el-tag>
                      </template>
                    </el-table-column>
                    <el-table-column label="分段数" width="90" align="center">
                      <template #default="{ row }">{{ row.segmentCount ?? 0 }}</template>
                    </el-table-column>
                    <el-table-column label="状态" width="100" align="center">
                      <template #default="{ row }">
                        <el-tag size="small" :type="row.enabled ? 'success' : 'info'" effect="light">
                          {{ row.enabled ? '已上线' : '已下线' }}
                        </el-tag>
                      </template>
                    </el-table-column>
                    <el-table-column label="更新时间" width="150">
                      <template #default="{ row }">
                        <span class="ol-time">{{ formatDateTime(row.updatedAt || row.createdAt) }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="操作" width="235" fixed="right">
                      <template #default="{ row }">
                        <div class="ol-row-actions">
                          <el-button link type="primary" icon="View" @click="openSegments(row)">分段</el-button>
                          <el-button
                            link
                            :type="row.enabled ? 'warning' : 'success'"
                            :icon="row.enabled ? 'Bottom' : 'Top'"
                            :loading="docTogglingId === row.id"
                            @click="handleToggleDoc(row)"
                          >
                            {{ row.enabled ? '下线' : '上线' }}
                          </el-button>
                          <el-button
                            link
                            type="danger"
                            icon="Delete"
                            :loading="docDeletingId === row.id"
                            @click="handleDeleteDoc(row)"
                          >
                            删除
                          </el-button>
                        </div>
                      </template>
                    </el-table-column>
                  </el-table>
                </template>
                <div v-else class="ol-kb-empty-main">
                  <el-empty
                    :description="kbLoading ? '正在加载知识库…' : '请选择左侧知识库，或先创建一个知识库'"
                    :image-size="100"
                  />
                </div>
              </section>
            </div>
          </div>
        </el-tab-pane>

        <!-- ==================== 技能 SOP ==================== -->
        <el-tab-pane name="skills">
          <template #label>
            <span class="ol-tab-label"><el-icon><Reading /></el-icon>技能 SOP</span>
          </template>

          <div class="ol-pane">
            <div class="ol-pane-toolbar">
              <div class="ol-pane-info">
                <div class="ol-pane-title">技能 SOP</div>
                <div class="ol-pane-desc">
                  技能是模型可按需加载的业务标准作业程序（SOP）。启用后，当用户问题匹配触发描述时，模型会先调用 activate_skill 加载正文并按其步骤执行；停用后不再提供给模型。
                </div>
              </div>
              <div class="ol-pane-actions">
                <el-button type="primary" icon="Plus" @click="openCreateSkill">新增技能</el-button>
              </div>
            </div>

            <el-alert
              v-if="skillError"
              class="ol-section-alert"
              type="error"
              :closable="false"
              show-icon
              :title="'技能列表加载失败：' + skillError"
            >
              <template #default>
                <el-button link type="primary" icon="Refresh" @click="loadSkills">重试</el-button>
              </template>
            </el-alert>

            <el-table
              v-loading="skillLoading"
              :data="skills"
              border
              stripe
              row-key="id"
              class="ol-table"
              empty-text="暂无技能 SOP，点击右上角「新增技能」创建"
            >
              <el-table-column label="技能" min-width="230">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <span class="ol-cell-title">{{ row.displayTitle }}</span>
                  </div>
                  <div class="ol-cell-sub"><code class="ol-code">{{ row.skillName }}</code></div>
                </template>
              </el-table-column>
              <el-table-column label="触发描述" min-width="300" show-overflow-tooltip>
                <template #default="{ row }">
                  <span class="ol-desc-text">{{ row.description }}</span>
                </template>
              </el-table-column>
              <el-table-column label="来源" width="100" align="center">
                <template #default="{ row }">
                  <el-tag size="small" effect="plain" :type="row.source === 'FILE' ? 'info' : 'primary'">
                    {{ labelOf(SKILL_SOURCES, row.source, row.source || '—') }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="90" align="center">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.enabled ? 'success' : 'info'" effect="light">
                    {{ row.enabled ? '已启用' : '已停用' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="更新时间" width="150">
                <template #default="{ row }">
                  <span class="ol-time">{{ formatDateTime(row.updatedAt) }}</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="160" fixed="right">
                <template #default="{ row }">
                  <div class="ol-row-actions">
                    <el-button link type="primary" icon="Edit" @click="openEditSkill(row)">编辑</el-button>
                    <el-button link type="danger" icon="Delete" @click="handleDeleteSkill(row)">删除</el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>
          </div>
        </el-tab-pane>

        <!-- ==================== 监控概览 ==================== -->
        <el-tab-pane name="monitor">
          <template #label>
            <span class="ol-tab-label"><el-icon><DataAnalysis /></el-icon>监控概览</span>
          </template>

          <div class="ol-pane">
            <div class="ol-pane-toolbar">
              <div class="ol-pane-info">
                <div class="ol-pane-title">调用监控概览</div>
                <div class="ol-pane-desc">
                  统计口径与后端监控接口一致：对话指标基于最近 100 条助手回复；工具调用与知识库命中为全量累计，并展示最近 100 条明细。
                </div>
              </div>
              <div class="ol-pane-actions">
                <el-button icon="Refresh" :loading="monitorLoading" @click="loadMonitor">刷新监控</el-button>
              </div>
            </div>

            <el-alert
              v-if="monitorError"
              class="ol-section-alert"
              type="error"
              :closable="false"
              show-icon
              :title="'监控数据加载失败：' + monitorError"
            >
              <template #default>
                <el-button link type="primary" icon="Refresh" @click="loadMonitor">重试</el-button>
              </template>
            </el-alert>

            <div v-if="monitorLoading && !monitor" class="ol-monitor-skeleton">
              <el-skeleton :rows="6" animated />
            </div>
            <template v-else>
              <div class="ol-stat-grid">
                <div class="ol-stat-card tone-primary">
                  <div class="ol-stat-icon"><el-icon :size="22"><DataLine /></el-icon></div>
                  <div class="ol-stat-content">
                    <div class="ol-stat-label">总调用（最近 100 条助手回复）</div>
                    <div class="ol-stat-value">{{ formatNumber(monitorStats.totalCalls) }}</div>
                    <div class="ol-stat-sub">成功 {{ formatNumber(monitorStats.successCalls) }} · 失败 {{ formatNumber(monitorStats.failedCalls) }}</div>
                  </div>
                </div>
                <div class="ol-stat-card tone-success">
                  <div class="ol-stat-icon"><el-icon :size="22"><CircleCheck /></el-icon></div>
                  <div class="ol-stat-content">
                    <div class="ol-stat-label">成功率</div>
                    <div class="ol-stat-value">
                      {{ monitorStats.successRate.toFixed(1) }}<span class="ol-stat-unit">%</span>
                    </div>
                    <div class="ol-stat-progress">
                      <div class="ol-stat-progress-bar" :style="{ width: Math.max(0, Math.min(100, monitorStats.successRate)) + '%' }" />
                    </div>
                    <div class="ol-stat-sub">成功 {{ monitorStats.successCalls }} / 总计 {{ monitorStats.totalCalls }}</div>
                  </div>
                </div>
                <div class="ol-stat-card tone-warning">
                  <div class="ol-stat-icon"><el-icon :size="22"><Timer /></el-icon></div>
                  <div class="ol-stat-content">
                    <div class="ol-stat-label">平均延迟</div>
                    <div class="ol-stat-value">{{ formatLatency(monitorStats.avgLatencyMs) }}</div>
                    <div class="ol-stat-sub">从请求到回复完成（含工具调用）</div>
                  </div>
                </div>
                <div class="ol-stat-card tone-info">
                  <div class="ol-stat-icon"><el-icon :size="22"><Coin /></el-icon></div>
                  <div class="ol-stat-content">
                    <div class="ol-stat-label">Token 总消耗</div>
                    <div class="ol-stat-value">{{ formatTokens(monitorStats.totalPromptTokens + monitorStats.totalCompletionTokens) }}</div>
                    <div class="ol-stat-sub">提示 {{ formatNumber(monitorStats.totalPromptTokens) }} · 补全 {{ formatNumber(monitorStats.totalCompletionTokens) }}</div>
                  </div>
                </div>
              </div>

              <div class="ol-sub-stat-row">
                <div class="ol-sub-stat">
                  <span class="ol-sub-stat-label">工具调用总次数</span>
                  <span class="ol-sub-stat-value">{{ formatNumber(monitorStats.totalToolInvocations) }}</span>
                </div>
                <div class="ol-sub-stat">
                  <span class="ol-sub-stat-label">知识库命中总次数</span>
                  <span class="ol-sub-stat-value">{{ formatNumber(monitorStats.totalKbInvocations) }}</span>
                </div>
                <div class="ol-sub-stat">
                  <span class="ol-sub-stat-label">总提示 Token</span>
                  <span class="ol-sub-stat-value">{{ formatNumber(monitorStats.totalPromptTokens) }}</span>
                </div>
                <div class="ol-sub-stat">
                  <span class="ol-sub-stat-label">总补全 Token</span>
                  <span class="ol-sub-stat-value">{{ formatNumber(monitorStats.totalCompletionTokens) }}</span>
                </div>
              </div>

              <div class="ol-monitor-table-card">
                <div class="ol-monitor-table-head">
                  <span class="ol-pane-title">最近工具调用</span>
                  <el-tag size="small" effect="plain" type="info">最近 100 条</el-tag>
                </div>
                <el-table :data="monitor?.recentTools || []" border stripe row-key="id" empty-text="暂无工具调用记录" class="ol-table">
                  <el-table-column label="时间" width="150">
                    <template #default="{ row }"><span class="ol-time">{{ formatDateTime(row.createdAt) }}</span></template>
                  </el-table-column>
                  <el-table-column label="工具" min-width="180">
                    <template #default="{ row }">
                      <div class="ol-cell-title">{{ toolLabel(row.toolName) }}</div>
                      <div class="ol-cell-sub ol-mono">{{ row.toolName }}</div>
                    </template>
                  </el-table-column>
                  <el-table-column label="关键参数" min-width="210">
                    <template #default="{ row }">
                      <code class="ol-arg-code" :title="row.argumentsJson">{{ compactJson(row.argumentsJson) }}</code>
                    </template>
                  </el-table-column>
                  <el-table-column label="结果摘要" min-width="240" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.resultSummary || '—' }}</template>
                  </el-table-column>
                  <el-table-column label="状态" width="80" align="center">
                    <template #default="{ row }">
                      <el-tag size="small" :type="row.success ? 'success' : 'danger'" effect="light">{{ row.success ? '成功' : '失败' }}</el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="耗时" width="90" align="right">
                    <template #default="{ row }">{{ row.durationMs ?? 0 }} ms</template>
                  </el-table-column>
                  <el-table-column label="操作人" width="120" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.operatorName || '—' }}</template>
                  </el-table-column>
                </el-table>
              </div>

              <div class="ol-monitor-table-card">
                <div class="ol-monitor-table-head">
                  <span class="ol-pane-title">最近知识库命中</span>
                  <el-tag size="small" effect="plain" type="info">最近 100 条</el-tag>
                </div>
                <el-table :data="monitor?.recentKbHits || []" border stripe row-key="id" empty-text="暂无知识库命中记录" class="ol-table">
                  <el-table-column label="时间" width="150">
                    <template #default="{ row }"><span class="ol-time">{{ formatDateTime(row.createdAt) }}</span></template>
                  </el-table-column>
                  <el-table-column label="文档" min-width="200">
                    <template #default="{ row }"><span class="ol-cell-title">{{ row.documentTitle || '—' }}</span></template>
                  </el-table-column>
                  <el-table-column label="分段" width="80" align="center">
                    <template #default="{ row }">#{{ row.segmentIndex }}</template>
                  </el-table-column>
                  <el-table-column label="相似度" width="100" align="center">
                    <template #default="{ row }">
                      <el-tag size="small" effect="plain" type="primary">{{ formatScore(row.score) }}</el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="命中片段" min-width="360" show-overflow-tooltip>
                    <template #default="{ row }">{{ row.snippet || '—' }}</template>
                  </el-table-column>
                </el-table>
              </div>
            </template>
          </div>
        </el-tab-pane>
      </el-tabs>

      <!-- ==================== 模型配置弹窗 ==================== -->
      <el-dialog
        v-model="modelDialogVisible"
        :title="modelDialogMode === 'create' ? '新增模型配置' : '编辑模型配置'"
        width="700px"
        append-to-body
        :close-on-click-modal="false"
        class="ol-dialog"
        @closed="onModelDialogClosed"
      >
        <el-form ref="modelFormRef" :model="modelForm" :rules="modelRules" label-width="118px" status-icon>
          <el-form-item v-if="modelDialogMode === 'create'" label="快速预设">
            <div class="ol-preset-row">
              <el-button size="small" @click="applyModelPreset('DEEPSEEK')">填充 DeepSeek 预设</el-button>
              <el-button size="small" @click="applyModelPreset('QWEN')">填充通义千问预设</el-button>
              <span class="ol-preset-tip">仅填充接口地址与模型名，仍按需填写 API Key / 环境变量</span>
            </div>
          </el-form-item>
          <el-form-item label="配置名称" prop="name">
            <el-input v-model="modelForm.name" maxlength="120" show-word-limit placeholder="如：DeepSeek 对话模型" />
          </el-form-item>
          <el-row :gutter="16">
            <el-col :xs="24" :sm="12">
              <el-form-item label="供应商" prop="provider">
                <el-select v-model="modelForm.provider" style="width: 100%">
                  <el-option v-for="p in MODEL_PROVIDERS" :key="p.value" :label="p.label" :value="p.value" />
                </el-select>
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="模型类型" prop="modelType">
                <el-select v-model="modelForm.modelType" style="width: 100%">
                  <el-option v-for="t in MODEL_TYPES" :key="t.value" :label="t.label" :value="t.value" />
                </el-select>
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="接口地址" prop="baseUrl">
            <el-input v-model="modelForm.baseUrl" placeholder="https://api.deepseek.com/v1" />
          </el-form-item>
          <el-form-item label="模型名称" prop="modelName">
            <el-input v-model="modelForm.modelName" placeholder="如 deepseek-chat / qwen-plus / text-embedding-v3" />
          </el-form-item>
          <el-form-item label="API Key" prop="apiKey">
            <el-input
              v-model="modelForm.apiKey"
              type="password"
              show-password
              autocomplete="new-password"
              :disabled="clearApiKey"
              :placeholder="modelApiKeyPlaceholder"
              maxlength="300"
            />
            <div class="ol-form-tip">{{ modelApiKeyTip }}</div>
            <el-checkbox
              v-if="modelDialogMode === 'edit' && editingModelKeyConfigured"
              v-model="clearApiKey"
              class="ol-clear-key"
            >
              清空已保存的 API Key（改用环境变量）
            </el-checkbox>
          </el-form-item>
          <el-form-item label="环境变量名" prop="envKeyName">
            <el-input v-model="modelForm.envKeyName" placeholder="如 DEEPSEEK_API_KEY（API Key 留空时由后端读取）" maxlength="80" />
          </el-form-item>
          <el-row :gutter="16">
            <el-col :xs="24" :sm="12">
              <el-form-item label="温度" prop="temperature">
                <el-input-number v-model="modelForm.temperature" :min="0" :max="2" :step="0.1" :precision="2" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="最大 Token" prop="maxTokens">
                <el-input-number v-model="modelForm.maxTokens" :min="256" :max="131072" :step="256" style="width: 100%" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-form-item label="启用状态" prop="enabled">
            <div class="ol-switch-row">
              <el-switch v-model="modelForm.enabled" active-text="启用" inactive-text="停用" />
              <span class="ol-form-inline-tip">停用后不会出现在助手模型列表，也不能被选为默认模型</span>
            </div>
          </el-form-item>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="安全说明"
            description="API Key 仅提交给后端保存，界面不会回显明文；「测试连接」使用后端已保存的 Key 或环境变量，不会在浏览器端直连模型。"
            class="ol-dialog-alert"
          />
        </el-form>
        <template #footer>
          <el-button @click="modelDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="modelSaving" @click="submitModel">
            {{ modelDialogMode === 'create' ? '创建模型' : '保存修改' }}
          </el-button>
        </template>
      </el-dialog>

      <!-- ==================== 新建知识库弹窗 ==================== -->
      <el-dialog v-model="kbDialogVisible" title="新建知识库" width="560px" append-to-body :close-on-click-modal="false" @closed="onKbDialogClosed">
        <el-form ref="kbFormRef" :model="kbForm" :rules="kbRules" label-width="108px" status-icon>
          <el-form-item label="知识库名称" prop="name">
            <el-input v-model="kbForm.name" maxlength="140" show-word-limit placeholder="如：设备手册知识库" />
          </el-form-item>
          <el-form-item label="描述" prop="description">
            <el-input v-model="kbForm.description" type="textarea" :rows="3" maxlength="500" show-word-limit placeholder="说明该知识库收录的内容范围，便于管理员识别" />
          </el-form-item>
          <el-row :gutter="16">
            <el-col :xs="24" :sm="12">
              <el-form-item label="分段长度" prop="chunkSize">
                <el-input-number v-model="kbForm.chunkSize" :min="100" :max="2000" :step="50" style="width: 100%" @change="revalidateChunkOverlap" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="12">
              <el-form-item label="分段重叠" prop="chunkOverlap">
                <el-input-number v-model="kbForm.chunkOverlap" :min="0" :max="400" :step="10" style="width: 100%" />
              </el-form-item>
            </el-col>
          </el-row>
          <el-alert type="info" :closable="false" show-icon title="分段参数在创建后固定，用于该知识库后续所有文档；建议分段长度 500、重叠 80，重叠必须小于分段长度。" />
        </el-form>
        <template #footer>
          <el-button @click="kbDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="kbSaving" @click="submitKb">创建知识库</el-button>
        </template>
      </el-dialog>

      <!-- ==================== 录入 Markdown 弹窗 ==================== -->
      <el-dialog v-model="mdDialogVisible" title="录入 Markdown 文档" width="720px" append-to-body :close-on-click-modal="false" @closed="onMdDialogClosed">
        <el-form ref="mdFormRef" :model="mdForm" :rules="mdRules" label-width="90px" status-icon>
          <el-form-item label="文档标题" prop="title">
            <el-input v-model="mdForm.title" maxlength="200" show-word-limit placeholder="如：无人机电池使用与保养规范" />
          </el-form-item>
          <el-form-item label="正文" prop="content">
            <el-input
              v-model="mdForm.content"
              type="textarea"
              :rows="14"
              resize="vertical"
              placeholder="粘贴 Markdown 正文；建议使用二级/三级标题组织章节，便于按章节保留分段标题"
            />
            <div class="ol-form-tip">提交后后端会按知识库分段配置自动切分并向量化，长文档可能需要数秒，请耐心等待。</div>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="mdDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="mdSaving" @click="submitMarkdown">保存并入库</el-button>
        </template>
      </el-dialog>

      <!-- ==================== 文档分段弹窗 ==================== -->
      <el-dialog v-model="segmentsDialogVisible" :title="'文档分段 · ' + (segmentsDoc?.title || '')" width="780px" append-to-body>
        <div class="ol-segments-body">
          <el-alert
            v-if="segmentsDoc"
            class="ol-segments-summary"
            type="info"
            :closable="false"
            show-icon
            :title="`${segmentsDoc.title} · ${sourceTypeLabel(segmentsDoc.sourceType)} · 共 ${segmentsDoc.segmentCount ?? segments.length} 个分段`"
          />
          <div v-if="segmentsLoading" class="ol-segments-skeleton"><el-skeleton :rows="5" animated /></div>
          <el-alert v-else-if="segmentsError" type="error" :closable="false" show-icon :title="'分段加载失败：' + segmentsError">
            <template #default>
              <el-button link type="primary" icon="Refresh" @click="reloadSegments">重试</el-button>
            </template>
          </el-alert>
          <el-empty v-else-if="!segments.length" description="该文档暂无分段数据" :image-size="80" />
          <div v-else class="ol-segment-list">
            <div v-for="seg in segments" :key="seg.id" class="ol-segment-card">
              <div class="ol-segment-head">
                <span class="ol-segment-no">#{{ seg.segmentIndex }}</span>
                <span v-if="seg.sectionTitle" class="ol-segment-section">{{ seg.sectionTitle }}</span>
                <el-tag v-if="seg.embeddingDim" size="small" effect="plain" type="info">向量 {{ seg.embeddingDim }} 维</el-tag>
              </div>
              <pre class="ol-segment-content">{{ seg.content }}</pre>
            </div>
          </div>
        </div>
        <template #footer>
          <el-button @click="segmentsDialogVisible = false">关闭</el-button>
        </template>
      </el-dialog>

      <!-- ==================== 命中测试弹窗 ==================== -->
      <el-dialog v-model="searchDialogVisible" title="知识库命中测试" width="780px" append-to-body :close-on-click-modal="false">
        <el-alert
          class="ol-search-tip"
          type="info"
          :closable="false"
          show-icon
          title="直接调用向量检索接口测试召回效果，不会调用大模型，也不会写入会话记录。"
        />
        <el-form ref="searchFormRef" :model="searchForm" label-width="92px" @submit.prevent>
          <el-form-item label="检索内容" prop="query">
            <el-input
              v-model="searchForm.query"
              type="textarea"
              :rows="2"
              resize="none"
              maxlength="500"
              placeholder="输入要检索的问题或关键词，例如：无人机电池鼓包怎么处理"
              @keydown.enter.exact.prevent="runSearch"
            />
          </el-form-item>
          <el-row :gutter="16">
            <el-col :xs="24" :sm="10">
              <el-form-item label="检索范围">
                <el-radio-group v-model="searchForm.scope">
                  <el-radio value="current" :disabled="!selectedKbId">当前知识库</el-radio>
                  <el-radio value="all">全部知识库</el-radio>
                </el-radio-group>
              </el-form-item>
            </el-col>
            <el-col :xs="12" :sm="7">
              <el-form-item label="TopK" label-width="60px">
                <el-input-number v-model="searchForm.topK" :min="1" :max="20" :step="1" style="width: 100%" />
              </el-form-item>
            </el-col>
            <el-col :xs="12" :sm="7">
              <el-form-item label="最低分" label-width="70px">
                <el-input-number v-model="searchForm.minScore" :min="0" :max="1" :step="0.01" :precision="2" style="width: 100%" />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>
        <div class="ol-search-actions">
          <span class="ol-search-scope-tip">
            当前范围：{{ searchScopeLabel }}
          </span>
          <el-button type="primary" icon="Search" :loading="searching" @click="runSearch">开始检索</el-button>
        </div>
        <div class="ol-search-results">
          <el-alert v-if="searchError" type="error" :closable="false" show-icon :title="'检索失败：' + searchError" />
          <el-empty
            v-else-if="searchExecuted && !searchHits.length"
            description="未命中任何知识片段。可尝试调低最低相似度、扩大检索范围或换一种表述。"
            :image-size="70"
          />
          <div v-else-if="searchHits.length" class="ol-hit-list">
            <div class="ol-hit-summary">共命中 {{ searchHits.length }} 个片段（按相似度从高到低）</div>
            <div v-for="(hit, hi) in searchHits" :key="hi" class="ol-hit-card">
              <div class="ol-hit-head">
                <span class="ol-hit-rank">{{ hi + 1 }}</span>
                <span class="ol-hit-doc"><el-icon><Document /></el-icon>{{ hit.documentTitle || '知识库文档' }}</span>
                <span v-if="hit.sectionTitle" class="ol-hit-section">{{ hit.sectionTitle }}</span>
                <el-tag size="small" effect="plain" type="primary">相似度 {{ formatScore(hit.score) }}</el-tag>
              </div>
              <p class="ol-hit-snippet">{{ hit.snippet || '' }}</p>
            </div>
          </div>
          <div v-else class="ol-search-placeholder">输入内容并点击「开始检索」查看命中的知识片段。</div>
        </div>
        <template #footer>
          <el-button @click="searchDialogVisible = false">关闭</el-button>
        </template>
      </el-dialog>

      <!-- ==================== 技能弹窗 ==================== -->
      <el-dialog
        v-model="skillDialogVisible"
        :title="skillDialogMode === 'create' ? '新增技能 SOP' : '编辑技能 SOP'"
        width="740px"
        append-to-body
        :close-on-click-modal="false"
        @closed="onSkillDialogClosed"
      >
        <el-form ref="skillFormRef" :model="skillForm" :rules="skillRules" label-width="104px" status-icon>
          <el-row :gutter="16">
            <el-col :xs="24" :sm="10">
              <el-form-item label="技能标识" prop="skillName">
                <el-input v-model="skillForm.skillName" maxlength="100" placeholder="如 equipment_fault_triage" />
              </el-form-item>
            </el-col>
            <el-col :xs="24" :sm="14">
              <el-form-item label="技能名称" prop="displayTitle">
                <el-input v-model="skillForm.displayTitle" maxlength="160" placeholder="如 设备故障初判与报修指引" />
              </el-form-item>
            </el-col>
          </el-row>
          <div class="ol-form-tip ol-skill-name-tip">
            技能标识供模型通过 <code>activate_skill(skillName)</code> 加载 SOP，建议使用小写字母、数字与下划线；保存后请避免随意改动，以免历史对话引用失效。
          </div>
          <el-form-item label="触发描述" prop="description">
            <el-input
              v-model="skillForm.description"
              type="textarea"
              :rows="2"
              maxlength="500"
              show-word-limit
              placeholder="描述什么情况下应该加载该技能，写清触发场景与关键词（会展示给模型用于判断是否激活）"
            />
          </el-form-item>
          <el-form-item label="SOP 正文" prop="content">
            <el-input
              v-model="skillForm.content"
              type="textarea"
              :rows="14"
              resize="vertical"
              placeholder="填写完整 SOP：适用场景、前置条件、操作步骤、话术模板与异常处理。模型激活技能后会获得该正文并严格按其执行。"
            />
          </el-form-item>
          <el-form-item label="启用状态" prop="enabled">
            <div class="ol-switch-row">
              <el-switch v-model="skillForm.enabled" active-text="启用" inactive-text="停用" />
              <span class="ol-form-inline-tip">停用后该技能不会出现在模型的可用技能列表，也无法被激活</span>
            </div>
          </el-form-item>
          <div v-if="skillDialogMode === 'edit' && editingSkillSource" class="ol-form-tip ol-skill-source-tip">
            来源：{{ labelOf(SKILL_SOURCES, editingSkillSource, editingSkillSource) }}。保存后以当前编辑内容为准。
          </div>
        </el-form>
        <template #footer>
          <el-button @click="skillDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="skillSaving" @click="submitSkill">
            {{ skillDialogMode === 'create' ? '创建技能' : '保存修改' }}
          </el-button>
        </template>
      </el-dialog>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  addKbDocument,
  createAiModel,
  createAiSkill,
  createKnowledgeBase,
  deleteAiSkill,
  deleteKbDocument,
  getAiMonitor,
  listAiModels,
  listAiSkills,
  listDocumentSegments,
  listKbDocuments,
  listKnowledgeBases,
  searchKnowledgeBase,
  setDefaultAiModel,
  testAiModel,
  toggleKbDocument,
  updateAiModel,
  updateAiSkill,
  uploadKbDocument
} from '@/api/openlims/ai'
import { canManageAi, ensureOpenLimsSession, isForbiddenError } from '@/api/openlims/request'
import {
  AI_TOOL_LABELS,
  MODEL_PRESETS,
  MODEL_PROVIDERS,
  MODEL_TYPES,
  SKILL_SOURCES,
  defaultModelForm,
  defaultSkillForm,
  formatDateTime,
  formatScore,
  labelOf
} from '@/views/openlims/utils/dict'

defineOptions({ name: 'OpenLimsAiPlatform' })

const router = useRouter()

/* ------------------------------ 页面账号状态 ------------------------------ */
const accountLoading = ref(true)
const accountError = ref('')
const denied = ref(false)
const activeTab = ref('models')
const loading = ref(false)
const loadErrors = ref([])
const refreshing = ref(false)

/* ------------------------------ 模型配置 ------------------------------ */
const models = ref([])
const modelLoading = ref(false)
const modelError = ref('')
const modelDialogVisible = ref(false)
const modelDialogMode = ref('create')
const modelFormRef = ref(null)
const modelForm = reactive(defaultModelForm())
const modelSaving = ref(false)
const editingModelId = ref(null)
const editingModelKeyConfigured = ref(false)
const clearApiKey = ref(false)
const testingId = ref(null)
const defaultingId = ref(null)
const testResult = ref(null)

const modelRules = {
  name: [
    { required: true, message: '请输入配置名称', trigger: 'blur' },
    { max: 120, message: '配置名称不能超过 120 个字符', trigger: 'blur' }
  ],
  provider: [{ required: true, message: '请选择供应商', trigger: 'change' }],
  modelType: [{ required: true, message: '请选择模型类型', trigger: 'change' }],
  baseUrl: [
    { required: true, message: '请输入接口地址', trigger: 'blur' },
    { pattern: /^https?:\/\/.+/i, message: '接口地址需以 http:// 或 https:// 开头', trigger: 'blur' }
  ],
  modelName: [{ required: true, message: '请输入模型名称', trigger: 'blur' }],
  envKeyName: [{ max: 80, message: '环境变量名不能超过 80 个字符', trigger: 'blur' }],
  temperature: [
    {
      validator: (rule, value, callback) => {
        if (value === null || value === undefined || value === '') return callback(new Error('请设置温度'))
        const n = Number(value)
        if (Number.isNaN(n) || n < 0 || n > 2) return callback(new Error('温度需在 0 ~ 2 之间'))
        callback()
      },
      trigger: 'change'
    }
  ],
  maxTokens: [
    {
      validator: (rule, value, callback) => {
        if (value === null || value === undefined || value === '') return callback(new Error('请设置最大 Token'))
        const n = Number(value)
        if (!Number.isInteger(n) || n < 1) return callback(new Error('最大 Token 需为正整数'))
        callback()
      },
      trigger: 'change'
    }
  ]
}

const modelApiKeyPlaceholder = computed(() =>
  modelDialogMode.value === 'create'
    ? '留空则由环境变量提供（也可在此直接填写）'
    : '留空表示保持原有 API Key 不变'
)

const modelApiKeyTip = computed(() =>
  modelDialogMode.value === 'create'
    ? 'Key 只在保存时提交到后端，界面不会回显；若使用环境变量，请确认后端已配置对应变量。'
    : '出于安全考虑不回显已有 Key；留空保存不会修改原 Key。'
)

const testAlertTitle = computed(() => {
  if (!testResult.value) return ''
  const r = testResult.value
  const latency = r.latencyMs ? `（${r.latencyMs} ms）` : ''
  return `连通性测试 · ${r.name}：${r.ok ? '连通成功' : '连通失败'}${latency}`
})

/* ------------------------------ 知识库 ------------------------------ */
const kbs = ref([])
const kbLoading = ref(false)
const kbError = ref('')
const selectedKbId = ref(null)
const documents = ref([])
const docsLoading = ref(false)
const docsError = ref('')
let docsSeq = 0

const kbDialogVisible = ref(false)
const kbFormRef = ref(null)
const kbForm = reactive({ name: '', description: '', chunkSize: 500, chunkOverlap: 80 })
const kbSaving = ref(false)

const mdDialogVisible = ref(false)
const mdFormRef = ref(null)
const mdForm = reactive({ title: '', content: '' })
const mdSaving = ref(false)

const fileInputRef = ref(null)
const uploading = ref(false)

const segmentsDialogVisible = ref(false)
const segmentsDoc = ref(null)
const segments = ref([])
const segmentsLoading = ref(false)
const segmentsError = ref('')

const docTogglingId = ref(null)
const docDeletingId = ref(null)

const searchDialogVisible = ref(false)
const searchFormRef = ref(null)
const searchForm = reactive({ query: '', scope: 'current', topK: 5, minScore: 0.12 })
const searching = ref(false)
const searchHits = ref([])
const searchExecuted = ref(false)
const searchError = ref('')

const SOURCE_TYPE_LABELS = {
  MARKDOWN: 'Markdown',
  TEXT: '纯文本',
  DOCX: 'Word',
  PDF: 'PDF'
}

const selectedKb = computed(() => kbs.value.find((k) => String(k.id) === String(selectedKbId.value)) || null)

const searchScopeLabel = computed(() => {
  if (searchForm.scope === 'current') return selectedKb.value ? `当前知识库「${selectedKb.value.name}」` : '当前知识库（未选择）'
  return '全部知识库'
})

const kbRules = {
  name: [
    { required: true, message: '请输入知识库名称', trigger: 'blur' },
    { max: 140, message: '知识库名称不能超过 140 个字符', trigger: 'blur' }
  ],
  description: [{ max: 500, message: '描述不能超过 500 个字符', trigger: 'blur' }],
  chunkSize: [
    {
      validator: (rule, value, callback) => {
        if (value === null || value === undefined || value === '') return callback(new Error('请设置分段长度'))
        const n = Number(value)
        if (Number.isNaN(n) || n < 100 || n > 2000) return callback(new Error('分段长度需在 100 ~ 2000 之间'))
        callback()
      },
      trigger: 'change'
    }
  ],
  chunkOverlap: [
    {
      validator: (rule, value, callback) => {
        if (value === null || value === undefined || value === '') return callback(new Error('请设置分段重叠'))
        const n = Number(value)
        if (Number.isNaN(n) || n < 0 || n > 400) return callback(new Error('分段重叠需在 0 ~ 400 之间'))
        if (n >= Number(kbForm.chunkSize)) return callback(new Error('分段重叠必须小于分段长度'))
        callback()
      },
      trigger: 'change'
    }
  ]
}

const mdRules = {
  title: [
    { required: true, message: '请输入文档标题', trigger: 'blur' },
    { max: 200, message: '文档标题不能超过 200 个字符', trigger: 'blur' }
  ],
  content: [
    {
      validator: (rule, value, callback) => {
        if (!value || !String(value).trim()) return callback(new Error('请输入 Markdown 正文'))
        callback()
      },
      trigger: 'blur'
    }
  ]
}

/* ------------------------------ 技能 SOP ------------------------------ */
const skills = ref([])
const skillLoading = ref(false)
const skillError = ref('')
const skillDialogVisible = ref(false)
const skillDialogMode = ref('create')
const skillFormRef = ref(null)
const skillForm = reactive(defaultSkillForm())
const skillSaving = ref(false)
const editingSkillId = ref(null)
const editingSkillSource = ref('')

const skillRules = {
  skillName: [
    { required: true, message: '请输入技能标识', trigger: 'blur' },
    { max: 100, message: '技能标识不能超过 100 个字符', trigger: 'blur' }
  ],
  displayTitle: [
    { required: true, message: '请输入技能名称', trigger: 'blur' },
    { max: 160, message: '技能名称不能超过 160 个字符', trigger: 'blur' }
  ],
  description: [
    {
      validator: (rule, value, callback) => {
        if (!value || !String(value).trim()) return callback(new Error('请输入触发描述'))
        callback()
      },
      trigger: 'blur'
    },
    { max: 500, message: '触发描述不能超过 500 个字符', trigger: 'blur' }
  ],
  content: [
    {
      validator: (rule, value, callback) => {
        if (!value || !String(value).trim()) return callback(new Error('请输入 SOP 正文'))
        callback()
      },
      trigger: 'blur'
    }
  ]
}

/* ------------------------------ 监控概览 ------------------------------ */
const monitor = ref(null)
const monitorLoading = ref(false)
const monitorError = ref('')

const monitorStats = computed(() => {
  const m = monitor.value || {}
  return {
    totalCalls: Number(m.totalCalls) || 0,
    successCalls: Number(m.successCalls) || 0,
    failedCalls: Number(m.failedCalls) || 0,
    successRate: Number(m.successRate) || 0,
    avgLatencyMs: Number(m.avgLatencyMs) || 0,
    totalPromptTokens: Number(m.totalPromptTokens) || 0,
    totalCompletionTokens: Number(m.totalCompletionTokens) || 0,
    totalToolInvocations: Number(m.totalToolInvocations) || 0,
    totalKbInvocations: Number(m.totalKbInvocations) || 0
  }
})

const activeLoading = computed(() => {
  switch (activeTab.value) {
    case 'models':
      return modelLoading.value
    case 'kb':
      return kbLoading.value
    case 'skills':
      return skillLoading.value
    case 'monitor':
      return monitorLoading.value
    default:
      return loading.value
  }
})

/* ------------------------------ 通用 ------------------------------ */
function goBack() {
  try {
    router.back()
  } catch (e) {
    /* ignore */
  }
}

function handleActionError(err) {
  if (isForbiddenError(err)) {
    denied.value = true
    closeDialogs()
  }
}

function closeDialogs() {
  modelDialogVisible.value = false
  kbDialogVisible.value = false
  mdDialogVisible.value = false
  segmentsDialogVisible.value = false
  searchDialogVisible.value = false
  skillDialogVisible.value = false
}

function formatNumber(n) {
  const num = Number(n)
  if (Number.isNaN(num)) return '0'
  return num.toLocaleString('zh-CN')
}

function formatLatency(ms) {
  const n = Number(ms) || 0
  if (n < 1000) return `${n} ms`
  return `${(n / 1000).toFixed(2)} s`
}

function formatTokens(n) {
  const num = Number(n) || 0
  if (num >= 100000000) return `${(num / 100000000).toFixed(2)} 亿`
  if (num >= 10000) return `${(num / 10000).toFixed(1)} 万`
  return num.toLocaleString('zh-CN')
}

function toolLabel(name) {
  if (!name) return '—'
  return AI_TOOL_LABELS[name] || name
}

function compactJson(value) {
  if (value === null || value === undefined || value === '') return '—'
  let obj = value
  if (typeof value === 'string') {
    try {
      obj = JSON.parse(value)
    } catch (e) {
      return value.length > 90 ? `${value.slice(0, 90)}…` : value
    }
  }
  if (!obj || typeof obj !== 'object') return String(obj)
  const keys = Object.keys(obj)
  if (!keys.length) return '{}'
  const text = keys
    .slice(0, 3)
    .map((k) => `${k}=${typeof obj[k] === 'object' ? JSON.stringify(obj[k]) : obj[k]}`)
    .join('; ')
  return text.length > 110 ? `${text.slice(0, 110)}…` : text
}

/* ------------------------------ 加载 ------------------------------ */
async function loadModels() {
  modelLoading.value = true
  modelError.value = ''
  try {
    const list = await listAiModels(true, { silentError: true })
    models.value = Array.isArray(list) ? list : []
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      modelError.value = (err && err.message) || '模型配置加载失败'
    }
  } finally {
    modelLoading.value = false
  }
}

async function loadDocuments(kbId) {
  if (!kbId) {
    documents.value = []
    docsError.value = ''
    return
  }
  const seq = ++docsSeq
  docsLoading.value = true
  docsError.value = ''
  try {
    const list = await listKbDocuments(kbId, { silentError: true })
    if (seq !== docsSeq) return
    if (String(selectedKbId.value) === String(kbId)) {
      documents.value = Array.isArray(list) ? list : []
    }
  } catch (err) {
    if (seq !== docsSeq) return
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      docsError.value = (err && err.message) || '文档列表加载失败'
    }
  } finally {
    if (seq === docsSeq) docsLoading.value = false
  }
}

async function refreshKbsOnly() {
  try {
    const list = await listKnowledgeBases(true, { silentError: true })
    if (Array.isArray(list)) {
      kbs.value = list
      if (!kbs.value.some((k) => String(k.id) === String(selectedKbId.value))) {
        selectedKbId.value = kbs.value.length ? kbs.value[0].id : null
      }
    }
  } catch (err) {
    handleActionError(err)
  }
}

async function loadKbs(focusId) {
  kbLoading.value = true
  kbError.value = ''
  try {
    const list = await listKnowledgeBases(true, { silentError: true })
    kbs.value = Array.isArray(list) ? list : []
    if (focusId !== undefined && focusId !== null && kbs.value.some((k) => String(k.id) === String(focusId))) {
      selectedKbId.value = focusId
    } else if (!kbs.value.some((k) => String(k.id) === String(selectedKbId.value))) {
      selectedKbId.value = kbs.value.length ? kbs.value[0].id : null
    }
    if (selectedKbId.value) {
      await loadDocuments(selectedKbId.value)
    } else {
      documents.value = []
      docsError.value = ''
    }
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      kbError.value = (err && err.message) || '知识库加载失败'
    }
  } finally {
    kbLoading.value = false
  }
}

async function loadSkills() {
  skillLoading.value = true
  skillError.value = ''
  try {
    const list = await listAiSkills(true, { silentError: true })
    skills.value = Array.isArray(list) ? list : []
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      skillError.value = (err && err.message) || '技能列表加载失败'
    }
  } finally {
    skillLoading.value = false
  }
}

async function loadMonitor() {
  monitorLoading.value = true
  monitorError.value = ''
  try {
    const res = await getAiMonitor({ silentError: true })
    monitor.value = res || null
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      monitorError.value = (err && err.message) || '监控数据加载失败'
    }
  } finally {
    monitorLoading.value = false
  }
}

async function loadAll() {
  if (loading.value) return
  loading.value = true
  loadErrors.value = []
  try {
    const results = await Promise.allSettled([
      listAiModels(true, { silentError: true }),
      listKnowledgeBases(true, { silentError: true }),
      listAiSkills(true, { silentError: true }),
      getAiMonitor({ silentError: true })
    ])
    const [mRes, kbRes, sRes, monRes] = results
    let forbidden = false
    let kbOk = false
    const handle = (label, res, setError, onOk) => {
      if (res.status === 'fulfilled') {
        setError('')
        onOk(res.value)
      } else if (isForbiddenError(res.reason)) {
        forbidden = true
      } else {
        const msg = (res.reason && res.reason.message) || `${label}加载失败`
        setError(msg)
        loadErrors.value.push(`${label}：${msg}`)
      }
    }
    handle(
      '模型配置',
      mRes,
      (v) => {
        modelError.value = v
      },
      (v) => {
        models.value = Array.isArray(v) ? v : []
      }
    )
    handle(
      '知识库',
      kbRes,
      (v) => {
        kbError.value = v
      },
      (v) => {
        kbs.value = Array.isArray(v) ? v : []
        kbOk = true
      }
    )
    handle(
      '技能 SOP',
      sRes,
      (v) => {
        skillError.value = v
      },
      (v) => {
        skills.value = Array.isArray(v) ? v : []
      }
    )
    handle(
      '监控数据',
      monRes,
      (v) => {
        monitorError.value = v
      },
      (v) => {
        monitor.value = v || null
      }
    )
    if (forbidden) {
      denied.value = true
      return
    }
    if (kbOk) {
      if (!kbs.value.some((k) => String(k.id) === String(selectedKbId.value))) {
        selectedKbId.value = kbs.value.length ? kbs.value[0].id : null
      }
      if (selectedKbId.value) {
        await loadDocuments(selectedKbId.value)
      } else {
        documents.value = []
        docsError.value = ''
      }
    }
  } finally {
    loading.value = false
  }
}

async function refreshActive() {
  if (loading.value || activeLoading.value) return
  refreshing.value = true
  try {
    if (activeTab.value === 'models') await loadModels()
    else if (activeTab.value === 'kb') await loadKbs()
    else if (activeTab.value === 'skills') await loadSkills()
    else if (activeTab.value === 'monitor') await loadMonitor()
  } finally {
    refreshing.value = false
  }
}

/* ------------------------------ 模型配置操作 ------------------------------ */
function openCreateModel() {
  modelDialogMode.value = 'create'
  editingModelId.value = null
  editingModelKeyConfigured.value = false
  clearApiKey.value = false
  Object.assign(modelForm, defaultModelForm())
  modelDialogVisible.value = true
  nextTick(() => {
    if (modelFormRef.value) modelFormRef.value.clearValidate()
  })
}

function openEditModel(row) {
  modelDialogMode.value = 'edit'
  editingModelId.value = row.id
  editingModelKeyConfigured.value = !!row.apiKeyConfigured
  clearApiKey.value = false
  Object.assign(modelForm, {
    name: row.name || '',
    provider: row.provider || 'DEEPSEEK',
    modelType: row.modelType || 'LLM',
    baseUrl: row.baseUrl || '',
    modelName: row.modelName || '',
    apiKey: '',
    envKeyName: row.envKeyName || '',
    temperature: typeof row.temperature === 'number' ? row.temperature : 0.3,
    maxTokens: row.maxTokens || 2048,
    enabled: row.enabled !== false
  })
  modelDialogVisible.value = true
  nextTick(() => {
    if (modelFormRef.value) modelFormRef.value.clearValidate()
  })
}

function onModelDialogClosed() {
  clearApiKey.value = false
  if (modelFormRef.value) modelFormRef.value.clearValidate()
}

function applyModelPreset(key) {
  const preset = MODEL_PRESETS[key]
  if (!preset) return
  Object.assign(modelForm, { ...preset, apiKey: '', enabled: true })
  nextTick(() => {
    if (modelFormRef.value) modelFormRef.value.clearValidate()
  })
}

async function submitModel() {
  if (!modelFormRef.value) return
  const valid = await modelFormRef.value
    .validate()
    .then(() => true)
    .catch(() => false)
  if (!valid) return
  const payload = {
    name: modelForm.name.trim(),
    provider: modelForm.provider,
    modelType: modelForm.modelType,
    baseUrl: modelForm.baseUrl.trim(),
    modelName: modelForm.modelName.trim(),
    envKeyName: (modelForm.envKeyName || '').trim(),
    temperature: Number(modelForm.temperature),
    maxTokens: Number(modelForm.maxTokens),
    enabled: !!modelForm.enabled
  }
  const typedKey = (modelForm.apiKey || '').trim()
  if (clearApiKey.value) payload.apiKey = ''
  else if (typedKey) payload.apiKey = typedKey
  modelSaving.value = true
  try {
    if (modelDialogMode.value === 'edit' && editingModelId.value) {
      await updateAiModel(editingModelId.value, payload)
      ElMessage.success(`模型配置「${payload.name}」已更新`)
    } else {
      const created = await createAiModel(payload)
      ElMessage.success(`模型配置「${(created && created.name) || payload.name}」已创建`)
    }
    modelDialogVisible.value = false
    await loadModels()
  } catch (err) {
    handleActionError(err)
  } finally {
    modelSaving.value = false
  }
}

async function handleSetDefault(row) {
  try {
    await ElMessageBox.confirm(
      `将「${row.name}」设为「${labelOf(MODEL_TYPES, row.modelType, '模型')}」的默认配置？同类型其他模型将取消默认。`,
      '设为默认模型',
      { confirmButtonText: '设为默认', cancelButtonText: '取消', type: 'warning' }
    )
  } catch (e) {
    return
  }
  defaultingId.value = row.id
  try {
    await setDefaultAiModel(row.id)
    ElMessage.success(`已将「${row.name}」设为默认`)
    await loadModels()
  } catch (err) {
    handleActionError(err)
  } finally {
    defaultingId.value = null
  }
}

async function handleTestModel(row) {
  if (testingId.value) return
  testingId.value = row.id
  try {
    const res = await testAiModel(row.id, { silentError: true })
    const ok = !!(res && res.ok)
    const latencyMs = res && res.latencyMs !== undefined && res.latencyMs !== null ? Number(res.latencyMs) || 0 : 0
    const message = (res && res.message) || (ok ? '连通成功' : '连通失败')
    testResult.value = { modelId: row.id, name: row.name, ok, latencyMs, message, at: new Date().toISOString() }
    if (ok) ElMessage.success(`「${row.name}」测试通过${latencyMs ? `（${latencyMs} ms）` : ''}`)
    else ElMessage.warning(`「${row.name}」测试未通过：${message}`)
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
      return
    }
    const message = (err && err.message) || '测试请求失败'
    testResult.value = { modelId: row.id, name: row.name, ok: false, latencyMs: 0, message, at: new Date().toISOString() }
    ElMessage.error(message)
  } finally {
    testingId.value = null
  }
}

/* ------------------------------ 知识库操作 ------------------------------ */
function selectKb(kb) {
  if (!kb || !kb.id) return
  if (String(kb.id) === String(selectedKbId.value)) return
  selectedKbId.value = kb.id
  documents.value = []
  docsError.value = ''
  loadDocuments(kb.id)
}

function openCreateKb() {
  Object.assign(kbForm, { name: '', description: '', chunkSize: 500, chunkOverlap: 80 })
  kbDialogVisible.value = true
  nextTick(() => {
    if (kbFormRef.value) kbFormRef.value.clearValidate()
  })
}

function onKbDialogClosed() {
  if (kbFormRef.value) kbFormRef.value.clearValidate()
}

function revalidateChunkOverlap() {
  if (kbFormRef.value) {
    kbFormRef.value.validateField('chunkOverlap').catch(() => {})
  }
}

async function submitKb() {
  if (!kbFormRef.value) return
  const valid = await kbFormRef.value
    .validate()
    .then(() => true)
    .catch(() => false)
  if (!valid) return
  kbSaving.value = true
  try {
    const created = await createKnowledgeBase({
      name: kbForm.name.trim(),
      description: (kbForm.description || '').trim(),
      chunkSize: Number(kbForm.chunkSize),
      chunkOverlap: Number(kbForm.chunkOverlap)
    })
    ElMessage.success(`知识库「${(created && created.name) || kbForm.name.trim()}」已创建`)
    kbDialogVisible.value = false
    await loadKbs(created && created.id ? created.id : undefined)
  } catch (err) {
    handleActionError(err)
  } finally {
    kbSaving.value = false
  }
}

function sourceTypeLabel(sourceType) {
  if (!sourceType) return '—'
  return SOURCE_TYPE_LABELS[sourceType] || sourceType
}

function triggerUpload() {
  if (!selectedKb.value || uploading.value) return
  if (fileInputRef.value) {
    fileInputRef.value.value = ''
    fileInputRef.value.click()
  }
}

async function handleFileChange(e) {
  const input = e.target
  const file = input && input.files && input.files[0]
  const kbId = selectedKbId.value
  if (!file || !kbId) return
  const ext = (file.name.split('.').pop() || '').toLowerCase()
  const allowed = ['md', 'markdown', 'txt', 'csv', 'json', 'docx', 'pdf']
  if (!allowed.includes(ext)) {
    ElMessage.warning('仅支持上传 .md / .markdown / .txt / .csv / .json / .docx / .pdf 文档')
    input.value = ''
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    ElMessage.warning('单个知识库文档不能超过 10MB')
    input.value = ''
    return
  }
  uploading.value = true
  try {
    const created = await uploadKbDocument(kbId, file, null, { silentError: true })
    const title = (created && created.title) || file.name
    const segs = created && created.segmentCount ? `（${created.segmentCount} 个分段）` : ''
    ElMessage.success(`文档「${title}」已上传并解析入库${segs}`)
    await Promise.all([loadDocuments(kbId), refreshKbsOnly()])
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      ElMessage.error((err && err.message) || '上传失败')
    }
  } finally {
    uploading.value = false
    if (input) input.value = ''
  }
}

function openAddMarkdown() {
  if (!selectedKb.value) return
  Object.assign(mdForm, { title: '', content: '' })
  mdDialogVisible.value = true
  nextTick(() => {
    if (mdFormRef.value) mdFormRef.value.clearValidate()
  })
}

function onMdDialogClosed() {
  if (mdFormRef.value) mdFormRef.value.clearValidate()
}

async function submitMarkdown() {
  if (!mdFormRef.value || !selectedKbId.value) return
  const valid = await mdFormRef.value
    .validate()
    .then(() => true)
    .catch(() => false)
  if (!valid) return
  const kbId = selectedKbId.value
  mdSaving.value = true
  try {
    const created = await addKbDocument(
      kbId,
      { title: mdForm.title.trim(), content: mdForm.content },
      { silentError: true }
    )
    const segs = created && created.segmentCount ? `，已切分 ${created.segmentCount} 个分段` : ''
    ElMessage.success(`文档「${(created && created.title) || mdForm.title.trim()}」已录入并向量化${segs}`)
    mdDialogVisible.value = false
    await Promise.all([loadDocuments(kbId), refreshKbsOnly()])
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
    } else {
      ElMessage.error((err && err.message) || '保存失败')
    }
  } finally {
    mdSaving.value = false
  }
}

async function handleToggleDoc(doc) {
  if (!doc || docTogglingId.value) return
  const nextEnabled = !doc.enabled
  const kbId = selectedKbId.value
  docTogglingId.value = doc.id
  try {
    await toggleKbDocument(doc.id, nextEnabled)
    doc.enabled = nextEnabled
    ElMessage.success(
      nextEnabled ? `文档「${doc.title}」已上线，参与知识库检索` : `文档「${doc.title}」已下线，立即退出检索`
    )
    await Promise.all([loadDocuments(kbId), refreshKbsOnly()])
  } catch (err) {
    handleActionError(err)
  } finally {
    docTogglingId.value = null
  }
}

async function handleDeleteDoc(doc) {
  if (!doc || docDeletingId.value) return
  try {
    await ElMessageBox.confirm(
      `删除文档「${doc.title}」后，其 ${doc.segmentCount ?? 0} 个分段将一并移除，且无法恢复。`,
      '删除文档',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' }
    )
  } catch (e) {
    return
  }
  const kbId = selectedKbId.value
  docDeletingId.value = doc.id
  try {
    await deleteKbDocument(doc.id)
    ElMessage.success(`文档「${doc.title}」已删除`)
    if (segmentsDoc.value && String(segmentsDoc.value.id) === String(doc.id)) {
      segmentsDialogVisible.value = false
    }
    await Promise.all([loadDocuments(kbId), refreshKbsOnly()])
  } catch (err) {
    handleActionError(err)
  } finally {
    docDeletingId.value = null
  }
}

async function openSegments(doc) {
  segmentsDoc.value = doc
  segments.value = []
  segmentsError.value = ''
  segmentsDialogVisible.value = true
  await loadSegments(doc.id)
}

async function reloadSegments() {
  if (!segmentsDoc.value) return
  await loadSegments(segmentsDoc.value.id)
}

async function loadSegments(documentId) {
  segmentsLoading.value = true
  segmentsError.value = ''
  try {
    const list = await listDocumentSegments(documentId, { silentError: true })
    segments.value = Array.isArray(list) ? list : []
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
      segmentsDialogVisible.value = false
      return
    }
    segmentsError.value = (err && err.message) || '分段加载失败'
  } finally {
    segmentsLoading.value = false
  }
}

/* ------------------------------ 命中测试 ------------------------------ */
function openSearch() {
  Object.assign(searchForm, {
    query: '',
    scope: selectedKbId.value ? 'current' : 'all',
    topK: 5,
    minScore: 0.12
  })
  searchHits.value = []
  searchExecuted.value = false
  searchError.value = ''
  searchDialogVisible.value = true
}

async function runSearch() {
  if (searching.value) return
  const query = (searchForm.query || '').trim()
  if (!query) {
    ElMessage.warning('请输入要检索的问题或关键词')
    return
  }
  const payload = {
    query,
    topK: Number(searchForm.topK) || 5,
    minScore: Number(searchForm.minScore)
  }
  if (Number.isNaN(payload.minScore)) delete payload.minScore
  if (searchForm.scope === 'current' && selectedKbId.value) payload.kbId = selectedKbId.value
  searching.value = true
  searchError.value = ''
  searchHits.value = []
  searchExecuted.value = false
  try {
    const res = await searchKnowledgeBase(payload, { silentError: true })
    searchHits.value = Array.isArray(res) ? res : []
    searchExecuted.value = true
  } catch (err) {
    if (isForbiddenError(err)) {
      denied.value = true
      searchDialogVisible.value = false
    } else {
      searchError.value = (err && err.message) || '检索失败'
    }
  } finally {
    searching.value = false
  }
}

/* ------------------------------ 技能操作 ------------------------------ */
function openCreateSkill() {
  skillDialogMode.value = 'create'
  editingSkillId.value = null
  editingSkillSource.value = ''
  Object.assign(skillForm, defaultSkillForm())
  skillDialogVisible.value = true
  nextTick(() => {
    if (skillFormRef.value) skillFormRef.value.clearValidate()
  })
}

function openEditSkill(row) {
  skillDialogMode.value = 'edit'
  editingSkillId.value = row.id
  editingSkillSource.value = row.source || ''
  Object.assign(skillForm, {
    skillName: row.skillName || '',
    displayTitle: row.displayTitle || '',
    description: row.description || '',
    content: row.content || '',
    enabled: row.enabled !== false
  })
  skillDialogVisible.value = true
  nextTick(() => {
    if (skillFormRef.value) skillFormRef.value.clearValidate()
  })
}

function onSkillDialogClosed() {
  editingSkillSource.value = ''
  if (skillFormRef.value) skillFormRef.value.clearValidate()
}

async function submitSkill() {
  if (!skillFormRef.value) return
  const valid = await skillFormRef.value
    .validate()
    .then(() => true)
    .catch(() => false)
  if (!valid) return
  const payload = {
    skillName: skillForm.skillName.trim(),
    displayTitle: skillForm.displayTitle.trim(),
    description: skillForm.description.trim(),
    content: skillForm.content,
    enabled: !!skillForm.enabled
  }
  skillSaving.value = true
  try {
    if (skillDialogMode.value === 'edit' && editingSkillId.value) {
      await updateAiSkill(editingSkillId.value, payload)
      ElMessage.success(`技能「${payload.displayTitle}」已更新`)
    } else {
      const created = await createAiSkill(payload)
      ElMessage.success(`技能「${(created && created.displayTitle) || payload.displayTitle}」已创建`)
    }
    skillDialogVisible.value = false
    await loadSkills()
  } catch (err) {
    handleActionError(err)
  } finally {
    skillSaving.value = false
  }
}

async function handleDeleteSkill(row) {
  try {
    await ElMessageBox.confirm(
      `删除技能「${row.displayTitle}」（${row.skillName}）？删除后模型将无法再加载该 SOP，且无法恢复。`,
      '删除技能',
      { confirmButtonText: '确认删除', cancelButtonText: '取消', type: 'warning' }
    )
  } catch (e) {
    return
  }
  try {
    await deleteAiSkill(row.id)
    ElMessage.success(`技能「${row.displayTitle}」已删除`)
    await loadSkills()
  } catch (err) {
    handleActionError(err)
  }
}

/* ------------------------------ 页面初始化 ------------------------------ */
async function init() {
  accountLoading.value = true
  accountError.value = ''
  denied.value = false
  loadErrors.value = []
  try {
    await ensureOpenLimsSession()
  } catch (err) {
    accountError.value = (err && err.message) || '登录状态校验失败，请重新登录后再试'
    accountLoading.value = false
    return
  }
  accountLoading.value = false
  if (!canManageAi()) {
    denied.value = true
    return
  }
  await loadAll()
}

onMounted(init)
</script>

<style scoped>
.ol-ai-platform {
  min-height: 360px;
}

.ol-platform-state {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px 16px;
}

/* ---------- 顶部 ---------- */
.ol-platform-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px 20px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.ol-platform-head-main {
  min-width: 0;
}

.ol-platform-heading {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ol-platform-heading h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--el-text-color-primary);
}

.ol-platform-head-main p {
  margin: 4px 0 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ol-platform-head-actions {
  flex-shrink: 0;
}

.ol-load-alert {
  margin-bottom: 12px;
}

.ol-load-error-body {
  display: flex;
  flex-direction: column;
  gap: 2px;
  align-items: flex-start;
}

.ol-load-error-item {
  font-size: 13px;
  line-height: 1.6;
}

/* ---------- Tabs ---------- */
.ol-platform-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}

.ol-platform-tabs :deep(.el-tabs__item) {
  height: 42px;
  font-size: 14px;
}

.ol-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

/* ---------- 面板通用 ---------- */
.ol-pane {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 16px 18px 18px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.02);
}

.ol-pane-toolbar {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px 18px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.ol-pane-info {
  flex: 1 1 360px;
  min-width: 0;
}

.ol-pane-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-primary);
}

.ol-pane-desc {
  margin-top: 3px;
  font-size: 13px;
  line-height: 1.65;
  color: var(--el-text-color-secondary);
}

.ol-pane-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  flex-shrink: 0;
}

.ol-pane-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.ol-section-alert {
  margin-bottom: 12px;
}

.ol-test-result {
  margin-bottom: 12px;
}

.ol-table {
  width: 100%;
  font-size: 13px;
}

.ol-table :deep(.el-table__header th) {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font-weight: 600;
  font-size: 13px;
}

.ol-cell-main {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 6px;
  min-width: 0;
}

.ol-cell-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  line-height: 1.5;
  word-break: break-word;
}

.ol-cell-sub {
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.55;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}

.ol-ellipsis {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  max-width: 100%;
}

.ol-mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
}

.ol-time {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

.ol-row-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 2px 2px;
}

.ol-row-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.ol-code {
  display: inline-block;
  padding: 1px 6px;
  border-radius: 4px;
  font-size: 11px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color);
}

.ol-desc-text {
  color: var(--el-text-color-regular);
  font-size: 13px;
  line-height: 1.6;
}

.ol-arg-code {
  display: block;
  font-size: 12px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: var(--el-text-color-regular);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ---------- 知识库布局 ---------- */
.ol-kb-layout {
  display: flex;
  gap: 14px;
  align-items: stretch;
}

.ol-kb-side {
  width: 292px;
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-fill-color-lighter);
  overflow: hidden;
  min-height: 360px;
}

.ol-kb-side-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 12px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  border-bottom: 1px solid var(--el-border-color-lighter);
  flex-shrink: 0;
}

.ol-kb-count {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.ol-kb-side-loading {
  padding: 12px;
}

.ol-kb-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 560px;
  scrollbar-width: thin;
}

.ol-kb-item {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: 100%;
  padding: 10px 11px;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  text-align: left;
  cursor: pointer;
  color: var(--el-text-color-primary);
  transition: background-color 0.18s, border-color 0.18s;
}

.ol-kb-item:hover {
  background: var(--el-bg-color);
}

.ol-kb-item:focus-visible {
  outline: 2px solid var(--el-color-primary);
  outline-offset: -2px;
}

.ol-kb-item.is-active {
  background: var(--el-bg-color);
  border-color: var(--el-color-primary-light-5);
  box-shadow: 0 2px 8px rgba(64, 158, 255, 0.08);
}

.ol-kb-item-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.ol-kb-name {
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ol-kb-item.is-active .ol-kb-name {
  color: var(--el-color-primary);
}

.ol-kb-check {
  color: var(--el-color-primary);
  flex-shrink: 0;
}

.ol-kb-desc {
  margin: 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--el-text-color-secondary);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

.ol-kb-stats {
  display: flex;
  flex-wrap: wrap;
  gap: 2px 10px;
  margin-top: 2px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.ol-kb-stats span {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.ol-kb-updated {
  font-size: 11px;
  color: var(--el-text-color-placeholder);
  margin-top: 2px;
}

.ol-kb-main {
  flex: 1;
  min-width: 0;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 12px 14px 14px;
  background: var(--el-bg-color);
}

.ol-kb-main-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px 14px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.ol-kb-main-title-wrap {
  min-width: 0;
  flex: 1 1 220px;
}

.ol-kb-main-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-primary);
  word-break: break-word;
}

.ol-kb-main-desc {
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}

.ol-kb-main-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  flex-shrink: 0;
}

.ol-kb-main-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.ol-hidden-file {
  display: none;
}

.ol-kb-hint {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  padding: 7px 10px;
  margin-bottom: 10px;
  border-radius: 6px;
  background: var(--el-color-primary-light-9);
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.6;
}

.ol-kb-hint .el-icon {
  margin-top: 2px;
  color: var(--el-color-primary);
  flex-shrink: 0;
}

.ol-doc-icon {
  color: var(--el-color-primary);
  flex-shrink: 0;
}

.ol-kb-empty-main {
  padding: 30px 0;
}

/* ---------- 监控 ---------- */
.ol-monitor-skeleton {
  padding: 12px 4px;
}

.ol-stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.ol-stat-card {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 14px;
  border-radius: 10px;
  border: 1px solid var(--el-border-color-lighter);
  background: var(--el-bg-color);
  min-width: 0;
}

.ol-stat-card.tone-primary {
  background: linear-gradient(145deg, var(--el-color-primary-light-9), var(--el-bg-color) 70%);
  border-color: var(--el-color-primary-light-7);
}

.ol-stat-card.tone-success {
  background: linear-gradient(145deg, var(--el-color-success-light-9), var(--el-bg-color) 70%);
  border-color: var(--el-color-success-light-7);
}

.ol-stat-card.tone-warning {
  background: linear-gradient(145deg, var(--el-color-warning-light-9), var(--el-bg-color) 70%);
  border-color: var(--el-color-warning-light-7);
}

.ol-stat-card.tone-info {
  background: linear-gradient(145deg, var(--el-fill-color-light), var(--el-bg-color) 70%);
}

.ol-stat-icon {
  width: 40px;
  height: 40px;
  border-radius: 10px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
}

.tone-primary .ol-stat-icon {
  color: var(--el-color-primary);
}

.tone-success .ol-stat-icon {
  color: var(--el-color-success);
}

.tone-warning .ol-stat-icon {
  color: var(--el-color-warning);
}

.tone-info .ol-stat-icon {
  color: var(--el-text-color-regular);
}

.ol-stat-content {
  min-width: 0;
  flex: 1;
}

.ol-stat-label {
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.ol-stat-value {
  margin-top: 3px;
  font-size: 24px;
  font-weight: 700;
  line-height: 1.25;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
  word-break: break-word;
}

.ol-stat-unit {
  margin-left: 2px;
  font-size: 13px;
  font-weight: 500;
  color: var(--el-text-color-secondary);
}

.ol-stat-sub {
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}

.ol-stat-progress {
  height: 5px;
  margin-top: 6px;
  border-radius: 3px;
  background: var(--el-color-success-light-8);
  overflow: hidden;
}

.ol-stat-progress-bar {
  height: 100%;
  border-radius: 3px;
  background: var(--el-color-success);
  transition: width 0.4s ease;
}

.ol-sub-stat-row {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 12px 0 14px;
}

.ol-sub-stat {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 9px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
  border: 1px solid var(--el-border-color-lighter);
  min-width: 0;
}

.ol-sub-stat-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  white-space: nowrap;
}

.ol-sub-stat-value {
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.ol-monitor-table-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 12px 12px 12px;
  margin-top: 12px;
  background: var(--el-bg-color);
}

.ol-monitor-table-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 10px;
}

/* ---------- 弹窗内 ---------- */
.ol-preset-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.ol-preset-row :deep(.el-button + .el-button) {
  margin-left: 0;
}

.ol-preset-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  line-height: 1.5;
}

.ol-form-tip {
  width: 100%;
  margin-top: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ol-form-inline-tip {
  margin-left: 10px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ol-switch-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 0;
}

.ol-clear-key {
  margin-top: 4px;
  height: auto;
}

.ol-dialog-alert {
  margin-top: 2px;
}

.ol-skill-name-tip {
  margin: -6px 0 14px 104px;
  width: auto;
}

.ol-skill-source-tip {
  margin-top: 2px;
}

.ol-segments-body {
  max-height: 62vh;
  overflow-y: auto;
  padding-right: 4px;
}

.ol-segments-summary {
  margin-bottom: 10px;
}

.ol-segments-skeleton {
  padding: 6px 4px;
}

.ol-segment-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ol-segment-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
  padding: 10px 12px;
}

.ol-segment-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  margin-bottom: 6px;
}

.ol-segment-no {
  font-size: 12px;
  font-weight: 700;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
  padding: 1px 7px;
  border-radius: 4px;
}

.ol-segment-section {
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-segment-content {
  margin: 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
  overflow-wrap: anywhere;
  font-family: inherit;
}

.ol-search-tip {
  margin-bottom: 12px;
}

.ol-search-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  margin-top: 2px;
}

.ol-search-scope-tip {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-search-results {
  margin-top: 14px;
  border-top: 1px dashed var(--el-border-color-lighter);
  padding-top: 12px;
  max-height: 38vh;
  overflow-y: auto;
}

.ol-search-placeholder {
  padding: 22px 0;
  text-align: center;
  font-size: 13px;
  color: var(--el-text-color-placeholder);
}

.ol-hit-summary {
  font-size: 12px;
  color: var(--el-text-color-secondary);
  margin-bottom: 8px;
}

.ol-hit-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.ol-hit-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  padding: 9px 11px;
  background: var(--el-fill-color-lighter);
}

.ol-hit-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 8px;
  font-size: 12px;
}

.ol-hit-rank {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  font-weight: 700;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-8);
  flex-shrink: 0;
}

.ol-hit-doc {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-hit-section {
  color: var(--el-text-color-secondary);
}

.ol-hit-snippet {
  margin: 6px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
  overflow-wrap: anywhere;
}

/* ---------- 响应式 ---------- */
@media (max-width: 1200px) {
  .ol-stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 1100px) {
  .ol-kb-layout {
    flex-direction: column;
  }

  .ol-kb-side {
    width: 100%;
    min-height: 0;
  }

  .ol-kb-list {
    flex-direction: row;
    overflow-x: auto;
    overflow-y: hidden;
    max-height: none;
  }

  .ol-kb-item {
    min-width: 232px;
    max-width: 260px;
    background: var(--el-bg-color);
    border-color: var(--el-border-color-lighter);
  }
}

@media (max-width: 768px) {
  .ol-pane {
    padding: 12px 12px 14px;
  }

  .ol-stat-grid,
  .ol-sub-stat-row {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .ol-stat-value {
    font-size: 20px;
  }

  .ol-kb-main-actions {
    width: 100%;
  }

  .ol-skill-name-tip {
    margin-left: 0;
  }

  .ol-form-inline-tip {
    margin-left: 0;
    flex-basis: 100%;
  }
}

@media (max-width: 520px) {
  .ol-stat-grid,
  .ol-sub-stat-row {
    grid-template-columns: 1fr;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ol-kb-item,
  .ol-stat-progress-bar {
    transition: none;
  }
}
</style>
