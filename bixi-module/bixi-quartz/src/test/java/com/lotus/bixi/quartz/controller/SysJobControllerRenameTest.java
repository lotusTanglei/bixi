package com.lotus.bixi.quartz.controller;

import com.lotus.bixi.common.core.util.R;
import com.lotus.bixi.quartz.constants.BixiQuartzEnum;
import com.lotus.bixi.quartz.dto.SysJobMutationDTO;
import com.lotus.bixi.quartz.entity.SysJob;
import com.lotus.bixi.quartz.service.SysJobRecordService;
import com.lotus.bixi.quartz.service.SysJobService;
import com.lotus.bixi.quartz.util.JobInvokeTargetAllowlist;
import com.lotus.bixi.quartz.util.TaskUtil;
import org.junit.jupiter.api.Test;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerKey;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SysJobControllerRenameTest {

	@Test
	void renamingAPausedJobRemovesTheOldQuartzIdentityBeforeSchedulingTheNewOne() throws Exception {
		SysJobService service = mock(SysJobService.class);
		SysJob existing = existingJob();
		when(service.getById(7L)).thenReturn(existing);
		when(service.count(any())).thenReturn(0L);

		Scheduler scheduler = mock(Scheduler.class);
		TriggerKey oldTriggerKey = TriggerKey.triggerKey("billing", "tenant-42:finance");
		when(scheduler.getTrigger(oldTriggerKey)).thenReturn(mock(Trigger.class));

		SysJobController controller = new SysJobController(service, mock(SysJobRecordService.class),
			new TaskUtil(), scheduler, new JobInvokeTargetAllowlist("billingTask#run"));

		R<?> result = controller.updateById(renameRequest());

		assertThat(result.getCode()).isZero();
		verify(scheduler).pauseTrigger(oldTriggerKey);
		verify(scheduler).unscheduleJob(oldTriggerKey);
		verify(scheduler).deleteJob(JobKey.jobKey("billing", "tenant-42:finance"));
		verify(scheduler).scheduleJob(any(JobDetail.class), any(Trigger.class));
		verify(service).updateById(any(SysJob.class));
	}

	private SysJob existingJob() {
		SysJob job = SysJob.builder()
			.name("billing")
			.group("finance")
			.cronExpression("0 0/5 * * * ?")
			.misfirePolicy("3")
			.status(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType())
			.build();
		job.setId(7L);
		job.setTenantId(42L);
		return job;
	}

	private SysJobMutationDTO renameRequest() {
		return SysJobMutationDTO.builder()
			.id(7L)
			.name("billing2")
			.group("finance")
			.type("2")
			.className("billingTask")
			.methodName("run")
			.cronExpression("0 0/10 * * * ?")
			.misfirePolicy("3")
			.retryCount(0)
			.retryIntervalSeconds(5)
			.build();
	}
}
