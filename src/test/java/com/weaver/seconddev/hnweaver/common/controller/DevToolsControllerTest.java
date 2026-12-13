package com.weaver.seconddev.hnweaver.common.controller;

import com.weaver.seconddev.hnweaver.common.service.ConfigFileService;
import com.weaver.seconddev.hnweaver.common.service.LogDownloadService;
import com.weaver.teams.domain.user.SimpleEmployee;
import com.weaver.teams.security.context.UserContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 验证修改二开服务日志级别的权限。
 */
class DevToolsControllerTest {

    @Test
    @DisplayName("仅系统管理员可以修改日志配置")
    void requiresAdministratorToChangeLogLevel() {
        ConfigFileService config = mock(ConfigFileService.class);
        DevToolsController controller = new DevToolsController(config, mock(LogDownloadService.class));
        SimpleEmployee user = mock(SimpleEmployee.class);
        try (MockedStatic<UserContext> context = mockStatic(UserContext.class)) {
            context.when(UserContext::getCurrentUser).thenReturn(null, user, user);
            assertFalse(controller.changeLogLevel(null).isStatus());
            assertFalse(controller.changeLogLevel(null).isStatus());
            verifyNoInteractions(config);

            when(user.isAdmin()).thenReturn(true);
            when(config.updateLogLevel("INFO")).thenReturn("更新成功");
            assertTrue(controller.changeLogLevel(null).isStatus());
            verify(config).updateLogLevel("INFO");
        }
    }
}
