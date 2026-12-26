// OpenLIMS 的业务前端与若依管理端并行部署：
// 开发时若依端独立跑在 5174 端口并使用 /ruoyi/ 基础路径，生产由反向代理挂到同源 /ruoyi/。
// 通知等入口若指向若依业务页（如设备中心），需要整页跳转到对应应用，而不是走旧门户路由。
const RUOYI_ADMIN_BASE = import.meta.env.DEV ? 'http://localhost:5174/ruoyi/' : '/ruoyi/'

const LEGACY_RUOYI_PATHS = {
  '/equipment': '/openlims/equipment',
  '/admin/ai': '/openlims/platform',
}

export function resolvePortalTarget(targetPath) {
  if (!targetPath) return null
  const path = LEGACY_RUOYI_PATHS[targetPath] || targetPath
  if (path.startsWith('/ruoyi/') || path.startsWith('/openlims/')) {
    const relative = path.startsWith('/ruoyi/') ? path.slice('/ruoyi/'.length) : path.slice(1)
    return { href: `${RUOYI_ADMIN_BASE}${relative}` }
  }
  return { to: path }
}
