package com.liftsync.config.interceptor.ratelimit;


import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

public class PerKeyRateLimiter {

    private final ConcurrentHashMap<String, SlidingWindowRateLimiter> limiters = new ConcurrentHashMap<>();
    private final int maxEvents;
    private final Duration windowNanos;

    /*System clock*/
    private final LongSupplier nanoClock;

    public PerKeyRateLimiter(int maxEvents, Duration duration){
        this(maxEvents, duration, System::nanoTime);
    }

    public PerKeyRateLimiter(int maxEvents, Duration window, LongSupplier nanoClock){
        this.maxEvents = maxEvents;
        this.windowNanos = window;
        this.nanoClock = nanoClock;
    }


    public boolean tryAcquire(String clientKey) {
        boolean[] accepted = new boolean[1];

        limiters.compute(clientKey, (k, val) -> {

            if(val == null) val = new SlidingWindowRateLimiter(maxEvents, windowNanos);


            accepted[0] = val.tryAcquire(nanoClock.getAsLong());
            return val;
        });

        return accepted[0];
    }

    public void evictIdle(){
        long now = nanoClock.getAsLong();
        for(String key : limiters.keySet()){
            limiters.computeIfPresent(key, (k, val) -> val.isIdle(now) ? null : val);
        }
    }


}
