package com.example.BE;

import com.example.BE.security.util.CorsProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;

@EnableCaching
@SpringBootApplication
@EnableConfigurationProperties(value = {CorsProperties.class})
public class BeApplication {

    protected BeApplication() {
    }

    public static void main(String[] args) {
        SpringApplication.run(BeApplication.class, args);
    }

}
