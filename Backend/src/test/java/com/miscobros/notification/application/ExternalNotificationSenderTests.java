package com.miscobros.notification.application;

import static com.miscobros.notification.application.NotificationSendException.Outcome.PERMANENT_REJECTION;
import static com.miscobros.notification.application.NotificationSendException.Outcome.RETRYABLE_REJECTION;
import static com.miscobros.notification.application.NotificationSendException.Outcome.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.miscobros.notification.config.NotificationDeliveryProperties;
import com.sun.net.httpserver.HttpServer;
import com.twilio.exception.ApiException;
import com.twilio.http.HttpMethod;
import com.twilio.http.Request;
import com.twilio.http.TwilioRestClient;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.rest.api.v2010.account.MessageCreator;
import com.twilio.type.PhoneNumber;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse;
import software.amazon.awssdk.services.sesv2.model.SesV2Exception;

class ExternalNotificationSenderTests {
    private final SesV2Client ses = mock(SesV2Client.class);
    private final NotificationDeliveryProperties properties = configuredProperties();
    private final ExternalNotificationSender sender = new ExternalNotificationSender(ses, properties);

    @Test
    void missingSenderIsRejectedBeforeCallingTheProvider() {
        properties.aws().ses().setFromEmail("");

        assertOutcome(() -> sender.send(message(NotificationChannel.EMAIL)), PERMANENT_REJECTION);
        verifyNoInteractions(ses);
    }

    @Test
    void invalidTwilioConfigurationIsRejectedBeforeCallingTheProvider() {
        properties.twilio().setAccountSid("MG-invalid-account-sid");

        assertOutcome(() -> sender.send(message(NotificationChannel.SMS)), PERMANENT_REJECTION);
        verifyNoInteractions(ses);
    }

    @Test
    void emailIsAcceptedOnlyWithAProviderIdentifier() {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenReturn(SendEmailResponse.builder().messageId("synthetic-ses-id").build());

        assertThat(sender.send(message(NotificationChannel.EMAIL)))
                .isEqualTo(new NotificationSendResult("AWS_SES", "synthetic-ses-id"));
    }

    @Test
    void emailContainsOnlyAnOpaqueReferenceRatherThanCaseDetails() {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenReturn(SendEmailResponse.builder().messageId("synthetic-ses-id").build());
        NotificationMessage notification = message(NotificationChannel.EMAIL);

        sender.send(notification);

        var request = ArgumentCaptor.forClass(SendEmailRequest.class);
        verify(ses).sendEmail(request.capture());
        var content = request.getValue().content().simple();
        assertThat(content.body().text().data()).contains(notification.scheduleId().toString())
                .doesNotContain(notification.caseNumber(), notification.subject(), notification.recipientEmail(),
                        notification.recipientPhone(), notification.senderEmail(), notification.senderPhone());
        assertThat(content.subject().data()).doesNotContain(notification.caseNumber(), notification.subject());
    }

    @Test
    void smsContainsOnlyAnOpaqueReferenceRatherThanCaseDetails() {
        NotificationMessage notification = message(NotificationChannel.SMS);
        Message response = mock(Message.class);
        when(response.getSid()).thenReturn("SM-synthetic-id");
        when(response.getStatus()).thenReturn(Message.Status.QUEUED);
        when(response.getErrorCode()).thenReturn(null);
        MessageCreator creator = mock(MessageCreator.class);
        when(creator.create(any(TwilioRestClient.class))).thenReturn(response);
        var body = new AtomicReference<String>();
        try (var factory = mockStatic(Message.class)) {
            factory.when(() -> Message.creator(any(PhoneNumber.class), eq("MG-synthetic-service"), anyString()))
                    .thenAnswer(invocation -> {
                        body.set(invocation.getArgument(2));
                        return creator;
                    });

            sender.send(notification);
        }

        assertThat(body.get()).contains(notification.scheduleId().toString())
                .doesNotContain(notification.caseNumber(), notification.subject(), notification.recipientEmail(),
                        notification.recipientPhone(), notification.senderEmail(), notification.senderPhone());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = "   ")
    void emailWithoutProviderIdentifierHasUnknownAcceptance(String messageId) {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenReturn(SendEmailResponse.builder().messageId(messageId).build());

        assertOutcome(() -> sender.send(message(NotificationChannel.EMAIL)), UNKNOWN);
    }

