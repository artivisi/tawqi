package id.artivisi.tawqi.config;

import id.artivisi.tawqi.service.PositionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.support.CronTrigger;

/**
 * Daily at 00:05 in the institution's time zone: documents still waiting for a holder whose
 * term is over are rejected, so applications resubmit to the next holder. Only in the
 * running service.
 */
@Configuration
@EnableScheduling
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class TermScheduling {

    private static final Logger log = LoggerFactory.getLogger(TermScheduling.class);

    @Bean
    public SchedulingConfigurer termEndRejection(PositionService positionService, TawqiProperties properties) {
        CronTrigger daily = new CronTrigger("0 5 0 * * *", properties.institution().timeZone());
        return registrar -> registrar.addTriggerTask(() -> {
            int rejected = positionService.rejectWaitingForTermsOver();
            if (rejected > 0) {
                log.info("Rejected {} document(s) waiting for holders whose term is over", rejected);
            }
        }, daily);
    }
}
