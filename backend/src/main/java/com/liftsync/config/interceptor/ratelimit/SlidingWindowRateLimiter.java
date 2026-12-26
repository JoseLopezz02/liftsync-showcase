package com.liftsync.config.interceptor.ratelimit;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;

public class SlidingWindowRateLimiter {

    private final Deque<Long> queue = new ArrayDeque<>();
    private final int maxEvents;
    private final long windowNanos;


    public SlidingWindowRateLimiter(int maxEvents, Duration window) {
        this.maxEvents = maxEvents;
        this.windowNanos = window.toNanos();
    }

    public boolean tryAcquire(long now){

        synchronized (queue){

            //evict
            while(!queue.isEmpty() &&  now - queue.peekFirst() >= windowNanos){
                queue.pollFirst();
            }

            //atomic insertion
            if(queue.size() < maxEvents){
                queue.add(now);
                return true;
            }

            return false;
        }
    }


    public boolean isIdle(long now){
        synchronized (queue){
            Long newest = queue.peekLast();
            return newest == null || now - newest >= windowNanos;
        }
    }
}
