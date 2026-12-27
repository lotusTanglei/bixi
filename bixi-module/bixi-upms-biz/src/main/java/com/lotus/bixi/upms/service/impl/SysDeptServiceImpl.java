

package com.lotus.bixi.upms.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.lang.tree.Tree;
import cn.hutool.core.lang.tree.TreeNode;
import cn.hutool.core.lang.tree.TreeUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.upms.api.entity.SysDept;
import com.lotus.bixi.upms.api.entity.SysDeptRelation;
import com.lotus.bixi.upms.api.vo.DeptExcelVo;
import com.lotus.bixi.upms.mapper.SysDeptMapper;
import com.lotus.bixi.upms.service.SysDeptService;
import com.lotus.bixi.common.core.util.R;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import lombok.AllArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.validation.BindingResult;

import java.util.*;
import java.util.stream.Collectors;

/**
 * <p>
 * 部门管理 服务实现类
 * </p>
 *
 * @author 唐磊
 * @since 2018-01-20
 */
@Service
@AllArgsConstructor
public class SysDeptServiceImpl extends ServiceImpl<SysDeptMapper, SysDept> implements SysDeptService {

    private final SysDeptMapper deptMapper;

    /**
     * 删除部门
     *
     * @param id 部门 ID
     * @return 成功、失败
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean removeDeptById(Long id) {
        // 级联删除部门
        List<Long> idList = this.listDescendant(id).stream().map(SysDept::getId).collect(Collectors.toList());

        Optional.ofNullable(idList).filter(CollUtil::isNotEmpty).ifPresent(ids -> {
            this.removeByIds(ids);
            rebuildClosureForCurrentTenant();
        });

        return Boolean.TRUE;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean save(SysDept entity) {
        boolean saved = super.save(entity);
        if (saved) {
            rebuildClosureForCurrentTenant();
        }
        return saved;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean updateById(SysDept entity) {
        validateParent(entity);
        boolean updated = super.updateById(entity);
        if (updated) {
            rebuildClosureForCurrentTenant();
        }
        return updated;
    }

    private void validateParent(SysDept entity) {
        if (entity == null || entity.getId() == null) {
            throw new IllegalArgumentException("部门ID不能为空");
        }
        Long parentId = entity.getParentId();
        if (parentId == null) {
            return;
        }
        if (parentId.equals(entity.getId())) {
            throw new IllegalArgumentException("上级部门不能是当前部门");
        }
        Map<Long, SysDept> byId = new HashMap<>();
        for (SysDept dept : this.list()) {
            byId.put(dept.getId(), dept);
        }
        if (!parentId.equals(0L) && !byId.containsKey(parentId)) {
            throw new IllegalArgumentException("上级部门不存在或不属于当前租户");
        }
        Set<Long> visited = new HashSet<>();
        Long cursor = parentId;
        while (cursor != null && !cursor.equals(0L) && visited.add(cursor)) {
            if (cursor.equals(entity.getId())) {
                throw new IllegalArgumentException("上级部门不能是当前部门的下级");
            }
            SysDept parent = byId.get(cursor);
            if (parent == null) {
                break;
            }
            cursor = parent.getParentId();
        }
    }

    /**
     * Rebuild the global sys_dept_relation closure rows (including ancestor=descendant self rows) for the
     * current tenant. sys_dept_relation has no tenant_id: it stores globally unique department IDs, and this
     * rebuild replaces only rows whose ancestor or descendant belongs to the current tenant.
     * Must run inside the same write transaction as the department change.
     */
    void rebuildClosureForCurrentTenant() {
        Long tenantId = TenantContextHolder.get();
        if (tenantId == null) {
            throw new IllegalStateException("tenant_not_set");
        }
        List<SysDept> depts = deptMapper.selectActiveDeptsForClosure(tenantId);
        deptMapper.deleteClosureRowsForTenant(tenantId);
        List<SysDeptRelation> relations = buildClosureRelations(depts);
        if (!relations.isEmpty()) {
            deptMapper.insertClosureRows(relations);
        }
    }

