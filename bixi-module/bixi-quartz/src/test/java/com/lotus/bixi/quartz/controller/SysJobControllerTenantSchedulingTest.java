package com.lotus.bixi.quartz.controller;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.AbstractWrapper;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.quartz.entity.SysJob;
import com.lotus.bixi.quartz.service.SysJobRecordService;
import com.lotus.bixi.quartz.service.SysJobService;
import com.lotus.bixi.quartz.util.JobInvokeTargetAllowlist;
import com.lotus.bixi.quartz.util.TaskUtil;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.quartz.JobDataMap;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * shutdown-jobs/start-jobs 必须逐 job 操作当前租户任务，不能调用全局 pauseAll/resumeAll。
 */
class SysJobControllerTenantSchedulingTest {

	@BeforeAll
	static void initTableInfo() {
		TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), "tenant-scheduling-test"),
			SysJob.class);
	}

	@AfterEach
	void clearTenant() {
		TenantContextHolder.clear();
	}

	@Test
	void shutdownJobsPausesOnlyCurrentTenantJobsAndUpdatesOnlyTheirIds() throws Exception {
		TenantContextHolder.set(42L);
		SysJobService service = mock(SysJobService.class);
		when(service.list(any(Wrapper.class))).thenReturn(List.of(
			job(7L, 42L, "mine", "2"), job(8L, 84L, "other", "2")));
		Scheduler scheduler = mock(Scheduler.class);
		SysJobController controller = controller(service, scheduler);

		R<?> result = controller.shutdownJobs();

		assertThat(result.getCode()).isZero();
		verify(scheduler).pauseJob(JobKey.jobKey("mine", "tenant-42:finance"));
		verify(scheduler, never()).pauseJob(JobKey.jobKey("other", "tenant-84:finance"));
		verify(scheduler, never()).pauseAll();
		verify(scheduler, never()).resumeAll();

		ArgumentCaptor<Wrapper> wrapper = ArgumentCaptor.forClass(Wrapper.class);
		verify(service).update(any(SysJob.class), wrapper.capture());
		assertThat(paramsOf(wrapper)).containsValue(7L).doesNotContainValue(8L);
	}

	@Test
	void shutdownJobsIgnoresRowsFromOtherTenants() throws Exception {
		TenantContextHolder.set(42L);
		SysJobService service = mock(SysJobService.class);
		when(service.list(any(Wrapper.class)))
			.thenReturn(List.of(job(8L, 84L, "other", "2")));
		Scheduler scheduler = mock(Scheduler.class);
		SysJobController controller = controller(service, scheduler);

		R<?> result = controller.shutdownJobs();

		assertThat(result.getCode()).isZero();
		assertThat(result.getData()).isEqualTo("无正在运行定时任务");
		verifyNoInteractions(scheduler);
		verify(service, never()).update(any(SysJob.class), any(Wrapper.class));
	}

	@Test
	void shutdownJobsDoesNotPersistWhenSchedulerPauseFails() throws Exception {
		TenantContextHolder.set(42L);
		SysJobService service = mock(SysJobService.class);
		when(service.list(any(Wrapper.class)))
			.thenReturn(List.of(job(7L, 42L, "mine", "2")));
		Scheduler scheduler = mock(Scheduler.class);
		doThrow(new SchedulerException("offline")).when(scheduler).pauseJob(any(JobKey.class));
		SysJobController controller = controller(service, scheduler);

		assertThatThrownBy(controller::shutdownJobs)
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("暂停全部任务");
		verify(service, never()).update(any(SysJob.class), any(Wrapper.class));
	}

	@Test
	void startJobsResumesOnlyCurrentTenantPausedJobsAndRecreatesMissingTrigger() throws Exception {
		TenantContextHolder.set(42L);
		SysJobService service = mock(SysJobService.class);
		SysJob existing = job(7L, 42L, "existing", "3");
		SysJob missing = job(9L, 42L, "missing", "3");
		SysJob other = job(8L, 84L, "other", "3");
		when(service.list(any(Wrapper.class))).thenReturn(List.of(existing, missing, other));
		Scheduler scheduler = mock(Scheduler.class);
		when(scheduler.checkExists(JobKey.jobKey("existing", "tenant-42:finance"))).thenReturn(true);
		when(scheduler.checkExists(JobKey.jobKey("missing", "tenant-42:finance"))).thenReturn(false);
		SysJobController controller = controller(service, scheduler);

		R<?> result = controller.startJobs();

		assertThat(result.getCode()).isZero();
		verify(scheduler).resumeJob(JobKey.jobKey("existing", "tenant-42:finance"));
		verify(scheduler, never()).resumeJob(JobKey.jobKey("other", "tenant-84:finance"));
		verify(scheduler, never()).checkExists(JobKey.jobKey("other", "tenant-84:finance"));
		verify(scheduler).scheduleJob(any(JobDetail.class), any(Trigger.class));
		verify(scheduler, never()).resumeAll();
		verify(scheduler, never()).pauseAll();
		assertThat(missing.getStatus()).isEqualTo("2");

		ArgumentCaptor<Wrapper> wrapper = ArgumentCaptor.forClass(Wrapper.class);
		verify(service).update(any(SysJob.class), wrapper.capture());
		assertThat(paramsOf(wrapper)).containsValue(7L).containsValue(9L).doesNotContainValue(8L);
	}

	@Test
	void startJobsDoesNotPersistWhenSchedulerResumeFails() throws Exception {
		TenantContextHolder.set(42L);
		SysJobService service = mock(SysJobService.class);
		when(service.list(any(Wrapper.class)))
			.thenReturn(List.of(job(7L, 42L, "existing", "3")));
		Scheduler scheduler = mock(Scheduler.class);
		when(scheduler.checkExists(JobKey.jobKey("existing", "tenant-42:finance"))).thenReturn(true);
		doThrow(new SchedulerException("offline")).when(scheduler).resumeJob(any(JobKey.class));
		SysJobController controller = controller(service, scheduler);

		assertThatThrownBy(controller::startJobs)
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("启动全部任务");
		verify(service, never()).update(any(SysJob.class), any(Wrapper.class));
	}

	@Test
	void runJobOnPausedJobTriggersImmediateExecution() throws Exception {
		SysJobService service = mock(SysJobService.class);
		when(service.getById(7L)).thenReturn(job(7L, 42L, "billing", "3"));
		Scheduler scheduler = mock(Scheduler.class);
		when(scheduler.checkExists(JobKey.jobKey("billing", "tenant-42:finance"))).thenReturn(true);
		SysJobController controller = controller(service, scheduler);

		R<?> result = controller.runJob(7L);

		assertThat(result.getCode()).isZero();
		verify(scheduler).triggerJob(eq(JobKey.jobKey("billing", "tenant-42:finance")), any(JobDataMap.class));
		verify(scheduler, never()).resumeJob(any(JobKey.class));
		verify(scheduler, never()).resumeAll();
	}

	@Test
	void startJobResumesPausedExistingTriggerAndMarksRunning() throws Exception {
		SysJobService service = mock(SysJobService.class);
		when(service.getById(7L)).thenReturn(job(7L, 42L, "billing", "3"));
		Scheduler scheduler = mock(Scheduler.class);
		when(scheduler.checkExists(JobKey.jobKey("billing", "tenant-42:finance"))).thenReturn(true);
		SysJobController controller = controller(service, scheduler);

		R<?> result = controller.startJob(7L);

		assertThat(result.getCode()).isZero();
		verify(scheduler).resumeJob(JobKey.jobKey("billing", "tenant-42:finance"));
		verify(scheduler, never()).resumeAll();
		ArgumentCaptor<SysJob> updated = ArgumentCaptor.forClass(SysJob.class);
		verify(service).updateById(updated.capture());
		assertThat(updated.getValue().getId()).isEqualTo(7L);
		assertThat(updated.getValue().getStatus()).isEqualTo("2");
	}

	private SysJobController controller(SysJobService service, Scheduler scheduler) {
		return new SysJobController(service, mock(SysJobRecordService.class), new TaskUtil(), scheduler,
				new JobInvokeTargetAllowlist(""));
	}

	private SysJob job(Long id, Long tenantId, String name, String status) {
		SysJob job = SysJob.builder()
			.name(name)
			.group("finance")
			.cronExpression("0 0/5 * * * ?")
			.misfirePolicy("3")
			.status(status)
			.build();
		job.setId(id);
		job.setTenantId(tenantId);
		return job;
	}

	private static Map<String, Object> paramsOf(ArgumentCaptor<Wrapper> captor) {
		Wrapper<?> wrapper = captor.getValue();
		wrapper.getSqlSegment();
		return ((AbstractWrapper<?, ?, ?>) wrapper).getParamNameValuePairs();
	}
}
