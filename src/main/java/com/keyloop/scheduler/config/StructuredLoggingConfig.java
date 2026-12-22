package com.keyloop.scheduler.config;

import ch.qos.logback.classic.spi.ILoggingEvent;
import com.keyloop.scheduler.web.filter.CorrelationIdFilter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class StructuredLoggingConfig {

    @Bean
    public StructuredLoggingJsonMembersCustomizer<ILoggingEvent> correlationIdCustomizer() {
        return members -> members.add(
                "correlationId",
                event -> event.getMDCPropertyMap().get(CorrelationIdFilter.MDC_KEY));
    }
}
