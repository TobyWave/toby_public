package com.example.wms.modules.system.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.example.wms.entity.SysButton;
import com.example.wms.entity.SysMenu;
import com.example.wms.entity.SysMenuArchive;
import com.example.wms.entity.SysRoleButton;
import com.example.wms.entity.SysUserRole;
import com.example.wms.exception.BusinessException;
import com.example.wms.modules.system.dto.MenuExportData;
import com.example.wms.modules.system.dto.MenuExportRequest;
import com.example.wms.modules.system.dto.MenuImportRequest;
import com.example.wms.modules.system.dto.MenuImportResponse;
import com.example.wms.modules.system.mapper.ButtonMapper;
import com.example.wms.modules.system.mapper.MenuArchiveMapper;
import com.example.wms.modules.system.mapper.MenuMapper;
import com.example.wms.modules.system.mapper.RoleButtonMapper;
import com.example.wms.modules.system.mapper.UserRoleMapper;
import com.example.wms.security.LoginUser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MenuTransferServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicLong idSeq = new AtomicLong(5000L);
    private final Map<Long, SysMenu> menuStore = new LinkedHashMap<>();
    private final Map<String, Long> deletedCodeOwners = new HashMap<>();
    private final List<SysMenuArchive> archiveStore = new ArrayList<>();

    private MenuMapper menuMapper;
    private MenuService menuService;

    @BeforeEach
    void setUp() throws Exception {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        for (Class<?> c : List.of(SysButton.class, SysRoleButton.class, SysUserRole.class, SysMenu.class, SysMenuArchive.class)) {
            if (TableInfoHelper.getTableInfo(c) == null) TableInfoHelper.initTableInfo(assistant, c);
        }

        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:menu_transfer_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        ds.setDriverClassName("org.h2.Driver");
        JdbcTemplate jdbcTemplate = new JdbcTemplate(ds);

        menuStore.clear();
        deletedCodeOwners.clear();
        archiveStore.clear();

        menuMapper = mock(MenuMapper.class);
        MenuArchiveMapper menuArchiveMapper = mock(MenuArchiveMapper.class);
        ButtonMapper buttonMapper = mock(ButtonMapper.class);
        UserRoleMapper userRoleMapper = mock(UserRoleMapper.class);
        RoleButtonMapper roleButtonMapper = mock(RoleButtonMapper.class);

        when(menuMapper.selectById(any())).thenAnswer(inv -> menuStore.get(inv.getArgument(0)));
        when(menuMapper.selectAllMenus()).thenAnswer(inv -> new ArrayList<>(menuStore.values()));
        when(menuMapper.findCodeOwner(anyString())).thenAnswer(inv -> {
            String code = inv.getArgument(0);
            if (code == null) return null;
            String normalized = code.toLowerCase(Locale.ROOT);
            for (SysMenu menu : menuStore.values()) {
                if (menu.getMenuCode() != null && menu.getMenuCode().equalsIgnoreCase(normalized)) {
                    return menu.getId();
                }
            }
            return deletedCodeOwners.get(normalized);
        });
        when(menuMapper.insert(any(SysMenu.class))).thenAnswer(inv -> {
            SysMenu menu = inv.getArgument(0);
            if (menu.getId() == null) menu.setId(idSeq.incrementAndGet());
            menuStore.put(menu.getId(), copyMenu(menu));
            return 1;
        });
        when(menuMapper.updateById(any(SysMenu.class))).thenAnswer(inv -> {
            SysMenu patch = inv.getArgument(0);
            SysMenu existing = menuStore.get(patch.getId());
            assertNotNull(existing);
            SysMenu merged = copyMenu(existing);
            if (patch.getPageName() != null) merged.setPageName(patch.getPageName());
            if (patch.getMenuCode() != null) merged.setMenuCode(patch.getMenuCode());
            if (patch.getIcon() != null) merged.setIcon(patch.getIcon());
            if (patch.getTypeCode() != null) merged.setTypeCode(patch.getTypeCode());
            if (patch.getMenuPositionCode() != null) merged.setMenuPositionCode(patch.getMenuPositionCode());
            if (patch.getSortNumber() != null) merged.setSortNumber(patch.getSortNumber());
            if (patch.getParentId() != null) merged.setParentId(patch.getParentId());
            if (patch.getUrl() != null) merged.setUrl(patch.getUrl());
            if (patch.getLinkType() != null) merged.setLinkType(patch.getLinkType());
            if (patch.getSqlText() != null) merged.setSqlText(patch.getSqlText());
            if (patch.getTableName() != null) merged.setTableName(patch.getTableName());
            if (patch.getPageType() != null) merged.setPageType(patch.getPageType());
            if (patch.getConfigJson() != null) merged.setConfigJson(patch.getConfigJson());
            if (patch.getI18nJson() != null) merged.setI18nJson(patch.getI18nJson());
            if (patch.getRemark() != null) merged.setRemark(patch.getRemark());
            if (patch.getStatus() != null) merged.setStatus(patch.getStatus());
            menuStore.put(merged.getId(), merged);
            return 1;
        });
        when(menuArchiveMapper.insert(any(SysMenuArchive.class))).thenAnswer(inv -> {
            archiveStore.add(inv.getArgument(0));
            return 1;
        });
        when(buttonMapper.selectList(any())).thenReturn(List.of());

        LowCodeAccessService accessService = new LowCodeAccessService(
                menuMapper, buttonMapper, userRoleMapper, roleButtonMapper, objectMapper);
        menuService = new MenuService();
        Map<String, Object> deps = Map.of(
                "menuMapper", menuMapper,
                "menuArchiveMapper", menuArchiveMapper,
                "buttonMapper", buttonMapper,
                "jdbcTemplate", jdbcTemplate,
                "objectMapper", objectMapper,
                "lowCodeAccessService", accessService,
                "dynamicSqlBinder", new DynamicSqlBinder(),
                "dynamicDmlExecutor", new DynamicDmlExecutor(jdbcTemplate)
        );
        for (Map.Entry<String, Object> e : deps.entrySet()) {
            Field f = MenuService.class.getDeclaredField(e.getKey());
            f.setAccessible(true);
            f.set(menuService, e.getValue());
        }

        asAdmin();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void exportDirectoryAndAllMenusPreserveHierarchyAndVisibility() {
        seedSampleTree();

        // 1. 导出目录（包含目录自身）
        MenuExportRequest dirReq = new MenuExportRequest();
        dirReq.setScope("directory");
        dirReq.setMenuId(10L);
        dirReq.setIncludeSelf(true);

        MenuExportData dirData = menuService.exportMenuConfig(dirReq);
        assertEquals("2.0.0", dirData.getVersion());
        assertEquals("directory", dirData.getScope());
        assertNull(dirData.getMenu());
        assertEquals(1, dirData.getMenus().size());
        MenuExportData.MenuConfigExport dirRoot = dirData.getMenus().get(0);
        assertEquals("inbound-dir", dirRoot.getMenuCode());
        assertEquals(2, dirRoot.getChildren().size());
        assertEquals("inbound-order", dirRoot.getChildren().get(0).getMenuCode());
        assertEquals("inbound-report-dir", dirRoot.getChildren().get(1).getMenuCode());
        assertEquals(1, dirRoot.getChildren().get(1).getChildren().size());
        assertEquals("inbound-stat", dirRoot.getChildren().get(1).getChildren().get(0).getMenuCode());

        // 2. 导出目录（仅下属页面，不包含目录自身）
        dirReq.setIncludeSelf(false);
        MenuExportData childrenOnly = menuService.exportMenuConfig(dirReq);
        assertEquals(2, childrenOnly.getMenus().size());
        assertEquals("inbound-order", childrenOnly.getMenus().get(0).getMenuCode());

        // 3. 导出所有菜单（排除隐藏的 ai-model）
        MenuExportRequest allReq = new MenuExportRequest();
        allReq.setScope("all");
        MenuExportData allData = menuService.exportMenuConfig(allReq);
        assertEquals("2.0.0", allData.getVersion());
        assertEquals("all", allData.getScope());
        assertEquals(2, allData.getMenus().size());
        assertEquals("inbound-dir", allData.getMenus().get(0).getMenuCode());
        assertEquals("outbound-dir", allData.getMenus().get(1).getMenuCode());
    }

    @Test
    void syncDirectoryImportSupportsPreviewUpdateArchiveCreateAndMergeIntoTarget() {
        seedSampleTree();

        MenuExportRequest exportReq = new MenuExportRequest();
        exportReq.setScope("directory");
        exportReq.setMenuId(10L);
        MenuExportData exported = menuService.exportMenuConfig(exportReq);

        // 模拟目标环境：仅有 inbound-dir(10) 和旧版 inbound-order(11)，缺少子目录和统计页
        menuStore.remove(12L);
        menuStore.remove(13L);
        menuStore.get(11L).setPageName("入库单-旧版");
        menuStore.get(11L).setStatus(1);

        // 先执行预览，不应写库或归档
        MenuImportRequest previewReq = new MenuImportRequest();
        previewReq.setMode("sync");
        previewReq.setParentId(10L);
        previewReq.setPreviewOnly(true);
        previewReq.setConfig(exported);

        MenuImportResponse preview = menuService.importMenuConfig(previewReq);
        assertTrue(preview.isBatch());
        assertEquals(4, preview.getTotalCount());
        assertEquals(1, preview.getUpdatedCount()); // inbound-order（inbound-dir 无变化自动跳过）
        assertEquals(2, preview.getCreatedCount()); // inbound-report-dir + inbound-stat
        assertEquals(1, preview.getSkippedCount()); // inbound-dir 配置无变化跳过
        assertEquals(0, archiveStore.size());
        assertEquals("入库单-旧版", menuStore.get(11L).getPageName());

        // 执行正式导入（自动对齐到目标目录10，不会重复套娃，无变化项不冗余归档）
        MenuImportRequest execReq = new MenuImportRequest();
        execReq.setMode("sync");
        execReq.setParentId(10L);
        execReq.setPreviewOnly(false);
        execReq.setPreserveStatus(true);
        execReq.setConfig(exported);

        MenuImportResponse result = menuService.importMenuConfig(execReq);
        assertEquals(1, result.getUpdatedCount());
        assertEquals(2, result.getCreatedCount());
        assertEquals(1, result.getSkippedCount());
        assertEquals(1, archiveStore.size()); // 仅归档真正发生变更的菜单
        assertEquals("入库单", menuStore.get(11L).getPageName());
        assertEquals(1, menuStore.get(11L).getStatus()); // 覆盖保留原启用状态
        assertEquals(10L, menuStore.get(11L).getParentId());

        SysMenu createdSubDir = findByCode("inbound-report-dir");
        SysMenu createdStat = findByCode("inbound-stat");
        assertNotNull(createdSubDir);
        assertNotNull(createdStat);
        assertEquals(10L, createdSubDir.getParentId());
        assertEquals(createdSubDir.getId(), createdStat.getParentId());
        assertEquals(1, createdStat.getStatus()); // preserveStatus=true

        // 再次导入完全相同的配置，全部自动跳过且不再产生新归档
        MenuImportResponse secondPass = menuService.importMenuConfig(execReq);
        assertEquals(0, secondPass.getCreatedCount());
        assertEquals(0, secondPass.getUpdatedCount());
        assertEquals(4, secondPass.getSkippedCount());
        assertEquals(1, archiveStore.size());
    }

    @Test
    void batchImportSupportsCreateMissingCreateAllSelectedKeysAndDeletedCodeConflict() {
        seedSampleTree();

        MenuExportRequest allReq = new MenuExportRequest();
        allReq.setScope("all");
        MenuExportData allData = menuService.exportMenuConfig(allReq);

        // 删除 11(inbound-order)，并假设其编码被历史软删除记录占用
        menuStore.remove(11L);
        deletedCodeOwners.put("inbound-order", 9999L);

        // create_missing：已存在的跳过，缺失的创建并自动解决历史编码占用
        MenuImportRequest missingReq = new MenuImportRequest();
        missingReq.setMode("create_missing");
        missingReq.setConfig(allData);
        MenuImportResponse missingRes = menuService.importMenuConfig(missingReq);
        assertEquals(1, missingRes.getCreatedCount());
        assertEquals(5, missingRes.getSkippedCount());
        assertFalse(missingRes.getWarnings().isEmpty());
        SysMenu recreated = findByCode("inbound-order-2");
        assertNotNull(recreated);
        assertEquals(10L, recreated.getParentId());
        assertEquals(0, recreated.getStatus()); // 默认禁用

        // create_all + selectedNodeKeys：仅导入勾选的出库目录及其下出库单，冲突自动改编码
        MenuImportRequest partialReq = new MenuImportRequest();
        partialReq.setMode("create_all");
        partialReq.setSelectedNodeKeys(List.of("1", "1.0"));
        partialReq.setConfig(allData);
        MenuImportResponse partialRes = menuService.importMenuConfig(partialReq);
        assertEquals(2, partialRes.getCreatedCount());
        assertEquals(4, partialRes.getSkippedCount());
        SysMenu clonedDir = findByCode("outbound-dir-2");
        SysMenu clonedPage = findByCode("outbound-order-2");
        assertNotNull(clonedDir);
        assertNotNull(clonedPage);
        assertEquals(clonedDir.getId(), clonedPage.getParentId());
    }

    @Test
    void exportAndBatchImportEnforcePermissionsAndValidation() {
        seedSampleTree();

        // 非管理员无权限被拒绝
        asUser(2L, "operator");
        MenuExportRequest allReq = new MenuExportRequest();
        allReq.setScope("all");
        BusinessException exportEx = assertThrows(BusinessException.class, () -> menuService.exportMenuConfig(allReq));
        assertTrue(exportEx.getMessage().contains("系统管理菜单权限"));

        asAdmin();

        // 导入文件中重复 menuCode 拒绝
        MenuExportData.MenuConfigExport a = menuConfig("页面A", "dup-code", "simple", "SELECT 1");
        MenuExportData.MenuConfigExport b = menuConfig("页面B", "DUP-CODE", "simple", "SELECT 1");
        MenuExportData dupData = new MenuExportData();
        dupData.setVersion("2.0.0");
        dupData.setScope("all");
        dupData.setMenus(List.of(a, b));

        MenuImportRequest dupReq = new MenuImportRequest();
        dupReq.setMode("sync");
        dupReq.setConfig(dupData);
        BusinessException dupEx = assertThrows(BusinessException.class, () -> menuService.importMenuConfig(dupReq));
        assertTrue(dupEx.getMessage().contains("重复的菜单编码"));

        // 不安全 SQL 拒绝
        MenuExportData.MenuConfigExport unsafe = menuConfig("危险页", "danger-page", "simple", "DELETE FROM fts_sys_menu");
        MenuExportData unsafeData = new MenuExportData();
        unsafeData.setVersion("2.0.0");
        unsafeData.setScope("directory");
        unsafeData.setMenus(List.of(unsafe));
        MenuImportRequest unsafeReq = new MenuImportRequest();
        unsafeReq.setMode("sync");
        unsafeReq.setConfig(unsafeData);
        BusinessException sqlEx = assertThrows(BusinessException.class, () -> menuService.importMenuConfig(unsafeReq));
        assertTrue(sqlEx.getMessage().contains("不安全"));
    }

    private void seedSampleTree() {
        putMenu(10L, 0L, "入库管理", "inbound-dir", "directory", 1, null, 1);
        putMenu(11L, 10L, "入库单", "inbound-order", "simple", 1, "SELECT 1", 1);
        putMenu(12L, 10L, "入库报表", "inbound-report-dir", "directory", 2, null, 1);
        putMenu(13L, 12L, "入库统计", "inbound-stat", "simple", 1, "SELECT 1", 1);
        putMenu(20L, 0L, "出库管理", "outbound-dir", "directory", 2, null, 1);
        putMenu(21L, 20L, "出库单", "outbound-order", "simple", 1, "SELECT 1", 1);
        putMenu(99L, 0L, "AI模型", "ai-model", "simple", 99, "SELECT 1", 1);
    }

    private void putMenu(Long id, Long parentId, String name, String code, String pageType,
                         int sort, String sql, int status) {
        SysMenu m = new SysMenu();
        m.setId(id);
        m.setParentId(parentId);
        m.setPageName(name);
        m.setMenuCode(code);
        m.setTypeCode("MenuType_Menu");
        m.setPageType(pageType);
        m.setSortNumber(sort);
        m.setSqlText(sql);
        m.setConfigJson("{\"columnList\":[]}");
        m.setStatus(status);
        menuStore.put(id, m);
    }

    private MenuExportData.MenuConfigExport menuConfig(String name, String code, String pageType, String sql) {
        MenuExportData.MenuConfigExport cfg = new MenuExportData.MenuConfigExport();
        cfg.setPageName(name);
        cfg.setMenuCode(code);
        cfg.setTypeCode("MenuType_Menu");
        cfg.setPageType(pageType);
        cfg.setSqlText(sql);
        return cfg;
    }

    private SysMenu findByCode(String code) {
        return menuStore.values().stream()
                .filter(m -> code.equalsIgnoreCase(m.getMenuCode()))
                .findFirst()
                .orElse(null);
    }

    private SysMenu copyMenu(SysMenu src) {
        SysMenu copy = new SysMenu();
        copy.setId(src.getId());
        copy.setParentId(src.getParentId());
        copy.setPageName(src.getPageName());
        copy.setMenuCode(src.getMenuCode());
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
        copy.setRemark(src.getRemark());
        copy.setStatus(src.getStatus());
        return copy;
    }

    private void asAdmin() {
        asUser(1L, "admin");
    }

    private void asUser(Long id, String username) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setUsername(username);
        user.setStatus(1);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }
}
