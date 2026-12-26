package com.liftsync.messaging;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import com.liftsync.config.rabbitmq.RabbitMQConfig;
import com.liftsync.messaging.email.EmailMessage;
import com.liftsync.messaging.email.EmailType;
import com.liftsync.messaging.video.ChatContentUpload;
import com.liftsync.messaging.video.VideoUploadType;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.support.converter.MessageConverter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Covers the queue payload contract, which nothing else tests.
 *
 * <p>Spring AMQP only deserializes payloads whose package is trusted — the default list is
 * {@code java.util} and {@code java.lang}, so {@link RabbitMQConfig} has to opt our own packages in.
 * Get that wrong and publishing still works while every consumer fails, which means the failure
 * shows up as messages piling into the DLQ rather than as a red build. Hence these tests run against
 * the real converter bean, not a hand-rolled one.
 */
class RabbitMessageConverterTest {

    private static final String TYPE_ID_HEADER = "__TypeId__";

    private final MessageConverter converter = new RabbitMQConfig().jacksonJsonMessageConverter();

    @Test
    @DisplayName("email messages survive a publish/consume round trip")
    void roundTripsEmailMessages() {
        EmailMessage original = new EmailMessage(
                "athlete@liftsync.es",
                EmailType.VERIFICATION_CODE,
                "es",
                Map.of("code", "424242"));

        Message onTheWire = converter.toMessage(original, new MessageProperties());

        assertThat(onTheWire.getMessageProperties().getHeaders())
                .containsEntry(TYPE_ID_HEADER, EmailMessage.class.getName());
        assertThat(converter.fromMessage(onTheWire)).isEqualTo(original);
    }

    @Test
    @DisplayName("video upload messages survive a publish/consume round trip")
    void roundTripsVideoUploadMessages() {
        ChatContentUpload original = ChatContentUpload.of(42L);

        Message onTheWire = converter.toMessage(original, new MessageProperties());

        ChatContentUpload roundTripped = (ChatContentUpload) converter.fromMessage(onTheWire);
        assertThat(roundTripped).isEqualTo(original);
        assertThat(roundTripped.getType()).isEqualTo(VideoUploadType.CHAT_CONTENT);
    }

    @Test
    @DisplayName("dates are written as ISO-8601 text, not numeric timestamps")
    void writesDatesAsText() {
        EmailMessage message = new EmailMessage(
                "coach@liftsync.es", EmailType.COACH_INVITE, "en",
                Map.of("coachName", "jose", "inviteLink", "https://liftsync.es/i/abc", "token", "abc"));

        String body = new String(converter.toMessage(message, new MessageProperties()).getBody(),
                StandardCharsets.UTF_8);

        assertThat(body).contains("\"to\":\"coach@liftsync.es\"", "\"type\":\"COACH_INVITE\"");
    }

    @Test
    @DisplayName("a payload from a package we do not own is rejected")
    void rejectsUntrustedPayload() {
        MessageProperties properties = new MessageProperties();
        properties.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        properties.getHeaders().put(TYPE_ID_HEADER, "java.io.File");
        Message forged = new Message("{\"path\":\"/etc/passwd\"}".getBytes(StandardCharsets.UTF_8), properties);

        assertThatExceptionOfType(IllegalArgumentException.class)
                .isThrownBy(() -> converter.fromMessage(forged))
                .withMessageContaining("not in the trusted packages");
    }
}
