-- 2026-12-25 清理从若依脚手架继承、但 OpenLIMS 不再使用的功能数据。
-- 适用：已经导入过旧版 sql/ry_20261117.sql 的 MySQL 库（幂等，可重复执行）。
-- 全新初始化直接使用已清理的 sql/ry_20261117.sql，不需要再执行本脚本。
-- 定时任务（sys_job / QRTZ_*）、代码生成（gen_table*）、Druid 控制台菜单与
-- 若依自带演示公告均不再保留；菜单编号 3/110/111/115/116/117/1049-1060。

-- 1. 角色-菜单授权（兼容历史自定义角色）
delete from sys_role_menu where menu_id in (3, 110, 111, 115, 116, 117, 1049, 1050, 1051, 1052, 1053, 1054, 1055, 1056, 1057, 1058, 1059, 1060);

-- 2. 若依演示公告及其已读记录
delete from sys_notice_read
where notice_id in (
  select notice_id from sys_notice
  where (notice_id = 1 and notice_title = '温馨提醒：2018-07-01 若依新版本发布啦')
     or (notice_id = 2 and notice_title = '维护通知：2018-07-01 若依系统凌晨维护')
     or (notice_id = 3 and notice_title = '若依开源框架介绍')
);
delete from sys_notice
where (notice_id = 1 and notice_title = '温馨提醒：2018-07-01 若依新版本发布啦')
   or (notice_id = 2 and notice_title = '维护通知：2018-07-01 若依系统凌晨维护')
   or (notice_id = 3 and notice_title = '若依开源框架介绍');

-- 3. 菜单与定时任务字典
delete from sys_menu where menu_id in (3, 110, 111, 115, 116, 117, 1049, 1050, 1051, 1052, 1053, 1054, 1055, 1056, 1057, 1058, 1059, 1060);
delete from sys_dict_data where dict_type in ('sys_job_status', 'sys_job_group');
delete from sys_dict_type where dict_type in ('sys_job_status', 'sys_job_group');

-- 4. 已移除模块的数据表
drop table if exists sys_job_log;
drop table if exists sys_job;
drop table if exists gen_table_column;
drop table if exists gen_table;
drop table if exists QRTZ_FIRED_TRIGGERS;
drop table if exists QRTZ_PAUSED_TRIGGER_GRPS;
drop table if exists QRTZ_SCHEDULER_STATE;
drop table if exists QRTZ_LOCKS;
drop table if exists QRTZ_SIMPLE_TRIGGERS;
drop table if exists QRTZ_SIMPROP_TRIGGERS;
drop table if exists QRTZ_CRON_TRIGGERS;
drop table if exists QRTZ_BLOB_TRIGGERS;
drop table if exists QRTZ_TRIGGERS;
drop table if exists QRTZ_JOB_DETAILS;
drop table if exists QRTZ_CALENDARS;
