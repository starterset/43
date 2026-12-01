package am.mghon._43.inquiry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.List;
import java.util.Locale;

@Component
class LeadNotificationWorker {
    private static final Logger log = LoggerFactory.getLogger(LeadNotificationWorker.class);

    private final LeadNotificationService notifications;
    private final ObjectProvider<JavaMailSender> mail;
    private final MessageSource messages;
    private final Clock clock;
    private final String from;
    private final String inbox;
    private final String baseUrl;

    LeadNotificationWorker(LeadNotificationService notifications, ObjectProvider<JavaMailSender> mail,
                           MessageSource messages, Clock clock,
                           @Value("${inquiry.notifications.from}") String from,
                           @Value("${inquiry.notifications.inbox}") String inbox,
                           @Value("${inquiry.notifications.base-url}") String baseUrl) {
        this.notifications = notifications;
        this.mail = mail;
        this.messages = messages;
        this.clock = clock;
        this.from = from;
        this.inbox = inbox;
        this.baseUrl = baseUrl.replaceFirst("/+$", "");
    }

    @Scheduled(fixedDelayString = "${inquiry.notifications.poll-delay:5s}")
    void deliver() {
        alert(notifications.recoverExpired(clock.instant()));
        notifications.lease(clock.instant()).ifPresent(this::deliver);
    }

    private void deliver(LeadNotificationService.Lease lease) {
        try {
            send(lease.inquiryId());
        } catch (MailException failure) {
            alert(notifications.recordFailure(lease, clock.instant()));
            return;
        }
        notifications.markSent(lease, clock.instant());
    }

    private void send(long id) {
        JavaMailSender sender = mail.getIfAvailable();
        if (sender == null || from.isBlank() || inbox.isBlank() || baseUrl.isBlank()) {
            throw new MailSendException("Lead Notification SMTP settings are incomplete");
        }
        String link = baseUrl + InquiryAgentController.DETAIL_PATH + id;
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(inbox);
        message.setSubject(messages.getMessage("inquiry.notification.subject", null, Locale.ENGLISH));
        message.setText(messages.getMessage("inquiry.notification.body", new Object[]{link}, Locale.ENGLISH));
        sender.send(message);
    }

    private void alert(List<Long> terminalInquiryIds) {
        terminalInquiryIds.forEach(id -> log.error("Lead Notification delivery exhausted all attempts for inquiry {}", id));
    }
}