    List<SysDeptRelation> buildClosureRelations(List<SysDept> depts) {
        if (CollUtil.isEmpty(depts)) {
            return new ArrayList<>();
        }
        Map<Long, SysDept> byId = new HashMap<>();
        for (SysDept dept : depts) {
            if (dept != null && dept.getId() != null) {
                byId.put(dept.getId(), dept);
            }
        }
        List<SysDeptRelation> relations = new ArrayList<>();
        for (SysDept dept : depts) {
            if (dept == null || dept.getId() == null) {
                continue;
            }
            Set<Long> seen = new HashSet<>();
            Long ancestor = dept.getId();
            while (ancestor != null && !ancestor.equals(0L) && byId.containsKey(ancestor) && seen.add(ancestor)) {
                SysDeptRelation relation = new SysDeptRelation();
                relation.setAncestor(ancestor);
                relation.setDescendant(dept.getId());
                relations.add(relation);
                ancestor = byId.get(ancestor).getParentId();
            }
        }
        return relations;
    }

    /**
     * 查询全部部门树
     *
     * @param deptName
     * @return 树 部门名称
     */
    @Override
    public List<Tree<Long>> selectTree(String deptName) {
        // 查询全部部门
        List<SysDept> deptAllList = deptMapper
                .selectList(Wrappers.<SysDept>lambdaQuery().like(StrUtil.isNotBlank(deptName), SysDept::getName, deptName));

        // 权限内部门
        List<TreeNode<Long>> collect = deptAllList.stream()
                .filter(dept -> dept.getId().intValue() != dept.getParentId())
                .sorted(Comparator.comparingInt(SysDept::getSn))
                .map(dept -> {
                    TreeNode<Long> treeNode = new TreeNode();
                    treeNode.setId(dept.getId());
                    treeNode.setParentId(dept.getParentId());
                    treeNode.setName(dept.getName());
                    treeNode.setWeight(dept.getSn());
                    // 有权限不返回标识
                    Map<String, Object> extra = new HashMap<>(8);
                    extra.put("createTime", dept.getCreateTime());
                    extra.put("code",dept.getCode());
                    treeNode.setExtra(extra);
                    return treeNode;
                })
                .collect(Collectors.toList());

        // 模糊查询 不组装树结构 直接返回 表格方便编辑
        if (StrUtil.isNotBlank(deptName)) {
            return collect.stream().map(node -> {
                Tree<Long> tree = new Tree<>();
                tree.putAll(node.getExtra());
                BeanUtils.copyProperties(node, tree);
                return tree;
            }).collect(Collectors.toList());
        }

        return TreeUtil.build(collect, 0L);
    }

