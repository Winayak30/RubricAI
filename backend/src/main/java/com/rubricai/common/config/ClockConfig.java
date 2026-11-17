package com.rubricai.common.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** One injectable clock so time-dependent code (error timestamps, backoff) can be tested. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
