package am.mghon._43.inquiry;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.scheduling.config.CronTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.support.SimpleTriggerContext;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class InquiryRetentionSchedulingTests {
    private final InquiryRetentionService retention = mock(InquiryRetentionService.class);
    private final WebApplicationContextRunner webContext = new WebApplicationContextRunner()
            .withUserConfiguration(InquiryConfiguration.class, InquiryRetentionWorker.class)
            .withBean(InquiryRetentionService.class, () -> retention)
            .withPropertyValues("inquiry.notifications.scheduled=false");

    @Test
    void shouldRegisterDailyRetentionAtMidnightUtcWithNotificationPollingDisabled() {
        assertScheduledCleanup(webContext, "0 0 0 * * *", "2026-07-02T00:00:00Z");
    }

    @Test
    void shouldApplyConfiguredRetentionCronAndTimeZone() {
        String cron = "0 30 8 * * *";
        assertScheduledCleanup(webContext.withPropertyValues(
                        "inquiry.retention.cron=" + cron, "inquiry.retention.zone=Europe/Berlin"),
                cron, "2026-07-01T06:30:00Z");
    }

    private void assertScheduledCleanup(WebApplicationContextRunner runner, String cron, String nextExecution) {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ScheduledTaskHolder.class);
            assertThat(context.getBean(ScheduledTaskHolder.class).getScheduledTasks())
                    .extracting(ScheduledTask::getTask)
                    .singleElement()
                    .isInstanceOfSatisfying(CronTask.class, task -> {
                        assertThat(task.getExpression()).isEqualTo(cron);
                        Clock clock = Clock.fixed(Instant.parse("2026-07-01T04:00:00Z"), ZoneId.of("America/New_York"));
                        assertThat(task.getTrigger().nextExecution(new SimpleTriggerContext(clock)))
                                .isEqualTo(Instant.parse(nextExecution));
                        task.getRunnable().run();
                    });
            verify(retention).deleteExpired();
        });
    }
}
