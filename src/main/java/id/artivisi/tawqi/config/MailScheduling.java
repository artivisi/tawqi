package id.artivisi.tawqi.config;

import id.artivisi.tawqi.service.MailService;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;

/**
 * Sends the mail outbox every {@code tawqi.mail.poll-seconds}. Only in the running service:
 * the provision run writes invitations to the outbox and exits; the service sends them.
 */
@Configuration
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class MailScheduling {

    @Bean
    public SchedulingConfigurer mailOutboxPoller(MailService mailService, TawqiProperties properties) {
        Duration every = Duration.ofSeconds(properties.mail().pollSeconds());
        return registrar -> registrar.addFixedDelayTask(mailService::sendDue, every);
    }
}
