package com.example.wms.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.example.wms.entity.SysMenu;
import com.example.wms.exception.BusinessException;
import com.example.wms.modules.system.dto.MenuExportData;
import com.example.wms.modules.system.dto.MenuExportRequest;
import com.example.wms.modules.system.dto.MenuImportRequest;
import com.example.wms.modules.system.dto.MenuImportResponse;
import com.example.wms.modules.system.mapper.MenuMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * 菜单配置导入导出支持（单菜单 / 目录及下属页面 / 全部菜单）
 */
@Slf4j
@RequiredArgsConstructor
final class MenuTransferSupport {

    static final String SCOPE_SINGLE = "single";
    static final String SCOPE_DIRECTORY = "directory";
    static final String SCOPE_ALL = "all";

    static final String BATCH_MODE_SYNC = "sync";
    static final String BATCH_MODE_CREATE_MISSING = "create_missing";
    static final String BATCH_MODE_CREATE_ALL = "create_all";

    private static final Comparator<SysMenu> MENU_ORDER = Comparator
            .comparing((SysMenu m) -> m.getSortNumber() == null ? Integer.MAX_VALUE : m.getSortNumber())
            .thenComparing(m -> m.getId() == null ? Long.MAX_VALUE : m.getId());

    private final MenuMapper menuMapper;
    private final ObjectMapper objectMapper;

    MenuExportData exportMenus(MenuExportRequest request, List<SysMenu> visibleMenus, String exportedBy) {
        String scope = normalizeExportScope(request == null ? null : request.getScope());
        MenuExportData exportData = new MenuExportData();
        exportData.setScope(scope);
        exportData.setExportTime(LocalDateTime.now().toString());
        exportData.setExportedBy(exportedBy);

        if (SCOPE_SINGLE.equals(scope)) {
            if (request == null || request.getMenuId() == null) {
                throw new BusinessException("菜单ID不能为空");
            }
            SysMenu menu = menuMapper.selectById(request.getMenuId());
            if (menu == null) {
                throw new BusinessException("菜单不存在");
            }
            exportData.setVersion("1.0.0");
            exportData.setMenu(toExportConfig(menu));
            log.info("菜单配置导出成功: scope=single, menuId={}, pageName={}", menu.getId(), menu.getPageName());
            return exportData;
        }

        List<SysMenu> safeMenus = visibleMenus == null ? List.of() : visibleMenus;
        Map<Long, SysMenu> visibleById = new LinkedHashMap<>();
        Map<Long, List<SysMenu>> childrenMap = new HashMap<>();
        for (SysMenu menu : safeMenus) {
            if (menu == null || menu.getId() == null) continue;
            visibleById.put(menu.getId(), menu);
            Long pid = menu.getParentId() == null ? 0L : menu.getParentId();
            childrenMap.computeIfAbsent(pid, ignored -> new ArrayList<>()).add(menu);
        }
        childrenMap.values().forEach(list -> list.sort(MENU_ORDER));

        if (SCOPE_DIRECTORY.equals(scope)) {
            if (request.getMenuId() == null) {
                throw new BusinessException("导出目录时菜单ID不能为空");
            }
            SysMenu root = visibleById.get(request.getMenuId());
            if (root == null) {
                SysMenu raw = menuMapper.selectById(request.getMenuId());
                if (raw == null) {
                    throw new BusinessException("菜单不存在");
                }
                throw new BusinessException("当前菜单不可导出");
            }
            Set<Long> visited = new HashSet<>();
            MenuExportData.MenuConfigExport rootExport = buildExportTree(root, childrenMap, visited);
            boolean includeSelf = !Boolean.FALSE.equals(request.getIncludeSelf());
            List<MenuExportData.MenuConfigExport> menus;
            if (includeSelf) {
                menus = List.of(rootExport);
            } else {
                menus = rootExport.getChildren() == null ? List.of() : rootExport.getChildren();
                if (menus.isEmpty()) {
                    throw new BusinessException("当前菜单目录下没有可导出的页面");
                }
            }
            exportData.setVersion("2.0.0");
            exportData.setMenus(menus);
            log.info("目录菜单配置导出成功: scope=directory, menuId={}, pageName={}, includeSelf={}, count={}",
                    root.getId(), root.getPageName(), includeSelf, countNodes(menus));
            return exportData;
        }

        // SCOPE_ALL
        List<SysMenu> rootMenus = new ArrayList<>();
        for (SysMenu menu : visibleById.values()) {
            Long pid = menu.getParentId();
            if (pid == null || pid <= 0L || !visibleById.containsKey(pid)) {
                rootMenus.add(menu);
            }
        }
        rootMenus.sort(MENU_ORDER);
        Set<Long> visited = new HashSet<>();
        List<MenuExportData.MenuConfigExport> exportedRoots = new ArrayList<>();
        for (SysMenu root : rootMenus) {
            if (visited.contains(root.getId())) continue;
            exportedRoots.add(buildExportTree(root, childrenMap, visited));
        }
        if (exportedRoots.isEmpty()) {
            throw new BusinessException("当前没有可导出的菜单");
        }
        exportData.setVersion("2.0.0");
        exportData.setMenus(exportedRoots);
        log.info("全量菜单配置导出成功: scope=all, rootCount={}, totalCount={}",
                exportedRoots.size(), countNodes(exportedRoots));
        return exportData;
    }

