package com.opengym;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class OpenGymApplication {

    public static void main(String[] args) {
        SpringApplication.run(OpenGymApplication.class, args);
    }
}
