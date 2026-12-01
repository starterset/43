package am.mghon._43.inquiry;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
class InquiryConfiguration {
    @Bean
    Clock inquiryClock() {
        return Clock.systemUTC();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication
    @EnableScheduling
    static class WebScheduling {
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication
    @ConditionalOnProperty(name = "inquiry.notifications.scheduled", havingValue = "true", matchIfMissing = true)
    static class LeadNotificationScheduling {
        private final LeadNotificationWorker worker;

        LeadNotificationScheduling(LeadNotificationWorker worker) {
            this.worker = worker;
        }

        @Scheduled(fixedDelayString = "${inquiry.notifications.poll-delay:5s}")
        void poll() {
            worker.deliver();
        }
    }
}
