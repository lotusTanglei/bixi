package com.lotus.bixi.upms.service.impl;

import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.entity.SysDept;
import com.lotus.bixi.upms.api.entity.SysDeptRelation;
import com.lotus.bixi.upms.mapper.SysDeptMapper;
import com.lotus.bixi.upms.api.vo.DeptExcelVo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** sys_dept_relation must contain self rows and every ancestor chain of the current tenant's departments. */
class SysDeptClosureMaintenanceTest {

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
    void rebuildWritesSelfAndAncestorRowsAndReplacesOnlyCurrentTenantRows() {
        List<SysDept> depts = List.of(dept(10L, 0L), dept(20L, 10L), dept(30L, 20L), dept(40L, 0L));
        when(deptMapper.selectActiveDeptsForClosure(7L)).thenReturn(depts);

        service.rebuildClosureForCurrentTenant();

        verify(deptMapper).deleteClosureRowsForTenant(7L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SysDeptRelation>> captor = ArgumentCaptor.forClass(List.class);
        verify(deptMapper).insertClosureRows(captor.capture());
        assertThat(captor.getValue())
                .extracting(relation -> relation.getAncestor() + "->" + relation.getDescendant())
                .containsExactlyInAnyOrder(
                        "10->10", "20->20", "30->30", "40->40",
                        "10->20", "10->30", "20->30");
    }

    @Test
    void buildClosureToleratesMissingParentAndCycle() {
        List<SysDept> orphanAndCycle = List.of(dept(1L, 99L), dept(2L, 3L), dept(3L, 2L));

        List<SysDeptRelation> relations = service.buildClosureRelations(orphanAndCycle);

        assertThat(relations)
                .extracting(relation -> relation.getAncestor() + "->" + relation.getDescendant())
                .contains("1->1", "2->2", "3->3", "2->3", "3->2")
                .doesNotContain("99->1");
    }

    @Test
    void saveTriggersClosureRebuild() {
        when(deptMapper.insert(any(SysDept.class))).thenReturn(1);
        when(deptMapper.selectActiveDeptsForClosure(7L)).thenReturn(List.of(dept(50L, 0L)));

        SysDept created = dept(50L, 0L);
        assertThat(service.save(created)).isTrue();

        verify(deptMapper).deleteClosureRowsForTenant(7L);
        verify(deptMapper).insertClosureRows(any());
    }

    @Test
    void importDeptTriggersClosureRebuild() {
        when(deptMapper.selectList(any())).thenReturn(new ArrayList<SysDept>());
        when(deptMapper.insert(any(SysDept.class))).thenReturn(1);
        when(deptMapper.selectActiveDeptsForClosure(7L)).thenReturn(List.of(dept(50L, 0L)));
        WebDataBinder binder = new WebDataBinder(new ArrayList<>(), "excel");
        BindingResult bindingResult = binder.getBindingResult();
        DeptExcelVo row = new DeptExcelVo();
        row.setName("新部门");
        row.setParentName("根部门");
        row.setSn(0);

        var result = service.importDept(List.of(row), bindingResult);

        assertThat(result.getCode()).isZero();
        verify(deptMapper).deleteClosureRowsForTenant(7L);
        verify(deptMapper).insertClosureRows(any());
    }

    @Test
    void movingADepartmentReplacesOldAncestorRowsWithTheNewChain() {
        List<SysDept> afterMove = List.of(dept(10L, 0L), dept(20L, 10L), dept(40L, 0L), dept(30L, 40L));
        when(deptMapper.selectList(any())).thenReturn(afterMove);
        when(deptMapper.updateById(any(SysDept.class))).thenReturn(1);
        when(deptMapper.selectActiveDeptsForClosure(7L)).thenReturn(afterMove);

        assertThat(service.updateById(dept(30L, 40L))).isTrue();

        verify(deptMapper).deleteClosureRowsForTenant(7L);
        assertThat(pairsOf(capturedRelations()))
                .contains("40->30", "30->30", "10->20", "20->20", "10->10", "40->40")
                .doesNotContain("20->30", "10->30");
    }

    @Test
    void removingADepartmentDropsItsClosureRows() {
        when(deptMapper.selectList(any())).thenReturn(List.of(dept(10L, 0L), dept(20L, 10L), dept(30L, 20L)));
        when(deptMapper.selectActiveDeptsForClosure(7L)).thenReturn(List.of(dept(10L, 0L)));

        assertThat(service.removeDeptById(20L)).isTrue();

        verify(deptMapper).deleteClosureRowsForTenant(7L);
        assertThat(pairsOf(capturedRelations())).containsExactly("10->10");
    }

    @Test
    void rebuildStaysInsideTheCurrentTenantAndRequiresOne() {
        when(deptMapper.selectActiveDeptsForClosure(7L)).thenReturn(List.of(dept(10L, 0L)));

        service.rebuildClosureForCurrentTenant();

        verify(deptMapper).selectActiveDeptsForClosure(7L);
        verify(deptMapper).deleteClosureRowsForTenant(7L);
        verify(deptMapper, never()).selectActiveDeptsForClosure(8L);
        verify(deptMapper, never()).deleteClosureRowsForTenant(8L);
        assertThat(pairsOf(capturedRelations())).containsExactly("10->10");

        TenantContextHolder.clear();
        assertThatThrownBy(() -> service.rebuildClosureForCurrentTenant())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tenant_not_set");
    }

    @SuppressWarnings("unchecked")
    private List<SysDeptRelation> capturedRelations() {
        ArgumentCaptor<List<SysDeptRelation>> captor = ArgumentCaptor.forClass(List.class);
        verify(deptMapper).insertClosureRows(captor.capture());
        return captor.getValue();
    }

    private static List<String> pairsOf(List<SysDeptRelation> relations) {
        return relations.stream().map(relation -> relation.getAncestor() + "->" + relation.getDescendant()).toList();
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
