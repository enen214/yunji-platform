-- 需求书 F3：编辑器要有左侧菜单入口，不用「新建资讯 → 保存 → 再进编辑器」三步。
-- 只加一条导航，指向管理端的「新建攻略」页（/guide/new），不改任何既有行。
INSERT IGNORE INTO admin_navigation(route,group_name,label,group_order,sort_order)
VALUES('guide/new','内容','新建攻略',0,0);
