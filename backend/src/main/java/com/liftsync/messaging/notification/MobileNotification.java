package com.liftsync.messaging.notification;

import java.util.Map;

public record MobileNotification(MobileNotificationType type,
                                 Long userId,
                                 Map<String, String> data,
                                 Map<String, String> variables) {

    // An S3 key, signed at dispatch so a retried push doesn't carry an expired URL. Never sent to the device.
    public static final String IMAGE_KEY = "imageKey";

    // Push data the app routes a tap with (Liftsync-mobile/src/hooks/useNotificationTaps.ts).
    public static final String TYPE = "type";
    public static final String ROOM_ID = "roomId";
}
