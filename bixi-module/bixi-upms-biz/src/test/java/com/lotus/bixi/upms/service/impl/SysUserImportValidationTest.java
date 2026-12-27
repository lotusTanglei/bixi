package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.upms.api.dto.UserDTO;
import com.lotus.bixi.upms.api.entity.SysDept;
import com.lotus.bixi.upms.api.entity.SysPost;
import com.lotus.bixi.upms.api.entity.SysRole;
import com.lotus.bixi.upms.api.entity.SysUser;
import com.lotus.bixi.upms.api.vo.UserExcelVO;
import com.lotus.bixi.upms.mapper.SysTenantMapper;
import com.lotus.bixi.upms.mapper.SysUserMapper;
import com.lotus.bixi.upms.mapper.SysUserPostMapper;
import com.lotus.bixi.upms.mapper.SysUserRoleMapper;
import com.lotus.bixi.upms.service.SysDeptService;
import com.lotus.bixi.upms.service.SysMenuService;
import com.lotus.bixi.upms.service.SysPostService;
import com.lotus.bixi.upms.service.SysRoleService;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.lotus.bixi.common.core.util.SpringContextHolder;
import org.springframework.cache.CacheManager;
import org.springframework.context.ApplicationContext;
import org.springframework.context.MessageSource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * UPMS-DATA-05: user import validates every row before it writes, so a rejected file leaves no rows behind.
 */
class SysUserImportValidationTest {

    private SysUserMapper baseMapper;
    private SysDeptService sysDeptService;
    private SysRoleService sysRoleService;
    private SysPostService sysPostService;
    private SysUserServiceImpl service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        baseMapper = mock(SysUserMapper.class);
        sysDeptService = mock(SysDeptService.class);
        sysRoleService = mock(SysRoleService.class);
        sysPostService = mock(SysPostService.class);
        service = spy(new SysUserServiceImpl(mock(SysMenuService.class), sysRoleService, sysPostService,
                sysDeptService, mock(SysUserRoleMapper.class), mock(SysUserPostMapper.class),
                mock(SysTenantMapper.class), mock(CacheManager.class), mock(RedisTemplate.class)));
        ReflectionTestUtils.setField(service, "baseMapper", baseMapper);

        when(baseMapper.selectList(any())).thenReturn(new ArrayList<SysUser>());
        when(sysDeptService.list()).thenReturn(List.of(dept(1L, "研发部")));
        when(sysRoleService.list()).thenReturn(List.of(role(2L, "管理员")));
        when(sysPostService.list()).thenReturn(List.of(post(3L, "工程师")));
        doReturn(Boolean.TRUE).when(service).saveUser(any(UserDTO.class));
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
    void inFileDuplicateUsernamesAreRejectedBeforeAnyWrite() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importUser(List.of(row("dup", "13800000001"), row("dup", "13800000002")),
                bindingResult);

        assertThat(result.getCode()).isNotZero();
        assertThat(errorTexts(bindingResult)).anyMatch(text -> text.contains("导入文件中重复"));
        verify(service, never()).saveUser(any(UserDTO.class));
    }

    @Test
    void existingUsernameInDatabaseBlocksTheWholeFile() {
        when(baseMapper.selectList(any())).thenReturn(List.of(user("taken")));
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importUser(List.of(row("fresh", "13800000001"), row("taken", "13800000002")),
                bindingResult);

        assertThat(result.getCode()).isNotZero();
        verify(service, never()).saveUser(any(UserDTO.class));
    }

    @Test
    void preExistingBindingErrorsBlockEveryWrite() {
        List<ErrorMessage> errors = new ArrayList<>();
        errors.add(new ErrorMessage(1L, Set.of("手机号格式不正确")));
        BindingResult bindingResult = bindingResult(errors);

        R result = service.importUser(List.of(row("fresh", "13800000001")), bindingResult);

        assertThat(result.getCode()).isNotZero();
        verify(service, never()).saveUser(any(UserDTO.class));
    }

    @Test
    void blankRequiredFieldIsReportedInsteadOfThrowingNullPointer() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());
        UserExcelVO row = row("fresh", "13800000001");
        row.setDeptName(null);

        R result = service.importUser(List.of(row), bindingResult);

        assertThat(result.getCode()).isNotZero();
        assertThat(errorTexts(bindingResult)).anyMatch(text -> text.contains("部门名称不能为空"));
        verify(service, never()).saveUser(any(UserDTO.class));
    }

    @Test
    void validRowsAreWrittenOnlyAfterTheWholeFileValidates() {
        BindingResult bindingResult = bindingResult(new ArrayList<ErrorMessage>());

        R result = service.importUser(List.of(row("first", "13800000001"), row("second", "13800000002")),
                bindingResult);

        assertThat(result.getCode()).isZero();
        verify(service, times(2)).saveUser(any(UserDTO.class));
    }

    @Test
    void importIsTransactionalForEveryException() throws Exception {
        var annotation = SysUserServiceImpl.class.getMethod("importUser", List.class, BindingResult.class)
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

    private static UserExcelVO row(String username, String phone) {
        UserExcelVO row = new UserExcelVO();
        row.setLineNum(1L);
        row.setUsername(username);
        row.setPhone(phone);
        row.setNickname("昵称");
        row.setName("姓名");
        row.setEmail("user@example.com");
        row.setDeptName("研发部");
        row.setRoleNameList("管理员");
        row.setPostNameList("工程师");
        return row;
    }

    private static SysUser user(String username) {
        SysUser user = new SysUser();
        user.setUsername(username);
        return user;
    }

    private static SysDept dept(Long id, String name) {
        SysDept dept = new SysDept();
        dept.setId(id);
        dept.setName(name);
        return dept;
    }

    private static SysRole role(Long id, String name) {
        SysRole role = new SysRole();
        role.setId(id);
        role.setName(name);
        return role;
    }

    private static SysPost post(Long id, String name) {
        SysPost post = new SysPost();
        post.setId(id);
        post.setName(name);
        return post;
    }
}
