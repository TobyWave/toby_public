package com.example.wms.modules.system.dto;

import lombok.Data;

/**
 * 菜单导出请求
 */
@Data
public class MenuExportRequest {

    /**
     * 导出范围：single=单个菜单（默认）, directory=当前菜单目录及下属所有页面, all=所有菜单
     */
    private String scope = "single";

    /**
     * 菜单ID（scope=single 或 directory 时必填）
     */
    private Long menuId;

    /**
     * scope=directory 时是否包含该目录节点本身（默认 true）
     */
    private Boolean includeSelf = true;
}
