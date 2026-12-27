package com.example.wms.modules.system.service;

import com.example.wms.entity.SysMenu;
import com.example.wms.exception.BusinessException;
import com.example.wms.modules.system.dto.*;
import com.example.wms.modules.system.dto.config.MenuConfigDO;
import com.example.wms.utils.SqlSafetyValidator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@lombok.RequiredArgsConstructor
final class MenuImportValidator {
    static final int MAX_BATCH_NODES = 500;
    static final int MAX_TREE_DEPTH = 10;
    private static final String MENU_CODE_REGEX = "[a-z][a-z0-9-]{0,63}";

    private final ObjectMapper objectMapper;

    /**
     * 计算配置差异
     */
    java.util.Map<String, com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff> calculateConfigDiff(
            SysMenu existing,
            com.example.wms.modules.system.dto.MenuExportData.MenuConfigExport newConfig) {
        java.util.Map<String, com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff> diffs =
            new java.util.LinkedHashMap<>();

        compareAndAddDiff(diffs, "菜单编码", existing.getMenuCode(), newConfig.getMenuCode());
        compareAndAddDiff(diffs, "页面名称", existing.getPageName(), newConfig.getPageName());
        compareAndAddDiff(diffs, "图标", existing.getIcon(), newConfig.getIcon());
        compareAndAddDiff(diffs, "类型编码", existing.getTypeCode(), newConfig.getTypeCode());
        compareAndAddDiff(diffs, "菜单位置", existing.getMenuPositionCode(), newConfig.getMenuPositionCode());
        compareAndAddDiff(diffs, "路由路径", existing.getUrl(), newConfig.getUrl());
        compareAndAddDiff(diffs, "链接类型", existing.getLinkType(), newConfig.getLinkType());
        compareAndAddDiff(diffs, "SQL语句", existing.getSqlText(), newConfig.getSqlText());
        compareAndAddDiff(diffs, "表名", existing.getTableName(), newConfig.getTableName());
        compareAndAddDiff(diffs, "页面类型", existing.getPageType(), newConfig.getPageType());

        // 对于JSON字段，只标记是否有变化，不显示具体内容（太长）
        String oldConfigJson = existing.getConfigJson();
        String newConfigJson = newConfig.getConfigJson();
        boolean configChanged = !java.util.Objects.equals(oldConfigJson, newConfigJson);
        if (configChanged) {
            com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff diff =
                new com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff();
            diff.setField("配置JSON");
            diff.setOldValue(oldConfigJson != null && oldConfigJson.length() > 100
                ? oldConfigJson.substring(0, 100) + "..." : oldConfigJson);
            diff.setNewValue(newConfigJson != null && newConfigJson.length() > 100
                ? newConfigJson.substring(0, 100) + "..." : newConfigJson);
            diffs.put("配置JSON", diff);
        }

        boolean i18nChanged = !java.util.Objects.equals(existing.getI18nJson(), newConfig.getI18nJson());
        if (i18nChanged) {
            com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff diff =
                new com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff();
            diff.setField("多语言配置");
            String oldI18n = existing.getI18nJson();
            String newI18n = newConfig.getI18nJson();
            diff.setOldValue(oldI18n != null && oldI18n.length() > 100
                ? oldI18n.substring(0, 100) + "..." : oldI18n);
            diff.setNewValue(newI18n != null && newI18n.length() > 100
                ? newI18n.substring(0, 100) + "..." : newI18n);
            diffs.put("多语言配置", diff);
        }

        return diffs;
    }

    /**
     * 比较并添加差异
     */
    private void compareAndAddDiff(
            java.util.Map<String, com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff> diffs,
            String fieldName, String oldValue, String newValue) {
        if (!java.util.Objects.equals(oldValue, newValue)) {
            com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff diff =
                new com.example.wms.modules.system.dto.MenuImportResponse.ConfigDiff();
            diff.setField(fieldName);
            diff.setOldValue(oldValue);
            diff.setNewValue(newValue);
            diffs.put(fieldName, diff);
        }
    }

