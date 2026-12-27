-- MySQL 8，幂等扩容菜单表及归档表的大文本列，避免超过 64KB 的菜单配置归档失败。
SET NAMES utf8mb4;

SET @ddl = IF(
    EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fts_sys_menu_archive'
          AND column_name = 'config_json'
          AND LOWER(data_type) = 'longtext'
    )
    AND EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fts_sys_menu_archive'
          AND column_name = 'i18n_json'
          AND LOWER(data_type) = 'longtext'
    )
    AND EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fts_sys_menu_archive'
          AND column_name = 'sql_text'
          AND LOWER(data_type) = 'longtext'
    ),
    'SELECT 1',
    'ALTER TABLE fts_sys_menu_archive
        MODIFY COLUMN sql_text LONGTEXT COLLATE utf8mb4_unicode_ci COMMENT ''SQL查询语句'',
        MODIFY COLUMN config_json LONGTEXT COLLATE utf8mb4_unicode_ci COMMENT ''菜单配置JSON'',
        MODIFY COLUMN i18n_json LONGTEXT COLLATE utf8mb4_unicode_ci COMMENT ''多语言配置JSON'''
);
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

SET @ddl_menu = IF(
    EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fts_sys_menu'
          AND column_name = 'config_json'
          AND LOWER(data_type) = 'longtext'
    )
    AND EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fts_sys_menu'
          AND column_name = 'i18n_json'
          AND LOWER(data_type) = 'longtext'
    )
    AND EXISTS(
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'fts_sys_menu'
          AND column_name = 'sql_text'
          AND LOWER(data_type) = 'longtext'
    ),
    'SELECT 1',
    'ALTER TABLE fts_sys_menu
        MODIFY COLUMN sql_text LONGTEXT COLLATE utf8mb4_unicode_ci COMMENT ''SQL查询语句'',
        MODIFY COLUMN config_json LONGTEXT COLLATE utf8mb4_unicode_ci COMMENT ''菜单配置JSON'',
        MODIFY COLUMN i18n_json LONGTEXT COLLATE utf8mb4_unicode_ci COMMENT ''多语言配置JSON'''
);
PREPARE stmt_menu FROM @ddl_menu;
EXECUTE stmt_menu;
DEALLOCATE PREPARE stmt_menu;
