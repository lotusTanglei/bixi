package com.lotus.bixi.upms.controller;

import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.upms.api.dto.UserDTO;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 审计覆盖契约：日志删除、改密、锁定、解锁都属于敏感写操作，必须带 {@code @SysLog}，
 * 且标题保持「动作 + 资源」形态，便于按标题检索与统计。
 */
class SysLogAuditAnnotationTest {

    private static final String ACTION_RESOURCE = "^(新增|修改|删除|锁定|解锁|导入|导出|重置|发送)[\\u4e00-\\u9fa5A-Za-z0-9]{2,}$";

    @Test
    void deletingOperationLogsIsAudited() throws NoSuchMethodException {
        Method method = SysLogController.class.getMethod("removeByIds", Long[].class);

        assertThat(title(method)).isEqualTo("删除操作日志");
    }

    @Test
    void credentialAndLockChangesAreAudited() throws NoSuchMethodException {
        assertThat(title(SysUserController.class.getMethod("password", UserDTO.class))).isEqualTo("修改用户密码");
        assertThat(title(SysUserController.class.getMethod("lockUser", String.class))).isEqualTo("锁定用户账号");
        assertThat(title(SysUserController.class.getMethod("unlockUser", String.class))).isEqualTo("解锁用户账号");
    }

    @Test
    void auditTitlesFollowActionPlusResourceShape() throws NoSuchMethodException {
        Method[] audited = { SysLogController.class.getMethod("removeByIds", Long[].class),
                SysUserController.class.getMethod("password", UserDTO.class),
                SysUserController.class.getMethod("lockUser", String.class),
                SysUserController.class.getMethod("unlockUser", String.class) };

        for (Method method : audited) {
            assertThat(title(method)).as("%s title", method.getName()).matches(ACTION_RESOURCE);
            assertThat(method.getAnnotation(SysLog.class).expression())
                    .as("%s must not depend on SpEL for its title", method.getName()).isEmpty();
        }
    }

    private String title(Method method) {
        SysLog annotation = method.getAnnotation(SysLog.class);
        assertThat(annotation).as("%s is missing @SysLog", method.getName()).isNotNull();
        return annotation.value();
    }

}