    @Test
    void explicitSesRateLimitCanBeRetried() {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenThrow(SesV2Exception.builder().statusCode(429).message("Synthetic rejection").build());

        assertOutcome(() -> sender.send(message(NotificationChannel.EMAIL)), RETRYABLE_REJECTION);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 422})
    void explicitSesClientRejectionIsPermanent(int statusCode) {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenThrow(SesV2Exception.builder().statusCode(statusCode).message("Synthetic rejection").build());

        assertOutcome(() -> sender.send(message(NotificationChannel.EMAIL)), PERMANENT_REJECTION);
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 500, 503})
    void timeoutOrServerErrorCannotProveThatTheProviderDidNotAccept(int statusCode) {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenThrow(SesV2Exception.builder().statusCode(statusCode).message("Synthetic ambiguous result").build());

        assertOutcome(() -> sender.send(message(NotificationChannel.EMAIL)), UNKNOWN);
    }

    @Test
    void transportTimeoutCannotBeRetriedBlindly() {
        when(ses.sendEmail(any(SendEmailRequest.class)))
                .thenThrow(new RuntimeException(new SocketTimeoutException("Synthetic timeout")));

        assertOutcome(() -> sender.send(message(NotificationChannel.EMAIL)), UNKNOWN);
    }

    @Test
    void twilioClassificationUsesTheHttpStatusBeforeTheJsonStatus() {
        ApiException failure = mock(ApiException.class);
        when(failure.getHttpStatusCode()).thenReturn(429);
        when(failure.getStatusCode()).thenReturn(500);

        assertThat(ExternalNotificationSender.classifyFailure("Synthetic failure", failure).outcome())
                .isEqualTo(RETRYABLE_REJECTION);
    }

    @Test
    void twilioClassificationFallsBackToTheJsonStatusWhenHttpStatusIsAbsent() {
        ApiException failure = mock(ApiException.class);
        when(failure.getHttpStatusCode()).thenReturn(null);
        when(failure.getStatusCode()).thenReturn(403);

        assertThat(ExternalNotificationSender.classifyFailure("Synthetic failure", failure).outcome())
                .isEqualTo(PERMANENT_REJECTION);
    }

    @Test
    void queuedSmsWithSidIsAcceptedWithoutClaimingDelivery() {
        Message response = mock(Message.class);
        when(response.getSid()).thenReturn("SM-synthetic-id");
        when(response.getStatus()).thenReturn(Message.Status.QUEUED);
        when(response.getErrorCode()).thenReturn(null);

        withTwilioResponse(response, () -> assertThat(sender.send(message(NotificationChannel.SMS)))
                .isEqualTo(new NotificationSendResult("TWILIO", "SM-synthetic-id")));
    }

    @ParameterizedTest
    @EnumSource(value = Message.Status.class, names = {"FAILED", "UNDELIVERED", "CANCELED"})
    void failedSmsResponsesAreNeverAutomaticallyResent(Message.Status status) {
        Message response = mock(Message.class);
        when(response.getSid()).thenReturn("SM-synthetic-id");
        when(response.getStatus()).thenReturn(status);

        withTwilioResponse(response, () -> assertOutcome(
                () -> sender.send(message(NotificationChannel.SMS)), PERMANENT_REJECTION));
    }

    @Test
    void smsWithoutSidHasUnknownAcceptance() {
        Message response = mock(Message.class);
        when(response.getStatus()).thenReturn(Message.Status.QUEUED);

        withTwilioResponse(response, () -> assertOutcome(
                () -> sender.send(message(NotificationChannel.SMS)), UNKNOWN));
    }

    @Test
    void smsResponseWithAnErrorCodeIsNotTreatedAsSuccessfulAcceptance() {
        Message response = mock(Message.class);
        when(response.getSid()).thenReturn("SM-synthetic-id");
        when(response.getStatus()).thenReturn(Message.Status.QUEUED);
        when(response.getErrorCode()).thenReturn(30003);

        withTwilioResponse(response, () -> assertOutcome(
                () -> sender.send(message(NotificationChannel.SMS)), PERMANENT_REJECTION));
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 503})
    void twilioRejectionCausesExactlyOneHttpPost(int httpStatus) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/messages", exchange -> {
            requests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.sendResponseHeaders(httpStatus, -1);
            exchange.close();
        });
        server.start();
        try (var client = new ExternalNotificationSender.SingleAttemptTwilioHttpClient()) {
            var request = new Request(HttpMethod.POST,
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/messages");

            assertThat(client.reliableRequest(request).getStatusCode()).isEqualTo(httpStatus);
            assertThat(requests).hasValue(1);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void legacyUnclassifiedExceptionsRemainUnknown() {
        assertThat(new NotificationSendException("Synthetic failure").outcome()).isEqualTo(UNKNOWN);
        assertThat(new NotificationSendException("Synthetic failure", new RuntimeException()).outcome()).isEqualTo(UNKNOWN);
    }

    private static void withTwilioResponse(Message response, Runnable assertion) {
        MessageCreator creator = mock(MessageCreator.class);
        when(creator.create(any(TwilioRestClient.class))).thenReturn(response);
        try (var factory = mockStatic(Message.class)) {
            factory.when(() -> Message.creator(any(PhoneNumber.class), eq("MG-synthetic-service"), anyString()))
                    .thenReturn(creator);
            assertion.run();
        }
    }

    private static void assertOutcome(Runnable action, NotificationSendException.Outcome expected) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(NotificationSendException.class,
                        exception -> assertThat(exception.outcome()).isEqualTo(expected));
    }

    private static NotificationDeliveryProperties configuredProperties() {
        var properties = new NotificationDeliveryProperties();
        properties.aws().ses().setFromEmail("sender@example.invalid");
        properties.twilio().setAccountSid("AC-synthetic-account");
        properties.twilio().setAuthToken("synthetic-token");
        properties.twilio().setMessagingServiceSid("MG-synthetic-service");
        return properties;
    }

    private static NotificationMessage message(NotificationChannel channel) {
        return new NotificationMessage(UUID.randomUUID(), UUID.randomUUID(), 1, LocalDate.of(2026, 12, 17),
                channel, "recipient@example.invalid", "+34000000000", "SMOKE-SYNTHETIC", "Synthetic subject",
                "sender@example.invalid", "+34000000000");
    }
}
