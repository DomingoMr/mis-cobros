package com.miscobros.notification.application;

import com.miscobros.notification.config.NotificationDeliveryProperties;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import com.twilio.Twilio;
import com.twilio.type.PhoneNumber;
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
            return new NotificationSendResult(PROVIDER + "_SES", response.messageId());
        } catch (RuntimeException exception) {
            throw new NotificationSendException("Could not send email notification with Amazon SES", exception);
        }
    }

    private NotificationSendResult sendSms(NotificationMessage message) {
        validateRequired(properties.twilio().accountSid(), "TWILIO_ACCOUNT_SID");
        validateRequired(properties.twilio().authToken(), "TWILIO_AUTH_TOKEN");
        validateTwilioSidPrefixes();
        validateRequired(message.recipientPhone(), "recipientPhone");

        try {
            Twilio.init(properties.twilio().accountSid(), properties.twilio().authToken());
            var response = createTwilioMessage(message).create();
            return new NotificationSendResult("TWILIO", response.getSid());
        } catch (RuntimeException exception) {
            throw new NotificationSendException("Could not send SMS notification with Twilio", exception);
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

                Tiene una comunicacion administrativa pendiente registrada por MC Fintech Notificaciones.

                Por seguridad y proteccion de datos, este aviso no incluye informacion sensible del expediente.
                Acceda al canal indicado por la administracion emisora para consultar la informacion completa.

                Expediente: %s
                Asunto: %s

                Referencia interna de aviso: %d
                Fecha programada del aviso: %s

                MC Fintech Notificaciones
                """.formatted(message.caseNumber(), message.subject(), message.sequenceNumber(), message.scheduledDate());
    }

    private String smsBody(NotificationMessage message) {
        return "MC Fintech Notificaciones: comunicacion administrativa pendiente del expediente "
                + message.caseNumber()
                + ". Aviso "
                + message.sequenceNumber()
                + ". Revise su correo electronico o contacte con la unidad emisora.";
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
            throw new NotificationSendException(name + " is required");
        }
    }

    private void validateTwilioSidPrefixes() {
        String accountSid = properties.twilio().accountSid();
        if (hasText(accountSid) && !accountSid.startsWith("AC")) {
            throw new NotificationSendException(
                    "TWILIO_ACCOUNT_SID must be the Account SID and start with AC. "
                            + "Messaging Service SIDs start with MG and must be configured in TWILIO_MESSAGING_SERVICE_SID.");
        }

        String messagingServiceSid = properties.twilio().messagingServiceSid();
        if (hasText(messagingServiceSid) && !messagingServiceSid.startsWith("MG")) {
            throw new NotificationSendException("TWILIO_MESSAGING_SERVICE_SID must start with MG");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
