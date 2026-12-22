package com.keyloop.scheduler.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI schedulerOpenAPI() {
        return new OpenAPI().info(new Info()
                .title("Unified Service Scheduler API")
                .description("Keyloop Scenario A — service availability and appointment booking")
                .version("v1"));
    }
}
