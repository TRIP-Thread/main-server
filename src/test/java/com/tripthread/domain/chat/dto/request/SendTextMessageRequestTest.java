package com.tripthread.domain.chat.dto.request;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class SendTextMessageRequestTest {
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t"})
    void rejectsMissingOrBlankContent(String content) {
        assertThat(VALIDATOR.validate(new SendTextMessageRequest(content)))
                .anySatisfy(violation -> assertThat(violation.getConstraintDescriptor().getAnnotation())
                        .isInstanceOf(NotBlank.class));
    }

    @Test
    void accepts1000EmojiCodePointsRatherThanCountingUtf16Units() {
        assertThat(VALIDATOR.validate(new SendTextMessageRequest("😀".repeat(1000)))).isEmpty();
    }

    @Test
    void rejectsMoreThan1000CodePoints() {
        assertThat(VALIDATOR.validate(new SendTextMessageRequest("😀".repeat(1001))))
                .anySatisfy(violation -> assertThat(violation.getConstraintDescriptor().getAnnotation())
                        .isInstanceOf(CodePointLength.class));
    }
}
