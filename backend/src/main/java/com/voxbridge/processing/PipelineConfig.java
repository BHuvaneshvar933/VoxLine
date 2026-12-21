package com.voxbridge.processing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
@EnableScheduling
public class PipelineConfig {

    @Bean(name = "pipelineExecutor")
    public Executor pipelineExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(25);
        executor.setThreadNamePrefix("voxbridge-pipeline-");
        executor.initialize();
        return executor;
    }

    @ConfigurationProperties(prefix = "voxbridge.pipeline")
    public record PipelineProperties(
            boolean autoStartOnJobCreate,
            String mode,
            boolean recoverOnStartup
    ) {
        public boolean isKafkaMode() {
            return "kafka".equalsIgnoreCase(mode);
        }
    }
}
