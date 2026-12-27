package com.liftsync.config.interceptor;


import com.liftsync.config.mobile.MobileAppProperties;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.UpgradeRequiredException;
import com.liftsync.model.mobile.MobileOS;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;



@Component
public class MobileVersionInterceptor implements HandlerInterceptor {

    private final MobileAppProperties mobileAppProperties;
    private final MessageResolver messageResolver;

    public MobileVersionInterceptor(MobileAppProperties mobileAppProperties, MessageResolver messageResolver) {
        this.mobileAppProperties = mobileAppProperties;
        this.messageResolver = messageResolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request,
                             @NonNull HttpServletResponse response,
                             @NonNull Object handler) {

        if (!MobileOS.isNativeClient(request.getHeader("X-Client-Platform"))) {
            return true;
        }

        String clientVersion = request.getHeader("X-Client-Version");
        if(clientVersion == null || clientVersion.isEmpty()) {
            return true;
        }

        if(mobileAppProperties.forceUpdate() ||
                compareVersions(clientVersion, mobileAppProperties.minSupportedVersion()) < 0) {

            throw new UpgradeRequiredException(messageResolver.getMessage("upgrade.required"));
        }


        return true;
    }

    private static int compareVersions(String clientVersion, String minVersion){
        String[] clientParts = clientVersion.split("\\.");
        String[] minParts = minVersion.split("\\.");
        int length = Math.max(clientParts.length, minParts.length);

        for(int i = 0; i < length ; i++) {

            int clientPart = i < clientParts.length ? numberOrZero(clientParts[i]) : 0;
            int minPart = i < minParts.length ? Integer.parseInt(minParts[i]) : 0;

            if(clientPart < minPart) {
                return -1;
            } else if(clientPart > minPart) {
                return 1;
            }
        }

        return 0;
    }

    // Any caller can write this header, so a part that isn't a number counts as 0 instead of failing the request.
    private static int numberOrZero(String part) {
        try {
            return Integer.parseInt(part);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

}
