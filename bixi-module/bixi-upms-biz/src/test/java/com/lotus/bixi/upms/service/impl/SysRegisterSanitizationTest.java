package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.dto.UserDTO;
import com.lotus.bixi.upms.mapper.SysUserMapper;
import com.lotus.bixi.upms.mapper.SysUserPostMapper;
import com.lotus.bixi.upms.mapper.SysUserRoleMapper;
import com.lotus.bixi.upms.mapper.SysTenantMapper;
import com.lotus.bixi.upms.service.SysPostService;
import com.lotus.bixi.upms.service.SysRoleService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/** Self-registration must never accept authorization fields from the request body. */
class SysRegisterSanitizationTest {

    private SysUserServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContextHolder.set(7L);
        SysUserMapper users = mock(SysUserMapper.class);
        service = spy(new SysUserServiceImpl(null, mock(SysRoleService.class), mock(SysPostService.class), null,
                mock(SysUserRoleMapper.class), mock(SysUserPostMapper.class), mock(SysTenantMapper.class),
                new ConcurrentMapCacheManager("user_details"), null));
        ReflectionTestUtils.setField(service, "baseMapper", users);
    }

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void registrationIgnoresClientSuppliedRoleAndPrivilegedFields() {
        doReturn(true).when(service).saveUser(any(UserDTO.class));
        UserDTO request = new UserDTO();
        request.setUsername("self-register");
        request.setPassword("StrongPass1!");
        request.setPhone("13800000000");
        request.setRole(List.of(1L));
        request.setPost(List.of(9L));
        request.setDeptId(99L);
        request.setId(12345L);
        request.setLockFlag("0");
        request.setStatus("1");
        request.setDelFlag("1");
        request.setTenantId(999L);
        request.setCreateBy(1L);
        request.setRemark("client-controlled");

        assertThat(service.registerUser(request)).isTrue();

        ArgumentCaptor<UserDTO> captor = ArgumentCaptor.forClass(UserDTO.class);
        verify(service).saveUser(captor.capture());
        UserDTO saved = captor.getValue();
        assertThat(saved.getRole()).isNull();
        assertThat(saved.getPost()).isNull();
        assertThat(saved.getDeptId()).isNull();
        assertThat(saved.getId()).isNull();
        assertThat(saved.getLockFlag()).isNull();
        assertThat(saved.getStatus()).isNull();
        assertThat(saved.getDelFlag()).isNull();
        assertThat(saved.getTenantId()).isNull();
        assertThat(saved.getCreateBy()).isNull();
        assertThat(saved.getRemark()).isNull();
        assertThat(saved.getUsername()).isEqualTo("self-register");
        assertThat(saved.getPassword()).isEqualTo("StrongPass1!");
        assertThat(saved.getPhone()).isEqualTo("13800000000");
    }
}
