<template>
  <div class="app-container ol-eq">
    <!-- 初始化 -->
    <div v-if="booting" class="ol-eq-boot">
      <el-skeleton :rows="8" animated />
    </div>

    <!-- 登录态 / 初始化失败 -->
    <el-result
      v-else-if="fatalError"
      icon="error"
      title="设备与耗材中心加载失败"
      :sub-title="fatalError"
    >
      <template #extra>
        <el-button type="primary" icon="Refresh" @click="init">重新检查</el-button>
      </template>
    </el-result>

    <!-- 无权限 -->
    <el-result
      v-else-if="denied"
      icon="warning"
      title="无设备与耗材中心访问权限"
      sub-title="当前账号未被授予 EQUIPMENT_ACCESS 权限。如需使用设备借用、报修与耗材查询，请联系实验室管理员开通后再试。"
    >
      <template #extra>
        <el-button type="primary" icon="Refresh" @click="init">重新检查</el-button>
      </template>
    </el-result>

    <template v-else>
      <!-- 页头 -->
      <div class="ol-hero">
        <div class="ol-hero-main">
          <div class="ol-hero-icon">
            <el-icon :size="24"><Box /></el-icon>
          </div>
          <div class="ol-hero-text">
            <div class="ol-hero-title">
              <h2>设备与耗材中心</h2>
              <el-tag v-if="isManager" type="warning" effect="light" size="small" round>设备管理员</el-tag>
              <el-tag v-else type="info" effect="light" size="small" round>实验室成员</el-tag>
            </div>
            <p class="ol-hero-desc">
              设备台账 · 借用领用 · 维修工单 · 耗材库存，一处完成实验室设备全生命周期管理。
            </p>
          </div>
        </div>
        <div class="ol-hero-actions">
          <el-button icon="Refresh" :loading="loading" @click="refreshAll()">刷新数据</el-button>
          <el-button v-if="canUseAssistant" type="primary" icon="MagicStick" @click="openCopilot()">
            AI 运维助手
          </el-button>
        </div>
      </div>

      <!-- 关键统计 -->
      <div class="ol-stats-grid">
        <div class="ol-stat">
          <div class="ol-stat-icon is-primary">
            <el-icon :size="21"><Box /></el-icon>
          </div>
          <div class="ol-stat-body">
            <div class="ol-stat-label">设备总数</div>
            <div class="ol-stat-value">{{ kpiTotal }}<span class="ol-stat-unit">台</span></div>
            <div class="ol-stat-sub">
              在库 {{ kpiAvailable }} · 借出 {{ kpiBorrowed }} · 维修 {{ kpiMaintenance }} · 报废 {{ kpiScrapped }}
            </div>
          </div>
        </div>
        <div class="ol-stat">
          <div class="ol-stat-icon is-warning">
            <el-icon :size="21"><Tickets /></el-icon>
          </div>
          <div class="ol-stat-body">
            <div class="ol-stat-label">待审批借用</div>
            <div class="ol-stat-value">{{ kpiPendingBorrow }}<span class="ol-stat-unit">单</span></div>
            <div class="ol-stat-sub">
              借出中 {{ kpiActiveBorrow }} 单<template v-if="kpiOverdueBorrow > 0"> ·
                <span class="is-danger-text ol-strong">逾期 {{ kpiOverdueBorrow }} 单</span></template>
            </div>
          </div>
        </div>
        <div class="ol-stat">
          <div class="ol-stat-icon is-danger">
            <el-icon :size="21"><Tools /></el-icon>
          </div>
          <div class="ol-stat-body">
            <div class="ol-stat-label">待处理维修工单</div>
            <div class="ol-stat-value">{{ kpiPendingReview + kpiOpenTickets }}<span class="ol-stat-unit">单</span></div>
            <div class="ol-stat-sub">
              待确认 {{ kpiPendingReview }} · 待维修/维修中 {{ kpiOpenTickets }}
            </div>
          </div>
        </div>
        <div class="ol-stat">
          <div class="ol-stat-icon is-success">
            <el-icon :size="21"><CircleCheck /></el-icon>
          </div>
          <div class="ol-stat-body">
            <div class="ol-stat-label">维修完成率</div>
            <div class="ol-stat-value">{{ kpiRateText }}<span class="ol-stat-unit">%</span></div>
            <div class="ol-stat-sub">已验收关闭 {{ kpiClosedTickets }} 单</div>
          </div>
        </div>
        <div class="ol-stat">
          <div class="ol-stat-icon is-primary">
            <el-icon :size="21"><Goods /></el-icon>
          </div>
          <div class="ol-stat-body">
            <div class="ol-stat-label">耗材品类</div>
            <div class="ol-stat-value">{{ kpiTotalConsumables }}<span class="ol-stat-unit">种</span></div>
            <div class="ol-stat-sub">
              低库存
              <span :class="kpiLowStock > 0 ? 'is-danger-text ol-strong' : ''">{{ kpiLowStock }}</span>
              项
            </div>
          </div>
        </div>
        <div class="ol-stat">
          <div class="ol-stat-icon is-success">
            <el-icon :size="21"><ShoppingCart /></el-icon>
          </div>
          <div class="ol-stat-body">
            <div class="ol-stat-label">当前可借设备</div>
            <div class="ol-stat-value">{{ kpiAvailable }}<span class="ol-stat-unit">台</span></div>
            <div class="ol-stat-sub">占全部设备 {{ kpiAvailablePercent }}%，可在设备台账中申请借用</div>
          </div>
        </div>
      </div>

      <el-alert
        v-if="loadErrors.length"
        class="ol-load-alert"
        type="error"
        :closable="false"
        show-icon
        title="部分数据加载失败，以下为最新可用数据"
      >
        <template #default>
          <div v-for="e in loadErrors" :key="e" class="ol-load-error-item">{{ e }}</div>
        </template>
      </el-alert>

      <!-- 主面板 -->
      <div class="ol-panel">
        <el-tabs v-model="activeTab" class="ol-tabs">
          <!-- ============================ 设备台账 ============================ -->
          <el-tab-pane name="equipments" lazy>
            <template #label>
              <span class="ol-tab-label">
                <el-icon><Box /></el-icon>设备台账
                <span class="ol-tab-count">{{ equipments.length }}</span>
              </span>
            </template>

            <div class="ol-toolbar">
              <div class="ol-toolbar-left">
                <el-input
                  v-model="equipQuery.keyword"
                  class="ol-search-input"
                  placeholder="搜索编号 / 名称 / 型号 / 位置 / 保管人"
                  clearable
                  prefix-icon="Search"
                />
                <el-select v-model="equipQuery.status" class="ol-filter-select" placeholder="全部状态" clearable>
                  <el-option v-for="o in EQUIPMENT_STATUSES" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
                <el-select v-model="equipQuery.category" class="ol-filter-select is-wide" placeholder="全部类别" clearable>
                  <el-option v-for="o in EQUIPMENT_CATEGORIES" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
                <el-button
                  v-if="equipQuery.keyword || equipQuery.status || equipQuery.category"
                  link
                  type="primary"
                  icon="RefreshLeft"
                  @click="resetEquipQuery"
                >清空筛选</el-button>
              </div>
              <div class="ol-toolbar-right">
                <el-button icon="Download" :disabled="!filteredEquipments.length" @click="exportEquipmentCsv">
                  导出 CSV
                </el-button>
                <el-button v-if="isManager" type="primary" icon="Plus" @click="openEquipmentDialog()">
                  新增设备
                </el-button>
              </div>
            </div>

            <el-table
              :data="filteredEquipments"
              v-loading="loading"
              row-key="id"
              stripe
              empty-text="暂无符合条件的设备"
            >
              <el-table-column label="设备" min-width="230">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <span class="ol-code">{{ row.assetCode }}</span>
                    <span class="ol-cell-name">{{ row.name }}</span>
                  </div>
                  <div v-if="row.model || row.custodianName" class="ol-cell-sub">
                    <span v-if="row.model">型号 {{ row.model }}</span>
                    <span v-if="row.model && row.custodianName"> · </span>
                    <span v-if="row.custodianName">保管人 {{ row.custodianName }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="类别" width="128">
                <template #default="{ row }">
                  <el-tag :type="tagTypeOf(EQUIPMENT_CATEGORIES, row.category)" effect="plain" size="small">
                    {{ row.categoryLabel || labelOf(EQUIPMENT_CATEGORIES, row.category) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="存放位置" min-width="136">
                <template #default="{ row }">
                  <span class="ol-text">{{ row.location || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="104">
                <template #default="{ row }">
                  <el-tag :type="tagTypeOf(EQUIPMENT_STATUSES, row.status)" effect="light" size="small">
                    {{ row.statusLabel || labelOf(EQUIPMENT_STATUSES, row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="购入 / 保修" width="138">
                <template #default="{ row }">
                  <div class="ol-cell-sub">{{ row.purchaseDate ? '购入 ' + formatDate(row.purchaseDate) : '购入日期未登记' }}</div>
                  <div
                    class="ol-cell-sub"
                    :class="{ 'is-warn-text': row.warrantyUntil && isWarrantyExpiring(row.warrantyUntil) }"
                  >
                    {{ row.warrantyUntil ? '保修至 ' + formatDate(row.warrantyUntil) : '保修信息未登记' }}
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="284" fixed="right">
                <template #default="{ row }">
                  <div class="ol-row-ops">
                    <el-button
                      v-if="row.status === 'AVAILABLE'"
                      link
                      type="primary"
                      icon="ShoppingCart"
                      @click="openBorrowDialog(row)"
                    >借用</el-button>
                    <el-button
                      v-if="row.status !== 'SCRAPPED'"
                      link
                      type="warning"
                      icon="Tools"
                      @click="openTicketDialog(row)"
                    >报修</el-button>
                    <el-button
                      v-if="canUseAssistant"
                      link
                      type="primary"
                      icon="MagicStick"
                      @click="openCopilot({
                        businessType: 'EQUIPMENT',
                        businessId: row.id,
                        businessLabel: `${row.assetCode} · ${row.name}`
                      })"
                    >AI</el-button>
                    <el-button link icon="View" @click="openDetail(row)">详情</el-button>
                    <template v-if="isManager">
                      <el-button
                        v-if="row.status !== 'SCRAPPED'"
                        link
                        type="primary"
                        @click="openEquipmentDialog(row)"
                      >编辑</el-button>
                      <el-button
                        v-if="row.status !== 'SCRAPPED' && row.status !== 'BORROWED'"
                        link
                        type="danger"
                        @click="handleScrap(row)"
                      >报废</el-button>
                    </template>
                  </div>
                </template>
              </el-table-column>
            </el-table>

            <div class="ol-table-foot">
              <span>共 {{ equipments.length }} 台设备，当前筛选显示 {{ filteredEquipments.length }} 台</span>
              <span class="ol-foot-hint">
                <el-icon><InfoFilled /></el-icon>
                {{ isManager ? '管理员可新增、编辑与报废设备；报废前需确保设备已归还' : '设备新增、编辑与报废由设备管理员操作；你可以在在库设备上发起借用或报修' }}
              </span>
            </div>
          </el-tab-pane>

          <!-- ============================ 借用管理 ============================ -->
          <el-tab-pane name="borrows" lazy>
            <template #label>
              <span class="ol-tab-label">
                <el-icon><Tickets /></el-icon>借用管理
                <span class="ol-tab-count" :class="{ 'is-alert': kpiPendingBorrow > 0 }">{{ borrows.length }}</span>
              </span>
            </template>

            <div class="ol-toolbar">
              <div class="ol-toolbar-left">
                <el-select v-model="borrowQuery.status" class="ol-filter-select is-wide" placeholder="全部状态" clearable>
                  <el-option v-for="o in BORROW_STATUSES" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
                <el-checkbox v-if="isManager" v-model="borrowQuery.mineOnly" border>仅看我提交的</el-checkbox>
                <el-button
                  v-if="borrowQuery.status || borrowQuery.mineOnly"
                  link
                  type="primary"
                  icon="RefreshLeft"
                  @click="resetBorrowQuery"
                >清空筛选</el-button>
              </div>
              <div class="ol-toolbar-right">
                <el-button type="primary" icon="Plus" @click="openBorrowDialog()">申请借用</el-button>
              </div>
            </div>

            <el-table
              :data="filteredBorrows"
              v-loading="loading"
              row-key="id"
              stripe
              empty-text="暂无借用记录"
            >
              <el-table-column type="expand" width="40">
                <template #default="{ row }">
                  <div class="ol-expand">
                    <el-descriptions :column="2" border size="small">
                      <el-descriptions-item label="借用用途" :span="2">{{ row.purpose || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="申请时间">{{ formatDateTime(row.createdAt) }}</el-descriptions-item>
                      <el-descriptions-item label="预计归还日期">
                        <span :class="{ 'is-danger-text ol-strong': row.overdue }">{{ formatDate(row.expectedReturnDate) }}</span>
                        <el-tag v-if="row.overdue" type="danger" size="small" effect="dark" class="ol-inline-tag">已逾期</el-tag>
                      </el-descriptions-item>
                      <el-descriptions-item label="审批人">{{ row.approverName || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="审批时间">{{ formatDateTime(row.reviewedAt) }}</el-descriptions-item>
                      <el-descriptions-item label="审批意见" :span="2">{{ row.reviewComment || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="领用时间">{{ formatDateTime(row.checkedOutAt) }}</el-descriptions-item>
                      <el-descriptions-item label="归还时间">{{ formatDateTime(row.returnedAt) }}</el-descriptions-item>
                      <el-descriptions-item label="归还验收">
                        <template v-if="row.returnCondition">
                          <el-tag
                            :type="tagTypeOf(RETURN_CONDITIONS, row.returnCondition)"
                            size="small"
                            effect="light"
                          >{{ labelOf(RETURN_CONDITIONS, row.returnCondition) }}</el-tag>
                        </template>
                        <template v-else>—</template>
                      </el-descriptions-item>
                      <el-descriptions-item label="验收备注">{{ row.returnNote || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="申请来源" :span="2">
                        {{ row.createdByAgent ? 'AI 助手代建（提交后仍需管理员审批）' : '成员本人提交' }}
                      </el-descriptions-item>
                    </el-descriptions>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="借用单" min-width="184">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <span class="ol-code">{{ row.requestNo || shortId(row.id) }}</span>
                    <el-tag v-if="row.createdByAgent" size="small" type="primary" effect="plain" class="ol-inline-tag">AI 代建</el-tag>
                  </div>
                  <div class="ol-cell-sub">提交于 {{ formatDateTime(row.createdAt) }}</div>
                </template>
              </el-table-column>
              <el-table-column label="设备" min-width="180">
                <template #default="{ row }">
                  <div class="ol-cell-main ol-cell-name">{{ row.equipmentName || '—' }}</div>
                  <div class="ol-cell-sub"><span class="ol-code">{{ row.assetCode }}</span></div>
                </template>
              </el-table-column>
              <el-table-column label="借用人" min-width="96">
                <template #default="{ row }">
                  <span class="ol-text">{{ row.borrowerName || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column prop="purpose" label="借用用途" min-width="140" show-overflow-tooltip />
              <el-table-column label="预计归还" width="108">
                <template #default="{ row }">
                  <span :class="{ 'is-danger-text ol-strong': row.overdue }">{{ formatDate(row.expectedReturnDate) }}</span>
                  <div v-if="row.overdue" class="ol-cell-sub is-danger-text">已逾期</div>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="122">
                <template #default="{ row }">
                  <el-tag :type="tagTypeOf(BORROW_STATUSES, row.status)" effect="light" size="small">
                    {{ row.statusLabel || labelOf(BORROW_STATUSES, row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="262" fixed="right">
                <template #default="{ row }">
                  <div class="ol-row-ops">
                    <el-button
                      v-if="canCancelBorrow(row)"
                      link
                      icon="RefreshLeft"
                      @click="handleCancelBorrow(row)"
                    >撤回</el-button>
                    <template v-if="isManager">
                      <el-button
                        v-if="row.status === 'SUBMITTED'"
                        link
                        type="success"
                        icon="CircleCheck"
                        @click="openBorrowReview(row, 'approve')"
                      >通过</el-button>
                      <el-button
                        v-if="row.status === 'SUBMITTED'"
                        link
                        type="danger"
                        icon="CircleClose"
                        @click="openBorrowReview(row, 'reject')"
                      >驳回</el-button>
                      <el-button
                        v-if="row.status === 'APPROVED'"
                        link
                        type="primary"
                        icon="Promotion"
                        @click="handleCheckout(row)"
                      >发放领用</el-button>
                      <el-button
                        v-if="row.status === 'BORROWED' || row.status === 'APPROVED'"
                        link
                        type="success"
                        @click="openBorrowReturn(row, 'INTACT')"
                      >完好归还</el-button>
                      <el-button
                        v-if="row.status === 'BORROWED' || row.status === 'APPROVED'"
                        link
                        type="danger"
                        @click="openBorrowReturn(row, 'ABNORMAL')"
                      >异常归还</el-button>
                    </template>
                  </div>
                </template>
              </el-table-column>
            </el-table>

            <div class="ol-table-foot">
              <span>共 {{ borrows.length }} 条借用记录，当前筛选显示 {{ filteredBorrows.length }} 条</span>
              <span class="ol-foot-hint">
                <el-icon><InfoFilled /></el-icon>
                {{ isManager ? '管理员可审批、发放领用并办理归还验收；异常归还会冻结设备并自动生成维修工单' : '仅展示你提交的借用申请；提交后由设备管理员审批与发放，待审批状态下可撤回' }}
              </span>
            </div>
          </el-tab-pane>

          <!-- ============================ 维修工单 ============================ -->
          <el-tab-pane name="tickets" lazy>
            <template #label>
              <span class="ol-tab-label">
                <el-icon><Tools /></el-icon>维修工单
                <span class="ol-tab-count" :class="{ 'is-alert': kpiPendingReview + kpiOpenTickets > 0 }">{{ tickets.length }}</span>
              </span>
            </template>

            <div class="ol-toolbar">
              <div class="ol-toolbar-left">
                <el-input
                  v-model="ticketQuery.keyword"
                  class="ol-search-input"
                  placeholder="搜索工单号 / 标题 / 设备 / 上报人"
                  clearable
                  prefix-icon="Search"
                />
                <el-select v-model="ticketQuery.status" class="ol-filter-select is-wide" placeholder="全部状态" clearable>
                  <el-option v-for="o in MAINTENANCE_STATUSES" :key="o.value" :label="o.label" :value="o.value" />
                </el-select>
                <el-checkbox v-if="isManager" v-model="ticketQuery.mineOnly" border>仅看我上报的</el-checkbox>
                <el-button
                  v-if="ticketQuery.keyword || ticketQuery.status || ticketQuery.mineOnly"
                  link
                  type="primary"
                  icon="RefreshLeft"
                  @click="resetTicketQuery"
                >清空筛选</el-button>
              </div>
              <div class="ol-toolbar-right">
                <el-button type="primary" icon="Plus" @click="openTicketDialog()">新建报修</el-button>
              </div>
            </div>

            <el-table
              :data="filteredTickets"
              v-loading="loading"
              row-key="id"
              stripe
              empty-text="暂无维修工单"
            >
              <el-table-column type="expand" width="40">
                <template #default="{ row }">
                  <div class="ol-expand">
                    <el-descriptions :column="2" border size="small">
                      <el-descriptions-item label="故障标题" :span="2">{{ row.title || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="故障描述" :span="2">
                        <div class="ol-pre-line">{{ row.faultDescription || '—' }}</div>
                      </el-descriptions-item>
                      <el-descriptions-item v-if="row.aiDiagnosis" label="AI 预诊断" :span="2">
                        <div class="ol-pre-line">{{ row.aiDiagnosis }}</div>
                      </el-descriptions-item>
                      <el-descriptions-item label="紧急程度">
                        <el-tag :type="tagTypeOf(MAINTENANCE_URGENCIES, row.urgency)" size="small" effect="light">
                          {{ row.urgencyLabel || labelOf(MAINTENANCE_URGENCIES, row.urgency) }}
                        </el-tag>
                      </el-descriptions-item>
                      <el-descriptions-item label="工单来源">{{ row.createdByAgent ? 'AI 助手代建（待管理员确认受理）' : '成员本人上报' }}</el-descriptions-item>
                      <el-descriptions-item label="上报人">{{ row.reporterName || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="上报时间">{{ formatDateTime(row.createdAt) }}</el-descriptions-item>
                      <el-descriptions-item label="受理人">{{ row.reviewedByName || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="受理时间">{{ formatDateTime(row.reviewedAt) }}</el-descriptions-item>
                      <el-descriptions-item label="指派维修人">{{ row.assigneeName || '—' }}</el-descriptions-item>
                      <el-descriptions-item label="修复完成时间">{{ formatDateTime(row.resolvedAt) }}</el-descriptions-item>
                      <el-descriptions-item label="验收关闭时间">{{ formatDateTime(row.closedAt) }}</el-descriptions-item>
                      <el-descriptions-item label="维修结果" :span="2">
                        <div class="ol-pre-line">{{ row.resolutionNote || '—' }}</div>
                      </el-descriptions-item>
                    </el-descriptions>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="工单" min-width="186">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <span class="ol-code">{{ row.ticketNo || shortId(row.id) }}</span>
                    <el-tag v-if="row.createdByAgent" size="small" type="primary" effect="plain" class="ol-inline-tag">AI 代建</el-tag>
                  </div>
                  <div class="ol-cell-sub">上报于 {{ formatDateTime(row.createdAt) }}</div>
                </template>
              </el-table-column>
              <el-table-column label="设备" min-width="170">
                <template #default="{ row }">
                  <div class="ol-cell-main ol-cell-name">{{ row.equipmentName || '—' }}</div>
                  <div class="ol-cell-sub"><span class="ol-code">{{ row.assetCode }}</span></div>
                </template>
              </el-table-column>
              <el-table-column label="故障标题" min-width="190">
                <template #default="{ row }">
                  <div class="ol-cell-main ol-cell-name">{{ row.title || '—' }}</div>
                  <div class="ol-cell-sub">
                    <el-tag :type="tagTypeOf(MAINTENANCE_URGENCIES, row.urgency)" size="small" effect="plain">
                      {{ row.urgencyLabel || labelOf(MAINTENANCE_URGENCIES, row.urgency) }}优先级
                    </el-tag>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="上报人" width="96">
                <template #default="{ row }">
                  <span class="ol-text">{{ row.reporterName || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="维修人" width="96">
                <template #default="{ row }">
                  <span class="ol-text">{{ row.assigneeName || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="128">
                <template #default="{ row }">
                  <el-tag :type="tagTypeOf(MAINTENANCE_STATUSES, row.status)" effect="light" size="small">
                    {{ row.statusLabel || labelOf(MAINTENANCE_STATUSES, row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="330" fixed="right">
                <template #default="{ row }">
                  <div class="ol-row-ops">
                    <template v-if="isManager">
                      <el-button
                        v-if="row.status === 'PENDING_REVIEW'"
                        link
                        type="success"
                        @click="openTicketReview(row, 'approve')"
                      >确认受理</el-button>
                      <el-button
                        v-if="row.status === 'PENDING_REVIEW'"
                        link
                        type="danger"
                        @click="openTicketReview(row, 'reject')"
                      >驳回</el-button>
                      <el-button
                        v-if="row.status === 'OPEN'"
                        link
                        type="primary"
                        icon="VideoPlay"
                        @click="handleStartTicket(row)"
                      >开始维修</el-button>
                      <el-button
                        v-if="row.status === 'OPEN' || row.status === 'IN_PROGRESS'"
                        link
                        type="primary"
                        @click="openTicketResolve(row)"
                      >提交修复结果</el-button>
                      <el-button
                        v-if="row.status === 'RESOLVED'"
                        link
                        type="success"
                        icon="CircleCheck"
                        @click="openTicketClose(row)"
                      >验收关闭</el-button>
                    </template>
                    <el-button
                      v-if="canUseAssistant"
                      link
                      type="primary"
                      icon="MagicStick"
                      @click="openCopilot({
                        businessType: 'MAINTENANCE',
                        businessId: row.id,
                        businessLabel: `${row.ticketNo || shortId(row.id)} · ${row.title || '维修工单'}`
                      })"
                    >AI 助手</el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>

            <div class="ol-table-foot">
              <span>共 {{ tickets.length }} 条工单，当前筛选显示 {{ filteredTickets.length }} 条</span>
              <span class="ol-foot-hint">
                <el-icon><InfoFilled /></el-icon>
                {{ isManager ? '管理员视图包含全部工单：可确认/驳回、开始维修、提交修复结果并验收关闭' : '仅展示你上报的维修工单；提交后进入待维修，进度以状态标签为准，可随时向 AI 助手咨询' }}
              </span>
            </div>
          </el-tab-pane>

          <!-- ============================ 耗材库存 ============================ -->
          <el-tab-pane name="consumables" lazy>
            <template #label>
              <span class="ol-tab-label">
                <el-icon><Goods /></el-icon>耗材库存
                <span class="ol-tab-count" :class="{ 'is-alert': kpiLowStock > 0 }">{{ consumables.length }}</span>
              </span>
            </template>

            <div class="ol-toolbar">
              <div class="ol-toolbar-left">
                <el-input
                  v-model="consumableQuery.keyword"
                  class="ol-search-input"
                  placeholder="搜索编码 / 名称 / 规格 / 位置"
                  clearable
                  prefix-icon="Search"
                />
                <el-checkbox v-model="consumableQuery.lowStockOnly" border>仅看低库存</el-checkbox>
                <el-button
                  v-if="consumableQuery.keyword || consumableQuery.lowStockOnly"
                  link
                  type="primary"
                  icon="RefreshLeft"
                  @click="resetConsumableQuery"
                >清空筛选</el-button>
              </div>
              <div class="ol-toolbar-right">
                <el-button icon="List" @click="openStockLogs()">库存流水</el-button>
                <el-button v-if="isManager" type="primary" icon="Plus" @click="openConsumableDialog()">
                  新增耗材
                </el-button>
              </div>
            </div>

            <el-table
              :data="filteredConsumables"
              v-loading="loading"
              row-key="id"
              stripe
              empty-text="暂无耗材库存记录"
            >
              <el-table-column label="耗材" min-width="220">
                <template #default="{ row }">
                  <div class="ol-cell-main">
                    <span class="ol-code">{{ row.itemCode }}</span>
                    <span class="ol-cell-name">{{ row.name }}</span>
                  </div>
                  <div v-if="row.specification || row.notes" class="ol-cell-sub">
                    <span v-if="row.specification">规格 {{ row.specification }}</span>
                    <span v-if="row.specification && row.notes"> · </span>
                    <span v-if="row.notes">{{ row.notes }}</span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="类别" width="108">
                <template #default="{ row }">
                  <el-tag type="info" effect="plain" size="small">{{ row.category || '—' }}</el-tag>
                </template>
              </el-table-column>
              <el-table-column label="当前库存" width="112">
                <template #default="{ row }">
                  <span class="ol-stock-num" :class="{ 'is-low': isLowStock(row) }">{{ row.quantity }}</span>
                  <span class="ol-stock-unit">{{ row.unit }}</span>
                </template>
              </el-table-column>
              <el-table-column label="安全库存" width="96">
                <template #default="{ row }">
                  <span class="ol-text">{{ row.safetyStock }} {{ row.unit }}</span>
                </template>
              </el-table-column>
              <el-table-column label="库存状态" width="100">
                <template #default="{ row }">
                  <el-tag :type="isLowStock(row) ? 'danger' : 'success'" size="small" effect="light">
                    {{ isLowStock(row) ? '库存偏低' : '库存充足' }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="存放位置" min-width="128">
                <template #default="{ row }">
                  <span class="ol-text">{{ row.location || '—' }}</span>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="226" fixed="right">
                <template #default="{ row }">
                  <div class="ol-row-ops">
                    <template v-if="isManager">
                      <el-button link type="success" @click="openStockDialog(row, 'INBOUND')">入库</el-button>
                      <el-button link type="warning" @click="openStockDialog(row, 'OUTBOUND')">出库</el-button>
                      <el-button link type="primary" @click="openStockDialog(row, 'ADJUSTMENT')">调整</el-button>
                      <el-button link type="primary" @click="openConsumableDialog(row)">编辑</el-button>
                    </template>
                    <el-button link icon="List" @click="openStockLogs(row)">流水</el-button>
                  </div>
                </template>
              </el-table-column>
            </el-table>

            <div class="ol-table-foot">
              <span>
                共 {{ consumables.length }} 种耗材，当前筛选显示 {{ filteredConsumables.length }} 种，低库存
                <span :class="lowStockList.length ? 'is-danger-text ol-strong' : ''">{{ lowStockList.length }}</span>
                种
              </span>
              <span class="ol-foot-hint">
                <el-icon><InfoFilled /></el-icon>
                {{ isManager ? '管理员可新增耗材并执行入库、出库与盘点调整；每次库存变动都会生成流水' : '耗材入库、出库与盘点调整由设备管理员操作；库存低于或等于安全库存时标记为偏低' }}
              </span>
            </div>
          </el-tab-pane>

          <!-- ============================ 统计报表 ============================ -->
          <el-tab-pane name="stats" lazy>
            <template #label>
              <span class="ol-tab-label">
                <el-icon><DataAnalysis /></el-icon>统计报表
              </span>
            </template>

            <div class="ol-stats-head">
              <div>
                <div class="ol-section-title">实验室设备运维概览</div>
                <div class="ol-section-sub">
                  统计口径：设备、耗材与维修完成率为全实验室汇总数据；借用单 / 工单状态明细按当前账号可见范围统计（管理员可见全部，普通成员仅本人）。
                </div>
              </div>
              <el-button icon="Refresh" :loading="loading" @click="refreshAll()">刷新统计</el-button>
            </div>

            <el-row :gutter="14" class="ol-stats-row">
              <el-col :xs="24" :md="12">
                <div class="ol-card">
                  <div class="ol-card-title">
                    <el-icon><Box /></el-icon>设备状态分布
                    <span class="ol-card-total">共 {{ kpiTotal }} 台</span>
                  </div>
                  <div v-for="item in statusDistribution" :key="item.value" class="ol-bar-row">
                    <div class="ol-bar-label">{{ item.label }}</div>
                    <div class="ol-bar-track">
                      <div class="ol-bar-fill" :style="{ width: item.percent + '%', background: item.color }" />
                    </div>
                    <div class="ol-bar-value">{{ item.count }}<span>台 · {{ item.percent }}%</span></div>
                  </div>
                </div>
              </el-col>
              <el-col :xs="24" :md="12">
                <div class="ol-card">
                  <div class="ol-card-title">
                    <el-icon><Histogram /></el-icon>设备类别分布
                    <span class="ol-card-total">{{ categoryDistribution.length }} 个类别</span>
                  </div>
                  <template v-if="categoryDistribution.length">
                    <div v-for="item in categoryDistribution" :key="item.label" class="ol-bar-row">
                      <div class="ol-bar-label" :title="item.label">{{ item.label }}</div>
                      <div class="ol-bar-track">
                        <div class="ol-bar-fill" :style="{ width: item.percent + '%', background: item.color }" />
                      </div>
                      <div class="ol-bar-value">{{ item.count }}<span>台 · {{ item.percent }}%</span></div>
                    </div>
                  </template>
                  <el-empty v-else :image-size="56" description="暂无设备类别数据" />
                </div>
              </el-col>
            </el-row>

            <el-row :gutter="14" class="ol-stats-row">
              <el-col :xs="24" :md="12">
                <div class="ol-card">
                  <div class="ol-card-title">
                    <el-icon><Trophy /></el-icon>借用热度 Top 设备
                    <span class="ol-card-total">按历史借用单数排序</span>
                  </div>
                  <template v-if="topBorrowed.length">
                    <div v-for="(item, idx) in topBorrowed" :key="item.equipmentId || idx" class="ol-rank-row">
                      <span class="ol-rank-index" :class="{ 'is-top': idx < 3 }">{{ idx + 1 }}</span>
                      <div class="ol-rank-main">
                        <div class="ol-rank-name">
                          <span class="ol-code">{{ item.assetCode }}</span>
                          <span class="ol-cell-name">{{ item.name }}</span>
                        </div>
                        <div class="ol-bar-track">
                          <div class="ol-bar-fill is-primary" :style="{ width: rankPercent(item.borrowCount) + '%' }" />
                        </div>
                      </div>
                      <span class="ol-rank-count">{{ item.borrowCount }} 次</span>
                    </div>
                  </template>
                  <el-empty v-else :image-size="56" description="暂无借用记录" />
                </div>
              </el-col>
              <el-col :xs="24" :md="12">
                <div class="ol-card">
                  <div class="ol-card-title">
                    <el-icon><Warning /></el-icon>低库存耗材
                    <span class="ol-card-total" :class="{ 'is-danger-text': lowStockList.length > 0 }">
                      {{ lowStockList.length }} 项待补充
                    </span>
                  </div>
                  <el-table v-if="lowStockList.length" :data="lowStockList" size="small" max-height="264">
                    <el-table-column label="耗材" min-width="150">
                      <template #default="{ row }">
                        <span class="ol-code">{{ row.itemCode }}</span>
                        <span class="ol-cell-name">{{ row.name }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="当前库存" width="96" align="right">
                      <template #default="{ row }">
                        <span class="is-danger-text ol-strong">{{ row.quantity }} {{ row.unit }}</span>
                      </template>
                    </el-table-column>
                    <el-table-column label="安全库存" width="96" align="right">
                      <template #default="{ row }">{{ row.safetyStock }} {{ row.unit }}</template>
                    </el-table-column>
                  </el-table>
                  <el-empty v-else :image-size="56" description="所有耗材库存充足" />
                </div>
              </el-col>
            </el-row>

            <el-row :gutter="14" class="ol-stats-row">
              <el-col :xs="24" :md="12">
                <div class="ol-card">
                  <div class="ol-card-title">
                    <el-icon><Tickets /></el-icon>{{ isManager ? '全部借用单状态' : '我的借用单状态' }}
                    <span class="ol-card-total">共 {{ borrows.length }} 单</span>
                  </div>
                  <div class="ol-chip-grid">
                    <div v-for="item in borrowStatusDistribution" :key="item.value" class="ol-chip">
                      <span class="ol-chip-label">{{ item.label }}</span>
                      <strong class="ol-chip-value">{{ item.count }}</strong>
                    </div>
                  </div>
                </div>
              </el-col>
              <el-col :xs="24" :md="12">
                <div class="ol-card">
                  <div class="ol-card-title">
                    <el-icon><Tools /></el-icon>{{ isManager ? '全部维修工单状态' : '我的维修工单状态' }}
                    <span class="ol-card-total">共 {{ tickets.length }} 单</span>
                  </div>
                  <div class="ol-chip-grid">
                    <div v-for="item in ticketStatusDistribution" :key="item.value" class="ol-chip">
                      <span class="ol-chip-label">{{ item.label }}</span>
                      <strong class="ol-chip-value">{{ item.count }}</strong>
                    </div>
                  </div>
                  <div class="ol-card-foot-note">
                    维修完成率（已验收关闭 / 有效工单）：<strong>{{ ticketRateText }}%</strong>
                  </div>
                </div>
              </el-col>
            </el-row>

            <div v-if="isManager" class="ol-card ol-audit-card">
              <div class="ol-card-title">
                <el-icon><Memo /></el-icon>设备操作审计
                <span class="ol-card-total">最近 {{ auditLogs.length }} 条</span>
                <el-button link type="primary" icon="Refresh" :loading="auditLoading" class="ol-card-action" @click="loadAuditLogs">
                  刷新
                </el-button>
              </div>
              <el-alert v-if="auditError" :title="auditError" type="error" :closable="false" show-icon class="ol-inline-alert" />
              <el-table :data="auditLogs" v-loading="auditLoading" size="small" max-height="360" empty-text="暂无操作审计记录">
                <el-table-column label="时间" width="164">
                  <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
                </el-table-column>
                <el-table-column label="操作人" width="104">
                  <template #default="{ row }">{{ row.operatorName || '系统' }}</template>
                </el-table-column>
                <el-table-column label="对象" width="100">
                  <template #default="{ row }">
                    <el-tag size="small" type="info" effect="plain">{{ auditTargetLabel(row.targetType) }}</el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="动作" width="120">
                  <template #default="{ row }">{{ auditActionLabel(row.action) }}</template>
                </el-table-column>
                <el-table-column label="详情" min-width="260" show-overflow-tooltip>
                  <template #default="{ row }">{{ row.detail || '—' }}</template>
                </el-table-column>
                <el-table-column label="对象 ID" width="112">
                  <template #default="{ row }">
                    <span class="ol-code" :title="row.targetId || ''">{{ shortId(row.targetId) }}</span>
                  </template>
                </el-table-column>
              </el-table>
            </div>
          </el-tab-pane>
        </el-tabs>
      </div>

      <!-- ============================ 设备详情抽屉 ============================ -->
      <el-drawer
        v-model="detail.visible"
        :size="detail.size"
        append-to-body
        destroy-on-close
        class="ol-detail-drawer"
      >
        <template #header>
          <div class="ol-detail-head">
            <span class="ol-detail-head-title">设备详情</span>
            <span v-if="detailEquipment" class="ol-detail-head-sub">
              <span class="ol-code">{{ detailEquipment.assetCode }}</span>
              <span class="ol-cell-name">{{ detailEquipment.name }}</span>
            </span>
          </div>
        </template>

        <div v-if="detail.loading" class="ol-detail-loading">
          <el-skeleton :rows="9" animated />
        </div>
        <el-result v-else-if="detail.error" icon="error" title="设备详情加载失败" :sub-title="detail.error">
          <template #extra>
            <el-button type="primary" icon="Refresh" @click="refreshDetail">重新加载</el-button>
          </template>
        </el-result>
        <template v-else-if="detail.data && detail.data.equipment">
          <div class="ol-detail-hero">
            <div>
              <div class="ol-detail-name">{{ detail.data.equipment.name }}</div>
              <div class="ol-detail-tags">
                <el-tag :type="tagTypeOf(EQUIPMENT_STATUSES, detail.data.equipment.status)" effect="light" size="small">
                  {{ detail.data.equipment.statusLabel || labelOf(EQUIPMENT_STATUSES, detail.data.equipment.status) }}
                </el-tag>
                <el-tag :type="tagTypeOf(EQUIPMENT_CATEGORIES, detail.data.equipment.category)" effect="plain" size="small">
                  {{ detail.data.equipment.categoryLabel || labelOf(EQUIPMENT_CATEGORIES, detail.data.equipment.category) }}
                </el-tag>
                <span class="ol-code">{{ detail.data.equipment.assetCode }}</span>
              </div>
            </div>
            <el-button size="small" icon="Refresh" :loading="detail.loading" @click="refreshDetail">刷新</el-button>
          </div>

          <el-descriptions :column="2" border size="small" class="ol-detail-desc">
            <el-descriptions-item label="型号">{{ detail.data.equipment.model || '—' }}</el-descriptions-item>
            <el-descriptions-item label="存放位置">{{ detail.data.equipment.location || '—' }}</el-descriptions-item>
            <el-descriptions-item label="保管人">{{ detail.data.equipment.custodianName || '—' }}</el-descriptions-item>
            <el-descriptions-item label="购入日期">{{ formatDate(detail.data.equipment.purchaseDate) }}</el-descriptions-item>
            <el-descriptions-item label="保修截止">
              {{ formatDate(detail.data.equipment.warrantyUntil) }}
              <el-tag
                v-if="detail.data.equipment.warrantyUntil && isWarrantyExpiring(detail.data.equipment.warrantyUntil)"
                type="warning"
                size="small"
                effect="light"
                class="ol-inline-tag"
              >已过期或临近到期</el-tag>
            </el-descriptions-item>
            <el-descriptions-item label="最近更新">{{ formatDateTime(detail.data.equipment.updatedAt) }}</el-descriptions-item>
          </el-descriptions>

          <div class="ol-detail-block">
            <div class="ol-detail-block-title">操作提示</div>
            <div class="ol-detail-text">{{ detail.data.equipment.manualHint || '暂未登记操作提示' }}</div>
          </div>
          <div class="ol-detail-block">
            <div class="ol-detail-block-title">规格参数</div>
            <div class="ol-detail-text">{{ detail.data.equipment.specs || '暂未登记规格参数' }}</div>
          </div>

          <div class="ol-detail-block">
            <div class="ol-detail-block-title">
              最近借用记录
              <span class="ol-detail-count">{{ (detail.data.recentBorrows || []).length }}</span>
            </div>
            <el-table v-if="(detail.data.recentBorrows || []).length" :data="detail.data.recentBorrows" size="small" row-key="id">
              <el-table-column label="借用人" min-width="86">
                <template #default="{ row }">{{ row.borrowerName || '—' }}</template>
              </el-table-column>
              <el-table-column label="预计归还" width="98">
                <template #default="{ row }">{{ formatDate(row.expectedReturnDate) }}</template>
              </el-table-column>
              <el-table-column label="状态" width="112">
                <template #default="{ row }">
                  <el-tag size="small" :type="tagTypeOf(BORROW_STATUSES, row.status)" effect="light">
                    {{ row.statusLabel || labelOf(BORROW_STATUSES, row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="提交时间" width="132">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
            </el-table>
            <div v-else class="ol-detail-empty">暂无借用记录</div>
          </div>

          <div class="ol-detail-block">
            <div class="ol-detail-block-title">
              最近维修工单
              <span class="ol-detail-count">{{ (detail.data.recentTickets || []).length }}</span>
            </div>
            <el-table v-if="(detail.data.recentTickets || []).length" :data="detail.data.recentTickets" size="small" row-key="id">
              <el-table-column label="工单标题" min-width="140" show-overflow-tooltip>
                <template #default="{ row }">{{ row.title || '—' }}</template>
              </el-table-column>
              <el-table-column label="紧急度" width="76">
                <template #default="{ row }">
                  <el-tag size="small" :type="tagTypeOf(MAINTENANCE_URGENCIES, row.urgency)" effect="plain">
                    {{ row.urgencyLabel || labelOf(MAINTENANCE_URGENCIES, row.urgency) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="状态" width="118">
                <template #default="{ row }">
                  <el-tag size="small" :type="tagTypeOf(MAINTENANCE_STATUSES, row.status)" effect="light">
                    {{ row.statusLabel || labelOf(MAINTENANCE_STATUSES, row.status) }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="上报时间" width="132">
                <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
              </el-table-column>
            </el-table>
            <div v-else class="ol-detail-empty">暂无维修工单</div>
          </div>

          <div class="ol-detail-block">
            <div class="ol-detail-block-title">
              操作日志
              <span class="ol-detail-count">{{ (detail.data.operationLogs || []).length }}</span>
            </div>
            <el-timeline v-if="(detail.data.operationLogs || []).length" class="ol-detail-timeline">
              <el-timeline-item
                v-for="log in detail.data.operationLogs"
                :key="log.id"
                :timestamp="formatDateTime(log.createdAt)"
                placement="top"
              >
                <div class="ol-timeline-title">
                  <span class="ol-timeline-op">{{ log.operatorName || '系统' }}</span>
                  <span class="ol-timeline-action">{{ auditTargetLabel(log.targetType) }} · {{ auditActionLabel(log.action) }}</span>
                </div>
                <div v-if="log.detail" class="ol-timeline-detail">{{ log.detail }}</div>
              </el-timeline-item>
            </el-timeline>
            <div v-else class="ol-detail-empty">暂无操作日志</div>
          </div>
        </template>
        <el-empty v-else description="暂无设备详情" />

        <template #footer>
          <div class="ol-detail-footer">
            <el-button @click="detail.visible = false">关闭</el-button>
            <el-button v-if="canUseAssistant && detailEquipment" type="primary" icon="MagicStick" @click="askAiFromDetail">
              向 AI 助手咨询此设备
            </el-button>
          </div>
        </template>
      </el-drawer>

      <!-- ============================ AI 运维助手抽屉 ============================ -->
      <el-drawer
        v-model="copilot.visible"
        :size="copilot.size"
        :with-header="false"
        append-to-body
        destroy-on-close
        class="ol-eq-copilot-drawer"
      >
        <AiCopilotPanel
          :session-id="copilot.sessionId"
          :business-type="copilot.businessType"
          :business-id="copilot.businessId"
          :business-label="copilot.businessLabel"
          height="100%"
          @mutated="onCopilotMutated"
        />
      </el-drawer>

      <!-- ============================ 设备新增/编辑弹窗 ============================ -->
      <el-dialog
        v-model="equipmentDialog.visible"
        :title="equipmentDialog.mode === 'edit' ? '编辑设备' : '新增设备'"
        width="min(700px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <el-form
          ref="equipmentFormRef"
          :model="equipmentForm"
          :rules="equipmentRules"
          label-width="92px"
          class="ol-form"
          @submit.prevent
        >
          <div class="ol-form-grid">
            <el-form-item label="设备编号" prop="assetCode">
              <el-input v-model="equipmentForm.assetCode" placeholder="如 EQ-DRONE-001" maxlength="64" clearable />
            </el-form-item>
            <el-form-item label="设备名称" prop="name">
              <el-input v-model="equipmentForm.name" placeholder="如 四旋翼无人机平台" maxlength="160" clearable />
            </el-form-item>
            <el-form-item label="设备类别" prop="category">
              <el-select v-model="equipmentForm.category" placeholder="请选择设备类别" style="width: 100%">
                <el-option v-for="o in EQUIPMENT_CATEGORIES" :key="o.value" :label="o.label" :value="o.value" />
              </el-select>
            </el-form-item>
            <el-form-item label="型号" prop="model">
              <el-input v-model="equipmentForm.model" placeholder="选填，如 Matrice 300 RTK" maxlength="120" clearable />
            </el-form-item>
            <el-form-item label="存放位置" prop="location">
              <el-input v-model="equipmentForm.location" placeholder="如 A 区 3 号机柜" maxlength="160" clearable />
            </el-form-item>
            <el-form-item label="保管人" prop="custodianName">
              <el-input v-model="equipmentForm.custodianName" placeholder="选填，设备保管责任人" maxlength="80" clearable />
            </el-form-item>
            <el-form-item label="购入日期" prop="purchaseDate">
              <el-date-picker
                v-model="equipmentForm.purchaseDate"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="选填"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="保修截止" prop="warrantyUntil">
              <el-date-picker
                v-model="equipmentForm.warrantyUntil"
                type="date"
                value-format="YYYY-MM-DD"
                placeholder="选填"
                style="width: 100%"
              />
            </el-form-item>
          </div>
          <el-form-item label="操作提示" prop="manualHint">
            <el-input
              v-model="equipmentForm.manualHint"
              placeholder="选填，如：开机前先接稳压电源，飞行前检查桨叶与电池电量"
              maxlength="240"
              clearable
            />
          </el-form-item>
          <el-form-item label="规格参数" prop="specs">
            <el-input
              v-model="equipmentForm.specs"
              type="textarea"
              :rows="3"
              placeholder="选填，主要参数、配件清单、注意事项等"
              maxlength="2000"
              show-word-limit
            />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="equipmentDialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="equipmentDialog.saving" @click="submitEquipment">
            {{ equipmentDialog.mode === 'edit' ? '保存修改' : '确认新增' }}
          </el-button>
        </template>
      </el-dialog>

      <!-- ============================ 借用申请弹窗 ============================ -->
      <el-dialog
        v-model="borrowDialog.visible"
        title="申请借用设备"
        width="min(600px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <el-form
          ref="borrowFormRef"
          :model="borrowForm"
          :rules="borrowRules"
          label-width="100px"
          class="ol-form"
          @submit.prevent
        >
          <el-form-item label="借用设备" prop="equipmentId">
            <el-select
              v-model="borrowForm.equipmentId"
              filterable
              placeholder="请选择在库可借的设备"
              style="width: 100%"
            >
              <el-option
                v-for="e in availableEquipments"
                :key="e.id"
                :label="`${e.assetCode} · ${e.name}`"
                :value="e.id"
              >
                <div class="ol-eq-option">
                  <span>{{ e.assetCode }} · {{ e.name }}</span>
                  <span class="ol-eq-option-meta">{{ e.location }}</span>
                </div>
              </el-option>
            </el-select>
            <div v-if="!availableEquipments.length" class="ol-form-tip">
              当前没有在库可借的设备，可稍后刷新或联系设备管理员。
            </div>
          </el-form-item>
          <div v-if="borrowTarget" class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ borrowTarget.assetCode }}</span>
              <span class="ol-cell-name">{{ borrowTarget.name }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <el-tag size="small" type="success" effect="light">{{ borrowTarget.statusLabel || '在库可借' }}</el-tag>
              <span>{{ borrowTarget.location }}<template v-if="borrowTarget.custodianName"> · 保管人 {{ borrowTarget.custodianName }}</template></span>
            </div>
          </div>
          <el-form-item label="借用用途" prop="purpose">
            <el-input
              v-model="borrowForm.purpose"
              type="textarea"
              :rows="3"
              placeholder="请说明使用场景、项目或课程，便于管理员审批"
              maxlength="500"
              show-word-limit
            />
          </el-form-item>
          <el-form-item label="预计归还日期" prop="expectedReturnDate">
            <el-date-picker
              v-model="borrowForm.expectedReturnDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="请选择预计归还日期"
              :disabled-date="disabledPastDate"
              style="width: 100%"
            />
          </el-form-item>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="提交后进入「待审批」，管理员通过后请到管理员处领用；请按时归还，逾期记录会在借用列表中高亮。"
          />
        </el-form>
        <template #footer>
          <el-button @click="borrowDialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="borrowDialog.saving" @click="submitBorrow">提交借用申请</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 借用审批弹窗 ============================ -->
      <el-dialog
        v-model="borrowReview.visible"
        :title="borrowReview.mode === 'approve' ? '通过借用申请' : '驳回借用申请'"
        width="min(580px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <template v-if="borrowReview.borrow">
          <div class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ borrowReview.borrow.requestNo || shortId(borrowReview.borrow.id) }}</span>
              <span class="ol-cell-name">{{ borrowReview.borrow.equipmentName }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <span>借用人 {{ borrowReview.borrow.borrowerName || '—' }}</span>
              <el-tag size="small" type="warning" effect="light">待审批</el-tag>
            </div>
          </div>
          <div class="ol-review-detail">
            <div class="ol-review-row">
              <span class="ol-review-label">借用用途</span>
              <span class="ol-review-value">{{ borrowReview.borrow.purpose || '—' }}</span>
            </div>
            <div class="ol-review-row">
              <span class="ol-review-label">预计归还</span>
              <span class="ol-review-value">{{ formatDate(borrowReview.borrow.expectedReturnDate) }}</span>
            </div>
          </div>
          <el-form label-width="84px" class="ol-form" @submit.prevent>
            <el-form-item
              :label="borrowReview.mode === 'approve' ? '审批意见' : '驳回原因'"
              :required="borrowReview.mode === 'reject'"
            >
              <el-input
                v-model="borrowReview.comment"
                type="textarea"
                :rows="3"
                :maxlength="500"
                show-word-limit
                :placeholder="borrowReview.mode === 'approve' ? '选填，例如：同意借用，请按时归还' : '必填，请说明驳回原因'"
              />
            </el-form-item>
          </el-form>
          <el-alert
            v-if="borrowReview.mode === 'approve'"
            type="info"
            :closable="false"
            show-icon
            title="通过后设备将预留给借用人（状态变为借出中），待管理员确认「发放领用」后借用单进入已领用。"
          />
          <el-alert
            v-else
            type="warning"
            :closable="false"
            show-icon
            title="驳回后借用申请关闭，借用人可重新发起申请。"
          />
        </template>
        <template #footer>
          <el-button @click="borrowReview.visible = false">取消</el-button>
          <el-button
            :type="borrowReview.mode === 'approve' ? 'primary' : 'danger'"
            :loading="borrowReview.saving"
            @click="submitBorrowReview"
          >{{ borrowReview.mode === 'approve' ? '确认通过' : '确认驳回' }}</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 归还验收弹窗 ============================ -->
      <el-dialog
        v-model="borrowReturn.visible"
        :title="borrowReturn.condition === 'ABNORMAL' ? '异常归还验收' : '完好归还验收'"
        width="min(580px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <template v-if="borrowReturn.borrow">
          <div class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ borrowReturn.borrow.assetCode }}</span>
              <span class="ol-cell-name">{{ borrowReturn.borrow.equipmentName }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <span>借用人 {{ borrowReturn.borrow.borrowerName || '—' }}</span>
              <span>预计归还 {{ formatDate(borrowReturn.borrow.expectedReturnDate) }}</span>
            </div>
          </div>
          <el-alert
            v-if="borrowReturn.condition === 'ABNORMAL'"
            type="warning"
            :closable="false"
            show-icon
            title="异常归还将冻结设备并自动生成一条高优先级维修工单，请如实填写异常描述。"
            class="ol-inline-alert"
          />
          <el-form label-width="84px" class="ol-form" @submit.prevent>
            <el-form-item label="验收结果" required>
              <el-radio-group v-model="borrowReturn.condition">
                <el-radio-button value="INTACT">完好归还</el-radio-button>
                <el-radio-button value="ABNORMAL">异常需维修</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item
              :label="borrowReturn.condition === 'ABNORMAL' ? '异常描述' : '验收备注'"
              :required="borrowReturn.condition === 'ABNORMAL'"
            >
              <el-input
                v-model="borrowReturn.note"
                type="textarea"
                :rows="3"
                :maxlength="500"
                show-word-limit
                :placeholder="borrowReturn.condition === 'ABNORMAL'
                  ? '必填，请描述异常现象，例如：桨叶断裂、云台无法自检'
                  : '选填，例如：外观与功能正常'"
              />
            </el-form-item>
          </el-form>
        </template>
        <template #footer>
          <el-button @click="borrowReturn.visible = false">取消</el-button>
          <el-button
            :type="borrowReturn.condition === 'ABNORMAL' ? 'danger' : 'primary'"
            :loading="borrowReturn.saving"
            @click="submitBorrowReturn"
          >{{ borrowReturn.condition === 'ABNORMAL' ? '确认异常归还' : '确认完好归还' }}</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 报修工单弹窗 ============================ -->
      <el-dialog
        v-model="ticketDialog.visible"
        title="提交报修工单"
        width="min(640px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <el-form
          ref="ticketFormRef"
          :model="ticketForm"
          :rules="ticketRules"
          label-width="92px"
          class="ol-form"
          @submit.prevent
        >
          <el-form-item label="报修设备" prop="equipmentId">
            <el-select
              v-model="ticketForm.equipmentId"
              filterable
              placeholder="请选择需要报修的设备"
              style="width: 100%"
            >
              <el-option
                v-for="e in repairableEquipments"
                :key="e.id"
                :label="`${e.assetCode} · ${e.name}`"
                :value="e.id"
              >
                <div class="ol-eq-option">
                  <span>{{ e.assetCode }} · {{ e.name }}</span>
                  <span class="ol-eq-option-meta">{{ e.statusLabel || labelOf(EQUIPMENT_STATUSES, e.status) }}</span>
                </div>
              </el-option>
            </el-select>
            <div v-if="!repairableEquipments.length" class="ol-form-tip">
              暂无可报修设备（已报废设备不能创建维修工单）。
            </div>
          </el-form-item>
          <el-form-item label="故障标题" prop="title">
            <el-input
              v-model="ticketForm.title"
              placeholder="一句话概括故障，如：云台开机后无法自检"
              maxlength="180"
              show-word-limit
              clearable
            />
          </el-form-item>
          <el-form-item label="紧急程度" prop="urgency">
            <el-radio-group v-model="ticketForm.urgency">
              <el-radio-button v-for="o in MAINTENANCE_URGENCIES" :key="o.value" :value="o.value">
                {{ o.label }}
              </el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-form-item label="故障描述" prop="faultDescription">
            <el-input
              v-model="ticketForm.faultDescription"
              type="textarea"
              :rows="4"
              placeholder="请描述故障现象、出现频率、已尝试的排查步骤等"
              maxlength="4000"
              show-word-limit
            />
          </el-form-item>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="提交后工单进入待维修；如需更快的排查建议，可在提交后点击工单行的「AI 助手」获取诊断建议。"
          />
        </el-form>
        <template #footer>
          <el-button @click="ticketDialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="ticketDialog.saving" @click="submitTicket">提交报修工单</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 工单受理/驳回弹窗 ============================ -->
      <el-dialog
        v-model="ticketReview.visible"
        :title="ticketReview.mode === 'approve' ? '确认受理维修工单' : '驳回维修工单'"
        width="min(580px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <template v-if="ticketReview.ticket">
          <div class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ ticketReview.ticket.ticketNo || shortId(ticketReview.ticket.id) }}</span>
              <span class="ol-cell-name">{{ ticketReview.ticket.equipmentName }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <el-tag size="small" :type="tagTypeOf(MAINTENANCE_URGENCIES, ticketReview.ticket.urgency)" effect="light">
                {{ ticketReview.ticket.urgencyLabel || labelOf(MAINTENANCE_URGENCIES, ticketReview.ticket.urgency) }}优先级
              </el-tag>
              <el-tag size="small" type="warning" effect="light">待确认</el-tag>
            </div>
          </div>
          <div class="ol-review-detail">
            <div class="ol-review-row">
              <span class="ol-review-label">故障标题</span>
              <span class="ol-review-value ol-strong">{{ ticketReview.ticket.title || '—' }}</span>
            </div>
            <div class="ol-review-row">
              <span class="ol-review-label">故障描述</span>
              <span class="ol-review-value ol-pre-line">{{ ticketReview.ticket.faultDescription || '—' }}</span>
            </div>
            <div class="ol-review-row">
              <span class="ol-review-label">上报人</span>
              <span class="ol-review-value">{{ ticketReview.ticket.reporterName || '—' }} · {{ formatDateTime(ticketReview.ticket.createdAt) }}</span>
            </div>
            <div v-if="ticketReview.ticket.aiDiagnosis" class="ol-review-row">
              <span class="ol-review-label">AI 预诊断</span>
              <span class="ol-review-value ol-pre-line">{{ ticketReview.ticket.aiDiagnosis }}</span>
            </div>
          </div>
          <el-form label-width="96px" class="ol-form" @submit.prevent>
            <el-form-item
              :label="ticketReview.mode === 'approve' ? '受理意见' : '驳回原因'"
              :required="ticketReview.mode === 'reject'"
            >
              <el-input
                v-model="ticketReview.comment"
                type="textarea"
                :rows="3"
                :maxlength="500"
                show-word-limit
                :placeholder="ticketReview.mode === 'approve' ? '选填，例如：确认受理，安排维修' : '必填，请说明驳回原因'"
              />
            </el-form-item>
            <el-form-item v-if="ticketReview.mode === 'approve'" label="指派维修人">
              <el-input
                v-model="ticketReview.assigneeUsername"
                placeholder="选填：维修人用户名；留空则默认由开始维修的操作人认领"
                maxlength="64"
                clearable
              />
            </el-form-item>
          </el-form>
          <el-alert
            v-if="ticketReview.mode === 'approve'"
            type="info"
            :closable="false"
            show-icon
            title="受理后工单进入「待维修」，设备保持维修冻结；若设备当前仍在库，将同时变更为维修中。"
          />
          <el-alert
            v-else
            type="warning"
            :closable="false"
            show-icon
            title="驳回后工单关闭；若设备因该工单被冻结且无其他进行中工单，将恢复可用（以服务端计算为准）。"
          />
        </template>
        <template #footer>
          <el-button @click="ticketReview.visible = false">取消</el-button>
          <el-button
            :type="ticketReview.mode === 'approve' ? 'primary' : 'danger'"
            :loading="ticketReview.saving"
            @click="submitTicketReview"
          >{{ ticketReview.mode === 'approve' ? '确认受理' : '确认驳回' }}</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 提交修复结果弹窗 ============================ -->
      <el-dialog
        v-model="ticketResolve.visible"
        title="提交修复结果"
        width="min(640px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <template v-if="ticketResolve.ticket">
          <div class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ ticketResolve.ticket.ticketNo || shortId(ticketResolve.ticket.id) }}</span>
              <span class="ol-cell-name">{{ ticketResolve.ticket.title }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <span>{{ ticketResolve.ticket.equipmentName }}</span>
              <el-tag size="small" :type="tagTypeOf(MAINTENANCE_STATUSES, ticketResolve.ticket.status)" effect="light">
                {{ ticketResolve.ticket.statusLabel || labelOf(MAINTENANCE_STATUSES, ticketResolve.ticket.status) }}
              </el-tag>
            </div>
          </div>
          <el-form label-width="100px" class="ol-form" @submit.prevent>
            <el-form-item label="维修结果说明" required>
              <el-input
                v-model="ticketResolve.resolutionNote"
                type="textarea"
                :rows="4"
                placeholder="请说明故障原因、处理方式与验证结果"
                maxlength="2000"
                show-word-limit
              />
            </el-form-item>
            <el-form-item label="领用耗材">
              <div class="ol-resolve-consumable">
                <el-select
                  v-model="ticketResolve.consumableId"
                  clearable
                  filterable
                  placeholder="不使用耗材（选填）"
                  style="flex: 1; min-width: 0"
                  @change="onResolveConsumableChange"
                >
                  <el-option
                    v-for="c in consumables"
                    :key="c.id"
                    :label="`${c.name}（${c.specification || c.category} · 库存 ${c.quantity} ${c.unit}）`"
                    :value="c.id"
                    :disabled="Number(c.quantity) <= 0"
                  />
                </el-select>
                <el-input-number
                  v-model="ticketResolve.consumableQuantity"
                  :min="1"
                  :max="resolveMaxQuantity"
                  :step="1"
                  step-strictly
                  :precision="0"
                  :disabled="!ticketResolve.consumableId"
                  controls-position="right"
                  style="width: 132px"
                />
              </div>
              <div class="ol-form-tip">
                选择耗材后将在提交修复结果时自动生成一条「维修领用」出库流水；不选则仅登记维修结果。
              </div>
              <div
                v-if="selectedResolveConsumable"
                class="ol-form-tip"
                :class="{ 'is-danger-text ol-strong': Number(ticketResolve.consumableQuantity) > Number(selectedResolveConsumable.quantity) }"
              >
                当前库存 {{ selectedResolveConsumable.quantity }} {{ selectedResolveConsumable.unit }}，领用后剩余
                {{ Math.max(0, Number(selectedResolveConsumable.quantity) - (Number(ticketResolve.consumableQuantity) || 0)) }}
                {{ selectedResolveConsumable.unit }}
              </div>
            </el-form-item>
          </el-form>
          <el-alert
            type="info"
            :closable="false"
            show-icon
            title="提交后工单进入「已修复待验收」，设备仍保持维修冻结，需管理员验收关闭后恢复可用。"
          />
        </template>
        <template #footer>
          <el-button @click="ticketResolve.visible = false">取消</el-button>
          <el-button type="primary" :loading="ticketResolve.saving" @click="submitTicketResolve">提交修复结果</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 验收关闭弹窗 ============================ -->
      <el-dialog
        v-model="ticketClose.visible"
        title="验收关闭维修工单"
        width="min(580px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <template v-if="ticketClose.ticket">
          <div class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ ticketClose.ticket.ticketNo || shortId(ticketClose.ticket.id) }}</span>
              <span class="ol-cell-name">{{ ticketClose.ticket.equipmentName }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <span>{{ ticketClose.ticket.title }}</span>
              <el-tag size="small" type="success" effect="light">已修复待验收</el-tag>
            </div>
          </div>
          <div class="ol-review-detail">
            <div class="ol-review-row">
              <span class="ol-review-label">维修人</span>
              <span class="ol-review-value">{{ ticketClose.ticket.assigneeName || '—' }}</span>
            </div>
            <div class="ol-review-row">
              <span class="ol-review-label">修复结果</span>
              <span class="ol-review-value ol-pre-line">{{ ticketClose.ticket.resolutionNote || '—' }}</span>
            </div>
          </div>
          <el-alert
            type="success"
            :closable="false"
            show-icon
            title="验收通过后工单关闭；若设备无其他进行中的工单，将自动恢复为「在库可借」。"
            class="ol-inline-alert"
          />
          <el-form label-width="84px" class="ol-form" @submit.prevent>
            <el-form-item label="验收备注">
              <el-input
                v-model="ticketClose.note"
                type="textarea"
                :rows="3"
                maxlength="1000"
                show-word-limit
                placeholder="选填，例如：功能验证正常，予以验收"
              />
            </el-form-item>
          </el-form>
        </template>
        <template #footer>
          <el-button @click="ticketClose.visible = false">取消</el-button>
          <el-button type="success" :loading="ticketClose.saving" @click="submitTicketClose">确认验收关闭</el-button>
        </template>
      </el-dialog>

      <!-- ============================ 耗材新增/编辑弹窗 ============================ -->
      <el-dialog
        v-model="consumableDialog.visible"
        :title="consumableDialog.mode === 'edit' ? '编辑耗材信息' : '新增耗材'"
        width="min(660px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <el-alert
          v-if="consumableDialog.mode === 'edit'"
          type="info"
          :closable="false"
          show-icon
          title="库存数量不在此处修改：请通过「入库 / 出库 / 盘点调整」操作变更并自动留痕。"
          class="ol-inline-alert"
        />
        <el-form
          ref="consumableFormRef"
          :model="consumableForm"
          :rules="consumableRules"
          label-width="92px"
          class="ol-form"
          @submit.prevent
        >
          <div class="ol-form-grid">
            <el-form-item label="耗材编码" prop="itemCode">
              <el-input
                v-model="consumableForm.itemCode"
                :disabled="consumableDialog.mode === 'edit'"
                placeholder="选填；留空保存时自动生成唯一编码，手填将自动转大写"
                maxlength="64"
                clearable
              />
            </el-form-item>
            <el-form-item label="耗材名称" prop="name">
              <el-input v-model="consumableForm.name" placeholder="如 18650 锂电池" maxlength="160" clearable />
            </el-form-item>
            <el-form-item label="规格型号" prop="specification">
              <el-input v-model="consumableForm.specification" placeholder="选填，如 3.7V 3000mAh" maxlength="160" clearable />
            </el-form-item>
            <el-form-item label="耗材类别" prop="category">
              <el-select
                v-model="consumableForm.category"
                filterable
                allow-create
                default-first-option
                placeholder="选择或输入类别"
                style="width: 100%"
              >
                <el-option v-for="c in CONSUMABLE_CATEGORIES" :key="c" :label="c" :value="c" />
              </el-select>
            </el-form-item>
            <el-form-item label="计量单位" prop="unit">
              <el-select
                v-model="consumableForm.unit"
                filterable
                allow-create
                default-first-option
                placeholder="选择或输入单位"
                style="width: 100%"
              >
                <el-option v-for="u in UNIT_OPTIONS" :key="u" :label="u" :value="u" />
              </el-select>
            </el-form-item>
            <el-form-item label="存放位置" prop="location">
              <el-input v-model="consumableForm.location" placeholder="如 耗材柜 A2 层" maxlength="160" clearable />
            </el-form-item>
            <el-form-item v-if="consumableDialog.mode === 'create'" label="初始库存" prop="quantity">
              <el-input-number
                v-model="consumableForm.quantity"
                :min="0"
                :step="1"
                step-strictly
                :precision="0"
                controls-position="right"
                style="width: 100%"
              />
            </el-form-item>
            <el-form-item label="安全库存" prop="safetyStock">
              <div class="ol-field-stack">
                <el-input-number
                  v-model="consumableForm.safetyStock"
                  :min="0"
                  :step="1"
                  step-strictly
                  :precision="0"
                  controls-position="right"
                  style="width: 100%"
                />
                <div class="ol-form-tip">库存低于或等于安全库存时标记为低库存。</div>
              </div>
            </el-form-item>
          </div>
          <el-form-item label="备注" prop="notes">
            <el-input
              v-model="consumableForm.notes"
              type="textarea"
              :rows="2"
              placeholder="选填，如适用设备、采购渠道、注意事项"
              maxlength="500"
              show-word-limit
            />
          </el-form-item>
          <div v-if="consumableDialog.mode === 'create'" class="ol-form-tip ol-form-tip-block">
            初始库存大于 0 时，系统会自动生成一条「初始建档入库」流水，便于后续核对。
          </div>
        </el-form>
        <template #footer>
          <el-button @click="consumableDialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="consumableDialog.saving" @click="submitConsumable">
            {{ consumableDialog.mode === 'edit' ? '保存修改' : '确认新增' }}
          </el-button>
        </template>
      </el-dialog>

      <!-- ============================ 库存变动弹窗 ============================ -->
      <el-dialog
        v-model="stockDialog.visible"
        :title="stockDialogTitle"
        width="min(580px, 94vw)"
        append-to-body
        :close-on-click-modal="false"
      >
        <template v-if="stockDialog.consumable">
          <div class="ol-dialog-info">
            <div>
              <span class="ol-code">{{ stockDialog.consumable.itemCode }}</span>
              <span class="ol-cell-name">{{ stockDialog.consumable.name }}</span>
            </div>
            <div class="ol-dialog-info-meta">
              <span>当前库存 <strong>{{ stockDialog.consumable.quantity }} {{ stockDialog.consumable.unit }}</strong></span>
              <span>安全库存 {{ stockDialog.consumable.safetyStock }} {{ stockDialog.consumable.unit }}</span>
            </div>
          </div>
          <el-form label-width="92px" class="ol-form" @submit.prevent>
            <el-form-item label="变动类型" required>
              <el-radio-group v-model="stockDialog.logType">
                <el-radio-button v-for="o in STOCK_ADJUST_OPTIONS" :key="o.value" :value="o.value">
                  {{ o.label }}
                </el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="变动数量" required>
              <div class="ol-field-stack">
                <el-input-number
                  v-model="stockDialog.quantity"
                  :min="1"
                  :step="1"
                  step-strictly
                  :precision="0"
                  controls-position="right"
                  style="width: 180px"
                />
                <div class="ol-form-tip ol-stock-preview" :class="{ 'is-danger-text ol-strong': stockInsufficient }">
                  <template v-if="stockInsufficient">
                    库存不足：当前仅剩 {{ stockDialog.consumable.quantity }} {{ stockDialog.consumable.unit }}，无法出库
                    {{ Math.abs(stockDelta) }} {{ stockDialog.consumable.unit }}
                  </template>
                  <template v-else>
                    变动后库存：<strong>{{ stockAfter }} {{ stockDialog.consumable.unit }}</strong>
                    （{{ stockDelta > 0 ? '+' : '' }}{{ stockDelta }} {{ stockDialog.consumable.unit }}）
                  </template>
                </div>
              </div>
            </el-form-item>
            <el-form-item label="变动原因" required>
              <el-input
                v-model="stockDialog.reason"
                type="textarea"
                :rows="2"
                :placeholder="stockReasonPlaceholder"
                maxlength="500"
                show-word-limit
              />
            </el-form-item>
            <el-alert
              v-if="stockDialog.logType === 'ADJUSTMENT'"
              type="info"
              :closable="false"
              show-icon
              title="盘点调整按正数盘盈入库处理；若盘点数量少于账面库存（盘亏），请使用「出库」并填写盘点原因。"
            />
          </el-form>
        </template>
        <template #footer>
          <el-button @click="stockDialog.visible = false">取消</el-button>
          <el-button type="primary" :loading="stockDialog.saving" :disabled="stockInsufficient" @click="submitStock">
            确认{{ stockActionWord }}
          </el-button>
        </template>
      </el-dialog>

      <!-- ============================ 耗材库存流水弹窗 ============================ -->
      <el-dialog
        v-model="stockLogsDialog.visible"
        title="耗材库存流水"
        width="min(1020px, 96vw)"
        append-to-body
      >
        <div class="ol-toolbar">
          <div class="ol-toolbar-left">
            <el-select
              v-model="stockLogsDialog.consumableId"
              class="ol-filter-select is-wide"
              placeholder="全部耗材"
              clearable
              filterable
              @change="onStockLogFilterChange"
            >
              <el-option
                v-for="c in consumables"
                :key="c.id"
                :label="`${c.itemCode} · ${c.name}`"
                :value="c.id"
              />
            </el-select>
            <span class="ol-toolbar-note">最近 {{ stockLogsDialog.logs.length }} 条流水（服务端最多返回 100 条）</span>
          </div>
          <div class="ol-toolbar-right">
            <el-button icon="Refresh" :loading="stockLogsDialog.loading" @click="onStockLogFilterChange">刷新</el-button>
          </div>
        </div>
        <el-alert
          v-if="stockLogsDialog.error"
          :title="stockLogsDialog.error"
          type="error"
          :closable="false"
          show-icon
          class="ol-inline-alert"
        />
        <el-table
          :data="stockLogsDialog.logs"
          v-loading="stockLogsDialog.loading"
          size="small"
          max-height="420"
          row-key="id"
          empty-text="暂无库存流水"
        >
          <el-table-column label="时间" width="150">
            <template #default="{ row }">{{ formatDateTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="耗材" min-width="190">
            <template #default="{ row }">
              <span class="ol-code">{{ row.itemCode }}</span>
              <span class="ol-cell-name">{{ row.consumableName }}</span>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="108">
            <template #default="{ row }">
              <el-tag size="small" :type="tagTypeOf(STOCK_LOG_TYPES, row.logType)" effect="light">
                {{ row.logTypeLabel || labelOf(STOCK_LOG_TYPES, row.logType) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="变动" width="84" align="right">
            <template #default="{ row }">
              <span class="ol-delta" :class="deltaClass(row.deltaQuantity)">{{ formatDelta(row.deltaQuantity) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="变动后库存" width="100" align="right">
            <template #default="{ row }">{{ row.balanceAfter ?? '—' }}</template>
          </el-table-column>
          <el-table-column label="操作人" width="96">
            <template #default="{ row }">{{ row.operatorName || '—' }}</template>
          </el-table-column>
          <el-table-column label="关联工单" width="112">
            <template #default="{ row }">
              <span class="ol-code" :title="row.relatedTicketId || ''">{{ row.relatedTicketId ? shortId(row.relatedTicketId) : '—' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="原因" min-width="170" show-overflow-tooltip>
            <template #default="{ row }">{{ row.reason || '—' }}</template>
          </el-table-column>
        </el-table>
      </el-dialog>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import AiCopilotPanel from '../components/AiCopilotPanel.vue'
import {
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
} from '@/api/openlims/equipment'
import {
  openLimsAccount,
  ensureOpenLimsSession,
  canManageEquipment,
  canAccessEquipment,
  canUseAi,
  isForbiddenError
} from '@/api/openlims/request'
import {
  EQUIPMENT_CATEGORIES,
  EQUIPMENT_STATUSES,
  BORROW_STATUSES,
  RETURN_CONDITIONS,
  MAINTENANCE_STATUSES,
  MAINTENANCE_URGENCIES,
  STOCK_LOG_TYPES,
  CONSUMABLE_CATEGORIES,
  labelOf,
  tagTypeOf,
  formatDateTime,
  formatDate,
  dateAfterDays
} from '../utils/dict'

/* ============================================================
 * 常量与展示映射
 * ============================================================ */

const UNIT_OPTIONS = ['个', '支', '瓶', '盒', '包', '卷', '套', '片', '米', '千克', '对', '张']

/** 手工调整库存时可选的动作（维修领用由工单解决流程自动产生） */
const STOCK_ADJUST_OPTIONS = [
  { value: 'INBOUND', label: '入库' },
  { value: 'OUTBOUND', label: '出库' },
  { value: 'ADJUSTMENT', label: '盘点调整（盘盈）' }
]

const STOCK_ACTION_WORDS = { INBOUND: '入库', OUTBOUND: '出库', ADJUSTMENT: '调整' }

const STOCK_REASON_PLACEHOLDERS = {
  INBOUND: '例如：采购入库 / 捐赠入库 / 盘点盘盈',
  OUTBOUND: '例如：成员领用 / 报废出库 / 盘点盘亏',
  ADJUSTMENT: '例如：季度盘点盘盈入库'
}

const STATUS_BAR_COLORS = {
  AVAILABLE: 'var(--el-color-success)',
  BORROWED: 'var(--el-color-warning)',
  MAINTENANCE: 'var(--el-color-danger)',
  SCRAPPED: 'var(--el-color-info)'
}

const CATEGORY_BAR_COLORS = [
  'var(--el-color-primary)',
  'var(--el-color-success)',
  'var(--el-color-warning)',
  'var(--el-color-danger)',
  '#8b5cf6',
  'var(--el-color-info)'
]

const AUDIT_TARGET_LABELS = {
  EQUIPMENT: '设备',
  BORROW: '借用单',
  BORROWING: '借用单',
  TICKET: '维修工单',
  MAINTENANCE: '维修工单',
  CONSUMABLE: '耗材',
  STOCK: '耗材库存',
  STOCK_LOG: '耗材流水'
}

const AUDIT_ACTION_LABELS = {
  CREATE: '新增',
  UPDATE: '更新',
  EDIT: '编辑',
  DELETE: '删除',
  SCRAP: '报废',
  SUBMIT: '提交',
  APPLY: '申请',
  APPROVE: '通过',
  REJECT: '驳回',
  CANCEL: '撤回',
  CHECKOUT: '发放领用',
  CHECKOUT_BORROW: '发放领用',
  RETURN: '归还验收',
  START: '开始维修',
  RESOLVE: '提交修复结果',
  CLOSE: '验收关闭',
  INBOUND: '入库',
  OUTBOUND: '出库',
  ADJUST: '盘点调整',
  ADJUST_STOCK: '盘点调整',
  MAINTENANCE_USE: '维修领用',
  CREATE_BORROW: '提交借用申请',
  CREATE_TICKET: '提交报修工单',
  CREATE_EQUIPMENT: '新增设备',
  UPDATE_EQUIPMENT: '更新设备',
  SCRAP_EQUIPMENT: '报废设备',
  CREATE_CONSUMABLE: '新增耗材',
  UPDATE_CONSUMABLE: '编辑耗材'
}

/* ============================================================
 * 基础工具
 * ============================================================ */

function trimmed(value) {
  return typeof value === 'string' ? value.trim() : ''
}

function shortId(value) {
  if (value === null || value === undefined || value === '') return '—'
  const text = String(value)
  return text.length > 10 ? `${text.slice(0, 8)}…` : text
}

function statNum(value, fallback) {
  if (value === null || value === undefined || value === '') return fallback
  const n = Number(value)
  return Number.isFinite(n) ? n : fallback
}

function percentOf(part, whole) {
  if (!whole || whole <= 0) return 0
  return Math.round((part / whole) * 1000) / 10
}

function isLowStock(item) {
  if (!item) return false
  if (typeof item.lowStock === 'boolean') return item.lowStock
  return Number(item.quantity) <= Number(item.safetyStock)
}

function isWarrantyExpiring(dateStr) {
  if (!dateStr) return false
  // 已过期或 30 天内到期
  return String(dateStr) <= dateAfterDays(30)
}

function disabledPastDate(date) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return date.getTime() < today.getTime()
}

function auditTargetLabel(value) {
  return AUDIT_TARGET_LABELS[value] || value || '—'
}

function auditActionLabel(value) {
  return AUDIT_ACTION_LABELS[value] || value || '—'
}

function formatDelta(value) {
  if (value === null || value === undefined || value === '') return '—'
  const n = Number(value)
  if (!Number.isFinite(n)) return String(value)
  return n > 0 ? `+${n}` : `${n}`
}

function deltaClass(value) {
  const n = Number(value)
  if (!Number.isFinite(n) || n === 0) return ''
  return n > 0 ? 'is-plus' : 'is-minus'
}

function csvEscape(value) {
  if (value === null || value === undefined) return ''
  const text = String(value)
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}

function dateStamp() {
  const d = new Date()
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}`
}

/* ============================================================
 * 认证与权限
 * ============================================================ */

const booting = ref(true)
const fatalError = ref('')
const denied = ref(false)
const loading = ref(false)
const loadErrors = ref([])
const activeTab = ref('equipments')

const isManager = computed(() => canManageEquipment())
const canUseAssistant = computed(() => canUseAi())
const currentAccountId = computed(() => (openLimsAccount.value && openLimsAccount.value.id) || '')

/* ============================================================
 * 列表数据与筛选条件
 * ============================================================ */

const equipments = ref([])
const borrows = ref([])
const tickets = ref([])
const consumables = ref([])
const stats = ref(null)

const equipQuery = reactive({ keyword: '', status: '', category: '' })
const borrowQuery = reactive({ status: '', mineOnly: false })
const ticketQuery = reactive({ keyword: '', status: '', mineOnly: false })
const consumableQuery = reactive({ keyword: '', lowStockOnly: false })

const filteredEquipments = computed(() => {
  const kw = equipQuery.keyword.trim().toLowerCase()
  return equipments.value.filter((e) => {
    if (equipQuery.status && e.status !== equipQuery.status) return false
    if (equipQuery.category && e.category !== equipQuery.category) return false
    if (!kw) return true
    return [e.assetCode, e.name, e.model, e.location, e.custodianName, e.specs, e.manualHint].some((v) =>
      String(v || '').toLowerCase().includes(kw)
    )
  })
})

const filteredBorrows = computed(() => {
  return borrows.value.filter((b) => {
    if (borrowQuery.status && b.status !== borrowQuery.status) return false
    if (borrowQuery.mineOnly && String(b.borrowerAccountId) !== String(currentAccountId.value)) return false
    return true
  })
})

const filteredTickets = computed(() => {
  const kw = ticketQuery.keyword.trim().toLowerCase()
  return tickets.value.filter((t) => {
    if (ticketQuery.status && t.status !== ticketQuery.status) return false
    if (ticketQuery.mineOnly && String(t.reporterAccountId) !== String(currentAccountId.value)) return false
    if (!kw) return true
    return [t.ticketNo, t.title, t.assetCode, t.equipmentName, t.reporterName, t.assigneeName].some((v) =>
      String(v || '').toLowerCase().includes(kw)
    )
  })
})

const filteredConsumables = computed(() => {
  const kw = consumableQuery.keyword.trim().toLowerCase()
  return consumables.value.filter((c) => {
    if (consumableQuery.lowStockOnly && !isLowStock(c)) return false
    if (!kw) return true
    return [c.itemCode, c.name, c.specification, c.category, c.location, c.notes].some((v) =>
      String(v || '').toLowerCase().includes(kw)
    )
  })
})

function resetEquipQuery() {
  equipQuery.keyword = ''
  equipQuery.status = ''
  equipQuery.category = ''
}

function resetBorrowQuery() {
  borrowQuery.status = ''
  borrowQuery.mineOnly = false
}

function resetTicketQuery() {
  ticketQuery.keyword = ''
  ticketQuery.status = ''
  ticketQuery.mineOnly = false
}

function resetConsumableQuery() {
  consumableQuery.keyword = ''
  consumableQuery.lowStockOnly = false
}

/* ============================================================
 * 关键指标（统计接口优先，接口失败时用本地列表兜底）
 * ============================================================ */

const kpiTotal = computed(() =>
  statNum(stats.value && stats.value.totalEquipments, equipments.value.length)
)
const kpiAvailable = computed(() =>
  statNum(
    stats.value && stats.value.availableEquipments,
    equipments.value.filter((e) => e.status === 'AVAILABLE').length
  )
)
const kpiBorrowed = computed(() =>
  statNum(
    stats.value && stats.value.borrowedEquipments,
    equipments.value.filter((e) => e.status === 'BORROWED').length
  )
)
const kpiMaintenance = computed(() =>
  statNum(
    stats.value && stats.value.maintenanceEquipments,
    equipments.value.filter((e) => e.status === 'MAINTENANCE').length
  )
)
const kpiScrapped = computed(() =>
  statNum(
    stats.value && stats.value.scrappedEquipments,
    equipments.value.filter((e) => e.status === 'SCRAPPED').length
  )
)
const kpiPendingBorrow = computed(() =>
  statNum(
    stats.value && stats.value.pendingBorrowCount,
    borrows.value.filter((b) => b.status === 'SUBMITTED').length
  )
)
const kpiActiveBorrow = computed(() =>
  statNum(
    stats.value && stats.value.activeBorrowCount,
    borrows.value.filter((b) => b.status === 'APPROVED' || b.status === 'BORROWED').length
  )
)
const kpiOverdueBorrow = computed(() =>
  statNum(
    stats.value && stats.value.overdueBorrowCount,
    borrows.value.filter((b) => b.overdue).length
  )
)
const kpiPendingReview = computed(() =>
  statNum(
    stats.value && stats.value.pendingReviewTicketCount,
    tickets.value.filter((t) => t.status === 'PENDING_REVIEW').length
  )
)
const kpiOpenTickets = computed(() =>
  statNum(
    stats.value && stats.value.openTicketCount,
    tickets.value.filter((t) => t.status === 'OPEN' || t.status === 'IN_PROGRESS').length
  )
)
const kpiClosedTickets = computed(() =>
  statNum(
    stats.value && stats.value.closedTicketCount,
    tickets.value.filter((t) => t.status === 'CLOSED').length
  )
)
const kpiTotalConsumables = computed(() =>
  statNum(stats.value && stats.value.totalConsumables, consumables.value.length)
)
const lowStockList = computed(() => consumables.value.filter((c) => isLowStock(c)))
const kpiLowStock = computed(() =>
  statNum(stats.value && stats.value.lowStockConsumables, lowStockList.value.length)
)
const kpiAvailablePercent = computed(() => percentOf(kpiAvailable.value, kpiTotal.value))

const ticketRateText = computed(() => {
  const valid = tickets.value.filter((t) => t.status !== 'REJECTED')
  const closed = valid.filter((t) => t.status === 'CLOSED')
  return (valid.length ? percentOf(closed.length, valid.length) : 100).toFixed(1)
})

const kpiRateText = computed(() => {
  const raw = stats.value ? stats.value.ticketCompletionRate : null
  const n = Number(raw)
  if (raw !== null && raw !== undefined && raw !== '' && Number.isFinite(n)) return n.toFixed(1)
  return ticketRateText.value
})

const statusDistribution = computed(() => {
  const counts = {
    AVAILABLE: kpiAvailable.value,
    BORROWED: kpiBorrowed.value,
    MAINTENANCE: kpiMaintenance.value,
    SCRAPPED: kpiScrapped.value
  }
  const total = counts.AVAILABLE + counts.BORROWED + counts.MAINTENANCE + counts.SCRAPPED
  return EQUIPMENT_STATUSES.map((o) => ({
    ...o,
    count: counts[o.value] || 0,
    percent: percentOf(counts[o.value] || 0, total),
    color: STATUS_BAR_COLORS[o.value] || 'var(--el-color-primary)'
  }))
})

const categoryDistribution = computed(() => {
  const raw = stats.value && stats.value.categoryCounts
  let entries = []
  if (raw && typeof raw === 'object' && Object.keys(raw).length) {
    entries = Object.entries(raw)
      .map(([label, count]) => ({ label, count: Number(count) || 0 }))
      .filter((item) => item.count > 0)
  } else {
    const local = {}
    equipments.value.forEach((e) => {
      const label = e.categoryLabel || labelOf(EQUIPMENT_CATEGORIES, e.category, '未分类')
      local[label] = (local[label] || 0) + 1
    })
    entries = Object.entries(local).map(([label, count]) => ({ label, count }))
  }
  const total = entries.reduce((sum, item) => sum + item.count, 0)
  return entries
    .sort((a, b) => b.count - a.count)
    .map((item, idx) => ({
      ...item,
      percent: percentOf(item.count, total),
      color: CATEGORY_BAR_COLORS[idx % CATEGORY_BAR_COLORS.length]
    }))
})

const topBorrowed = computed(() => {
  const list = stats.value && stats.value.topBorrowedEquipments
  return Array.isArray(list) ? list : []
})

const rankMax = computed(() => {
  const max = topBorrowed.value.reduce((m, item) => Math.max(m, Number(item.borrowCount) || 0), 0)
  return max > 0 ? max : 1
})

function rankPercent(count) {
  const n = Math.max(0, Number(count) || 0)
  if (n <= 0) return 0
  return Math.max(8, Math.round((n / rankMax.value) * 100))
}

const borrowStatusDistribution = computed(() =>
  BORROW_STATUSES.map((o) => ({ ...o, count: borrows.value.filter((b) => b.status === o.value).length }))
)

const ticketStatusDistribution = computed(() =>
  MAINTENANCE_STATUSES.map((o) => ({ ...o, count: tickets.value.filter((t) => t.status === o.value).length }))
)

/* ============================================================
 * 初始化与数据加载
 * ============================================================ */

async function init() {
  booting.value = true
  denied.value = false
  fatalError.value = ''
  try {
    await ensureOpenLimsSession()
  } catch (err) {
    booting.value = false
    fatalError.value = (err && err.message) || '登录状态校验失败，请重新登录后再试'
    return
  }
  if (!canAccessEquipment() && !canManageEquipment()) {
    denied.value = true
    booting.value = false
    return
  }
  booting.value = false
  await refreshAll()
}

async function refreshAll(options = {}) {
  if (denied.value || booting.value) return
  const silent = Boolean(options.silent)
  if (!silent) loading.value = true
  loadErrors.value = []
  const tasks = [
    {
      label: '设备台账',
      run: () => listEquipments({}, { silentError: true }),
      apply: (v) => {
        equipments.value = Array.isArray(v) ? v : []
      }
    },
    {
      label: '设备统计',
      run: () => getEquipmentStats({ silentError: true }),
      apply: (v) => {
        stats.value = v || null
      }
    },
    {
      label: '借用记录',
      run: () => listBorrows(isManager.value, { silentError: true }),
      apply: (v) => {
        borrows.value = Array.isArray(v) ? v : []
      }
    },
    {
      label: '维修工单',
      run: () => listMaintenanceTickets(isManager.value, { silentError: true }),
      apply: (v) => {
        tickets.value = Array.isArray(v) ? v : []
      }
    },
    {
      label: '耗材库存',
      run: () => listConsumables({}, { silentError: true }),
      apply: (v) => {
        consumables.value = Array.isArray(v) ? v : []
      }
    }
  ]
  try {
    const results = await Promise.allSettled(tasks.map((t) => t.run()))
    let forbidden = false
    results.forEach((res, idx) => {
      if (res.status === 'fulfilled') {
        try {
          tasks[idx].apply(res.value)
        } catch (e) {
          loadErrors.value.push(`${tasks[idx].label}：数据解析失败`)
        }
        return
      }
      const reason = res.reason
      if (isForbiddenError(reason)) forbidden = true
      const msg = (reason && reason.message) || '加载失败'
      loadErrors.value.push(`${tasks[idx].label}：${msg}`)
    })
    if (forbidden) {
      // 重新检查权限视图：可能是角色被调整或缺少 EQUIPMENT_ACCESS
      denied.value = true
      return
    }
    if (activeTab.value === 'stats' && isManager.value) {
      loadAuditLogs()
    }
  } finally {
    if (!silent) loading.value = false
  }
}

/* ---------------- 操作审计（仅管理员） ---------------- */

const auditLogs = ref([])
const auditLoading = ref(false)
const auditError = ref('')

async function loadAuditLogs() {
  if (!isManager.value || auditLoading.value) return
  auditLoading.value = true
  auditError.value = ''
  try {
    const res = await listEquipmentLogs({}, { silentError: true })
    auditLogs.value = Array.isArray(res) ? res : []
  } catch (err) {
    auditLogs.value = []
    auditError.value = (err && err.message) || '操作审计加载失败'
  } finally {
    auditLoading.value = false
  }
}

/* ============================================================
 * 设备台账：新增 / 编辑 / 报废
 * ============================================================ */

function emptyEquipmentForm() {
  return {
    assetCode: '',
    name: '',
    model: '',
    category: 'INSTRUMENT',
    location: '',
    custodianName: '',
    purchaseDate: '',
    warrantyUntil: '',
    manualHint: '',
    specs: ''
  }
}

const equipmentDialog = reactive({ visible: false, saving: false, mode: 'create', id: null })
const equipmentFormRef = ref(null)
const equipmentForm = reactive(emptyEquipmentForm())

function validateWarranty(_rule, value, callback) {
  if (value && equipmentForm.purchaseDate && value < equipmentForm.purchaseDate) {
    callback(new Error('保修截止日期不能早于购入日期'))
    return
  }
  callback()
}

const equipmentRules = {
  assetCode: [
    { required: true, message: '请输入设备编号', trigger: 'blur' },
    { max: 64, message: '设备编号不能超过 64 个字符', trigger: 'blur' }
  ],
  name: [
    { required: true, message: '请输入设备名称', trigger: 'blur' },
    { max: 160, message: '设备名称不能超过 160 个字符', trigger: 'blur' }
  ],
  category: [{ required: true, message: '请选择设备类别', trigger: 'change' }],
  location: [
    { required: true, message: '请输入存放位置', trigger: 'blur' },
    { max: 160, message: '存放位置不能超过 160 个字符', trigger: 'blur' }
  ],
  model: [{ max: 120, message: '型号不能超过 120 个字符', trigger: 'blur' }],
  custodianName: [{ max: 80, message: '保管人不能超过 80 个字符', trigger: 'blur' }],
  manualHint: [{ max: 240, message: '操作提示不能超过 240 个字符', trigger: 'blur' }],
  specs: [{ max: 2000, message: '规格参数不能超过 2000 个字符', trigger: 'blur' }],
  warrantyUntil: [{ validator: validateWarranty, trigger: 'change' }]
}

function openEquipmentDialog(row = null) {
  const editing = Boolean(row)
  if (editing && row.status === 'SCRAPPED') {
    ElMessage.warning('已报废设备不能再编辑')
    return
  }
  equipmentDialog.mode = editing ? 'edit' : 'create'
  equipmentDialog.id = editing ? row.id : null
  Object.assign(equipmentForm, emptyEquipmentForm())
  if (editing) {
    Object.assign(equipmentForm, {
      assetCode: row.assetCode || '',
      name: row.name || '',
      model: row.model || '',
      category: row.category || 'INSTRUMENT',
      location: row.location || '',
      custodianName: row.custodianName || '',
      purchaseDate: row.purchaseDate || '',
      warrantyUntil: row.warrantyUntil || '',
      manualHint: row.manualHint || '',
      specs: row.specs || ''
    })
  }
  equipmentDialog.visible = true
  nextTick(() => {
    if (equipmentFormRef.value) equipmentFormRef.value.clearValidate()
  })
}

async function submitEquipment() {
  if (equipmentDialog.saving) return
  const form = equipmentFormRef.value
  if (!form) return
  let valid = false
  try {
    valid = await form.validate()
  } catch (e) {
    valid = false
  }
  if (!valid) return
  const payload = {
    assetCode: trimmed(equipmentForm.assetCode),
    name: trimmed(equipmentForm.name),
    model: trimmed(equipmentForm.model),
    category: equipmentForm.category,
    location: trimmed(equipmentForm.location),
    custodianName: trimmed(equipmentForm.custodianName),
    purchaseDate: equipmentForm.purchaseDate || null,
    warrantyUntil: equipmentForm.warrantyUntil || null,
    manualHint: trimmed(equipmentForm.manualHint),
    specs: trimmed(equipmentForm.specs)
  }
  equipmentDialog.saving = true
  try {
    if (equipmentDialog.mode === 'edit') {
      await updateEquipment(equipmentDialog.id, payload)
      ElMessage.success('设备信息已更新')
    } else {
      await createEquipment(payload)
      ElMessage.success('设备已新增')
    }
    equipmentDialog.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 错误已由请求层统一提示 */
  } finally {
    equipmentDialog.saving = false
  }
}

async function handleScrap(row) {
  let reason = ''
  try {
    const res = await ElMessageBox.prompt(
      `设备「${row.assetCode} · ${row.name}」报废后不可再借用或报修，且无法恢复。请填写报废原因：`,
      '报废设备',
      {
        confirmButtonText: '确认报废',
        cancelButtonText: '取消',
        type: 'warning',
        inputType: 'textarea',
        inputPlaceholder: '例如：主板损坏，维修成本过高',
        inputValidator: (value) => (value && String(value).trim() ? true : '请填写报废原因'),
        customClass: 'ol-prompt-box'
      }
    )
    reason = String((res && res.value) || '').trim()
  } catch (err) {
    return
  }
  if (!reason) return
  try {
    await scrapEquipment(row.id, reason)
    ElMessage.success('设备已报废')
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  }
}

/* ---------------- 导出 CSV（按当前筛选） ---------------- */

function exportEquipmentCsv() {
  if (!filteredEquipments.value.length) {
    ElMessage.warning('当前没有可导出的设备数据')
    return
  }
  const header = ['设备编号', '设备名称', '类别', '型号', '状态', '存放位置', '保管人', '购入日期', '保修截止', '操作提示']
  const rows = filteredEquipments.value.map((e) => [
    e.assetCode,
    e.name,
    e.categoryLabel || labelOf(EQUIPMENT_CATEGORIES, e.category),
    e.model,
    e.statusLabel || labelOf(EQUIPMENT_STATUSES, e.status),
    e.location,
    e.custodianName,
    e.purchaseDate,
    e.warrantyUntil,
    e.manualHint
  ])
  const csv = [header, ...rows].map((r) => r.map(csvEscape).join(',')).join('\r\n')
  try {
    const blob = new Blob([`\ufeff${csv}`], { type: 'text/csv;charset=utf-8' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `openlims-equipment-${dateStamp()}.csv`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    URL.revokeObjectURL(url)
    ElMessage.success(`已导出 ${rows.length} 台设备（当前筛选结果）`)
  } catch (err) {
    ElMessage.error('导出失败，请稍后重试')
  }
}

/* ============================================================
 * 设备详情抽屉
 * ============================================================ */

const detail = reactive({ visible: false, loading: false, size: '680px', equipmentId: null, data: null, error: '' })
let detailSeq = 0
const detailEquipment = computed(() => (detail.data && detail.data.equipment) || null)

async function fetchDetail(id) {
  if (!id) return
  const seq = ++detailSeq
  detail.equipmentId = id
  detail.loading = true
  detail.error = ''
  try {
    const res = await getEquipmentDetail(id, { silentError: true })
    if (seq !== detailSeq) return
    detail.data = res || null
  } catch (err) {
    if (seq !== detailSeq) return
    detail.data = null
    detail.error = (err && err.message) || '设备详情加载失败'
  } finally {
    if (seq === detailSeq) detail.loading = false
  }
}

function openDetail(row) {
  detail.size = typeof window !== 'undefined' && window.innerWidth <= 760 ? '100%' : '680px'
  detail.data = null
  detail.error = ''
  detail.visible = true
  fetchDetail(row.id)
}

function refreshDetail() {
  fetchDetail(detail.equipmentId)
}

function askAiFromDetail() {
  const eq = detailEquipment.value
  if (!eq) return
  detail.visible = false
  openCopilot({
    businessType: 'EQUIPMENT',
    businessId: eq.id,
    businessLabel: `${eq.assetCode} · ${eq.name}`
  })
}

/* ============================================================
 * AI 运维助手抽屉
 * ============================================================ */

const copilot = reactive({
  visible: false,
  sessionId: null,
  businessType: 'GENERAL',
  businessId: '',
  businessLabel: '',
  size: '760px'
})

function openCopilot(options = {}) {
  copilot.businessType = options.businessType || 'GENERAL'
  copilot.businessId = options.businessId || ''
  copilot.businessLabel = options.businessLabel || ''
  copilot.sessionId = options.sessionId === undefined ? null : options.sessionId
  copilot.size = typeof window !== 'undefined' && window.innerWidth <= 820 ? '100%' : '760px'
  copilot.visible = true
}

function onCopilotMutated() {
  // AI 工具可能代建了借用申请、维修工单或设备，刷新页面数据
  if (denied.value || booting.value) return
  refreshAll({ silent: true })
}

/* ============================================================
 * 借用：申请 / 撤回 / 审批 / 发放 / 归还
 * ============================================================ */

const availableEquipments = computed(() => equipments.value.filter((e) => e.status === 'AVAILABLE'))

const borrowDialog = reactive({ visible: false, saving: false })
const borrowFormRef = ref(null)
const borrowForm = reactive({ equipmentId: '', purpose: '', expectedReturnDate: '' })
const borrowTarget = computed(
  () => availableEquipments.value.find((e) => String(e.id) === String(borrowForm.equipmentId)) || null
)
const borrowRules = {
  equipmentId: [{ required: true, message: '请选择要借用的设备', trigger: 'change' }],
  purpose: [
    { required: true, message: '请填写借用用途', trigger: 'blur' },
    { max: 500, message: '借用用途不能超过 500 个字符', trigger: 'blur' }
  ],
  expectedReturnDate: [{ required: true, message: '请选择预计归还日期', trigger: 'change' }]
}

function openBorrowDialog(eq = null) {
  if (eq && eq.status !== 'AVAILABLE') {
    ElMessage.warning('该设备当前不在库可借，暂不能发起借用')
    return
  }
  borrowForm.equipmentId = eq ? eq.id : ''
  borrowForm.purpose = ''
  borrowForm.expectedReturnDate = dateAfterDays(5)
  borrowDialog.visible = true
  nextTick(() => {
    if (borrowFormRef.value) borrowFormRef.value.clearValidate()
  })
}

async function submitBorrow() {
  if (borrowDialog.saving) return
  const form = borrowFormRef.value
  if (!form) return
  let valid = false
  try {
    valid = await form.validate()
  } catch (e) {
    valid = false
  }
  if (!valid) return
  borrowDialog.saving = true
  try {
    await createBorrow({
      equipmentId: borrowForm.equipmentId,
      purpose: trimmed(borrowForm.purpose),
      expectedReturnDate: borrowForm.expectedReturnDate
    })
    ElMessage.success('借用申请已提交，等待管理员审批')
    borrowDialog.visible = false
    await refreshAll({ silent: true })
    activeTab.value = 'borrows'
  } catch (err) {
    /* 已提示 */
  } finally {
    borrowDialog.saving = false
  }
}

function canCancelBorrow(borrow) {
  if (!borrow || borrow.status !== 'SUBMITTED') return false
  return isManager.value || String(borrow.borrowerAccountId) === String(currentAccountId.value)
}

async function handleCancelBorrow(borrow) {
  try {
    await ElMessageBox.confirm(
      `确定撤回借用申请「${borrow.requestNo || shortId(borrow.id)}」吗？撤回后如仍需使用请重新提交申请。`,
      '撤回借用申请',
      { confirmButtonText: '确认撤回', cancelButtonText: '再想想', type: 'warning' }
    )
  } catch (err) {
    return
  }
  try {
    await cancelBorrow(borrow.id)
    ElMessage.success('已撤回借用申请')
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  }
}

const borrowReview = reactive({ visible: false, saving: false, mode: 'approve', borrow: null, comment: '' })

function openBorrowReview(borrow, mode) {
  if (!borrow || borrow.status !== 'SUBMITTED') {
    ElMessage.warning('只有待审批状态的借用申请可以审批')
    return
  }
  borrowReview.borrow = borrow
  borrowReview.mode = mode === 'reject' ? 'reject' : 'approve'
  borrowReview.comment = borrowReview.mode === 'approve' ? '同意借用' : ''
  borrowReview.visible = true
}

async function submitBorrowReview() {
  const borrow = borrowReview.borrow
  if (!borrow || borrowReview.saving) return
  const comment = trimmed(borrowReview.comment)
  if (borrowReview.mode === 'reject' && !comment) {
    ElMessage.warning('驳回借用申请必须填写原因')
    return
  }
  if (comment.length > 500) {
    ElMessage.warning('审批意见不能超过 500 个字符')
    return
  }
  borrowReview.saving = true
  try {
    const approved = borrowReview.mode === 'approve'
    await reviewBorrow(borrow.id, { approved, comment: comment || (approved ? '同意借用' : '') })
    ElMessage.success(approved ? '已通过借用申请，请及时向借用人发放设备' : '已驳回借用申请')
    borrowReview.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    borrowReview.saving = false
  }
}

async function handleCheckout(borrow) {
  try {
    await ElMessageBox.confirm(
      `确认已将「${borrow.equipmentName}」（${borrow.assetCode}）发放给 ${borrow.borrowerName || '借用人'}？确认后借用单进入「已领用」，请提醒借用人按时归还。`,
      '确认发放领用',
      { confirmButtonText: '确认发放', cancelButtonText: '取消', type: 'info' }
    )
  } catch (err) {
    return
  }
  try {
    await checkoutBorrow(borrow.id)
    ElMessage.success('已确认发放领用')
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  }
}

const borrowReturn = reactive({
  visible: false,
  saving: false,
  condition: 'INTACT',
  borrow: null,
  note: ''
})

function openBorrowReturn(borrow, condition) {
  if (!borrow || (borrow.status !== 'BORROWED' && borrow.status !== 'APPROVED')) {
    ElMessage.warning('只有已通过待领用或已领用的借用单可以办理归还验收')
    return
  }
  borrowReturn.borrow = borrow
  borrowReturn.condition = condition === 'ABNORMAL' ? 'ABNORMAL' : 'INTACT'
  borrowReturn.note = borrowReturn.condition === 'INTACT' ? '外观与功能正常' : ''
  borrowReturn.visible = true
}

watch(
  () => borrowReturn.condition,
  (val) => {
    if (val === 'ABNORMAL') {
      if (borrowReturn.note === '外观与功能正常') borrowReturn.note = ''
    } else if (!borrowReturn.note || !borrowReturn.note.trim()) {
      borrowReturn.note = '外观与功能正常'
    }
  }
)

async function submitBorrowReturn() {
  const borrow = borrowReturn.borrow
  if (!borrow || borrowReturn.saving) return
  const note = trimmed(borrowReturn.note)
  if (borrowReturn.condition === 'ABNORMAL' && !note) {
    ElMessage.warning('归还验收为异常时，请描述具体异常情况')
    return
  }
  if (note.length > 500) {
    ElMessage.warning('验收备注不能超过 500 个字符')
    return
  }
  borrowReturn.saving = true
  try {
    const abnormal = borrowReturn.condition === 'ABNORMAL'
    await returnBorrow(borrow.id, { condition: borrowReturn.condition, note })
    ElMessage.success(abnormal ? '已登记异常归还，系统已自动生成维修工单并冻结设备' : '设备已完好归还入库')
    borrowReturn.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    borrowReturn.saving = false
  }
}

/* ============================================================
 * 维修工单：上报 / 受理 / 驳回 / 开始维修 / 修复结果 / 验收关闭
 * ============================================================ */

const repairableEquipments = computed(() => equipments.value.filter((e) => e.status !== 'SCRAPPED'))

const ticketDialog = reactive({ visible: false, saving: false })
const ticketFormRef = ref(null)
const ticketForm = reactive({ equipmentId: '', title: '', urgency: 'MEDIUM', faultDescription: '' })
const ticketRules = {
  equipmentId: [{ required: true, message: '请选择报修设备', trigger: 'change' }],
  title: [
    { required: true, message: '请输入故障标题', trigger: 'blur' },
    { max: 180, message: '故障标题不能超过 180 个字符', trigger: 'blur' }
  ],
  urgency: [{ required: true, message: '请选择紧急程度', trigger: 'change' }],
  faultDescription: [
    { required: true, message: '请描述故障现象', trigger: 'blur' },
    { max: 4000, message: '故障描述不能超过 4000 个字符', trigger: 'blur' }
  ]
}

function openTicketDialog(eq = null) {
  if (eq && eq.status === 'SCRAPPED') {
    ElMessage.warning('已报废设备不能创建维修工单')
    return
  }
  ticketForm.equipmentId = eq ? eq.id : ''
  ticketForm.title = ''
  ticketForm.urgency = 'MEDIUM'
  ticketForm.faultDescription = ''
  ticketDialog.visible = true
  nextTick(() => {
    if (ticketFormRef.value) ticketFormRef.value.clearValidate()
  })
}

async function submitTicket() {
  if (ticketDialog.saving) return
  const form = ticketFormRef.value
  if (!form) return
  let valid = false
  try {
    valid = await form.validate()
  } catch (e) {
    valid = false
  }
  if (!valid) return
  const target = equipments.value.find((e) => String(e.id) === String(ticketForm.equipmentId))
  if (target && target.status === 'SCRAPPED') {
    ElMessage.warning('已报废设备不能创建维修工单，请选择其他设备')
    return
  }
  ticketDialog.saving = true
  try {
    await createMaintenanceTicket({
      equipmentId: ticketForm.equipmentId,
      title: trimmed(ticketForm.title),
      urgency: ticketForm.urgency,
      faultDescription: trimmed(ticketForm.faultDescription)
    })
    ElMessage.success('报修工单已提交，等待管理员处理')
    ticketDialog.visible = false
    await refreshAll({ silent: true })
    activeTab.value = 'tickets'
  } catch (err) {
    /* 已提示 */
  } finally {
    ticketDialog.saving = false
  }
}

const ticketReview = reactive({
  visible: false,
  saving: false,
  mode: 'approve',
  ticket: null,
  comment: '',
  assigneeUsername: ''
})

function openTicketReview(ticket, mode) {
  if (!ticket || ticket.status !== 'PENDING_REVIEW') {
    ElMessage.warning('只有待确认状态的工单需要受理或驳回')
    return
  }
  ticketReview.ticket = ticket
  ticketReview.mode = mode === 'reject' ? 'reject' : 'approve'
  ticketReview.comment = ticketReview.mode === 'approve' ? '确认受理，安排维修' : ''
  ticketReview.assigneeUsername = ''
  ticketReview.visible = true
}

async function submitTicketReview() {
  const ticket = ticketReview.ticket
  if (!ticket || ticketReview.saving) return
  const comment = trimmed(ticketReview.comment)
  const assignee = trimmed(ticketReview.assigneeUsername)
  if (ticketReview.mode === 'reject' && !comment) {
    ElMessage.warning('驳回工单必须填写理由')
    return
  }
  if (comment.length > 500) {
    ElMessage.warning('受理意见不能超过 500 个字符')
    return
  }
  if (assignee.length > 64) {
    ElMessage.warning('维修人用户名不能超过 64 个字符')
    return
  }
  ticketReview.saving = true
  try {
    const approved = ticketReview.mode === 'approve'
    const payload = { approved, comment: comment || (approved ? '确认受理' : '') }
    if (approved && assignee) payload.assigneeUsername = assignee
    await reviewMaintenanceTicket(ticket.id, payload)
    ElMessage.success(approved ? '已确认受理，工单进入待维修' : '已驳回维修工单')
    ticketReview.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    ticketReview.saving = false
  }
}

async function handleStartTicket(ticket) {
  if (!ticket || ticket.status !== 'OPEN') {
    ElMessage.warning('只有待维修状态的工单可以开始维修')
    return
  }
  try {
    await ElMessageBox.confirm(
      `确认开始维修工单「${ticket.ticketNo || shortId(ticket.id)} · ${ticket.title}」？维修人默认为当前操作人，开始后设备保持维修冻结。`,
      '开始维修',
      { confirmButtonText: '开始维修', cancelButtonText: '取消', type: 'info' }
    )
  } catch (err) {
    return
  }
  try {
    await startMaintenanceTicket(ticket.id)
    ElMessage.success('工单已开始维修，维修人默认为当前操作人')
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  }
}

const ticketResolve = reactive({
  visible: false,
  saving: false,
  ticket: null,
  resolutionNote: '',
  consumableId: '',
  consumableQuantity: 1
})

const selectedResolveConsumable = computed(
  () => consumables.value.find((c) => String(c.id) === String(ticketResolve.consumableId)) || null
)
const resolveMaxQuantity = computed(() => {
  const c = selectedResolveConsumable.value
  if (!c) return 9999
  return Math.max(1, Number(c.quantity) || 1)
})

function onResolveConsumableChange() {
  const c = selectedResolveConsumable.value
  if (!c) {
    ticketResolve.consumableQuantity = 1
    return
  }
  const stock = Number(c.quantity) || 0
  if (ticketResolve.consumableQuantity > stock) {
    ticketResolve.consumableQuantity = Math.max(1, stock)
  }
}

function openTicketResolve(ticket) {
  if (!ticket || (ticket.status !== 'OPEN' && ticket.status !== 'IN_PROGRESS')) {
    ElMessage.warning('只有待维修或维修中状态的工单可以提交修复结果')
    return
  }
  ticketResolve.ticket = ticket
  ticketResolve.resolutionNote = ''
  ticketResolve.consumableId = ''
  ticketResolve.consumableQuantity = 1
  ticketResolve.visible = true
}

async function submitTicketResolve() {
  const ticket = ticketResolve.ticket
  if (!ticket || ticketResolve.saving) return
  const note = trimmed(ticketResolve.resolutionNote)
  if (!note) {
    ElMessage.warning('请填写维修结果说明')
    return
  }
  if (note.length > 2000) {
    ElMessage.warning('维修结果说明不能超过 2000 个字符')
    return
  }
  const payload = { resolutionNote: note }
  if (ticketResolve.consumableId) {
    const c = selectedResolveConsumable.value
    const qty = Number(ticketResolve.consumableQuantity)
    if (!Number.isInteger(qty) || qty < 1) {
      ElMessage.warning('耗材领用数量必须为大于 0 的整数')
      return
    }
    if (c && qty > Number(c.quantity || 0)) {
      ElMessage.warning(`耗材库存不足：当前仅剩 ${c.quantity} ${c.unit || ''}，请调整领用数量`)
      return
    }
    payload.consumableId = ticketResolve.consumableId
    payload.consumableQuantity = qty
  }
  ticketResolve.saving = true
  try {
    await resolveMaintenanceTicket(ticket.id, payload)
    ElMessage.success('维修结果已提交，等待验收关闭')
    ticketResolve.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    ticketResolve.saving = false
  }
}

const ticketClose = reactive({ visible: false, saving: false, ticket: null, note: '' })

function openTicketClose(ticket) {
  if (!ticket || ticket.status !== 'RESOLVED') {
    ElMessage.warning('只有已修复待验收状态的工单可以验收关闭')
    return
  }
  ticketClose.ticket = ticket
  ticketClose.note = ''
  ticketClose.visible = true
}

async function submitTicketClose() {
  const ticket = ticketClose.ticket
  if (!ticket || ticketClose.saving) return
  const note = trimmed(ticketClose.note)
  if (note.length > 1000) {
    ElMessage.warning('验收备注不能超过 1000 个字符')
    return
  }
  ticketClose.saving = true
  try {
    await closeMaintenanceTicket(ticket.id, note)
    ElMessage.success('工单已验收关闭')
    ticketClose.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    ticketClose.saving = false
  }
}

/* ============================================================
 * 耗材：新增 / 编辑 / 库存变动 / 流水
 * ============================================================ */

function emptyConsumableForm() {
  return {
    itemCode: '',
    name: '',
    specification: '',
    category: '电子耗材',
    unit: '个',
    quantity: 10,
    safetyStock: 5,
    location: '',
    notes: ''
  }
}

const consumableDialog = reactive({ visible: false, saving: false, mode: 'create', id: null })
const consumableFormRef = ref(null)
const consumableForm = reactive(emptyConsumableForm())

function validateNonNegativeInt(message) {
  return (_rule, value, callback) => {
    if (value === null || value === undefined || value === '') {
      callback(new Error(message))
      return
    }
    const n = Number(value)
    if (!Number.isInteger(n) || n < 0) {
      callback(new Error('请输入不小于 0 的整数'))
      return
    }
    callback()
  }
}

const consumableRules = {
  itemCode: [
    { max: 64, message: '耗材编码不能超过 64 个字符', trigger: 'blur' }
  ],
  name: [
    { required: true, message: '请输入耗材名称', trigger: 'blur' },
    { max: 160, message: '耗材名称不能超过 160 个字符', trigger: 'blur' }
  ],
  specification: [{ max: 160, message: '规格型号不能超过 160 个字符', trigger: 'blur' }],
  category: [
    { required: true, message: '请选择或输入耗材类别', trigger: 'change' },
    { max: 64, message: '耗材类别不能超过 64 个字符', trigger: 'change' }
  ],
  unit: [
    { required: true, message: '请选择或输入计量单位', trigger: 'change' },
    { max: 32, message: '计量单位不能超过 32 个字符', trigger: 'change' }
  ],
  location: [
    { required: true, message: '请输入存放位置', trigger: 'blur' },
    { max: 160, message: '存放位置不能超过 160 个字符', trigger: 'blur' }
  ],
  quantity: [{ validator: validateNonNegativeInt('请输入初始库存数量'), trigger: 'change' }],
  safetyStock: [{ validator: validateNonNegativeInt('请输入安全库存'), trigger: 'change' }],
  notes: [{ max: 500, message: '备注不能超过 500 个字符', trigger: 'blur' }]
}

function openConsumableDialog(row = null) {
  const editing = Boolean(row)
  consumableDialog.mode = editing ? 'edit' : 'create'
  consumableDialog.id = editing ? row.id : null
  Object.assign(consumableForm, emptyConsumableForm())
  if (editing) {
    Object.assign(consumableForm, {
      itemCode: row.itemCode || '',
      name: row.name || '',
      specification: row.specification || '',
      category: row.category || '其他',
      unit: row.unit || '个',
      quantity: Number(row.quantity) || 0,
      safetyStock: Number(row.safetyStock) || 0,
      location: row.location || '',
      notes: row.notes || ''
    })
  }
  consumableDialog.visible = true
  nextTick(() => {
    if (consumableFormRef.value) consumableFormRef.value.clearValidate()
  })
}

async function submitConsumable() {
  if (consumableDialog.saving) return
  const form = consumableFormRef.value
  if (!form) return
  let valid = false
  try {
    valid = await form.validate()
  } catch (e) {
    valid = false
  }
  if (!valid) return
  const base = {
    itemCode: trimmed(consumableForm.itemCode).toUpperCase(),
    name: trimmed(consumableForm.name),
    specification: trimmed(consumableForm.specification),
    category: trimmed(consumableForm.category),
    unit: trimmed(consumableForm.unit),
    safetyStock: Number(consumableForm.safetyStock) || 0,
    location: trimmed(consumableForm.location),
    notes: trimmed(consumableForm.notes)
  }
  consumableDialog.saving = true
  try {
    if (consumableDialog.mode === 'edit') {
      await updateConsumable(consumableDialog.id, base)
      ElMessage.success('耗材信息已更新')
    } else {
      await createConsumable({ ...base, quantity: Number(consumableForm.quantity) || 0 })
      ElMessage.success('耗材已新增')
    }
    consumableDialog.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    consumableDialog.saving = false
  }
}

const stockDialog = reactive({
  visible: false,
  saving: false,
  consumable: null,
  logType: 'INBOUND',
  quantity: 1,
  reason: ''
})

const stockDialogTitle = computed(() => {
  const map = { INBOUND: '耗材入库', OUTBOUND: '耗材出库', ADJUSTMENT: '盘点调整（盘盈入库）' }
  return map[stockDialog.logType] || '库存调整'
})
const stockActionWord = computed(() => STOCK_ACTION_WORDS[stockDialog.logType] || '提交')
const stockReasonPlaceholder = computed(() => STOCK_REASON_PLACEHOLDERS[stockDialog.logType] || '请填写原因')
const stockDelta = computed(() => {
  const q = Number(stockDialog.quantity) || 0
  return stockDialog.logType === 'OUTBOUND' ? -q : q
})
const stockAfter = computed(() => {
  const current = Number(stockDialog.consumable ? stockDialog.consumable.quantity : 0) || 0
  return current + stockDelta.value
})
const stockInsufficient = computed(() => stockAfter.value < 0)

function openStockDialog(consumable, logType) {
  if (!consumable) return
  stockDialog.consumable = consumable
  stockDialog.logType = STOCK_ADJUST_OPTIONS.some((o) => o.value === logType) ? logType : 'INBOUND'
  stockDialog.quantity = 1
  stockDialog.reason = ''
  stockDialog.visible = true
}

async function submitStock() {
  const consumable = stockDialog.consumable
  if (!consumable || stockDialog.saving) return
  const qty = Number(stockDialog.quantity)
  if (!Number.isInteger(qty) || qty < 1) {
    ElMessage.warning('变动数量必须为大于 0 的整数')
    return
  }
  if (stockInsufficient.value) {
    ElMessage.warning('出库数量超过当前库存，请调整数量')
    return
  }
  const reason = trimmed(stockDialog.reason)
  if (!reason) {
    ElMessage.warning('请填写本次库存变动的原因')
    return
  }
  if (reason.length > 500) {
    ElMessage.warning('变动原因不能超过 500 个字符')
    return
  }
  stockDialog.saving = true
  try {
    await adjustConsumableStock(consumable.id, {
      logType: stockDialog.logType,
      quantity: qty,
      reason
    })
    ElMessage.success(`${stockActionWord.value}成功，当前库存 ${stockAfter.value} ${consumable.unit || ''}`)
    stockDialog.visible = false
    await refreshAll({ silent: true })
  } catch (err) {
    /* 已提示 */
  } finally {
    stockDialog.saving = false
  }
}

const stockLogsDialog = reactive({
  visible: false,
  loading: false,
  consumableId: '',
  logs: [],
  error: ''
})

async function loadStockLogs() {
  if (stockLogsDialog.loading) return
  stockLogsDialog.loading = true
  stockLogsDialog.error = ''
  try {
    const res = await listStockLogs(stockLogsDialog.consumableId || undefined, { silentError: true })
    stockLogsDialog.logs = Array.isArray(res) ? res : []
  } catch (err) {
    stockLogsDialog.logs = []
    stockLogsDialog.error = (err && err.message) || '库存流水加载失败'
  } finally {
    stockLogsDialog.loading = false
  }
}

function openStockLogs(consumable = null) {
  stockLogsDialog.consumableId = consumable ? consumable.id : ''
  stockLogsDialog.logs = []
  stockLogsDialog.error = ''
  stockLogsDialog.visible = true
  loadStockLogs()
}

function onStockLogFilterChange() {
  loadStockLogs()
}

/* ============================================================
 * 生命周期与监听
 * ============================================================ */

watch(activeTab, (tab) => {
  if (tab === 'stats' && isManager.value && !auditLoading.value) {
    loadAuditLogs()
  }
})

onMounted(() => {
  init()
})
</script>

<style scoped>
.ol-eq {
  --ol-radius: 12px;
  --ol-gap: 14px;
}

.ol-eq-boot {
  padding: 8px 4px;
}

/* ---------------- 页头 ---------------- */

.ol-hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 14px 20px;
  padding: 18px 22px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--ol-radius);
  background: linear-gradient(120deg, var(--el-color-primary-light-9) 0%, var(--el-bg-color) 62%);
}

.ol-hero-main {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.ol-hero-icon {
  width: 48px;
  height: 48px;
  flex-shrink: 0;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-8);
}

.ol-hero-text {
  min-width: 0;
}

.ol-hero-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.ol-hero-title h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 650;
  line-height: 1.35;
  color: var(--el-text-color-primary);
  letter-spacing: 0.2px;
}

.ol-hero-desc {
  margin: 6px 0 0;
  font-size: 13px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
}

.ol-hero-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.ol-hero-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

/* ---------------- 关键指标 ---------------- */

.ol-stats-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: var(--ol-gap);
  margin-top: var(--ol-gap);
}

.ol-stat {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  min-height: 92px;
  padding: 15px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--ol-radius);
  background: var(--el-bg-color);
  box-sizing: border-box;
  transition: box-shadow 0.2s ease, border-color 0.2s ease;
}

.ol-stat:hover {
  border-color: var(--el-color-primary-light-7);
  box-shadow: 0 4px 14px rgba(0, 0, 0, 0.05);
}

.ol-stat-icon {
  width: 40px;
  height: 40px;
  flex-shrink: 0;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.ol-stat-icon.is-success {
  color: var(--el-color-success);
  background: var(--el-color-success-light-9);
}

.ol-stat-icon.is-warning {
  color: var(--el-color-warning);
  background: var(--el-color-warning-light-9);
}

.ol-stat-icon.is-danger {
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}

.ol-stat-body {
  min-width: 0;
  flex: 1;
}

.ol-stat-label {
  font-size: 12px;
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}

.ol-stat-value {
  display: flex;
  align-items: baseline;
  gap: 3px;
  margin-top: 2px;
  font-size: 24px;
  font-weight: 650;
  line-height: 1.2;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.ol-stat-unit {
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.ol-stat-sub {
  margin-top: 5px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}

/* ---------------- 通用文本工具 ---------------- */

.ol-strong {
  font-weight: 600;
}

.is-danger-text {
  color: var(--el-color-danger);
}

.is-warn-text {
  color: var(--el-color-warning);
}

.ol-text {
  color: var(--el-text-color-regular);
}

.ol-pre-line {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.6;
}

.ol-cell-main {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 6px;
  line-height: 1.5;
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.ol-cell-name {
  font-weight: 600;
  color: var(--el-text-color-primary);
  word-break: break-word;
}

.ol-cell-sub {
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.5;
  color: var(--el-text-color-secondary);
  word-break: break-word;
}

.ol-code {
  display: inline-block;
  padding: 0 5px;
  border-radius: 4px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, 'Liberation Mono', monospace;
  font-size: 12px;
  line-height: 1.55;
  color: var(--el-text-color-regular);
  background: var(--el-fill-color-light);
  word-break: break-all;
}

.ol-inline-tag {
  margin-left: 4px;
  vertical-align: middle;
}

.ol-load-alert {
  margin-top: var(--ol-gap);
}

.ol-load-error-item {
  font-size: 12px;
  line-height: 1.7;
}

/* ---------------- 主面板 / 页签 ---------------- */

.ol-panel {
  margin-top: var(--ol-gap);
  padding: 4px 16px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: var(--ol-radius);
  background: var(--el-bg-color);
}

.ol-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}

.ol-tabs :deep(.el-tabs__nav-wrap::after) {
  height: 1px;
  background-color: var(--el-border-color-lighter);
}

.ol-tabs :deep(.el-tabs__item) {
  height: 46px;
  font-size: 14px;
}

.ol-tab-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-weight: 500;
}

.ol-tab-label .el-icon {
  font-size: 15px;
}

.ol-tab-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 20px;
  height: 18px;
  padding: 0 6px;
  border-radius: 9px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color);
  font-variant-numeric: tabular-nums;
}

.ol-tab-count.is-alert {
  color: var(--el-color-danger);
  background: var(--el-color-danger-light-9);
}

/* ---------------- 工具栏 ---------------- */

.ol-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}

.ol-toolbar-left,
.ol-toolbar-right {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  min-width: 0;
}

.ol-eq :deep(.ol-toolbar .el-button + .el-button),
.ol-eq :deep(.ol-row-ops .el-button + .el-button) {
  margin-left: 0;
}

.ol-search-input {
  width: 270px;
  max-width: 100%;
}

.ol-filter-select {
  width: 136px;
}

.ol-filter-select.is-wide {
  width: 168px;
}

.ol-toolbar-note {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-row-ops {
  display: inline-flex;
  align-items: center;
  flex-wrap: nowrap;
  gap: 2px;
  white-space: nowrap;
}

.ol-row-ops :deep(.el-button.is-link) {
  height: 24px;
  padding: 0 4px;
  font-size: 12px;
}

.ol-row-ops :deep(.el-button.is-link .el-icon) {
  margin-right: 2px;
  font-size: 13px;
}

.ol-table-foot {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 16px;
  margin-top: 10px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ol-foot-hint {
  display: inline-flex;
  align-items: flex-start;
  gap: 4px;
  max-width: 720px;
}

.ol-foot-hint .el-icon {
  margin-top: 2px;
  flex-shrink: 0;
  color: var(--el-color-info);
}

.ol-eq :deep(.el-table th.el-table__cell) {
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font-weight: 600;
}

.ol-eq :deep(.el-table .el-table__expanded-cell) {
  padding: 12px 16px 14px;
  background: var(--el-fill-color-lighter);
}

.ol-expand {
  padding: 2px 4px;
}

.ol-expand :deep(.el-descriptions__label) {
  width: 100px;
  color: var(--el-text-color-secondary);
  font-weight: 500;
}

/* ---------------- 统计报表 ---------------- */

.ol-stats-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px 16px;
  margin-bottom: 12px;
}

.ol-section-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-primary);
}

.ol-section-sub {
  margin-top: 3px;
  max-width: 760px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ol-stats-row {
  margin-bottom: 0;
}

.ol-card {
  margin-bottom: var(--ol-gap);
  padding: 14px 16px 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: var(--el-bg-color);
  box-sizing: border-box;
}

.ol-card-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 12px;
  font-size: 14px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-primary);
}

.ol-card-title > .el-icon {
  font-size: 16px;
  color: var(--el-color-primary);
}

.ol-card-total {
  margin-left: 2px;
  font-size: 12px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.ol-card-action {
  margin-left: auto;
}

.ol-card-foot-note {
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px dashed var(--el-border-color-lighter);
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}

.ol-card-foot-note strong {
  color: var(--el-color-primary);
  font-size: 14px;
}

.ol-bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 5px 0;
  font-size: 12px;
}

.ol-bar-label {
  width: 88px;
  flex-shrink: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--el-text-color-regular);
}

.ol-bar-track {
  flex: 1;
  min-width: 40px;
  height: 8px;
  border-radius: 4px;
  overflow: hidden;
  background: var(--el-fill-color-light);
}

.ol-bar-fill {
  height: 100%;
  min-width: 2px;
  border-radius: 4px;
  background: var(--el-color-primary);
  transition: width 0.4s ease;
}

.ol-bar-fill.is-primary {
  background: var(--el-color-primary);
}

.ol-bar-value {
  width: 108px;
  flex-shrink: 0;
  text-align: right;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.ol-bar-value span {
  margin-left: 3px;
  font-size: 11px;
  font-weight: 400;
  color: var(--el-text-color-secondary);
}

.ol-rank-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 6px 0;
}

.ol-rank-index {
  width: 22px;
  height: 22px;
  flex-shrink: 0;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
}

.ol-rank-index.is-top {
  color: var(--el-color-primary);
  background: var(--el-color-primary-light-9);
}

.ol-rank-main {
  flex: 1;
  min-width: 0;
}

.ol-rank-name {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 4px;
  font-size: 12px;
  line-height: 1.5;
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.ol-rank-name .ol-code {
  flex-shrink: 0;
}

.ol-rank-count {
  flex-shrink: 0;
  min-width: 42px;
  text-align: right;
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-regular);
  font-variant-numeric: tabular-nums;
}

.ol-chip-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(104px, 1fr));
  gap: 8px;
}

.ol-chip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
}

.ol-chip-label {
  font-size: 12px;
  line-height: 1.4;
  color: var(--el-text-color-secondary);
}

.ol-chip-value {
  font-size: 16px;
  font-weight: 650;
  line-height: 1.3;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.ol-audit-card {
  margin-top: 2px;
}

/* ---------------- 弹窗与表单 ---------------- */

.ol-form :deep(.el-form-item) {
  margin-bottom: 16px;
}

.ol-form :deep(.el-form-item:last-child) {
  margin-bottom: 4px;
}

.ol-form :deep(.el-form-item__label) {
  color: var(--el-text-color-regular);
  font-weight: 500;
}

.ol-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 16px;
}

.ol-form-tip {
  width: 100%;
  margin-top: 3px;
  font-size: 12px;
  line-height: 1.55;
  color: var(--el-text-color-secondary);
}

.ol-form-tip-block {
  margin: 0 0 4px;
}

.ol-field-stack {
  width: 100%;
  min-width: 0;
}

.ol-dialog-info {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px 12px;
  margin-bottom: 14px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  font-size: 13px;
  line-height: 1.6;
}

.ol-dialog-info > div:first-child {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  min-width: 0;
}

.ol-dialog-info-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 10px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-review-detail {
  margin-bottom: 14px;
  padding: 2px 12px;
  border-radius: 8px;
  border: 1px solid var(--el-border-color-lighter);
}

.ol-review-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 8px 0;
  font-size: 13px;
  line-height: 1.6;
}

.ol-review-row + .ol-review-row {
  border-top: 1px dashed var(--el-border-color-lighter);
}

.ol-review-label {
  width: 72px;
  flex-shrink: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-review-value {
  flex: 1;
  min-width: 0;
  color: var(--el-text-color-primary);
  word-break: break-word;
}

.ol-inline-alert {
  margin-bottom: 12px;
}

.ol-eq-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ol-eq-option-meta {
  flex-shrink: 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-resolve-consumable {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.ol-stock-preview {
  width: 100%;
}

.ol-stock-num {
  font-size: 16px;
  font-weight: 650;
  line-height: 1.4;
  color: var(--el-text-color-primary);
  font-variant-numeric: tabular-nums;
}

.ol-stock-num.is-low {
  color: var(--el-color-danger);
}

.ol-stock-unit {
  margin-left: 3px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-delta {
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.ol-delta.is-plus {
  color: var(--el-color-success);
}

.ol-delta.is-minus {
  color: var(--el-color-danger);
}

/* ---------------- 设备详情抽屉 ---------------- */

.ol-detail-head {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 6px 10px;
  min-width: 0;
}

.ol-detail-head-title {
  font-size: 16px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-detail-head-sub {
  display: inline-flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-detail-loading {
  padding: 4px 0;
}

.ol-detail-hero {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.ol-detail-name {
  font-size: 18px;
  font-weight: 650;
  line-height: 1.4;
  color: var(--el-text-color-primary);
  word-break: break-word;
}

.ol-detail-tags {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.ol-detail-desc {
  margin-bottom: 14px;
}

.ol-detail-block {
  margin-bottom: 16px;
}

.ol-detail-block-title {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.5;
  color: var(--el-text-color-primary);
}

.ol-detail-count {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 20px;
  height: 18px;
  padding: 0 6px;
  border-radius: 9px;
  font-size: 11px;
  font-weight: 500;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color);
}

.ol-detail-text {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
  font-size: 13px;
  line-height: 1.7;
  color: var(--el-text-color-regular);
  white-space: pre-wrap;
  word-break: break-word;
}

.ol-detail-empty {
  padding: 14px 12px;
  border-radius: 8px;
  border: 1px dashed var(--el-border-color-lighter);
  text-align: center;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-detail-timeline {
  padding: 4px 4px 0 2px;
}

.ol-detail-timeline :deep(.el-timeline-item__timestamp) {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.ol-timeline-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 4px 8px;
  font-size: 13px;
  line-height: 1.5;
}

.ol-timeline-op {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.ol-timeline-action {
  color: var(--el-text-color-regular);
}

.ol-timeline-detail {
  margin-top: 3px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
  white-space: pre-wrap;
  word-break: break-word;
}

.ol-detail-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  flex-wrap: wrap;
}

.ol-detail-footer :deep(.el-button + .el-button) {
  margin-left: 0;
}

/* ---------------- 响应式 ---------------- */

@media (max-width: 768px) {
  .ol-hero {
    padding: 16px;
  }

  .ol-hero-actions {
    width: 100%;
  }

  .ol-hero-actions :deep(.el-button) {
    flex: 1;
  }

  .ol-panel {
    padding: 4px 10px 12px;
  }

  .ol-stats-grid {
    grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  }

  .ol-search-input {
    width: 100%;
  }

  .ol-toolbar-left,
  .ol-toolbar-right {
    width: 100%;
  }

  .ol-filter-select,
  .ol-filter-select.is-wide {
    flex: 1;
    min-width: 120px;
    width: auto;
  }

  .ol-form-grid {
    grid-template-columns: minmax(0, 1fr);
  }

  .ol-resolve-consumable {
    flex-wrap: wrap;
  }

  .ol-bar-label {
    width: 76px;
  }

  .ol-bar-value {
    width: 98px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ol-stat,
  .ol-bar-fill {
    transition: none;
  }
}
</style>

<style>
/* 抽屉被 teleport 到 body，需使用非 scoped 样式控制内部结构 */
.ol-eq-copilot-drawer .el-drawer__body {
  padding: 0;
  overflow: hidden;
}

/* 报废原因输入弹窗（ElMessageBox teleport 到 body） */
.ol-prompt-box {
  width: 480px;
  max-width: 92vw;
}

.ol-prompt-box .el-message-box__message {
  line-height: 1.7;
}
</style>
