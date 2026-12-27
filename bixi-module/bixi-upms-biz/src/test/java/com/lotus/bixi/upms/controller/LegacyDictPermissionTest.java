package com.lotus.bixi.upms.controller;

import com.lotus.bixi.common.security.component.PermissionService;
import com.lotus.bixi.common.security.service.BixiUser;
import com.lotus.bixi.upms.api.entity.SysDictItem;
import com.lotus.bixi.upms.api.service.DictionaryQueryService;
import com.lotus.bixi.upms.service.SysDictItemService;
import com.lotus.bixi.upms.service.SysDictService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.method.PrePostTemplateDefaults;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Legacy dictionary item writes, cache sync and export must require dictionary permissions. */
@SpringJUnitConfig(LegacyDictPermissionTest.Config.class)
class LegacyDictPermissionTest {

    @Autowired ApplicationContext context;

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void dictionaryWritesSyncAndExportRequireDictionaryPermissions() {
        authenticate("demo_task_view");
        SysDictController controller = context.getBean(SysDictController.class);
        assertThatThrownBy(() -> controller.save(new SysDictItem())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.updateById(new SysDictItem())).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.removeDictItemById(1L)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.sync()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> controller.export(new SysDictItem())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void matchingDictionaryPermissionsAllowEachOperation() {
        authenticate("sys_dict_add");
        SysDictController controller = context.getBean(SysDictController.class);
        assertThatCode(() -> controller.save(new SysDictItem())).doesNotThrowAnyException();

        authenticate("sys_dict_edit");
        assertThatCode(() -> controller.updateById(new SysDictItem())).doesNotThrowAnyException();
        assertThatCode(() -> controller.sync()).doesNotThrowAnyException();
        assertThatCode(() -> controller.export(new SysDictItem())).doesNotThrowAnyException();

        authenticate("sys_dict_del");
        assertThatCode(() -> controller.removeDictItemById(1L)).doesNotThrowAnyException();
    }

    private void authenticate(String... permissions) {
        var actor = new BixiUser(41L, 1L, 1L, "operator", "unused", null, true, true, true, true,
                AuthorityUtils.createAuthorityList(permissions));
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                actor, "unused", actor.getAuthorities()));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    @Import(SysDictController.class)
    static class Config {
        @Bean static PrePostTemplateDefaults prePostTemplateDefaults() { return new PrePostTemplateDefaults(); }
        @Bean("pms") PermissionService permissions() { return new PermissionService(); }
        @Bean SysDictService dicts() { return mock(SysDictService.class); }
        @Bean SysDictItemService items() { return mock(SysDictItemService.class); }
        @Bean DictionaryQueryService dictionaryQueries() { return mock(DictionaryQueryService.class); }
    }
}
