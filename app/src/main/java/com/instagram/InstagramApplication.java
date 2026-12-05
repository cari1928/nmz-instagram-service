package com.instagram;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication(scanBasePackages = "com.instagram")
public class InstagramApplication {

    /**
     * Starts the application; component scanning covers every {@code com.instagram} module.
     *
     * @param args command line arguments passed to Spring
     */
    public static void main(String[] args) {
        SpringApplication.run(InstagramApplication.class, args);
    }
}