    static boolean isBatchImportRequest(MenuImportRequest request) {
        if (request == null || request.getConfig() == null) return false;
        MenuExportData config = request.getConfig();
        if (config.getMenus() != null && !config.getMenus().isEmpty()) {
            return true;
        }
        String mode = request.getMode();
        return BATCH_MODE_SYNC.equals(mode)
                || BATCH_MODE_CREATE_MISSING.equals(mode)
                || BATCH_MODE_CREATE_ALL.equals(mode);
    }

    MenuImportResponse importBatchMenus(
            MenuImportRequest request,
            String operator,
            Consumer<SysMenu> archiveAction,
            BiConsumer<Long, String> syncButtonsAction) {
        MenuExportData config = request.getConfig();
        List<MenuExportData.MenuConfigExport> roots = extractBatchRoots(config);
        MenuImportValidator validator = new MenuImportValidator(objectMapper);
        validator.validateBatchImportConfigs(roots);

        String batchMode = normalizeBatchMode(request.getMode());
        long targetParentId = request.getParentId() != null && request.getParentId() > 0 ? request.getParentId() : 0L;
        SysMenu targetParent = null;
        if (targetParentId > 0L) {
            targetParent = menuMapper.selectById(targetParentId);
            if (targetParent == null) {
                throw new BusinessException("目标父菜单不存在");
            }
        }

        boolean singleRootDirectory = roots.size() == 1 && isDirectoryNode(roots.get(0));
        boolean mergeRoot = false;
        if (targetParent != null && singleRootDirectory) {
            if (request.getMergeIntoTargetDirectory() != null) {
                mergeRoot = request.getMergeIntoTargetDirectory();
            } else {
                String rootCode = normalizeCode(roots.get(0).getMenuCode());
                mergeRoot = StringUtils.hasText(targetParent.getMenuCode())
                        && StringUtils.hasText(rootCode)
                        && targetParent.getMenuCode().equalsIgnoreCase(rootCode);
            }
        }

        Set<String> selectedSet = request.getSelectedNodeKeys() == null
                ? null : new HashSet<>(request.getSelectedNodeKeys());
        if (!request.isPreviewOnly() && selectedSet != null && selectedSet.isEmpty()) {
            throw new BusinessException("请至少选择一个要导入的菜单");
        }

        List<SysMenu> allActiveMenus = menuMapper.selectAllMenus();
        Map<String, SysMenu> activeByCode = new HashMap<>();
        Map<Long, SysMenu> activeById = new HashMap<>();
        if (allActiveMenus != null) {
            for (SysMenu m : allActiveMenus) {
                if (m == null || m.getId() == null) continue;
                activeById.put(m.getId(), m);
                if (StringUtils.hasText(m.getMenuCode())) {
                    activeByCode.put(m.getMenuCode().trim().toLowerCase(Locale.ROOT), m);
                }
            }
        }

        BatchContext ctx = new BatchContext(
                request,
                config,
                batchMode,
                targetParentId,
                targetParent,
                selectedSet,
                operator,
                validator,
                archiveAction,
                syncButtonsAction,
                activeByCode,
                activeById
        );

        for (int i = 0; i < roots.size(); i++) {
            boolean isMergedRoot = mergeRoot && i == 0;
            processNode(ctx, roots.get(i), String.valueOf(i), null, 0, "", targetParentId, isMergedRoot);
        }

        MenuImportResponse response = new MenuImportResponse();
        response.setBatch(true);
        response.setItems(ctx.items);
        response.setWarnings(ctx.warnings);
        response.setTotalCount(ctx.items.size());

        int created = 0;
        int updated = 0;
        int skipped = 0;
        for (MenuImportResponse.MenuImportItemResult item : ctx.items) {
            if ("create".equals(item.getAction())) {
                created++;
                if (response.getMenuId() == null && item.getTargetMenuId() != null) {
                    response.setMenuId(item.getTargetMenuId());
                    response.setPageName(item.getPageName());
                }
            } else if ("update".equals(item.getAction())) {
                updated++;
                if (response.getMenuId() == null && item.getTargetMenuId() != null) {
                    response.setMenuId(item.getTargetMenuId());
                    response.setPageName(item.getPageName());
                }
            } else {
                skipped++;
            }
        }
        response.setCreatedCount(created);
        response.setUpdatedCount(updated);
        response.setSkippedCount(skipped);

        if (!request.isPreviewOnly()) {
            log.info("批量导入菜单完成: mode={}, previewOnly=false, total={}, created={}, updated={}, skipped={}",
                    batchMode, response.getTotalCount(), created, updated, skipped);
        }
        return response;
    }

