package com.letterworld.game;

import java.util.concurrent.ThreadLocalRandom;

import org.springframework.stereotype.Component;

/** Identifies this game-server replica (pod name plus a random suffix). */
@Component
public class InstanceInfo {

    private final String id;

    public InstanceInfo() {
        String host = System.getenv().getOrDefault("HOSTNAME", "local");
        String suffix = Integer.toHexString(ThreadLocalRandom.current().nextInt(0x1000, 0x10000));
        this.id = host + "-" + suffix;
    }

    public String id() {
        return id;
    }
}
