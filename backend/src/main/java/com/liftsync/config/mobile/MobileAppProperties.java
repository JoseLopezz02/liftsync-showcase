package com.liftsync.config.mobile;


import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.mobile")
public record MobileAppProperties(
        String minSupportedVersion,
        String latestVersion,
        boolean forceUpdate) {
}
