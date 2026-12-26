-- OpenLIMS 统一登录：为若依后台增加与 OpenLIMS Role 一一对应的业务角色和演示账号。
-- 适用库：已导入 sql/ry_20261117.sql 的 MySQL 8 数据库（本地为 openlims_course）。
-- 可重复执行：按主键幂等 upsert；不修改 admin、ry 两个上游初始账号。
-- 默认演示密码均为 admin123（BCrypt 哈希与若依初始 admin 一致），仅用于课程本地演示，
-- 部署前请登录若依后台修改密码或停用 teacher / core / member 演示账号。
--
-- 角色映射（集中在 cn.openlims.platform.identity.service.AuthService#mapRuoYiRole）：
--   admin / teacher -> TEACHER（指导教师：设备耗材、AI 平台等管理权限）
--   core            -> CORE_STUDENT（核心成员：与指导教师相同的管理权限）
--   member          -> MEMBER（普通成员：仅本人借用/工单/耗材查询与 AI 助手）
--   common 等未映射角色 -> 403，禁止登录 OpenLIMS

insert into sys_role
  (role_id, role_name, role_key, role_sort, data_scope, menu_check_strictly, dept_check_strictly,
   status, del_flag, create_by, create_time, update_by, update_time, remark)
values
  (100, 'OpenLIMS 指导教师', 'teacher', 10, '1', 1, 1, '0', '0', 'admin', now(), '', null, '映射 OpenLIMS TEACHER'),
  (101, 'OpenLIMS 核心成员', 'core',    11, '1', 1, 1, '0', '0', 'admin', now(), '', null, '映射 OpenLIMS CORE_STUDENT'),
  (102, 'OpenLIMS 普通成员', 'member',  12, '1', 1, 1, '0', '0', 'admin', now(), '', null, '映射 OpenLIMS MEMBER')
on duplicate key update
  role_name = values(role_name),
  role_key = values(role_key),
  role_sort = values(role_sort),
  status = '0',
  del_flag = '0',
  remark = values(remark);

-- RuoYi 用户表演示账号：teacher / core / member，密码均为 admin123。
-- 统一登录时按 user_name 对应到 OpenLIMS accounts 表已存在的同名账号；
-- 若 RuoYi 新增了其他用户名的账号，首次换取令牌时会自动创建同名 OpenLIMS 账号（随机密码）。
insert into sys_user
  (user_id, dept_id, user_name, nick_name, user_type, email, phonenumber, sex, avatar, password,
   status, del_flag, login_ip, login_date, pwd_update_date, create_by, create_time, update_by, update_time, remark)
values
  (100, 103, 'teacher', '指导教师', '00', 'teacher@openlims.local', '13800000100', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2', '0', '0', '', null, now(), 'admin', now(), '', null, 'OpenLIMS 指导教师演示账号'),
  (101, 103, 'core',    '核心成员', '00', 'core@openlims.local',    '13800000101', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2', '0', '0', '', null, now(), 'admin', now(), '', null, 'OpenLIMS 核心成员演示账号'),
  (102, 105, 'member',  '普通成员', '00', 'member@openlims.local',  '13800000102', '0', '',
   '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2', '0', '0', '', null, now(), 'admin', now(), '', null, 'OpenLIMS 普通成员演示账号')
on duplicate key update
  nick_name = values(nick_name),
  email = values(email),
  phonenumber = values(phonenumber),
  password = values(password),
  status = '0',
  del_flag = '0',
  remark = values(remark);

insert into sys_user_role (user_id, role_id)
values (100, 100), (101, 101), (102, 102)
on duplicate key update role_id = values(role_id);
