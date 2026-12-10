package org.springframework.web.bind;

import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.MapBindingResult;

import static org.junit.Assert.*;

public class EscapedErrorsBackportTest {
    private Errors errors() {
        Map<String, Object> input = new HashMap<>();
        input.put("name", "<script>alert(1)</script>");
        Errors errors = new EscapedErrors(new MapBindingResult(input, "input"));
        errors.rejectValue("name", "invalid", null, "message: <tag>");
        return errors;
    }

    private void assertEscaped(FieldError error) {
        assertEquals("message: &lt;tag&gt;", error.getDefaultMessage());
        assertEquals("&lt;script&gt;alert(1)&lt;/script&gt;", error.getRejectedValue());
        assertEquals("invalid", error.getCode());
    }

    @Test
    public void noArgumentSingleErrorEscapesMessageAndRejectedValue() {
        assertEscaped(errors().getFieldError());
    }

    @Test
    public void noArgumentErrorListEscapesMessageAndRejectedValue() {
        assertEscaped(errors().getFieldErrors().get(0));
    }

    @Test
    public void repeatedAndNamedAccessDoesNotDoubleEscapeOrMutateSource() {
        Errors errors = errors();
        assertEscaped(errors.getFieldError("name"));
        assertEscaped(errors.getFieldErrors("name").get(0));
        assertEscaped(errors.getFieldError());
        assertEscaped(errors.getFieldErrors().get(0));
        assertEscaped(errors.getFieldError());
        assertEquals("<script>alert(1)</script>", ((EscapedErrors) errors).getSource()
                .getFieldError().getRejectedValue());
    }

    @Test
    public void absentFieldErrorsRemainAbsent() {
        Errors errors = new EscapedErrors(new MapBindingResult(new HashMap<>(), "input"));
        assertNull(errors.getFieldError());
        assertTrue(errors.getFieldErrors().isEmpty());
    }
}
