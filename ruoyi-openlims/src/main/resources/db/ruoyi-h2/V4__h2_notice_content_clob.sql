-- 若依公告 Mapper 使用 cast(notice_content as char)；H2 2.x 不允许 BLOB 转字符，改为 CLOB 以保持同一 SQL。
alter table sys_notice alter column notice_content clob;
