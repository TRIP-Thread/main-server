package com.tripthread.domain.bootstrap.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Profile;

@Profile("bootstrap")
@ConfigurationProperties("app.tour-api")
public record TourApiProperties(String baseUrl, String serviceKey) {

    @Override
    public String toString() {
        return "TourApiProperties[redacted]";
    }
}
