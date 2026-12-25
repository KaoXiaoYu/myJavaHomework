-- OpenLIMS 管理端不展示若依官网外链菜单（管理员默认拥有全部菜单，普通角色需同时清理授权关系）。
delete from sys_role_menu where menu_id = 4;
delete from sys_menu where menu_id = 4;
