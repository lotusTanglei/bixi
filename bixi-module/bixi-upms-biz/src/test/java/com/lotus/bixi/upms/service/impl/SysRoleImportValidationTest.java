package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.core.util.SpringContextHolder;
import com.lotus.bixi.upms.api.entity.SysRole;
import com.lotus.bixi.upms.api.vo.RoleExcelVO;
import com.lotus.bixi.upms.mapper.SysRoleMapper;
import com.lotus.bixi.upms.service.SysRoleMenuService;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.context.MessageSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UPMS-DATA-05: role import validates every row before it writes, so a rejected file leaves no rows behind. */
class SysRoleImportValidationTest {

    private SysRoleMapper baseMapper;
    private SysRoleServiceImpl service;

    @BeforeEach
    void setUp() {
        baseMapper = mock(SysRoleMapper.class);
        service = new SysRoleServiceImpl(mock(SysRoleMenuService.class), mock(CacheManager.class));
        ReflectionTestUtils.setField(service, "baseMapper", baseMapper);
        when(baseMapper.selectList(any())).thenReturn(new ArrayList<SysRole>());
        when(baseMapper.insert(any(SysRole.class))).thenReturn(1);
        installMessageSource();
    }

    @org.junit.jupiter.api.AfterEach
    void clearMessageSource() {
        SpringContextHolder.clearHolder();
    }

    private static void installMessageSource() {
        ApplicationContext context = mock(ApplicationContext.class);
        MessageSource source = mock(MessageSource.class);
        when(context.getBean("messageSource")).thenReturn(source);
        when(source.getMessage(anyString(), any(), eq(Locale.CHINA))).thenAnswer(invocation -> invocation.getArgument(0));
        new SpringContextHolder().setApplicationContext(context);
    }

    @Test
    void inFileDuplicateCodesAreRejectedBeforeAnyWrite() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importRole(List.of(row("角色A", "role_a"), row("角色B", "role_a")), bindingResult);

        assertThat(result.getCode()).isNotZero();
        assertThat(errorTexts(bindingResult)).anyMatch(text -> text.contains("导入文件中重复"));
        verify(baseMapper, never()).insert(any(SysRole.class));
    }

    @Test
    void existingRoleInDatabaseBlocksTheWholeFile() {
        SysRole existing = new SysRole();
        existing.setName("已存在");
        existing.setCode("exists");
        when(baseMapper.selectList(any())).thenReturn(List.of(existing));
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importRole(List.of(row("新角色", "new_role"), row("已存在", "other")), bindingResult);

        assertThat(result.getCode()).isNotZero();
        verify(baseMapper, never()).insert(any(SysRole.class));
    }

    @Test
    void blankRequiredFieldIsReportedInsteadOfThrowingNullPointer() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());
        RoleExcelVO row = row("新角色", "new_role");
        row.setRoleCode(null);

        R result = service.importRole(List.of(row), bindingResult);

        assertThat(result.getCode()).isNotZero();
        assertThat(errorTexts(bindingResult)).anyMatch(text -> text.contains("角色标识不能为空"));
        verify(baseMapper, never()).insert(any(SysRole.class));
    }

    @Test
    void preExistingBindingErrorsBlockEveryWrite() {
        List<ErrorMessage> errors = new ArrayList<>();
        errors.add(new ErrorMessage(1L, Set.of("角色标识格式不正确")));
        BindingResult bindingResult = bindingResult(errors);

        R result = service.importRole(List.of(row("新角色", "new_role")), bindingResult);

        assertThat(result.getCode()).isNotZero();
        verify(baseMapper, never()).insert(any(SysRole.class));
    }

    @Test
    void validRowsAreWrittenOnlyAfterTheWholeFileValidates() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importRole(List.of(row("角色A", "role_a"), row("角色B", "role_b")), bindingResult);

        assertThat(result.getCode()).isZero();
        ArgumentCaptor<SysRole> captor = ArgumentCaptor.forClass(SysRole.class);
        verify(baseMapper, times(2)).insert(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(SysRole::getName, SysRole::getCode, SysRole::getDescription)
                .containsExactly(tuple("角色A", "role_a", "描述"), tuple("角色B", "role_b", "描述"));
    }

    @Test
    void importIsTransactionalForEveryException() throws Exception {
        var annotation = SysRoleServiceImpl.class.getMethod("importRole", List.class, BindingResult.class)
                .getAnnotation(org.springframework.transaction.annotation.Transactional.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.rollbackFor()).contains(Exception.class);
    }

    private static BindingResult bindingResult(List<ErrorMessage> errors) {
        return new WebDataBinder(errors, "excel").getBindingResult();
    }

    @SuppressWarnings("unchecked")
    private static List<String> errorTexts(BindingResult bindingResult) {
        List<ErrorMessage> errors = (List<ErrorMessage>) bindingResult.getTarget();
        return errors.stream().flatMap(error -> error.getErrors().stream()).toList();
    }

    private static RoleExcelVO row(String name, String code) {
        RoleExcelVO row = new RoleExcelVO();
        row.setLineNum(1L);
        row.setRoleName(name);
        row.setRoleCode(code);
        row.setRoleDesc("描述");
        return row;
    }
}
