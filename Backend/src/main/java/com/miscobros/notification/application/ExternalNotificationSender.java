package com.miscobros.notification.application;

import com.miscobros.notification.config.NotificationDeliveryProperties;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import com.twilio.exception.ApiException;
import com.twilio.http.NetworkHttpClient;
import com.twilio.http.Request;
import com.twilio.http.Response;
import com.twilio.http.TwilioRestClient;
import com.twilio.type.PhoneNumber;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.core5.io.CloseMode;
import software.amazon.awssdk.core.exception.SdkServiceException;
import software.amazon.awssdk.services.sesv2.SesV2Client;
import software.amazon.awssdk.services.sesv2.model.Body;
import software.amazon.awssdk.services.sesv2.model.Content;
import software.amazon.awssdk.services.sesv2.model.Destination;
import software.amazon.awssdk.services.sesv2.model.EmailContent;
import software.amazon.awssdk.services.sesv2.model.Message;
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest;

@Component
@ConditionalOnProperty(name = "miscobros.notifications.delivery.provider", havingValue = "aws")
class ExternalNotificationSender implements NotificationSender {
    private static final String PROVIDER = "AWS";
    private static final String UTF_8 = "UTF-8";

    private final SesV2Client sesV2Client;
    private final NotificationDeliveryProperties properties;

    ExternalNotificationSender(
            SesV2Client sesV2Client,
            NotificationDeliveryProperties properties) {
        this.sesV2Client = sesV2Client;
        this.properties = properties;
    }

    @Override
    public NotificationSendResult send(NotificationMessage message) {
        return switch (message.channel()) {
            case EMAIL -> sendEmail(message);
            case SMS -> sendSms(message);
        };
    }

    private NotificationSendResult sendEmail(NotificationMessage message) {
        validateRequired(properties.aws().ses().fromEmail(), "AWS_SES_FROM_EMAIL");
        validateRequired(message.recipientEmail(), "recipientEmail");

        try {
            var response = sesV2Client.sendEmail(SendEmailRequest.builder()
                    .fromEmailAddress(fromAddress())
                    .destination(Destination.builder()
                            .toAddresses(message.recipientEmail())
                            .build())
                    .replyToAddresses(replyToAddresses())
                    .content(EmailContent.builder()
                            .simple(Message.builder()
                                    .subject(Content.builder()
                                            .charset(UTF_8)
                                            .data("Comunicacion administrativa pendiente - MC Fintech Notificaciones")
                                            .build())
                                    .body(Body.builder()
                                            .text(Content.builder()
                                                    .charset(UTF_8)
                                                    .data(emailBody(message))
                                                    .build())
                                            .build())
                                    .build())
                            .build())
                    .build());
            return accepted(PROVIDER + "_SES", response.messageId());
        } catch (RuntimeException exception) {
            throw classifyFailure("Could not send email notification with Amazon SES", exception);
        }
    }

    private NotificationSendResult sendSms(NotificationMessage message) {
        validateRequired(properties.twilio().accountSid(), "TWILIO_ACCOUNT_SID");
        validateRequired(properties.twilio().authToken(), "TWILIO_AUTH_TOKEN");
        validateTwilioSidPrefixes();
        validateRequired(message.recipientPhone(), "recipientPhone");

        // Build and validate the request before entering the ambiguous network phase.
        var creator = createTwilioMessage(message);
        try (var httpClient = new SingleAttemptTwilioHttpClient()) {
            var twilioClient = new TwilioRestClient.Builder(
                    properties.twilio().accountSid(), properties.twilio().authToken())
                    .httpClient(httpClient)
                    .build();
            var response = creator.create(twilioClient);
            var result = accepted("TWILIO", response.getSid());
            if (response.getErrorCode() != null || isTerminalTwilioFailure(response.getStatus())) {
                throw new NotificationSendException(
                        "Twilio returned a failed message " + response.getSid()
                                + " (error code " + response.getErrorCode() + "); automatic resending is disabled",
                        NotificationSendException.Outcome.PERMANENT_REJECTION);
            }
            return result;
        } catch (RuntimeException exception) {
            throw classifyFailure("Could not send SMS notification with Twilio", exception);
        }
    }

    private static boolean isTerminalTwilioFailure(com.twilio.rest.api.v2010.account.Message.Status status) {
        return status == com.twilio.rest.api.v2010.account.Message.Status.FAILED
                || status == com.twilio.rest.api.v2010.account.Message.Status.UNDELIVERED
                || status == com.twilio.rest.api.v2010.account.Message.Status.CANCELED;
    }

    private static NotificationSendResult accepted(String provider, String messageId) {
        if (!hasText(messageId)) {
            throw new NotificationSendException(
                    "Provider response did not contain a message identifier; acceptance is unknown",
                    NotificationSendException.Outcome.UNKNOWN);
        }
        return new NotificationSendResult(provider, messageId);
    }

