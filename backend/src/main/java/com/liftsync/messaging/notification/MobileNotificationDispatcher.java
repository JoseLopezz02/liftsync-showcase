package com.liftsync.messaging.notification;

import com.liftsync.config.amazon.S3SignedUrlProperties;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.dto.request.chat.RenderPushRequest;
import com.liftsync.exception.MobileNotificationValidationException;
import com.liftsync.exception.ServiceUnavailableException;
import com.liftsync.model.mobile.DevicePushNotification;
import com.liftsync.model.mobile.NotificationTypePreference;
import com.liftsync.repository.mobile.DevicePushNotificationRepository;
import com.liftsync.repository.mobile.NotificationTypePreferenceRepository;
import com.liftsync.service.locale.LocaleService;
import com.liftsync.service.storage.S3Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class MobileNotificationDispatcher {

    private static final Logger logger = LoggerFactory.getLogger(MobileNotificationDispatcher.class);

    private final MessageResolver messageResolver;
    private final LocaleService localeService;
    private final NotificationTypePreferenceRepository notificationTypePreferenceRepository;
    private final DevicePushNotificationRepository devicePushNotificationRepository;
    private final MobileNotificationSender mobileNotificationSender;
    private final S3Service s3Service;
    private final S3SignedUrlProperties s3SignedUrlProperties;

    public MobileNotificationDispatcher(MessageResolver messageResolver,
                                        LocaleService localeService,
                                        NotificationTypePreferenceRepository notificationTypePreferenceRepository,
                                        DevicePushNotificationRepository devicePushNotificationRepository,
                                        MobileNotificationSender mobileNotificationSender,
                                        S3Service s3Service,
                                        S3SignedUrlProperties s3SignedUrlProperties) {
        this.messageResolver = messageResolver;
        this.localeService = localeService;
        this.notificationTypePreferenceRepository = notificationTypePreferenceRepository;
        this.devicePushNotificationRepository = devicePushNotificationRepository;
        this.mobileNotificationSender = mobileNotificationSender;
        this.s3Service = s3Service;
        this.s3SignedUrlProperties = s3SignedUrlProperties;
    }

    public void dispatch(MobileNotification notification) {
        MobileNotificationType type = notification.type();

        NotificationTypePreference preference = notificationTypePreferenceRepository.
                findByUserIdAndNotificationType(notification.userId(), type.getPreferenceType());

        // Rows store opt-outs only: no row means enabled, so a new type reaches existing users.
        if(preference != null && !preference.isEnabled())return;

        List<DevicePushNotification> devicePushNotifications =
                devicePushNotificationRepository.findByUserId(notification.userId());

        if(devicePushNotifications.isEmpty()) return;

        // Everything renders before the first sending, so an invalid template sends nothing.
        Map<String, RenderPushRequest> pushByLocale = new HashMap<>();
        for(DevicePushNotification device : devicePushNotifications) {
            pushByLocale.computeIfAbsent(localeOf(device),
                    locale -> render(type, notification.variables(), locale));
        }

        sendNotifications(devicePushNotifications, pushByLocale, signImage(notification.data()), deviceData(notification));
    }

    private static Map<String, String> deviceData(MobileNotification notification) {
        Map<String, String> data = new HashMap<>(notification.data());
        data.remove(MobileNotification.IMAGE_KEY);
        data.put(MobileNotification.TYPE, notification.type().name());
        return data;
    }

    private String signImage(Map<String, String> data) {
        String key = data.get(MobileNotification.IMAGE_KEY);
        return key == null ? null : s3Service.generateSignedUrl(key, s3SignedUrlProperties.chatMediaDuration());
    }

    private String localeOf(DevicePushNotification device) {
        return localeService.revolveLocale(device.getLocale());
    }

    private RenderPushRequest render(MobileNotificationType type, Map<String, String> variables, String locale) {
        Locale previousLocale = localeService.getCurrentLocale();
        localeService.setLocale(locale);

        try{
            return new RenderPushRequest(render(type.getTitleKey(), variables), render(type.getBodyKey(), variables));
        }finally{
            localeService.setLocale(previousLocale);
        }
    }

    // One device failing must not cost the others their push. A retry resends to every device,
    // so only retry when none of them received it; otherwise it would duplicate.
    private void sendNotifications(List<DevicePushNotification> devicePushNotifications,
                                   Map<String, RenderPushRequest> pushByLocale,
                                   String imageUrl,
                                   Map<String, String> data) {
        boolean delivered = false;
        ServiceUnavailableException failure = null;

        for(DevicePushNotification devicePushNotification : devicePushNotifications) {
            RenderPushRequest push = pushByLocale.get(localeOf(devicePushNotification));
            try {
                delivered |= mobileNotificationSender.send(devicePushNotification, push.title(), push.body(), imageUrl, data);
            } catch (ServiceUnavailableException ex) {
                failure = ex;
                logger.warn("Push failed deviceId={} platform={} reason={}",
                        devicePushNotification.getDeviceId(),
                        devicePushNotification.getPlatform(),
                        ex.getMessage());
            }
        }

        if(failure != null && !delivered) throw failure;
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    private String render(String key, Map<String, String> variables) {
        String template = messageResolver.getMessage(key);
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder stringBuilder = new StringBuilder();

        while (matcher.find()) {
            String name = matcher.group(1);
            String value = variables.get(name);
            if (value == null) {
                throw new MobileNotificationValidationException(
                        messageResolver.getMessage("error.notification.variable.null", name));
            }
            matcher.appendReplacement(stringBuilder, Matcher.quoteReplacement(value));
        }

        matcher.appendTail(stringBuilder);
        return stringBuilder.toString();
    }
}
