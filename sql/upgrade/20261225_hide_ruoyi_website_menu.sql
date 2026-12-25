-- 已导入若依初始数据的 MySQL 库执行一次；新库直接使用已清理的 sql/ry_20261117.sql 即可。
delete from sys_role_menu where menu_id = 4;
delete from sys_menu where menu_id = 4;