    private void processNode(
            BatchContext ctx,
            MenuExportData.MenuConfigExport node,
            String nodeKey,
            String parentNodeKey,
            int depth,
            String pathPrefix,
            long resolvedParentId,
            boolean isMergedRoot) {
        String pathLabel = pathPrefix.isEmpty() ? node.getPageName() : pathPrefix + " / " + node.getPageName();
        boolean selected = ctx.selectedSet == null || ctx.selectedSet.contains(nodeKey);
        String requestedCode = normalizeCode(node.getMenuCode());

        MenuImportResponse.MenuImportItemResult item = new MenuImportResponse.MenuImportItemResult();
        item.setNodeKey(nodeKey);
        item.setParentNodeKey(parentNodeKey);
        item.setDepth(depth);
        item.setPathLabel(pathLabel);
        item.setPageName(node.getPageName());
        item.setMenuCode(requestedCode);
        item.setPageType(node.getPageType());

        long nextParentId;
        if (isMergedRoot && ctx.targetParent != null) {
            boolean sameTargetDir = StringUtils.hasText(ctx.targetParent.getMenuCode())
                    && StringUtils.hasText(requestedCode)
                    && ctx.targetParent.getMenuCode().equalsIgnoreCase(requestedCode);
            if (BATCH_MODE_SYNC.equals(ctx.batchMode) && sameTargetDir && selected) {
                applyUpdate(ctx, item, node, ctx.targetParent, ctx.targetParent.getParentId());
            } else {
                item.setAction("skip");
                item.setTargetMenuId(ctx.targetParent.getId());
                item.setTargetPageName(ctx.targetParent.getPageName());
                item.setResolvedMenuCode(ctx.targetParent.getMenuCode());
                item.setReason(selected ? "已对齐目标目录，仅导入其下属页面" : "未勾选");
            }
            nextParentId = ctx.targetParent.getId();
        } else {
            SysMenu existing = StringUtils.hasText(requestedCode) ? ctx.activeByCode.get(requestedCode) : null;
            if (!selected) {
                item.setAction("skip");
                item.setReason("未勾选");
                if (existing != null) {
                    item.setTargetMenuId(existing.getId());
                    item.setTargetPageName(existing.getPageName());
                    item.setResolvedMenuCode(existing.getMenuCode());
                    nextParentId = existing.getId();
                } else {
                    item.setResolvedMenuCode(requestedCode);
                    nextParentId = resolvedParentId;
                }
            } else if (BATCH_MODE_SYNC.equals(ctx.batchMode)) {
                if (existing != null) {
                    long desiredParentId = resolveUpdatedParentId(ctx, existing, parentNodeKey, resolvedParentId, pathLabel);
                    applyUpdate(ctx, item, node, existing, desiredParentId);
                    nextParentId = existing.getId();
                } else {
                    nextParentId = applyCreate(ctx, item, node, requestedCode, pathLabel, resolvedParentId);
                }
            } else if (BATCH_MODE_CREATE_MISSING.equals(ctx.batchMode)) {
                if (existing != null) {
                    item.setAction("skip");
                    item.setTargetMenuId(existing.getId());
                    item.setTargetPageName(existing.getPageName());
                    item.setResolvedMenuCode(existing.getMenuCode());
                    item.setReason("菜单编码已存在，已跳过");
                    nextParentId = existing.getId();
                } else {
                    nextParentId = applyCreate(ctx, item, node, requestedCode, pathLabel, resolvedParentId);
                }
            } else {
                // create_all
                nextParentId = applyCreate(ctx, item, node, requestedCode, pathLabel, resolvedParentId);
            }
        }

        ctx.items.add(item);

        List<MenuExportData.MenuConfigExport> children = node.getChildren();
        if (children != null && !children.isEmpty()) {
            for (int i = 0; i < children.size(); i++) {
                processNode(ctx, children.get(i), nodeKey + "." + i, nodeKey, depth + 1, pathLabel, nextParentId, false);
            }
        }
    }

