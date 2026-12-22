package com.letterworld;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class LetterWorldApplication {

    public static void main(String[] args) {
        SpringApplication.run(LetterWorldApplication.class, args);
    }
}
