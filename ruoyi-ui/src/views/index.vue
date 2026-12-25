<template>
  <div class="app-container ol-home">
    <section class="ol-home-hero">
      <div>
        <p class="ol-home-kicker">OpenLIMS · 实验室开放平台</p>
        <h1>{{ greeting }}，{{ displayName }}</h1>
        <p class="ol-home-sub">今天是 {{ today }}。从下面的工作入口开始设备管理、智能问答或后台维护。</p>
      </div>
      <div class="ol-home-role">
        <span class="ol-home-role-label">当前账号</span>
        <span class="ol-home-role-value">{{ displayName }}</span>
        <span class="ol-home-role-meta">{{ roleText }} · {{ userStore.name }}</span>
      </div>
    </section>

    <section class="ol-home-grid" aria-label="工作入口">
      <article class="ol-home-card">
        <span class="ol-home-icon"><el-icon :size="22"><Monitor /></el-icon></span>
        <h2>设备与耗材</h2>
        <p>查看设备台账与库存，提交借用申请或报修；管理员可审批借用、处理维修工单、录入出入库并查看统计报表。</p>
        <el-button type="primary" @click="go('/openlims/equipment')">
          进入设备中心
          <el-icon class="el-icon--right"><ArrowRight /></el-icon>
        </el-button>
      </article>

      <article class="ol-home-card">
        <span class="ol-home-icon"><el-icon :size="22"><MagicStick /></el-icon></span>
        <h2>AI 助手</h2>
        <p>用自然语言查询设备位置与耗材余量，检索实验室知识库，并在确认后由工具代建借用申请或维修工单。</p>
        <el-button type="primary" @click="go('/openlims/assistant')">
          打开 AI 助手
          <el-icon class="el-icon--right"><ArrowRight /></el-icon>
        </el-button>
      </article>

      <article v-if="canManageAi" class="ol-home-card">
        <span class="ol-home-icon"><el-icon :size="22"><Cpu /></el-icon></span>
        <h2>AI 能力平台</h2>
        <p>维护模型接入、知识库文档、技能 SOP 与工具配置，查看调用量、成功率、耗时与知识库引用情况。</p>
        <el-button type="primary" @click="go('/openlims/platform')">
          进入能力平台
          <el-icon class="el-icon--right"><ArrowRight /></el-icon>
        </el-button>
      </article>
    </section>

    <section class="ol-home-links" aria-label="快捷入口">
      <span class="ol-home-links-title">快捷入口</span>
      <button type="button" class="ol-home-link" @click="go('/user/profile')">
        <el-icon><User /></el-icon>个人中心
      </button>
      <button v-if="canManageSystem" type="button" class="ol-home-link" @click="go('/system/user')">
        <el-icon><Setting /></el-icon>系统管理
      </button>
      <button v-if="canManageSystem" type="button" class="ol-home-link" @click="go('/monitor/server')">
        <el-icon><DataAnalysis /></el-icon>服务监控
      </button>
    </section>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import useUserStore from '@/store/modules/user'

const router = useRouter()
const userStore = useUserStore()

const displayName = computed(() => userStore.nickName || userStore.name || '用户')
const roleText = computed(() => {
  if (userStore.roles.includes('admin')) return '超级管理员'
  if (userStore.permissions.includes('openlims:ai:manage')) return '教师 / 核心成员'
  return '实验室成员'
})
const canManageAi = computed(
  () => userStore.roles.includes('admin') || userStore.permissions.includes('openlims:ai:manage')
)
const canManageSystem = computed(() => userStore.roles.includes('admin'))
const greeting = computed(() => {
  const hour = new Date().getHours()
  if (hour < 6) return '夜深了'
  if (hour < 12) return '上午好'
  if (hour < 18) return '下午好'
  return '晚上好'
})
const today = new Date().toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' })

function go(path) {
  router.push(path)
}
</script>

<style scoped>
.ol-home {
  --ol-orange: #d95f18;
  --ol-orange-soft: #fff4ea;
  --ol-ink: var(--el-text-color-primary);
  --ol-muted: var(--el-text-color-secondary);
  display: flex;
  flex-direction: column;
  gap: 20px;
  min-height: calc(100vh - 84px);
}

.ol-home-hero {
  display: flex;
  justify-content: space-between;
  gap: 24px;
  flex-wrap: wrap;
  padding: 28px 30px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 18px;
  background:
    radial-gradient(circle at 92% 18%, rgba(217, 95, 24, 0.18), transparent 38%),
    linear-gradient(120deg, var(--ol-orange-soft), var(--el-bg-color) 58%);
}

.ol-home-kicker {
  margin: 0 0 8px;
  color: var(--ol-orange);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.12em;
}

.ol-home-hero h1 {
  margin: 0 0 8px;
  color: var(--ol-ink);
  font-size: clamp(24px, 2.6vw, 34px);
  line-height: 1.25;
}

.ol-home-sub {
  margin: 0;
  color: var(--ol-muted);
  font-size: 14px;
  line-height: 1.7;
}

.ol-home-role {
  display: flex;
  flex-direction: column;
  justify-content: center;
  min-width: 190px;
  padding: 14px 18px;
  border-radius: 14px;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
}

.ol-home-role-label {
  color: var(--ol-muted);
  font-size: 12px;
}

.ol-home-role-value {
  margin-top: 4px;
  color: var(--ol-ink);
  font-size: 18px;
  font-weight: 700;
}

.ol-home-role-meta {
  margin-top: 4px;
  color: var(--ol-muted);
  font-size: 12px;
}

.ol-home-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 18px;
}

.ol-home-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 24px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 16px;
  background: var(--el-bg-color);
  transition: transform 0.2s ease, box-shadow 0.2s ease, border-color 0.2s ease;
}

.ol-home-card:hover {
  transform: translateY(-2px);
  border-color: rgba(217, 95, 24, 0.35);
  box-shadow: 0 14px 34px rgba(24, 28, 38, 0.08);
}

.ol-home-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  border-radius: 12px;
  color: var(--ol-orange);
  background: var(--ol-orange-soft);
}

.ol-home-card h2 {
  margin: 4px 0 0;
  color: var(--ol-ink);
  font-size: 18px;
}

.ol-home-card p {
  flex: 1;
  margin: 0 0 6px;
  color: var(--ol-muted);
  font-size: 13px;
  line-height: 1.75;
}

.ol-home-card .el-button {
  align-self: flex-start;
}

.ol-home-links {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  padding: 14px 18px;
  border: 1px dashed var(--el-border-color);
  border-radius: 14px;
  background: var(--el-fill-color-blank);
}

.ol-home-links-title {
  margin-right: 4px;
  color: var(--ol-muted);
  font-size: 12px;
  font-weight: 600;
}

.ol-home-link {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  padding: 0 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 999px;
  background: var(--el-bg-color);
  color: var(--ol-ink);
  font-size: 13px;
  cursor: pointer;
  transition: color 0.2s ease, border-color 0.2s ease;
}

.ol-home-link:hover,
.ol-home-link:focus-visible {
  color: var(--ol-orange);
  border-color: rgba(217, 95, 24, 0.45);
  outline: none;
}

@media (max-width: 768px) {
  .ol-home-hero {
    padding: 20px;
  }

  .ol-home-role {
    width: 100%;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ol-home-card,
  .ol-home-link {
    transition: none;
  }

  .ol-home-card:hover {
    transform: none;
  }
}
</style>
