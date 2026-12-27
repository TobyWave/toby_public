package com.example.wms.modules.system.dto;

import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 菜单导入响应
 */
@Data
public class MenuImportResponse {

    /**
     * 菜单ID（单菜单导入返回）
     */
    private Long menuId;

    /**
     * 页面名称（单菜单导入返回）
     */
    private String pageName;

    /**
     * 是否为批量/目录导入结果
     */
    private boolean batch;

    /**
     * 批量导入总数
     */
    private int totalCount;

    /**
     * 预计/实际新建数量
     */
    private int createdCount;

    /**
     * 预计/实际覆盖更新数量
     */
    private int updatedCount;

    /**
     * 预计/实际跳过数量
     */
    private int skippedCount;

    /**
     * 批量导入明细
     */
    private List<MenuImportItemResult> items;

    /**
     * 警告信息
     */
    private List<String> warnings;

    /**
     * 配置差异预览（单菜单覆盖模式）
     */
    private Map<String, ConfigDiff> diffs;

    /**
     * 批量导入单节点预览/结果
     */
    @Data
    public static class MenuImportItemResult {
        private String nodeKey;
        private String parentNodeKey;
        private int depth;
        private String pathLabel;
        private String pageName;
        private String menuCode;
        private String resolvedMenuCode;
        private String pageType;
        /**
         * create=新建, update=覆盖更新, skip=跳过
         */
        private String action;
        private Long targetMenuId;
        private String targetPageName;
        private String reason;
        private Map<String, ConfigDiff> diffs;
    }

    /**
     * 配置差异
     */
    @Data
    public static class ConfigDiff {
        /**
         * 字段名称
         */
        private String field;

        /**
         * 旧值
         */
        private String oldValue;

        /**
         * 新值
         */
        private String newValue;
    }
}
