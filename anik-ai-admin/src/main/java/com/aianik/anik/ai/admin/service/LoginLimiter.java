package com.aianik.anik.ai.admin.service;

import com.aianik.anik.ai.common.execption.AnikAiCommonException;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Stops guessing passwords: a few wrong tries per account and address, more per address.
 */
@Component
public class LoginLimiter {

    private static final int PER_ACCOUNT = 8;
    private static final int PER_ADDRESS = 40;

    private final Cache<String, AtomicInteger> failures = CacheBuilder.newBuilder()
            .maximumSize(50_000)
            .expireAfterWrite(15, TimeUnit.MINUTES)
            .build();

    public void check(String username, String address) {
        if (count(account(username, address)) >= PER_ACCOUNT || count(address) >= PER_ADDRESS) {
            throw new AnikAiCommonException("Too many wrong tries. Please wait 15 minutes.");
        }
    }

    public void failed(String username, String address) {
        failures.asMap().computeIfAbsent(account(username, address), k -> new AtomicInteger()).incrementAndGet();
        failures.asMap().computeIfAbsent(String.valueOf(address), k -> new AtomicInteger()).incrementAndGet();
    }

    public void succeeded(String username, String address) {
        failures.invalidate(account(username, address));
    }

    private int count(String key) {
        AtomicInteger n = failures.getIfPresent(String.valueOf(key));
        return n == null ? 0 : n.get();
    }

    private static String account(String username, String address) {
        return address + "|" + String.valueOf(username).toLowerCase();
    }
}
