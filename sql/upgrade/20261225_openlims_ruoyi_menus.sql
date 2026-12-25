-- OpenLIMS 业务页面接入若依动态菜单（MySQL 8，可重复执行）。
-- 前置：已执行 sql/ry_20261117.sql 与 sql/upgrade/20261225_openlims_unified_login.sql。
-- 角色：100=teacher、101=core、102=member；admin（超级管理员）由若依自动拥有全部菜单。
-- 页面本体仍是 OpenLIMS 自己的 Vue 3 页面，但导航、面包屑、可见性改由若依 sys_menu/sys_role_menu 驱动；
-- 页面内的数据接口仍使用 /api/v1/** 与 OpenLIMS JWT 权限，不依赖若依按钮权限字符串。

INSERT INTO sys_menu
    (menu_id, menu_name, parent_id, order_num, path, component, query, route_name,
     is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time, remark)
VALUES
    (2000, '实验室开放平台', 0, 0, 'openlims', NULL, '', '',
     1, 0, 'M', '0', '0', '', 'education', 'admin', NOW(), 'OpenLIMS 业务页面入口'),
    (2001, '设备与耗材', 2000, 1, 'equipment', 'openlims/equipment/index', '', 'OpenLimsEquipment',
     1, 0, 'C', '0', '0', 'openlims:equipment:view', 'tool', 'admin', NOW(), '设备借用、维修工单、耗材库存与统计'),
    (2002, 'AI 助手', 2000, 2, 'assistant', 'openlims/ai/assistant/index', '', 'OpenLimsAiAssistant',
     1, 0, 'C', '0', '0', 'openlims:ai:use', 'message', 'admin', NOW(), '带业务上下文的智能问答与操作入口'),
    (2003, 'AI 能力平台', 2000, 3, 'platform', 'openlims/ai/platform/index', '', 'OpenLimsAiPlatform',
     1, 0, 'C', '0', '0', 'openlims:ai:manage', 'skill', 'admin', NOW(), '教师/核心成员可管理模型、知识库、技能并查看监控')
ON DUPLICATE KEY UPDATE
    menu_name = VALUES(menu_name),
    parent_id = VALUES(parent_id),
    order_num = VALUES(order_num),
    path = VALUES(path),
    component = VALUES(component),
    query = VALUES(query),
    route_name = VALUES(route_name),
    is_frame = VALUES(is_frame),
    is_cache = VALUES(is_cache),
    menu_type = VALUES(menu_type),
    visible = VALUES(visible),
    status = VALUES(status),
    perms = VALUES(perms),
    icon = VALUES(icon),
    update_by = 'admin',
    update_time = NOW(),
    remark = VALUES(remark);

-- 教师 / 核心成员：设备、AI 助手、AI 能力平台
INSERT IGNORE INTO sys_role_menu (role_id, menu_id) VALUES
    (100, 2000), (100, 2001), (100, 2002), (100, 2003),
    (101, 2000), (101, 2001), (101, 2002), (101, 2003),
    -- 普通成员：设备借用/报修与 AI 助手，不展示 AI 能力平台
    (102, 2000), (102, 2001), (102, 2002);
