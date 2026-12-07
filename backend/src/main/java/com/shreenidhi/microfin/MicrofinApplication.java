package com.shreenidhi.microfin;

import com.shreenidhi.microfin.common.time.AppTime;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class MicrofinApplication {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone(AppTime.IST));
        SpringApplication.run(MicrofinApplication.class, args);
    }
}
