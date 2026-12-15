package com.voxbridge;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class VoxBridgeApplication {

    public static void main(String[] args) {
        SpringApplication.run(VoxBridgeApplication.class, args);
    }
}
