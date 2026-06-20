package com.traceiq;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@Slf4j
@EnableScheduling
@SpringBootApplication
public class TraceIqApplication implements CommandLineRunner {

    public static void main(String[] args) {
        SpringApplication.run(TraceIqApplication.class, args);
    }

    @Override
    public void run(String... args) {
        log.info("Ah shit, here we go again!");
        log.info("TraceIQ server started successfully.");
    }
}
