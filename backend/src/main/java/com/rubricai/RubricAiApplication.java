package com.rubricai;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class RubricAiApplication {

    public static void main(String[] args) {
        SpringApplication.run(RubricAiApplication.class, args);
    }
}
