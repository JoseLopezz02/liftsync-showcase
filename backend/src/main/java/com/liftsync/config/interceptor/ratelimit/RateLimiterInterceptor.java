package com.liftsync.config.interceptor.ratelimit;

import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.TooManyRequestsException;
import com.liftsync.util.IpAddressUtil;
import com.liftsync.validation.annotation.RateLimit;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;


import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimiterInterceptor implements HandlerInterceptor {

    private final ConcurrentHashMap<String, PerKeyRateLimiter> endPointLimiters = new ConcurrentHashMap<>();
    private final MessageResolver messageResolver;

    private static final String RETRY_AFTER_HEADER = "Retry-After";

    public RateLimiterInterceptor(MessageResolver messageResolver){
        this.messageResolver = messageResolver;
    }

    @Override
    public boolean preHandle(@NonNull HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) throws Exception {

        if(!(handler instanceof HandlerMethod handlerMethod)) return true;

        RateLimit rateLimit = handlerMethod.getMethodAnnotation(RateLimit.class);
        if(rateLimit == null){
            rateLimit = handlerMethod.getBeanType().getAnnotation(RateLimit.class);
        }

        if (rateLimit == null) return true;

        String endPointKey = handlerMethod.getMethod().toString();
        RateLimit finalRateLimit = rateLimit;
        PerKeyRateLimiter limit = endPointLimiters.computeIfAbsent(endPointKey,
                k ->
                new PerKeyRateLimiter(finalRateLimit.limit(), Duration.ofSeconds(finalRateLimit.windowSeconds()))
        );

        String clientKey = resolveClientKey(request, rateLimit.strategy());

        if(!limit.tryAcquire(clientKey)){
            response.setHeader(RETRY_AFTER_HEADER, String.valueOf(rateLimit.windowSeconds()));
            throw new TooManyRequestsException(messageResolver.getMessage("max.request.reached"));
        }

        return true;
    }

    private String resolveClientKey(HttpServletRequest request, RateLimiterStrategy strategy) {

        Long userId = (Long) request.getAttribute("userId");
        if(userId != null  && strategy != RateLimiterStrategy.IP_ONLY){
            return "userId:" + userId;
        }

        return "ip:" + IpAddressUtil.getClientIpAddress(request);
    }


    public void evictIdleLimiters() {
        for(PerKeyRateLimiter limiter : endPointLimiters.values()){
            limiter.evictIdle();
        }

    }
}
