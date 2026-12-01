package am.mghon._43.inquiry;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
class InquiryConfiguration {
    @Bean
    Clock inquiryClock() {
        return Clock.systemUTC();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnWebApplication
    @ConditionalOnProperty(name = "inquiry.notifications.scheduled", havingValue = "true", matchIfMissing = true)
    @EnableScheduling
    static class LeadNotificationScheduling {
    }
}
