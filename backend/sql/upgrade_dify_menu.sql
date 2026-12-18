-- ============================================================
-- Dify-AI 菜单初始化脚本（增量执行，不影响其它数据）
-- 菜单挂在「星海智询」(menu_id = 2052) 下，与「小智」「知识库」同级
-- 重复执行不会产生重复数据
-- ============================================================

INSERT INTO `sys_menu` (`menu_id`, `menu_name`, `parent_id`, `order_num`, `path`, `component`, `query`, `route_name`,
                        `is_frame`, `is_cache`, `menu_type`, `visible`, `status`, `perms`, `icon`,
                        `create_by`, `create_time`, `update_by`, `update_time`, `remark`)
SELECT 2064, 'Dify-AI', 2052, 2, 'difyAi', 'nursing/difyAi/index', NULL, '', 1, 0, 'C', '0', '0', '', 'message',
       'admin', NOW(), '', NULL, 'Dify智能体对话菜单'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `sys_menu` WHERE `menu_id` = 2064);

-- 若使用非 admin 角色，需要给对应角色授权（将 2 换成实际角色ID）
-- INSERT INTO `sys_role_menu` (`role_id`, `menu_id`) SELECT 2, 2064 FROM DUAL
-- WHERE NOT EXISTS (SELECT 1 FROM `sys_role_menu` WHERE `role_id` = 2 AND `menu_id` = 2064);
