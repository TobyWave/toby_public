package com.example.wms.modules.system.dto;

import lombok.Data;

import java.util.List;

/**
 * 菜单导出数据
 */
@Data
public class MenuExportData {

    /**
     * 版本号（单菜单导出为 1.0.0，目录/全量导出为 2.0.0）
     */
    private String version = "1.0.0";

    /**
     * 导出范围：single=单个菜单, directory=目录及其下所有页面, all=所有菜单
     */
    private String scope;

    /**
     * 导出时间
     */
    private String exportTime;

    /**
     * 导出人
     */
    private String exportedBy;

    /**
     * 单个菜单配置（scope=single 时使用）
     */
    private MenuConfigExport menu;

    /**
     * 菜单树配置列表（scope=directory 或 all 时使用）
     */
    private List<MenuConfigExport> menus;

    /**
     * 菜单配置导出
     */
    @Data
    public static class MenuConfigExport {
        /**
         * 页面名称
         */
        private String pageName;
        private String menuCode;

        /**
         * 图标
         */
        private String icon;

        /**
         * 类型编码
         */
        private String typeCode;

        /**
         * 菜单位置编码
         */
        private String menuPositionCode;

        /**
         * 排序号
         */
        private Integer sortNumber;

        /**
         * 路由路径
         */
        private String url;

        /**
         * 链接类型
         */
        private String linkType;

        /**
         * SQL语句
         */
        private String sqlText;

        /**
         * 表名
         */
        private String tableName;

        /**
         * 页面类型
         */
        private String pageType;

        /**
         * 配置JSON
         */
        private String configJson;

        /**
         * 多语言配置JSON
         */
        private String i18nJson;

        /**
         * 状态：0=禁用, 1=启用
         */
        private Integer status;

        /**
         * 备注
         */
        private String remark;

        /**
         * 子菜单列表（目录导出或全量导出时保留层级结构）
         */
        private List<MenuConfigExport> children;
    }
}
