package com.lotus.bixi.quartz.controller;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.common.log.annotation.SysLog;
import com.lotus.bixi.common.security.annotation.HasPermission;
import com.lotus.bixi.common.security.util.SecurityUtils;
import com.lotus.bixi.quartz.constants.BixiQuartzEnum;
import com.lotus.bixi.quartz.dto.SysJobMutationDTO;
import com.lotus.bixi.quartz.entity.SysJob;
import com.lotus.bixi.quartz.entity.SysJobRecord;
import com.lotus.bixi.quartz.service.SysJobRecordService;
import com.lotus.bixi.quartz.service.SysJobService;
import com.lotus.bixi.quartz.util.JobInvokeTargetAllowlist;
import com.lotus.bixi.quartz.util.TaskUtil;
import com.pig4cloud.plugin.excel.annotation.ResponseExcel;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

/**
 * @author guoliang
 * @date 2025-01-01
 * <p>
 * 定时任务管理
 */
@RestController
@AllArgsConstructor
@RequestMapping("/sys-job")
@Tag(description = "sys-job", name = "定时任务")
@SecurityRequirement(name = HttpHeaders.AUTHORIZATION)
@Slf4j
public class SysJobController {

	private final SysJobService sysJobService;

	private final SysJobRecordService sysJobRecordService;

	private final TaskUtil taskUtil;

	private final Scheduler scheduler;

	private final JobInvokeTargetAllowlist jobInvokeTargetAllowlist;

	/**
	 * 定时任务分页查询
	 * @param page 分页对象
	 * @param sysJob 定时任务调度表
	 * @return R
	 */
	@GetMapping("/page")
	@HasPermission("job_sys_job_view")
	@Operation(description = "分页定时业务查询")
	public R getSysJobPage(Page page, SysJob sysJob) {
		LambdaQueryWrapper<SysJob> wrapper = Wrappers.<SysJob>lambdaQuery()
			.like(StrUtil.isNotBlank(sysJob.getName()), SysJob::getName, sysJob.getName())
			.like(StrUtil.isNotBlank(sysJob.getGroup()), SysJob::getGroup, sysJob.getGroup())
			.eq(StrUtil.isNotBlank(sysJob.getStatus()), SysJob::getStatus, sysJob.getStatus())
			.eq(StrUtil.isNotBlank(sysJob.getExecuteStatus()), SysJob::getExecuteStatus,
					sysJob.getExecuteStatus());
		return R.ok(sysJobService.page(page, wrapper));
	}

	/**
	 * 通过id查询定时任务
	 * @param id id
	 * @return R
	 */
	@GetMapping("/{id}")
	@HasPermission("job_sys_job_view")
	@Operation(description = "唯一标识查询定时任务")
	public R getById(@PathVariable("id") Long id) {
		SysJob job = sysJobService.getById(id);
		return job == null ? R.failed("无此定时任务,请确认") : R.ok(job);
	}

	/**
	 * 新增定时任务,默认新增状态为1已发布
	 * @param sysJob 定时任务调度表
	 * @return R
	 */
	@SysLog("新增定时任务")
	@PostMapping
	@HasPermission("job_sys_job_add")
	@Operation(description = "新增定时任务")
	public R save(@Valid @RequestBody SysJobMutationDTO request) {
		String allowlistRejection = jobInvokeTargetAllowlist.rejectionReason(request.getType(), request.getClassName(),
				request.getMethodName());
		if (allowlistRejection != null) {
			return R.failed(allowlistRejection);
		}
		SysJob sysJob = request.toEntity();
		long count = sysJobService.count(
				Wrappers.query(SysJob.builder().name(sysJob.getName()).group(sysJob.getGroup()).build()));

		if (count > 0) {
			return R.failed("任务重复，请检查此组内是否已包含同名任务");
		}
		sysJob.setStatus(BixiQuartzEnum.JOB_STATUS_RELEASE.getType());
		return R.ok(sysJobService.save(sysJob));
	}

