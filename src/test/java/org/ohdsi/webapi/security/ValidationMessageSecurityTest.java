package org.ohdsi.webapi.security;

import org.junit.Test;

import javax.validation.Constraint;
import javax.validation.ConstraintValidator;
import javax.validation.ConstraintValidatorContext;
import javax.validation.Payload;
import javax.validation.Validation;
import javax.validation.ValidatorFactory;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;
import static org.junit.Assert.assertEquals;

/** Custom validation messages must not evaluate expressions supplied by a caller. */
public class ValidationMessageSecurityTest {
    @Test
    public void treatsCustomMessageExpressionsAsLiteralText() {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            String input = "Invalid value: ${1 + 1}";
            assertEquals(input, factory.getValidator().validate(new Message(input))
                    .iterator().next().getMessage());
        }
    }

    @Target(TYPE)
    @Retention(RUNTIME)
    @Constraint(validatedBy = MessageValidator.class)
    public @interface InvalidMessage {
        String message() default "Invalid";
        Class<?>[] groups() default {};
        Class<? extends Payload>[] payload() default {};
    }

    @InvalidMessage
    public static class Message {
        private final String value;
        Message(String value) { this.value = value; }
    }

    public static class MessageValidator implements ConstraintValidator<InvalidMessage, Message> {
        @Override
        public boolean isValid(Message value, ConstraintValidatorContext context) {
            context.disableDefaultConstraintViolation();
            context.buildConstraintViolationWithTemplate(value.value).addConstraintViolation();
            return false;
        }
    }
}