    private long resolveUpdatedParentId(
            BatchContext ctx,
            SysMenu existing,
            String parentNodeKey,
            long resolvedParentId,
            String pathLabel) {
        Long currentParentId = existing.getParentId() == null ? 0L : existing.getParentId();
        long candidate;
        if (parentNodeKey != null) {
            candidate = resolvedParentId;
        } else if (ctx.targetParentId > 0L) {
            candidate = ctx.targetParentId;
        } else if (SCOPE_ALL.equalsIgnoreCase(ctx.config.getScope())) {
            candidate = 0L;
        } else {
            return currentParentId;
        }

        if (candidate > 0L && (candidate == existing.getId() || isDescendant(ctx.activeById, candidate, existing.getId()))) {
            ctx.warnings.add(pathLabel + "：目标上级菜单会造成循环引用，已保留原上级目录");
            return currentParentId;
        }
        return candidate;
    }

    private boolean isDescendant(Map<Long, SysMenu> activeById, long candidateId, long ancestorId) {
        Long cursor = candidateId;
        Set<Long> seen = new HashSet<>();
        while (cursor != null && cursor > 0L && seen.add(cursor)) {
            if (cursor == ancestorId) return true;
            SysMenu node = activeById.get(cursor);
            cursor = node == null ? null : node.getParentId();
        }
        return false;
    }