	/**
	 * 修改定时任务
	 * @param sysJob 定时任务调度表
	 * @return R
	 */
	@SysLog("修改定时任务")
	@PutMapping
	@HasPermission("job_sys_job_edit")
	@Operation(description = "修改定时任务")
	public R updateById(@Valid @RequestBody SysJobMutationDTO request) {
		if (request.getId() == null) {
			return R.failed("任务ID不能为空");
		}
		String allowlistRejection = jobInvokeTargetAllowlist.rejectionReason(request.getType(), request.getClassName(),
				request.getMethodName());
		if (allowlistRejection != null) {
			return R.failed(allowlistRejection);
		}
		SysJob sysJob = request.toEntity();
		SysJob querySysJob = this.sysJobService.getById(sysJob.getId());
		if (querySysJob == null) {
			throw new IllegalArgumentException("无此定时任务,请确认");
		}
		if (BixiQuartzEnum.JOB_STATUS_RUNNING.getType().equals(querySysJob.getStatus())) {
			throw new IllegalArgumentException("运行中的定时任务不能修改,请先暂停");
		}

		// 任务状态由服务端维护，禁止客户端借编辑接口切换运行状态。
		sysJob.setStatus(querySysJob.getStatus());
		sysJob.setTenantId(querySysJob.getTenantId());
		long duplicate = sysJobService.count(Wrappers.<SysJob>lambdaQuery()
			.eq(SysJob::getName, sysJob.getName())
			.eq(SysJob::getGroup, sysJob.getGroup())
			.ne(SysJob::getId, sysJob.getId()));
		if (duplicate > 0) {
			return R.failed("任务重复，请检查此组内是否已包含同名任务");
		}
		boolean identityChanged = !Objects.equals(querySysJob.getName(), sysJob.getName())
				|| !Objects.equals(querySysJob.getGroup(), sysJob.getGroup());
		if (identityChanged) {
			// 名称/组变化会改变 Quartz 身份，先移除旧身份的 job/trigger，避免遗留孤儿调度。
			this.taskUtil.removeJob(querySysJob, scheduler);
		}
		if (BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType().equals(querySysJob.getStatus())) {
			// 如修改暂停的需更新调度器
			this.taskUtil.addOrUpateJob(sysJob, scheduler);
			sysJobService.updateById(sysJob);
		}
		else if (BixiQuartzEnum.JOB_STATUS_RELEASE.getType().equals(querySysJob.getStatus())) {
			sysJobService.updateById(sysJob);
		}
		return R.ok();
	}

	/**
	 * 通过id删除定时任务
	 * @param id id
	 * @return R
	 */
	@SysLog("删除定时任务")
	@DeleteMapping("/{id}")
	@HasPermission("job_sys_job_del")
	@Operation(description = "唯一标识查询定时任务，暂停任务才能删除")
	public R removeById(@PathVariable Long id) {
		SysJob querySysJob = this.sysJobService.getById(id);
		if (querySysJob == null) {
			return R.failed("无此定时任务,请确认");
		}
		if (BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType().equals(querySysJob.getStatus())) {
			this.taskUtil.removeJob(querySysJob, scheduler);
			return R.ok(this.sysJobService.removeById(id));
		}
		else if (BixiQuartzEnum.JOB_STATUS_RELEASE.getType().equals(querySysJob.getStatus())) {
			return R.ok(this.sysJobService.removeById(id));
		}
		return R.failed("运行中的定时任务不能删除,请先暂停");
	}

