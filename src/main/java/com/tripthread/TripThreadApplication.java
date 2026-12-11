package com.tripthread;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class TripThreadApplication {

    public static void main(String[] args) {
        SpringApplication.run(TripThreadApplication.class, args);
    }
}
