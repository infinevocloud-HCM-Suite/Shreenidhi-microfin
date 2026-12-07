package com.shreenidhi.microfin.common.time;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Provides the injected IST clock bean for services, auditing, and tests. */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.system(AppTime.IST);
    }
}

