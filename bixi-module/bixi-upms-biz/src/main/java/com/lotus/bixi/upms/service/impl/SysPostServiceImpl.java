
package com.lotus.bixi.upms.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.lotus.bixi.upms.api.entity.SysPost;
import com.lotus.bixi.upms.api.vo.PostExcelVO;
import com.lotus.bixi.upms.mapper.SysPostMapper;
import com.lotus.bixi.upms.service.SysPostService;
import com.lotus.bixi.common.core.exception.ErrorCodes;
import com.lotus.bixi.common.core.util.MsgUtils;
import com.lotus.bixi.common.core.util.R;
import com.pig4cloud.plugin.excel.vo.ErrorMessage;
import org.springframework.stereotype.Service;
import org.springframework.transaction.NoTransactionException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.validation.BindingResult;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 岗位信息表
 *
 * @author fxz
 * @date 2025-01-01
 */
@Service
public class SysPostServiceImpl extends ServiceImpl<SysPostMapper, SysPost> implements SysPostService {

    /**
     * 导入岗位
     *
     * @param excelVOList   岗位列表
     * @param bindingResult 错误信息列表
     * @return ok fail
     */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public R importPost(List<PostExcelVO> excelVOList, BindingResult bindingResult) {
        // 通用校验获取失败的数据
        List<ErrorMessage> errorMessageList = bindingErrors(bindingResult);

        // 个性化校验逻辑
        List<SysPost> postList = this.list();
        Set<String> seenNames = new HashSet<>();
        Set<String> seenCodes = new HashSet<>();
        List<Runnable> pendingWrites = new ArrayList<>();

        // 写库前完成全部校验：字段必填、库内重名/重码、文件内重复。
        for (PostExcelVO excel : excelVOList) {
            Set<String> errorMsg = new HashSet<>();
            requireText(excel.getPostName(), "岗位名称不能为空", errorMsg);
            requireText(excel.getPostCode(), "岗位标识不能为空", errorMsg);
            requireText(excel.getRemark(), "岗位描述不能为空", errorMsg);
            if (excel.getPostSort() == null) {
                errorMsg.add("岗位排序不能为空");
            }

            if (CollUtil.isEmpty(errorMsg)) {
                // 检验岗位名称或者岗位编码是否存在
                boolean existPost = postList.stream()
                        .anyMatch(post -> excel.getPostName().equals(post.getName())
                                || excel.getPostCode().equals(post.getCode()));

                if (existPost) {
                    errorMsg.add(MsgUtils.getMessage(ErrorCodes.SYS_POST_NAMEORCODE_EXISTING, excel.getPostName(),
                            excel.getPostCode()));
                }
                else if (!seenNames.add(excel.getPostName()) || !seenCodes.add(excel.getPostCode())) {
                    errorMsg.add("岗位名称或岗位标识在导入文件中重复");
                }
            }

            // 数据合法情况
            if (CollUtil.isEmpty(errorMsg)) {
                pendingWrites.add(() -> insertExcelPost(excel));
            } else {
                // 数据不合法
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
     * 导出excel 表格
     *
     * @return
     */
    @Override
    public List<PostExcelVO> listPost() {
        List<SysPost> postList = this.list(Wrappers.emptyWrapper());
        // 转换成execl 对象输出
        return postList.stream().map(post -> {
            PostExcelVO postExcelVO = new PostExcelVO();
            BeanUtil.copyProperties(post, postExcelVO);
            return postExcelVO;
        }).collect(Collectors.toList());
    }

    /**
     * 插入excel Post
     */
    private void insertExcelPost(PostExcelVO excel) {
        SysPost sysPost = new SysPost();
        // Excel 列名与实体字段不同名，必须显式映射，否则 code/name/sn 为空会触发非空约束失败。
        sysPost.setName(excel.getPostName());
        sysPost.setCode(excel.getPostCode());
        sysPost.setSn(excel.getPostSort());
        sysPost.setRemark(excel.getRemark());
        this.save(sysPost);
    }

}
