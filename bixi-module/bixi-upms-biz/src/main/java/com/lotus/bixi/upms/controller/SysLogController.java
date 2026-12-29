

package com.lotus.bixi.upms.controller;

import cn.hutool.core.collection.CollUtil;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lotus.bixi.upms.api.dto.SysLogDTO;
import com.lotus.bixi.upms.api.entity.SysLog;
import com.lotus.bixi.upms.api.service.OperationLogService;
import com.lotus.bixi.upms.service.SysLogService;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.common.security.annotation.HasPermission;
import com.lotus.bixi.common.security.annotation.Inner;
import com.pig4cloud.plugin.excel.annotation.ResponseExcel;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * <p>
 * 日志表 前端控制器
 * </p>
 *
 * @author 唐磊
 * @since 2017-11-20
 */
@RestController
@AllArgsConstructor
@RequestMapping("/log")
@Tag(description = "log", name = "日志管理模块")
@SecurityRequirement(name = HttpHeaders.AUTHORIZATION)
public class SysLogController {

    private final SysLogService sysLogService;

    private final OperationLogService operationLogService;

    /**
     * 简单分页查询
     *
     * @param page   分页对象
     * @param sysLog 系统日志
     * @return
     */
    @GetMapping("/page")
    @HasPermission("sys_log_view")
    public R getLogPage(@ParameterObject Page page, @ParameterObject SysLogDTO sysLog) {
        return R.ok(sysLogService.getLogByPage(page, sysLog));
    }

    /**
     * 批量删除日志
     *
     * @param ids ID
     * @return success/false
     */
    @SysLog("删除操作日志")
    @DeleteMapping
    @HasPermission("sys_log_del")
    public R removeByIds(@RequestBody Long[] ids) {
        return R.ok(sysLogService.removeBatchByIds(CollUtil.toList(ids)));
    }

    /**
     * 插入日志
     *
     * @param sysLog 日志实体
     * @return success/false
     */
    @Inner
    @PostMapping("/save")
    public R save(@Valid @RequestBody SysLog sysLog) {
        return operationLogService.saveLog(sysLog);
    }

    /**
     * 导出excel 表格
     *
     * @param sysLog 查询条件
     * @return
     */
    @ResponseExcel
    @GetMapping("/export")
    @HasPermission("sys_log_export")
    public List<SysLog> export(SysLogDTO sysLog) {
        return sysLogService.getList(sysLog);
    }

}
