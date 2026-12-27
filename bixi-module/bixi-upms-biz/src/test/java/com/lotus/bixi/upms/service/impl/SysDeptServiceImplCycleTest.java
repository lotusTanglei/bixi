package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.upms.api.entity.SysDept;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.mapper.SysDeptMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Department updates must not introduce parent-child cycles. */
class SysDeptServiceImplCycleTest {

    private SysDeptMapper deptMapper;
    private SysDeptServiceImpl service;

    @BeforeEach
    void setUp() {
        TenantContextHolder.set(7L);
        deptMapper = mock(SysDeptMapper.class);
        service = spy(new SysDeptServiceImpl(deptMapper));
        ReflectionTestUtils.setField(service, "baseMapper", deptMapper);
    }

    @AfterEach
    void clearTenant() {
        TenantContextHolder.clear();
    }

    @Test
    void parentCannotBeTheDepartmentItself() {
        SysDept update = dept(1L, 1L);
        assertThatThrownBy(() -> service.updateById(update))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上级部门不能是当前部门");
        verify(deptMapper, never()).updateById(any(SysDept.class));
    }

    @Test
    void parentCannotBeADescendant() {
        when(deptMapper.selectList(any())).thenReturn(List.of(dept(1L, 0L), dept(2L, 1L)));
        SysDept update = dept(1L, 2L);
        assertThatThrownBy(() -> service.updateById(update))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("上级部门不能是当前部门的下级");
        verify(deptMapper, never()).updateById(any(SysDept.class));
    }

    @Test
    void validParentUpdateIsPersisted() {
        when(deptMapper.selectList(any())).thenReturn(List.of(dept(1L, 0L), dept(2L, 1L), dept(3L, 0L)));
        SysDept update = dept(2L, 3L);
        when(deptMapper.updateById(any(SysDept.class))).thenReturn(1);

        assertThat(service.updateById(update)).isTrue();
        verify(deptMapper).updateById(update);
        verify(deptMapper).deleteClosureRowsForTenant(7L);
    }

    private static SysDept dept(long id, long parentId) {
        SysDept dept = new SysDept();
        dept.setId(id);
        dept.setParentId(parentId);
        dept.setName("dept-" + id);
        dept.setCode("dept-" + id);
        dept.setSn(0);
        return dept;
    }
}
