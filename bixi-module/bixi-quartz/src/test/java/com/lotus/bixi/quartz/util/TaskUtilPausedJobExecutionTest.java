package com.lotus.bixi.quartz.util;

import com.lotus.bixi.quartz.constants.BixiQuartzEnum;
import com.lotus.bixi.quartz.entity.SysJob;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.CronScheduleBuilder;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.impl.StdSchedulerFactory;

import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

/**
 * Real Quartz RAM scheduler regression for QUARTZ-MISC-01/02: per-job pause keeps other tenants'
 * triggers running, and run-job on a paused job really fires without changing its paused state.
 */
class TaskUtilPausedJobExecutionTest {

	private static final AtomicInteger EXECUTIONS = new AtomicInteger();
	private static volatile CountDownLatch executed;

	private Scheduler scheduler;
	private Scheduler spyScheduler;

	public static class CountingJob implements Job {
		@Override
		public void execute(JobExecutionContext context) {
			EXECUTIONS.incrementAndGet();
			executed.countDown();
		}
	}

	@BeforeEach
	void startScheduler() throws Exception {
		EXECUTIONS.set(0);
		executed = new CountDownLatch(1);
		Properties properties = new Properties();
		properties.setProperty("org.quartz.scheduler.instanceName", "paused-job-" + UUID.randomUUID());
		properties.setProperty("org.quartz.threadPool.threadCount", "2");
		properties.setProperty("org.quartz.jobStore.class", "org.quartz.simpl.RAMJobStore");
		scheduler = new StdSchedulerFactory(properties).getScheduler();
		scheduler.start();
		spyScheduler = spy(scheduler);
	}

	@AfterEach
	void stopScheduler() throws Exception {
		if (scheduler != null) {
			scheduler.shutdown(true);
		}
	}

	@Test
	void pausingOneTenantJobLeavesAnotherTenantJobScheduled() throws Exception {
		SysJob mine = job("billing", 42L);
		SysJob other = job("billing", 84L);
		schedule(mine);
		schedule(other);

		new TaskUtil().pauseJobs(spyScheduler, List.of(mine));

		assertThat(scheduler.getTriggerState(TaskUtil.getTriggerKey(mine))).isEqualTo(Trigger.TriggerState.PAUSED);
		assertThat(scheduler.getTriggerState(TaskUtil.getTriggerKey(other))).isEqualTo(Trigger.TriggerState.NORMAL);
		verify(spyScheduler, never()).pauseAll();
	}

	@Test
	void runOnceOnAPausedJobFiresWithoutChangingThePausedTriggerOrJobStatus() throws Exception {
		SysJob paused = job("billing", 42L);
		paused.setStatus(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType());
		schedule(paused);
		new TaskUtil().pauseJobs(scheduler, List.of(paused));
		assertThat(scheduler.getTriggerState(TaskUtil.getTriggerKey(paused))).isEqualTo(Trigger.TriggerState.PAUSED);

		assertThat(TaskUtil.runOnce(scheduler, paused)).isTrue();

		assertThat(executed.await(5, TimeUnit.SECONDS)).as("run-job must execute the paused job").isTrue();
		assertThat(EXECUTIONS.get()).isEqualTo(1);
		assertThat(scheduler.getTriggerState(TaskUtil.getTriggerKey(paused))).isEqualTo(Trigger.TriggerState.PAUSED);
		assertThat(scheduler.checkExists(TaskUtil.getKey(paused))).isTrue();
		assertThat(paused.getStatus()).isEqualTo(BixiQuartzEnum.JOB_STATUS_NOT_RUNNING.getType());
	}

	@Test
	void resumeJobRestoresOnlyTheSelectedTenantJob() throws Exception {
		SysJob mine = job("billing", 42L);
		SysJob other = job("billing", 84L);
		schedule(mine);
		schedule(other);
		new TaskUtil().pauseJobs(scheduler, List.of(mine, other));

		new TaskUtil().startJobs(spyScheduler, List.of(mine));

		assertThat(scheduler.getTriggerState(TaskUtil.getTriggerKey(mine))).isEqualTo(Trigger.TriggerState.NORMAL);
		assertThat(scheduler.getTriggerState(TaskUtil.getTriggerKey(other))).isEqualTo(Trigger.TriggerState.PAUSED);
		verify(spyScheduler, never()).resumeAll();
	}

	private void schedule(SysJob job) throws Exception {
		scheduler.scheduleJob(
			JobBuilder.newJob(CountingJob.class).withIdentity(TaskUtil.getKey(job)).build(),
			TriggerBuilder.newTrigger()
				.withIdentity(TaskUtil.getTriggerKey(job))
				.withSchedule(CronScheduleBuilder.cronSchedule("0 0 0 1 1 ? 2099"))
				.build());
	}

	private static SysJob job(String name, long tenantId) {
		SysJob job = SysJob.builder()
			.name(name)
			.group("finance")
			.cronExpression("0 0 0 1 1 ? 2099")
			.misfirePolicy(BixiQuartzEnum.MISFIRE_DO_NOTHING.getType())
			.status(BixiQuartzEnum.JOB_STATUS_RUNNING.getType())
			.build();
		job.setTenantId(tenantId);
		return job;
	}
}