    /**
     * 验证导入配置
     */
    void validateImportConfig(com.example.wms.modules.system.dto.MenuExportData.MenuConfigExport menuConfig) {
        if (menuConfig == null) {
            throw new BusinessException("菜单配置不能为空");
        }
        if (!StringUtils.hasText(menuConfig.getPageName())) {
            throw new BusinessException("页面名称不能为空");
        }
        if (!StringUtils.hasText(menuConfig.getTypeCode())) {
            throw new BusinessException("类型编码不能为空");
        }
        if (StringUtils.hasText(menuConfig.getMenuCode())) {
            String normalized = menuConfig.getMenuCode().trim().toLowerCase(Locale.ROOT);
            if (!normalized.matches(MENU_CODE_REGEX)) {
                throw new BusinessException("菜单编码格式不合法（需以英文字母开头，仅允许字母、数字和短横线，最长64位）: " + menuConfig.getMenuCode());
            }
        }

        // 验证configJson格式
        if (StringUtils.hasText(menuConfig.getConfigJson())) {
            try {
                objectMapper.readValue(menuConfig.getConfigJson(), MenuConfigDO.class);
            } catch (JsonProcessingException e) {
                throw new BusinessException("菜单配置JSON格式错误: " + e.getMessage());
            }
        }

        // SQL安全验证（只验证sqlText字段，不验证configJson中的按钮SQL）
        // sqlText为空时跳过验证（可能是目录类型的菜单）
        if (StringUtils.hasText(menuConfig.getSqlText())) {
            if (!isSafeSqlForImport(menuConfig.getSqlText())) {
                throw new BusinessException("sqlText包含不安全的操作");
            }
        }
    }

    /**
     * 验证批量/目录导入菜单树
     */
    void validateBatchImportConfigs(List<MenuExportData.MenuConfigExport> roots) {
        if (roots == null || roots.isEmpty()) {
            throw new BusinessException("导入配置中没有可导入的菜单");
        }
        Set<String> seenCodes = new HashSet<>();
        int[] counter = {0};
        validateBatchNodes(roots, 0, "", seenCodes, counter);
    }

    private void validateBatchNodes(
            List<MenuExportData.MenuConfigExport> nodes,
            int depth,
            String pathPrefix,
            Set<String> seenCodes,
            int[] counter) {
        if (depth > MAX_TREE_DEPTH) {
            throw new BusinessException("导入菜单层级过深，最多支持 " + MAX_TREE_DEPTH + " 层");
        }
        for (MenuExportData.MenuConfigExport node : nodes) {
            if (++counter[0] > MAX_BATCH_NODES) {
                throw new BusinessException("单次最多导入 " + MAX_BATCH_NODES + " 个菜单");
            }
            String nodeLabel = node != null && StringUtils.hasText(node.getPageName())
                    ? (pathPrefix.isEmpty() ? node.getPageName() : pathPrefix + " / " + node.getPageName())
                    : (pathPrefix.isEmpty() ? "未命名菜单" : pathPrefix + " / 未命名菜单");
            try {
                validateImportConfig(node);
            } catch (BusinessException ex) {
                throw new BusinessException("菜单「" + nodeLabel + "」校验失败: " + ex.getMessage());
            }
            if (StringUtils.hasText(node.getMenuCode())) {
                String normalizedCode = node.getMenuCode().trim().toLowerCase(Locale.ROOT);
                if (!seenCodes.add(normalizedCode)) {
                    throw new BusinessException("导入文件中存在重复的菜单编码: " + normalizedCode);
                }
            }
            if (node.getChildren() != null && !node.getChildren().isEmpty()) {
                validateBatchNodes(node.getChildren(), depth + 1, nodeLabel, seenCodes, counter);
            }
        }
    }

    /**
     * 导入时的SQL安全验证（比普通验证更宽松，因为这是从已存在的配置导入）
     * @param sql 要验证的SQL
     * @return true=安全, false=不安全
     */
    private boolean isSafeSqlForImport(String sql) {
        try {
            SqlSafetyValidator.assertSavedMenuSelect(sql);
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }
}
