package com.proofr.founderreach;

import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class FounderReachApplication {
    public static void main(String[] args) {
        SpringApplication.run(FounderReachApplication.class, args);
    }

    @Bean
    ApplicationRunner initializeResumeStorage(@Value("${app.resume-storage-dir:}") String storageDirectory) {
        return args -> {
            if (!storageDirectory.isBlank()) {
                Files.createDirectories(Path.of(storageDirectory));
            }
        };
    }
}
