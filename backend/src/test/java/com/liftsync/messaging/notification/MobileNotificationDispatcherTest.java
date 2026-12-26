package com.liftsync.messaging.notification;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.i18n.LocaleContextHolder;

import com.liftsync.config.amazon.S3SignedUrlProperties;
import com.liftsync.config.i18n.MessageResolver;
import com.liftsync.exception.ServiceUnavailableException;
import com.liftsync.model.mobile.DevicePushNotification;
import com.liftsync.repository.mobile.DevicePushNotificationRepository;
import com.liftsync.repository.mobile.NotificationTypePreferenceRepository;
import com.liftsync.service.locale.LocaleService;
import com.liftsync.service.storage.S3Service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MobileNotificationDispatcherTest {

    private static final Long USER_ID = 7L;

    private final MessageResolver messageResolver = mock(MessageResolver.class);
    private final DevicePushNotificationRepository deviceRepository = mock(DevicePushNotificationRepository.class);
    private final MobileNotificationSender sender = mock(MobileNotificationSender.class);

    private final DevicePushNotification first = device("install-1");
    private final DevicePushNotification second = device("install-2");

    private MobileNotificationDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new MobileNotificationDispatcher(
                messageResolver,
                new LocaleService(),
                mock(NotificationTypePreferenceRepository.class),
                deviceRepository,
                sender,
                mock(S3Service.class),
                mock(S3SignedUrlProperties.class));

        when(messageResolver.getMessage(anyString())).thenReturn("text");
        when(deviceRepository.findByUserId(USER_ID)).thenReturn(List.of(first, second));
    }

    private static DevicePushNotification device(String deviceId) {
        DevicePushNotification device = new DevicePushNotification();
        device.setDeviceId(deviceId);
        device.setToken("token-" + deviceId);
        return device;
    }

    private static MobileNotification notification() {
        return new MobileNotification(MobileNotificationType.NEW_BLOCK_ADDED, USER_ID, Map.of(), Map.of());
    }

    @Test
    @DisplayName("Each device gets the push in the locale it registered with, not the sender's")
    void dispatch_rendersInEachDeviceLocale() {
        first.setLocale("es");
        second.setLocale("en");
        when(messageResolver.getMessage(anyString()))
                .thenAnswer(invocation -> LocaleContextHolder.getLocale().getLanguage());
        when(sender.send(any(), anyString(), anyString(), any(), anyMap())).thenReturn(true);

        LocaleContextHolder.setLocale(Locale.ENGLISH);
        try {
            dispatcher.dispatch(notification());
        } finally {
            LocaleContextHolder.resetLocaleContext();
        }

        verify(sender).send(eq(first), eq("es"), eq("es"), eq(null), anyMap());
        verify(sender).send(eq(second), eq("en"), eq("en"), eq(null), anyMap());
    }

    @Test
    @DisplayName("A failing device doesn't stop the rest, and a partial delivery isn't retried")
    void dispatch_whenOneDeviceFails_stillSendsToTheOthers() {
        when(sender.send(eq(first), eq("text"), eq("text"), eq(null), anyMap())).thenThrow(new ServiceUnavailableException("down"));
        when(sender.send(eq(second), eq("text"), eq("text"), eq(null), anyMap())).thenReturn(true);

        assertThatCode(() -> dispatcher.dispatch(notification())).doesNotThrowAnyException();

        verify(sender).send(eq(second), eq("text"), eq("text"), eq(null), anyMap());
    }

    @Test
    @DisplayName("When no device received the push, the failure surfaces so the listener retries")
    void dispatch_whenNothingDelivered_throwsForRetry() {
        when(sender.send(eq(first), eq("text"), eq("text"), eq(null), anyMap())).thenReturn(false);
        when(sender.send(eq(second), eq("text"), eq("text"), eq(null), anyMap())).thenThrow(new ServiceUnavailableException("down"));

        assertThatThrownBy(() -> dispatcher.dispatch(notification()))
                .isInstanceOf(ServiceUnavailableException.class);
    }

    @Test
    @DisplayName("The device gets the type and the room to open on a tap, never the S3 key")
    @SuppressWarnings("unchecked")
    void dispatch_sendsTapDataWithoutTheImageKey() {
        MobileNotification photo = new MobileNotification(MobileNotificationType.CHAT_PHOTO, USER_ID,
                Map.of(MobileNotification.ROOM_ID, "room-public-id", MobileNotification.IMAGE_KEY, "chat/1.jpg"),
                Map.of("senderName", "Ana"));
        ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
        when(sender.send(any(), anyString(), anyString(), any(), anyMap())).thenReturn(true);

        dispatcher.dispatch(photo);

        verify(sender, times(2)).send(any(), anyString(), anyString(), any(), data.capture());
        assertThat(data.getValue()).containsExactlyInAnyOrderEntriesOf(Map.of(
                MobileNotification.TYPE, "CHAT_PHOTO",
                MobileNotification.ROOM_ID, "room-public-id"));
    }
}
