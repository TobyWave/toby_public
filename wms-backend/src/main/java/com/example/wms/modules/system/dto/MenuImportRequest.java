package com.example.wms.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

/**
 * 菜单导入请求
 */
@Data
public class MenuImportRequest {
    private String revision;
    private boolean previewOnly;

    /**
     * 导入模式：
     * 单菜单：create=新建, overwrite=覆盖
     * 批量/目录：sync=智能同步（已有覆盖+缺失新建）, create_missing=仅新增缺失, create_all=全部新建
     */
    @NotBlank(message = "导入模式不能为空")
    private String mode;

    /**
     * 菜单ID（单菜单覆盖模式必填）
     */
    private Long menuId;

    /**
     * 父菜单ID（新建模式或批量导入指定目录时可选，空或0表示根目录）
     */
    private Long parentId;

    /**
     * 批量导入且指定了目标目录、且导入包为单根目录时，是否直接将目录内下属页面合并到目标目录（避免重复嵌套目录）
     */
    private Boolean mergeIntoTargetDirectory;

    /**
     * 批量导入新建菜单时是否保留导出文件中的启用状态（默认 false，新建菜单默认禁用）
     */
    private Boolean preserveStatus;

    /**
     * 批量导入时用户勾选的节点路径列表（如 ["0", "0.0", "0.1"]），为 null 表示导入全部节点
     */
    private List<String> selectedNodeKeys;

    /**
     * 导入的配置数据
     */
    @NotNull(message = "配置数据不能为空")
    private MenuExportData config;
}