    private void applyUpdate(
            BatchContext ctx,
            MenuImportResponse.MenuImportItemResult item,
            MenuExportData.MenuConfigExport node,
            SysMenu existing,
            Long desiredParentId) {
        String preservedCode = existing.getMenuCode();
        MenuExportData.MenuConfigExport normalizedNode = copyForDiff(node, preservedCode);
        Map<String, MenuImportResponse.ConfigDiff> diffs = ctx.validator.calculateConfigDiff(existing, normalizedNode);

        long existingParentId = existing.getParentId() == null ? 0L : existing.getParentId();
        long targetParentId = desiredParentId == null ? 0L : desiredParentId;
        if (existingParentId != targetParentId) {
            MenuImportResponse.ConfigDiff diff = new MenuImportResponse.ConfigDiff();
            diff.setField("上级菜单");
            diff.setOldValue(String.valueOf(existingParentId));
            diff.setNewValue(String.valueOf(targetParentId));
            diffs.put("上级菜单", diff);
        }
        if (node.getSortNumber() != null && !Objects.equals(existing.getSortNumber(), node.getSortNumber())) {
            MenuImportResponse.ConfigDiff diff = new MenuImportResponse.ConfigDiff();
            diff.setField("排序号");
            diff.setOldValue(existing.getSortNumber() == null ? null : String.valueOf(existing.getSortNumber()));
            diff.setNewValue(String.valueOf(node.getSortNumber()));
            diffs.put("排序号", diff);
        }
        if (!Objects.equals(existing.getRemark(), node.getRemark())) {
            MenuImportResponse.ConfigDiff diff = new MenuImportResponse.ConfigDiff();
            diff.setField("备注");
            diff.setOldValue(existing.getRemark());
            diff.setNewValue(node.getRemark());
            diffs.put("备注", diff);
        }

        item.setTargetMenuId(existing.getId());
        item.setTargetPageName(existing.getPageName());
        item.setResolvedMenuCode(preservedCode);

        if (diffs.isEmpty()) {
            item.setAction("skip");
            item.setReason("配置无变化，已跳过");
            return;
        }

        item.setAction("update");
        item.setDiffs(diffs);

        if (ctx.request.isPreviewOnly()) {
            return;
        }

        ctx.archiveAction.accept(existing);

        SysMenu updateMenu = new SysMenu();
        updateMenu.setId(existing.getId());
        updateMenu.setPageName(node.getPageName());
        updateMenu.setMenuCode(preservedCode);
        updateMenu.setIcon(node.getIcon());
        updateMenu.setTypeCode(node.getTypeCode());
        updateMenu.setMenuPositionCode(node.getMenuPositionCode());
        updateMenu.setSortNumber(node.getSortNumber());
        updateMenu.setUrl(node.getUrl());
        updateMenu.setLinkType(node.getLinkType());
        updateMenu.setSqlText(node.getSqlText());
        updateMenu.setTableName(node.getTableName());
        updateMenu.setPageType(node.getPageType());
        updateMenu.setConfigJson(node.getConfigJson());
        updateMenu.setI18nJson(node.getI18nJson());
        updateMenu.setRemark(node.getRemark());
        updateMenu.setParentId(targetParentId);
        updateMenu.setUpdateBy(ctx.operator);
        updateMenu.setUpdateTime(LocalDateTime.now());

        menuMapper.updateById(updateMenu);
        existing.setParentId(updateMenu.getParentId());
        ctx.syncButtonsAction.accept(existing.getId(), existing.getConfigJson());
    }

    private long applyCreate(
            BatchContext ctx,
            MenuImportResponse.MenuImportItemResult item,
            MenuExportData.MenuConfigExport node,
            String requestedCode,
            String pathLabel,
            long resolvedParentId) {
        String resolvedCode;
        if (StringUtils.hasText(requestedCode)) {
            if (!isCodeTaken(requestedCode, ctx.plannedCodes)) {
                resolvedCode = requestedCode;
                ctx.plannedCodes.add(resolvedCode);
            } else {
                resolvedCode = allocateUniqueCode(requestedCode, node.getPageName(), ctx.plannedCodes);
                String reason = ctx.activeByCode.containsKey(requestedCode)
                        ? "原编码「" + requestedCode + "」已存在，已自动生成新编码「" + resolvedCode + "」"
                        : "原编码「" + requestedCode + "」已被历史删除记录占用，已自动生成新编码「" + resolvedCode + "」";
                item.setReason(reason);
                ctx.warnings.add(pathLabel + "：" + reason);
            }
        } else {
            resolvedCode = allocateUniqueCode(null, node.getPageName(), ctx.plannedCodes);
        }

        item.setAction("create");
        item.setResolvedMenuCode(resolvedCode);

        if (ctx.request.isPreviewOnly()) {
            return 0L;
        }

        SysMenu newMenu = new SysMenu();
        newMenu.setId(IdWorker.getId());
        newMenu.setParentId(resolvedParentId);
        newMenu.setPageName(node.getPageName());
        newMenu.setMenuCode(resolvedCode);
        newMenu.setIcon(node.getIcon());
        newMenu.setTypeCode(node.getTypeCode());
        newMenu.setMenuPositionCode(node.getMenuPositionCode());
        newMenu.setSortNumber(node.getSortNumber());
        newMenu.setUrl(node.getUrl());
        newMenu.setLinkType(node.getLinkType());
        newMenu.setSqlText(node.getSqlText());
        newMenu.setTableName(node.getTableName());
        newMenu.setPageType(node.getPageType());
        newMenu.setConfigJson(node.getConfigJson());
        newMenu.setI18nJson(node.getI18nJson());
        newMenu.setRemark(node.getRemark());
        newMenu.setCreateBy(ctx.operator);
        newMenu.setCreateTime(LocalDateTime.now());
        int status = Boolean.TRUE.equals(ctx.request.getPreserveStatus()) && node.getStatus() != null
                ? node.getStatus() : 0;
        newMenu.setStatus(status);

        menuMapper.insert(newMenu);
        ctx.activeById.put(newMenu.getId(), newMenu);
        ctx.activeByCode.put(resolvedCode, newMenu);
        ctx.syncButtonsAction.accept(newMenu.getId(), null);

        item.setTargetMenuId(newMenu.getId());
        return newMenu.getId();
    }

