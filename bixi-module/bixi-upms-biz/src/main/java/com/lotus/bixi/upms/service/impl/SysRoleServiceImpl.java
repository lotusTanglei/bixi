

package com.lotus.bixi.upms.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.upms.api.entity.SysRole;
import com.lotus.bixi.upms.api.entity.SysRoleMenu;
import com.lotus.bixi.upms.api.vo.RoleExcelVO;
import com.lotus.bixi.upms.api.vo.RoleVO;
import com.lotus.bixi.upms.mapper.SysRoleMapper;
import com.lotus.bixi.upms.service.SysRoleMenuService;
import com.lotus.bixi.upms.service.SysRoleService;
import com.lotus.bixi.common.core.constant.CacheConstants;
import com.lotus.bixi.common.core.exception.ErrorCodes;
import com.lotus.bixi.common.core.util.MsgUtils;
import com.lotus.bixi.common.core.util.R;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import lombok.AllArgsConstructor;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.validation.BindingResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 服务实现类
 * </p>
 *
 * @author 唐磊
 * @since 2017-10-29
 */
@Service
@AllArgsConstructor
public class SysRoleServiceImpl extends ServiceImpl<SysRoleMapper, SysRole> implements SysRoleService {

    private SysRoleMenuService roleMenuService;
    private final CacheManager cacheManager;

    @Override
    public boolean updateById(SysRole role) {
        boolean updated = super.updateById(role);
        if (updated) invalidateAuthorizationCaches(false);
        return updated;
    }

    /**
     * 通过用户ID，查询角色信息
     *
     * @param userId
     * @return
     */
    @Override
    public List findRolesByUserId(Long userId) {
        return baseMapper.listRolesByUserId(userId);
    }

    /**
     * 根据角色ID 查询角色列表，注意缓存删除
     *
     * @param roleIdList 角色ID列表
     * @param key        缓存key
     * @return
     */
    @Override
    @Cacheable(value = CacheConstants.ROLE_DETAILS,
            key = "T(com.lotus.bixi.common.core.constant.CacheConstants).currentTenantKey('role_details') + #key",
            unless = "#result.isEmpty()")
    public List<SysRole> findRolesByRoleIds(List<Long> roleIdList, String key) {
        return baseMapper.selectBatchIds(roleIdList);
    }

    /**
     * 通过角色ID，删除角色,并清空角色菜单缓存
     *
     * @param ids
     * @return
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean removeRoleByIds(Long[] ids) {
        if (ids == null || ids.length == 0 || Arrays.asList(ids).contains(null)) {
            throw new IllegalArgumentException("角色ID不能为空");
        }
        List<Long> requested = Arrays.stream(ids).distinct().toList();
        if (this.count(Wrappers.<SysRole>lambdaQuery().in(SysRole::getId, requested)) != requested.size()) {
            throw new IllegalArgumentException("角色不存在或不属于当前租户");
        }
        if (baseMapper.deleteByIds(requested) != requested.size()) {
            throw new IllegalArgumentException("角色不存在或不属于当前租户");
        }
        roleMenuService
                .remove(Wrappers.<SysRoleMenu>update().lambda().in(SysRoleMenu::getRoleId, requested));
        invalidateAuthorizationCaches(true);
        return true;
    }

    private void invalidateAuthorizationCaches(boolean menusChanged) {
        Runnable clear = () -> {
            if (menusChanged) cacheManager.getCache(CacheConstants.MENU_DETAILS).clear();
            cacheManager.getCache(CacheConstants.ROLE_DETAILS).clear();
            cacheManager.getCache(CacheConstants.USER_DETAILS).clear();
        };
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    clear.run();
                }
            });
        } else {
            clear.run();
        }
    }

    /**
     * 根据角色菜单列表
     *
     * @param roleVo 角色&菜单列表
     * @return
     */
    @Override
    public Boolean updateRoleMenus(RoleVO roleVo) {
        return roleMenuService.saveRoleMenus(roleVo.getId(), roleVo.getMenuIds());
    }

    /**
     * 导入角色
     *
     * @param excelVOList   角色列表
     * @param bindingResult 错误信息列表
     * @return ok fail
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public R importRole(List<RoleExcelVO> excelVOList, BindingResult bindingResult) {
        // 通用校验获取失败的数据
        List<ErrorMessage> errorMessageList = bindingErrors(bindingResult);

        // 个性化校验逻辑
        List<SysRole> roleList = this.list();
        Set<String> seenNames = new HashSet<>();
        Set<String> seenCodes = new HashSet<>();
        List<Runnable> pendingWrites = new ArrayList<>();

        // 写库前完成全部校验：字段必填、库内重名/重码、文件内重复。
        for (RoleExcelVO excel : excelVOList) {
            Set<String> errorMsg = new HashSet<>();
            requireText(excel.getRoleName(), "角色名称不能为空", errorMsg);
            requireText(excel.getRoleCode(), "角色标识不能为空", errorMsg);
            requireText(excel.getRoleDesc(), "角色描述不能为空", errorMsg);

            if (CollUtil.isEmpty(errorMsg)) {
                // 检验角色名称或者角色编码是否存在
                boolean existRole = roleList.stream()
                        .anyMatch(sysRole -> excel.getRoleName().equals(sysRole.getName())
                                || excel.getRoleCode().equals(sysRole.getCode()));

                if (existRole) {
                    errorMsg.add(MsgUtils.getMessage(ErrorCodes.SYS_ROLE_NAMEORCODE_EXISTING, excel.getRoleName(),
                            excel.getRoleCode()));
                }
                else if (!seenNames.add(excel.getRoleName()) || !seenCodes.add(excel.getRoleCode())) {
                    errorMsg.add("角色名称或角色标识在导入文件中重复");
                }
            }

            // 数据合法情况
            if (CollUtil.isEmpty(errorMsg)) {
                pendingWrites.add(() -> insertExcelRole(excel));
            } else {
                // 数据不合法情况
                errorMessageList.add(new ErrorMessage(excel.getLineNum(), errorMsg));
            }
        }
        if (CollUtil.isNotEmpty(errorMessageList)) {
            markRollbackOnly();
            return R.failed(errorMessageList);
        }
        // 全部校验通过后才写库，任何校验失败都不会留下半写数据。
        pendingWrites.forEach(Runnable::run);
        return R.ok();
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
     * 查询全部的角色
     *
     * @return list
     */
    @Override
    public List<RoleExcelVO> listRole() {
        List<SysRole> roleList = this.list(Wrappers.emptyWrapper());
        // 转换成execl 对象输出
        return roleList.stream().map(role -> {
            RoleExcelVO roleExcelVO = new RoleExcelVO();
            BeanUtil.copyProperties(role, roleExcelVO);
            return roleExcelVO;
        }).collect(Collectors.toList());
    }

    /**
     * 插入excel Role
     */
    private void insertExcelRole(RoleExcelVO excel) {
        SysRole sysRole = new SysRole();
        sysRole.setName(excel.getRoleName());
        sysRole.setDescription(excel.getRoleDesc());
        sysRole.setCode(excel.getRoleCode());
        this.save(sysRole);
    }

}