    static NotificationSendException classifyFailure(String message, RuntimeException exception) {
        if (exception instanceof NotificationSendException classified) {
            return classified;
        }
        Integer statusCode = null;
        if (exception instanceof SdkServiceException awsException) {
            statusCode = awsException.statusCode();
        } else if (exception instanceof ApiException twilioException) {
            statusCode = twilioException.getHttpStatusCode() != null
                    ? twilioException.getHttpStatusCode() : twilioException.getStatusCode();
        }
        NotificationSendException.Outcome outcome = NotificationSendException.Outcome.UNKNOWN;
        if (statusCode != null && statusCode == 429) {
            outcome = NotificationSendException.Outcome.RETRYABLE_REJECTION;
        } else if (statusCode != null && statusCode >= 400 && statusCode < 500 && statusCode != 408) {
            outcome = NotificationSendException.Outcome.PERMANENT_REJECTION;
        }
        return new NotificationSendException(message, exception, outcome);
    }

    /** Disable both Twilio's reliableRequest loop and Apache's transport retries. */
    static class SingleAttemptTwilioHttpClient extends NetworkHttpClient implements AutoCloseable {
        SingleAttemptTwilioHttpClient() {
            super(HttpClientBuilder.create().disableAutomaticRetries());
        }

        @Override
        public Response reliableRequest(Request request) {
            return super.reliableRequest(request, new int[0], 1, 0);
        }

        @Override
        public void close() {
            client.close(CloseMode.GRACEFUL);
        }
    }

    private com.twilio.rest.api.v2010.account.MessageCreator createTwilioMessage(NotificationMessage message) {
        PhoneNumber to = new PhoneNumber(toE164PhoneNumber(message.recipientPhone()));
        String messagingServiceSid = properties.twilio().messagingServiceSid();
        if (hasText(messagingServiceSid)) {
            return com.twilio.rest.api.v2010.account.Message.creator(to, messagingServiceSid, smsBody(message));
        }

        validateRequired(properties.twilio().fromPhoneNumber(), "TWILIO_FROM_PHONE_NUMBER");
        return com.twilio.rest.api.v2010.account.Message.creator(
                to,
                new PhoneNumber(properties.twilio().fromPhoneNumber()),
                smsBody(message));
    }

    private String emailBody(NotificationMessage message) {
        return """
                Hola,

                Tiene una comunicacion administrativa pendiente.
                Acceda al canal indicado por la administracion emisora para consultar la informacion completa.

                Referencia del aviso: %s

                MC Fintech Notificaciones
                """.formatted(message.scheduleId());
    }

    private String smsBody(NotificationMessage message) {
        return "MC Fintech Notificaciones: tiene una comunicacion administrativa pendiente. Referencia del aviso: "
                + message.scheduleId()
                + ". Consulte el canal indicado por la unidad emisora.";
    }

    private String fromAddress() {
        String fromEmail = properties.aws().ses().fromEmail();
        String fromName = properties.aws().ses().fromName();
        if (fromName == null || fromName.isBlank()) {
            return fromEmail;
        }
        return "\"%s\" <%s>".formatted(fromName.replace("\"", ""), fromEmail);
    }

    private List<String> replyToAddresses() {
        String replyToEmail = properties.aws().ses().replyToEmail();
        if (replyToEmail == null || replyToEmail.isBlank()) {
            return List.of();
        }
        return List.of(replyToEmail);
    }

    private String toE164PhoneNumber(String phoneNumber) {
        String compact = phoneNumber.replaceAll("[\\s()-]", "");
        if (compact.startsWith("+")) {
            return compact;
        }
        if (compact.startsWith("00")) {
            return "+" + compact.substring(2);
        }

        String defaultCountryCode = properties.twilio().defaultCountryCode();
        validateRequired(defaultCountryCode, "TWILIO_SMS_DEFAULT_COUNTRY_CODE");
        return defaultCountryCode + compact;
    }

    private static void validateRequired(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new NotificationSendException(name + " is required", NotificationSendException.Outcome.PERMANENT_REJECTION);
        }
    }

    private void validateTwilioSidPrefixes() {
        String accountSid = properties.twilio().accountSid();
        if (hasText(accountSid) && !accountSid.startsWith("AC")) {
            throw new NotificationSendException(
                    "TWILIO_ACCOUNT_SID must be the Account SID and start with AC. "
                            + "Messaging Service SIDs start with MG and must be configured in TWILIO_MESSAGING_SERVICE_SID.",
                    NotificationSendException.Outcome.PERMANENT_REJECTION);
        }

        String messagingServiceSid = properties.twilio().messagingServiceSid();
        if (hasText(messagingServiceSid) && !messagingServiceSid.startsWith("MG")) {
            throw new NotificationSendException("TWILIO_MESSAGING_SERVICE_SID must start with MG",
                    NotificationSendException.Outcome.PERMANENT_REJECTION);
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