    private boolean isCodeTaken(String code, Set<String> plannedCodes) {
        if (plannedCodes.contains(code)) return true;
        return menuMapper.findCodeOwner(code) != null;
    }

    private String allocateUniqueCode(String preferred, String pageName, Set<String> plannedCodes) {
        String base;
        if (StringUtils.hasText(preferred)) {
            base = preferred.trim().toLowerCase(Locale.ROOT);
        } else {
            base = pageName == null ? "" : pageName.toLowerCase(Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            if (!base.matches("[a-z].*")) {
                base = "menu";
            }
        }
        if (base.length() > 54) {
            base = base.substring(0, 54).replaceAll("-$", "");
        }
        if (!base.equals("menu") && !isCodeTaken(base, plannedCodes)) {
            plannedCodes.add(base);
            return base;
        }
        for (int suffix = 2; suffix <= 99; suffix++) {
            String candidate = base + "-" + suffix;
            if (!isCodeTaken(candidate, plannedCodes)) {
                plannedCodes.add(candidate);
                return candidate;
            }
        }
        String fallback = base + "-" + UUID.randomUUID().toString().substring(0, 8);
        plannedCodes.add(fallback);
        return fallback;
    }

    private MenuExportData.MenuConfigExport buildExportTree(
            SysMenu menu,
            Map<Long, List<SysMenu>> childrenMap,
            Set<Long> visited) {
        visited.add(menu.getId());
        MenuExportData.MenuConfigExport export = toExportConfig(menu);
        List<SysMenu> children = childrenMap.get(menu.getId());
        if (children != null && !children.isEmpty()) {
            List<MenuExportData.MenuConfigExport> childExports = new ArrayList<>();
            for (SysMenu child : children) {
                if (child.getId() == null || visited.contains(child.getId())) continue;
                childExports.add(buildExportTree(child, childrenMap, visited));
            }
            if (!childExports.isEmpty()) {
                export.setChildren(childExports);
            }
        }
        return export;
    }

    static MenuExportData.MenuConfigExport toExportConfig(SysMenu menu) {
        MenuExportData.MenuConfigExport config = new MenuExportData.MenuConfigExport();
        config.setPageName(menu.getPageName());
        config.setMenuCode(menu.getMenuCode());
        config.setIcon(menu.getIcon());
        config.setTypeCode(menu.getTypeCode());
        config.setMenuPositionCode(menu.getMenuPositionCode());
        config.setSortNumber(menu.getSortNumber());
        config.setUrl(menu.getUrl());
        config.setLinkType(menu.getLinkType());
        config.setSqlText(menu.getSqlText());
        config.setTableName(menu.getTableName());
        config.setPageType(menu.getPageType());
        config.setConfigJson(menu.getConfigJson());
        config.setI18nJson(menu.getI18nJson());
        config.setStatus(menu.getStatus());
        config.setRemark(menu.getRemark());
        return config;
    }

    private static MenuExportData.MenuConfigExport copyForDiff(MenuExportData.MenuConfigExport src, String menuCode) {
        MenuExportData.MenuConfigExport copy = new MenuExportData.MenuConfigExport();
        copy.setPageName(src.getPageName());
        copy.setMenuCode(menuCode);
        copy.setIcon(src.getIcon());
        copy.setTypeCode(src.getTypeCode());
        copy.setMenuPositionCode(src.getMenuPositionCode());
        copy.setSortNumber(src.getSortNumber());
        copy.setUrl(src.getUrl());
        copy.setLinkType(src.getLinkType());
        copy.setSqlText(src.getSqlText());
        copy.setTableName(src.getTableName());
        copy.setPageType(src.getPageType());
        copy.setConfigJson(src.getConfigJson());
        copy.setI18nJson(src.getI18nJson());
        copy.setStatus(src.getStatus());
        copy.setRemark(src.getRemark());
        return copy;
    }

    private static List<MenuExportData.MenuConfigExport> extractBatchRoots(MenuExportData config) {
        if (config.getMenus() != null && !config.getMenus().isEmpty()) {
            return config.getMenus();
        }
        if (config.getMenu() != null) {
            return List.of(config.getMenu());
        }
        throw new BusinessException("导入配置中没有可导入的菜单");
    }

    private static boolean isDirectoryNode(MenuExportData.MenuConfigExport node) {
        if (node == null) return false;
        return "directory".equalsIgnoreCase(node.getPageType())
                || (node.getChildren() != null && !node.getChildren().isEmpty());
    }

    private static String normalizeExportScope(String scope) {
        if (!StringUtils.hasText(scope)) return SCOPE_SINGLE;
        String trimmed = scope.trim().toLowerCase(Locale.ROOT);
        if (SCOPE_SINGLE.equals(trimmed) || SCOPE_DIRECTORY.equals(trimmed) || SCOPE_ALL.equals(trimmed)) {
            return trimmed;
        }
        throw new BusinessException("不支持的导出范围: " + scope);
    }

    private static String normalizeBatchMode(String mode) {
        if (!StringUtils.hasText(mode)) {
            throw new BusinessException("导入模式不能为空");
        }
        String trimmed = mode.trim().toLowerCase(Locale.ROOT);
        return switch (trimmed) {
            case BATCH_MODE_SYNC, "overwrite" -> BATCH_MODE_SYNC;
            case BATCH_MODE_CREATE_MISSING -> BATCH_MODE_CREATE_MISSING;
            case BATCH_MODE_CREATE_ALL, "create" -> BATCH_MODE_CREATE_ALL;
            default -> throw new BusinessException("不支持的导入模式: " + mode);
        };
    }

    private static String normalizeCode(String code) {
        return StringUtils.hasText(code) ? code.trim().toLowerCase(Locale.ROOT) : null;
    }

    private static int countNodes(List<MenuExportData.MenuConfigExport> nodes) {
        if (nodes == null || nodes.isEmpty()) return 0;
        int total = 0;
        for (MenuExportData.MenuConfigExport node : nodes) {
            total += 1 + countNodes(node.getChildren());
        }
        return total;
    }

    private static final class BatchContext {
        final MenuImportRequest request;
        final MenuExportData config;
        final String batchMode;
        final long targetParentId;
        final SysMenu targetParent;
        final Set<String> selectedSet;
        final String operator;
        final MenuImportValidator validator;
        final Consumer<SysMenu> archiveAction;
        final BiConsumer<Long, String> syncButtonsAction;
        final Map<String, SysMenu> activeByCode;
        final Map<Long, SysMenu> activeById;
        final Set<String> plannedCodes = new HashSet<>();
        final List<MenuImportResponse.MenuImportItemResult> items = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();

        BatchContext(
                MenuImportRequest request,
                MenuExportData config,
                String batchMode,
                long targetParentId,
                SysMenu targetParent,
                Set<String> selectedSet,
                String operator,
                MenuImportValidator validator,
                Consumer<SysMenu> archiveAction,
                BiConsumer<Long, String> syncButtonsAction,
                Map<String, SysMenu> activeByCode,
                Map<Long, SysMenu> activeById) {
            this.request = request;
            this.config = config;
            this.batchMode = batchMode;
            this.targetParentId = targetParentId;
            this.targetParent = targetParent;
            this.selectedSet = selectedSet;
            this.operator = operator;
            this.validator = validator;
            this.archiveAction = archiveAction;
            this.syncButtonsAction = syncButtonsAction;
            this.activeByCode = activeByCode;
            this.activeById = activeById;
        }
    }
}
