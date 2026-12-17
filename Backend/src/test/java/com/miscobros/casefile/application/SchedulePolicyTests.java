package com.miscobros.casefile.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.miscobros.casefile.api.CreateCaseFileRequest.CommunicationData;
import jakarta.validation.Validation;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class SchedulePolicyTests {
    private final NotificationScheduleGenerator generator = new NotificationScheduleGenerator();

    @Test
    void acceptsTheInclusiveHorizonAndKeepsItsCalendarBounded() {
        LocalDate today = LocalDate.now();
        LocalDate deadline = today.plusDays(SchedulePolicy.MAX_HORIZON_DAYS);

        var calendar = generator.generate(today, deadline);

        assertThat(calendar).isNotEmpty().hasSizeLessThanOrEqualTo(SchedulePolicy.MAX_BATCHES);
        assertThat(calendar).allSatisfy(item -> assertThat(item.scheduledDate()).isBetween(today, deadline));
    }

    @Test
    void rejectsAnOversizedCalendarBeforeAllocatingSchedules() {
        LocalDate today = LocalDate.now();

        assertThatThrownBy(() -> generator.generate(today, today.plusDays(367)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("366 days");
        assertThatThrownBy(() -> SchedulePolicy.validateDeadline(LocalDate.of(9999, 12, 31)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("366 days");
    }

    @Test
    void overdueAndSameDayDeadlinesProduceOneNoticeToday() {
        LocalDate today = LocalDate.now();

        assertThatCode(() -> SchedulePolicy.validateDeadline(today.minusDays(30))).doesNotThrowAnyException();
        assertThat(generator.generate(today, today.minusDays(30)))
            .containsExactly(new NotificationScheduleDate(1, today));
        assertThat(generator.generate(today, today))
            .containsExactly(new NotificationScheduleDate(1, today));
    }

    @Test
    void rejectsMissingDeadlineForInternalServiceCallers() {
        assertThatThrownBy(() -> SchedulePolicy.validateDeadline(null))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("required");
    }

    @Test
    void requestValidationRejectsFarFutureButPreservesSeparateRequiredValidation() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            var farFuture = communication(LocalDate.now().plusDays(367));

            assertThat(validator.validate(farFuture))
                .anySatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                    .isEqualTo("responseDeadlineWithinAllowedHorizon"));
            assertThat(validator.validate(communication(LocalDate.now().plusDays(366)))).isEmpty();
            assertThat(validator.validate(communication(null)))
                .hasSize(1).allSatisfy(violation -> assertThat(violation.getPropertyPath().toString())
                    .isEqualTo("responseDeadline"));
        }
    }

    private CommunicationData communication(LocalDate deadline) {
        return new CommunicationData("Aviso de prueba", "Contenido de prueba", "Prueba", "NORMAL", deadline);
    }
}
