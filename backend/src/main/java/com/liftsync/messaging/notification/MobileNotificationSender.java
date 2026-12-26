package com.liftsync.messaging.notification;

import com.google.firebase.messaging.*;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.ServiceUnavailableException;
import com.liftsync.model.mobile.DevicePushNotification;
import com.liftsync.repository.mobile.DevicePushNotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Map;


@Component
public class MobileNotificationSender {

    private static final Logger logger = LoggerFactory.getLogger(MobileNotificationSender.class);

    // Must match ANDROID_CHANNEL_ID in Liftsync-mobile/src/utils/pushNotifications.ts.
    private static final String ANDROID_CHANNEL_ID = "default";

    private final FirebaseMessaging firebaseMessaging;
    private final DevicePushNotificationRepository devicePushNotificationRepository;
    private final MessageResolver messageResolver;

    public MobileNotificationSender(FirebaseMessaging firebaseMessaging,
                                    DevicePushNotificationRepository devicePushNotificationRepository,
                                    MessageResolver messageResolver) {
        this.firebaseMessaging = firebaseMessaging;
        this.devicePushNotificationRepository = devicePushNotificationRepository;
        this.messageResolver = messageResolver;
    }


    public boolean send(DevicePushNotification devicePushNotification, String title, String body, String imageUrl,
                        Map<String, String> data) {

        Message message = Message.builder()
                .setFid(devicePushNotification.getToken())
                .putAllData(data)
                .setNotification(
                        Notification.builder()
                                .setTitle(title)
                                .setBody(body)
                                .setImage(imageUrl)
                                .build()
                )
                .setAndroidConfig(
                        AndroidConfig.builder()
                                .setNotification(AndroidNotification.builder()
                                        .setChannelId(ANDROID_CHANNEL_ID)
                                        .build())
                                .build()
                )
                .setApnsConfig(
                        ApnsConfig.builder()
                                // iOS only draws the image through a Notification Service Extension
                                // and only runs one when mutable-content is set.
                                .setAps(Aps.builder()
                                        .setSound("default")
                                        .setMutableContent(imageUrl != null)
                                        .build())
                                .build()
                )
                .build();

        try{

            firebaseMessaging.send(message);
            return true;

        }catch (FirebaseMessagingException ex){
            if(ex.getMessagingErrorCode() == MessagingErrorCode.UNREGISTERED){

                logger.info("Removing unregistered device token deviceId={} platform={}",
                        devicePushNotification.getDeviceId(),
                        devicePushNotification.getPlatform());

                devicePushNotificationRepository.delete(devicePushNotification);
                return false;
            }

            // FCM also answers this for a bad payload (a long chat body passes its 4 KB limit), so it
            // doesn't prove the token is dead. Keep the device, and don't retry what fails the same way.
            if(ex.getMessagingErrorCode() == MessagingErrorCode.INVALID_ARGUMENT){

                logger.warn("FCM rejected the push deviceId={} platform={} reason={}",
                        devicePushNotification.getDeviceId(),
                        devicePushNotification.getPlatform(),
                        ex.getMessage());

                return false;
            }

            throw new ServiceUnavailableException(messageResolver.getMessage("error.notification.delivery"), ex);
        }

    }
}