    /**
     * 导出部门
     *
     * @return
     */
    @Override
    public List<DeptExcelVo> listExcelVo() {
        List<SysDept> list = this.list();
        List<DeptExcelVo> deptExcelVos = list.stream().map(item -> {
            DeptExcelVo deptExcelVo = new DeptExcelVo();
            deptExcelVo.setName(item.getName());
            Optional<String> first = this.list()
                    .stream()
                    .filter(it -> item.getParentId().equals(it.getId()))
                    .map(SysDept::getName)
                    .findFirst();
            deptExcelVo.setParentName(first.orElse("根部门"));
            deptExcelVo.setSn(item.getSn());
            return deptExcelVo;
        }).collect(Collectors.toList());
        return deptExcelVos;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public R importDept(List<DeptExcelVo> excelVOList, BindingResult bindingResult) {
        List<ErrorMessage> errorMessageList = bindingErrors(bindingResult);
        List<SysDept> deptList = this.list();
        Set<String> seenNames = new HashSet<>();
        List<Runnable> pendingWrites = new ArrayList<>();

        // 写库前完成全部校验：字段必填、库内重名、上级存在、文件内重复。
        for (DeptExcelVo item : excelVOList) {
            Set<String> errorMsg = new HashSet<>();
            requireText(item.getName(), "部门名称不能为空", errorMsg);
            requireText(item.getParentName(), "上级部门不能为空", errorMsg);

            SysDept parent = null;
            if (CollUtil.isEmpty(errorMsg)) {
                boolean existsInDb = deptList.stream().anyMatch(sysDept -> item.getName().equals(sysDept.getName()));
                if (existsInDb) {
                    errorMsg.add("部门名称已经存在");
                }
                else if (!seenNames.add(item.getName())) {
                    errorMsg.add("部门名称在导入文件中重复");
                }
            }
            if (CollUtil.isEmpty(errorMsg)) {
                if ("根部门".equals(item.getParentName())) {
                    parent = new SysDept();
                    parent.setId(0L);
                }
                else {
                    parent = deptList.stream()
                            .filter(sysDept -> item.getParentName().equals(sysDept.getName()))
                            .findFirst()
                            .orElse(null);
                    if (parent == null) {
                        errorMsg.add("上级部门不存在");
                    }
                }
            }

            if (CollUtil.isEmpty(errorMsg)) {
                SysDept resolvedParent = parent;
                pendingWrites.add(() -> {
                    SysDept sysDept = new SysDept();
                    sysDept.setName(item.getName());
                    sysDept.setParentId(resolvedParent.getId());
                    sysDept.setSn(item.getSn() == null ? 0 : item.getSn());
                    baseMapper.insert(sysDept);
                });
            }
            else {
                // 数据不合法情况
                errorMessageList.add(new ErrorMessage(item.getLineNum(), errorMsg));
            }
        }
        if (CollUtil.isNotEmpty(errorMessageList)) {
            markRollbackOnly();
            return R.failed(errorMessageList);
        }
        // 全部校验通过后才写库，任何校验失败都不会留下半写数据。
        pendingWrites.forEach(Runnable::run);
        rebuildClosureForCurrentTenant();
        return R.ok(null, "部门导入成功");
    }

    @SuppressWarnings("unchecked")
    private static List<ErrorMessage> bindingErrors(BindingResult bindingResult) {
        Object target = bindingResult == null ? null : bindingResult.getTarget();
        return target instanceof List ? (List<ErrorMessage>) target : new ArrayList<>();
    }

    private static void requireText(String value, String message, Set<String> errors) {
        if (StrUtil.isBlank(value)) {
            errors.add(message);
        }
    }

    private static void markRollbackOnly() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return;
        }
        try {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        catch (NoTransactionException ignored) {
            // No aspect-managed transaction status is bound (for example a direct call without the proxy).
        }
    }

    /**
     * 查询所有子节点 （包含当前节点）
     *
     * @param deptId 部门ID 目标部门ID
     * @return ID
     */
    @Override
    public List<SysDept> listDescendant(Long deptId) {
        // 查询全部部门
        List<SysDept> allDeptList = baseMapper.selectList(Wrappers.emptyWrapper());

        // 递归查询所有子节点
        List<SysDept> resDeptList = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        visited.add(deptId);
        recursiveDept(allDeptList, deptId, resDeptList, visited);

        // 添加当前节点
        resDeptList.addAll(allDeptList.stream()
                .filter(sysDept -> deptId.equals(sysDept.getId()))
                .collect(Collectors.toList()));
        return resDeptList;
    }

    /**
     * 递归查询所有子节点。
     *
     * @param allDeptList 所有部门列表
     * @param parentId    父部门ID
     * @param resDeptList 结果集合
     */
    private void recursiveDept(List<SysDept> allDeptList, Long parentId, List<SysDept> resDeptList, Set<Long> visited) {
        // 使用 Stream API 进行筛选和遍历
        allDeptList.stream().filter(sysDept -> Objects.equals(sysDept.getParentId(), parentId)).forEach(sysDept -> {
            if (visited.add(sysDept.getId())) {
                resDeptList.add(sysDept);
                recursiveDept(allDeptList, sysDept.getId(), resDeptList, visited);
            }
        });
    }

}