	/**
	 * 暂停全部定时任务
	 * @return R
	 */
	@SysLog("暂停全部定时任务")
	@PostMapping("/shutdown-jobs")
	@HasPermission("job_sys_job_shutdown_job")
	@Operation(description = "暂停全部定时任务")
	public R shutdownJobs() {
		List<SysJob> runningJobs = listCurrentTenantJobs(BixiQuartzEnum.JOB_STATUS_RUNNING.getType());
		if (runningJobs.isEmpty()) {
			return R.ok("无正在运行定时任务");
		}
		// 仅暂停并回写当前租户中本次选中的任务，避免全局 pauseAll 影响其它租户。
		taskUtil.pauseJobs(scheduler, runningJobs);
		// 更新定时任务状态条件，运行状态2更新为暂停状态3
		this.sysJobService.update(
				SysJob.builder().status(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType()).build(),
				new UpdateWrapper<SysJob>().lambda()
					.in(SysJob::getId, idsOf(runningJobs))
					.eq(SysJob::getStatus, BixiQuartzEnum.JOB_STATUS_RUNNING.getType()));
		return R.ok("暂停成功");
	}

	/**
	 * 启动全部定时任务
	 * @return
	 */
	@SysLog("启动全部暂停的定时任务")
	@PostMapping("/start-jobs")
	@HasPermission("job_sys_job_start_job")
	@Operation(description = "启动全部暂停的定时任务")
	public R startJobs() {
		List<SysJob> pausedJobs = listCurrentTenantJobs(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType());
		if (pausedJobs.isEmpty()) {
			return R.ok();
		}
		// 逐 job 恢复（缺失触发器则重新注册），不调用 scheduler.resumeAll 以免恢复其它租户。
		taskUtil.startJobs(scheduler, pausedJobs);
		// 更新定时任务状态条件，暂停状态3更新为运行状态2
		this.sysJobService.update(SysJob.builder().status(BixiQuartzEnum.JOB_STATUS_RUNNING.getType()).build(),
				new UpdateWrapper<SysJob>().lambda()
					.in(SysJob::getId, idsOf(pausedJobs))
					.eq(SysJob::getStatus, BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType()));
		return R.ok();
	}

	/**
	 * 查询当前租户指定状态的任务；在 SQL 租户谓词之外再校验 tenantId，防止误操作其它租户的调度。
	 */
	private List<SysJob> listCurrentTenantJobs(String status) {
		Long tenantId = TenantContextHolder.get();
		if (tenantId == null || tenantId <= 0) {
			throw new IllegalStateException("定时任务缺少有效租户");
		}
		List<SysJob> jobs = sysJobService.list(
				new LambdaQueryWrapper<SysJob>().eq(SysJob::getStatus, status));
		if (jobs == null) {
			return List.of();
		}
		return jobs.stream().filter(job -> tenantId.equals(job.getTenantId())).toList();
	}

	private List<Long> idsOf(List<SysJob> jobs) {
		return jobs.stream().map(SysJob::getId).toList();
	}

	/**
	 * 刷新全部定时任务 暂停和运行的添加到调度器其他状态从调度器移除
	 * @return R
	 */
	@SysLog("刷新全部定时任务")
	@PostMapping("/refresh-jobs")
	@HasPermission("job_sys_job_refresh_job")
	@Operation(description = "刷新全部定时任务")
	public R refreshJobs() {
		sysJobService.list().forEach(sysjob -> {
			if (BixiQuartzEnum.JOB_STATUS_RUNNING.getType().equals(sysjob.getStatus())
					|| BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType().equals(sysjob.getStatus())) {
				taskUtil.addOrUpateJob(sysjob, scheduler);
			}
			else {
				taskUtil.removeJob(sysjob, scheduler);
			}
		});
		return R.ok();
	}

	/**
	 * 启动定时任务
	 * @param jobId 任务id
	 * @return R
	 */
	@SysLog("启动定时任务")
	@PostMapping("/start-job/{id}")
	@HasPermission("job_sys_job_start_job")
	@Operation(description = "启动定时任务")
	public R startJob(@PathVariable("id") Long jobId) throws SchedulerException {
		SysJob querySysJob = this.sysJobService.getById(jobId);

		if (querySysJob == null) {
			return R.failed("无此定时任务,请确认");
		}

		// 如果定时任务不存在，强制状态为1已发布
		if (!scheduler.checkExists(TaskUtil.getKey(querySysJob))) {
			querySysJob.setStatus(BixiQuartzEnum.JOB_STATUS_RELEASE.getType());
			log.warn("定时任务不在quartz中,任务id:{},强制状态为已发布并加入调度器", jobId);
		}

		if (BixiQuartzEnum.JOB_STATUS_RELEASE.getType().equals(querySysJob.getStatus())) {
			taskUtil.addOrUpateJob(querySysJob, scheduler);
		} else {
			taskUtil.resumeJob(querySysJob, scheduler);
		}
		// 更新定时任务状态为运行状态2
		this.sysJobService
			.updateById(new SysJob(jobId, BixiQuartzEnum.JOB_STATUS_RUNNING.getType()));
		return R.ok();
	}

	/**
	 * 启动定时任务
	 * @param jobId 任务id
	 * @return R
	 */
	@SysLog("立刻执行定时任务")
	@PostMapping("/run-job/{id}")
	@HasPermission("job_sys_job_run_job")
	@Operation(description = "立刻执行定时任务")
	public R runJob(@PathVariable("id") Long jobId) throws SchedulerException {
		SysJob querySysJob = this.sysJobService.getById(jobId);
		if (querySysJob == null) {
			return R.failed("无此定时任务,请确认");
		}

		// 执行定时任务前判定任务是否在quartz中
		if (!scheduler.checkExists(TaskUtil.getKey(querySysJob))) {
			querySysJob.setStatus(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType());
			log.warn("立刻执行定时任务-定时任务不在quartz中,任务id:{},强制状态为暂停并加入调度器", jobId);
			taskUtil.addOrUpateJob(querySysJob, scheduler);
		}

		return TaskUtil.runOnce(scheduler, querySysJob) ? R.ok() : R.failed();
	}

	/**
	 * 暂停定时任务
	 * @return
	 */
	@SysLog("暂停定时任务")
	@PostMapping("/shutdown-job/{id}")
	@HasPermission("job_sys_job_shutdown_job")
	@Operation(description = "暂停定时任务")
	public R shutdownJob(@PathVariable("id") Long id) {
		SysJob querySysJob = this.sysJobService.getById(id);
		if (querySysJob == null) {
			return R.failed("无此定时任务,请确认");
		}
		taskUtil.pauseJob(querySysJob, scheduler);
		querySysJob.setStatus(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType());
		// 更新定时任务状态条件，运行状态2更新为暂停状态3
		this.sysJobService.updateById(querySysJob);
		return R.ok();
	}

	/**
	 * 唯一标识查询定时执行日志
	 * @return
	 */
	@GetMapping("/job-record")
	@HasPermission("job_sys_job_view")
	@Operation(description = "唯一标识查询定时执行日志")
	public R getLog(Page page, SysJobRecord sysJobRecord) {
		return R.ok(sysJobRecordService.page(page, Wrappers.query(sysJobRecord)));
	}

	/**
	 * 检验任务名称和任务组联合是否唯一
	 * @return
	 */
	@GetMapping("/is-valid-task-name")
	@HasPermission("job_sys_job_view")
	@Operation(description = "检验任务名称和任务组联合是否唯一")
	public R isValidTaskName(@RequestParam String name, @RequestParam String group) {
		return this.sysJobService
			.count(Wrappers.query(SysJob.builder().name(name).group(group).build())) > 0
					? R.failed("任务重复，请检查此组内是否已包含同名任务") : R.ok();
	}

	/**
	 * 导出任务
	 * @param sysJob
	 * @return
	 */
	@ResponseExcel
	@GetMapping("/export")
	@HasPermission("job_sys_job_export")
	@Operation(description = "导出任务")
	public List<SysJob> export(SysJob sysJob) {
		return sysJobService.list(Wrappers.query(sysJob));
	}

}
