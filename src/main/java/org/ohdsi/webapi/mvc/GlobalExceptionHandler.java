package org.ohdsi.webapi.mvc;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.DataException;
import org.ohdsi.webapi.arachne.logging.event.FailedDbConnectEvent;
import org.ohdsi.webapi.exception.BadRequestAtlasException;
import org.ohdsi.webapi.exception.ConceptNotExistException;
import org.ohdsi.webapi.exception.ConversionAtlasException;
import org.ohdsi.webapi.exception.UserException;
import org.ohdsi.webapi.vocabulary.ConceptRecommendedNotInstalledException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.Objects;

/**
 * Global exception handler for REST controllers.
 * Handles all exceptions and returns appropriate HTTP responses.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String DETAIL = "Detail: ";

    /** Simple error body for REST responses (replaces spring-messaging ErrorMessage). */
    public record ErrorMessage(String message) {
        public ErrorMessage(Throwable t) {
            this(t.getMessage());
        }
    }

    @Autowired
    private ApplicationEventPublisher eventPublisher;

    /**
     * Handle database connection failures.
     */
    @ExceptionHandler(CannotGetJdbcConnectionException.class)
    public ResponseEntity<String> handleDatabaseConnectionException(CannotGetJdbcConnectionException exception) {
        eventPublisher.publishEvent(new FailedDbConnectEvent(this, exception.getMessage()));
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(exception.getMessage());
    }

    /**
     * Handle rejected data: constraint violations are a conflict, values the column
     * cannot hold (e.g. a name that is too long) are a bad request.
     *
     * <p>Hibernate's own exceptions are handled as well, because Spring only translates
     * them when they are raised inside a repository call, not by a later flush.
     */
    @ExceptionHandler({DataIntegrityViolationException.class, ConstraintViolationException.class, DataException.class})
    public ResponseEntity<ErrorMessage> handleDataIntegrityViolation(RuntimeException ex) {
        logException(ex);

        RuntimeException sanitizedException = new RuntimeException(describeConstraintViolation(ex));
        sanitizedException.setStackTrace(new StackTraceElement[0]);

        ErrorMessage errorMessage = new ErrorMessage(sanitizedException);
        HttpStatus status = ExceptionUtils.indexOfThrowable(ex, DataException.class) >= 0
                ? HttpStatus.BAD_REQUEST
                : HttpStatus.CONFLICT;
        return ResponseEntity.status(status).body(errorMessage);
    }

    /**
     * Pull a human-readable reason out of a constraint violation.
     *
     * <p>The cause chain is not guaranteed to be two levels deep, nor to carry a
     * message, and only PostgreSQL appends a "Detail: " section. Assuming any of
     * that threw a NullPointerException (or silently truncated the message by
     * seven characters when {@code indexOf} returned -1) from inside the handler,
     * which Spring then reported as a 500 instead of the intended 409.
     */
    private static String describeConstraintViolation(RuntimeException ex) {
        // the innermost message is the driver's own, without the statement the outer ones append
        String detail = null;
        for (Throwable t = ex; t != null; t = t.getCause()) {
            String message = t.getMessage();
            if (message == null) {
                continue;
            }
            int detailIndex = message.indexOf(DETAIL);
            if (detailIndex >= 0) {
                detail = message.substring(detailIndex + DETAIL.length());
            }
        }
        if (detail != null) {
            return detail;
        }
        String message = NestedExceptionUtils.getMostSpecificCause(ex).getMessage();
        return message != null ? message : "The request conflicts with existing data.";
    }

    /**
     * Handle authorization/permission exceptions
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorMessage> handleAuthorizationException(Exception ex) {
        logException(ex);
        ex.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(ex);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(errorMessage);
    }

    /**
     * Handle ResponseStatusException.
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorMessage> handleResponseStatusException(ResponseStatusException ex) {
        logException(ex);
        RuntimeException sanitizedException = new RuntimeException(ex.getReason() != null ? ex.getReason() : ex.getMessage());
        sanitizedException.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(sanitizedException);
        return ResponseEntity.status(ex.getStatusCode()).body(errorMessage);
    }

    /**
     * Handle Spring MVC resource not found exceptions
     * (e.g., when no controller mapping exists for a URL)
     */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<ErrorMessage> handleResourceNotFoundException(Exception ex) {
        logException(ex);
        RuntimeException sanitizedException = new RuntimeException("Resource not found");
        sanitizedException.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(sanitizedException);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(errorMessage);
    }

    /**
     * Handle bad request exceptions
     */
    @ExceptionHandler({ConceptNotExistException.class, BadRequestAtlasException.class})
    public ResponseEntity<ErrorMessage> handleBadRequestException(Exception ex) {
        logException(ex);
        ex.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(ex);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(errorMessage);
    }

    /**
     * Handle rejected arguments.
     *
     * <p>The service layer uses {@link IllegalArgumentException} for conditions
     * the caller caused and can act on: a generation, characterization, analysis
     * or preset that does not exist. Without a handler these reached the generic
     * fallback, which reports 500 and replaces the message with the exception's
     * class name, so a request naming a missing generation came back as
     * {@code {"message":"An exception occurred: java.lang.IllegalArgumentException"}}
     * and the caller could not tell what had been rejected, or that the fault was
     * theirs. Reported in OHDSI/Atlas3#291.
     *
     * <p>These messages are written by this codebase for exactly this purpose, so
     * they are passed through. Everything the service layer does not raise
     * deliberately still ends up at the generic handler and is still sanitised.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorMessage> handleIllegalArgument(IllegalArgumentException ex) {
        logException(ex);
        return badRequest(ex);
    }

    private static ResponseEntity<ErrorMessage> badRequest(Throwable ex) {
        RuntimeException sanitizedException = new RuntimeException(describeRejection(ex));
        sanitizedException.setStackTrace(new StackTraceElement[0]);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorMessage(sanitizedException));
    }

    /**
     * An argument rejection is only worth reporting if it says what was rejected.
     * A message-less exception would otherwise produce a null body, which tells
     * the caller even less than the class name did.
     */
    private static String describeRejection(Throwable ex) {
        String message = ex.getMessage();
        return message != null && !message.trim().isEmpty()
                ? message
                : "Request rejected: " + ex.getClass().getName();
    }

    /**
     * Handle concept not installed exceptions
     */
    @ExceptionHandler(ConceptRecommendedNotInstalledException.class)
    public ResponseEntity<ErrorMessage> handleConceptNotInstalled(ConceptRecommendedNotInstalledException ex) {
        logException(ex);
        ex.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(ex);
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(errorMessage);
    }

    /**
     * Handle undeclared throwable exceptions (proxied exceptions)
     */
    @ExceptionHandler(UndeclaredThrowableException.class)
    public ResponseEntity<ErrorMessage> handleUndeclaredThrowable(UndeclaredThrowableException ex) {
        logException(ex);

        Throwable throwable = getThrowable(ex);
        HttpStatus status;
        Throwable responseException;

        if (Objects.nonNull(throwable)) {
            if (throwable instanceof AccessDeniedException) {
                status = HttpStatus.FORBIDDEN;
                responseException = throwable;
            } else if (throwable instanceof BadRequestAtlasException || throwable instanceof ConceptNotExistException) {
                status = HttpStatus.BAD_REQUEST;
                responseException = throwable;
            } else if (throwable instanceof ConversionAtlasException) {
                status = HttpStatus.BAD_REQUEST;
                // New exception must be created or direct self-reference exception will be thrown
                responseException = new RuntimeException(throwable.getMessage());
            } else if (throwable instanceof IllegalArgumentException) {
                status = HttpStatus.BAD_REQUEST;
                responseException = new RuntimeException(describeRejection(throwable));
            } else {
                status = HttpStatus.INTERNAL_SERVER_ERROR;
                // The wrapper's own class name says only that a proxy was involved,
                // which is never the exception the caller needs named.
                responseException = new RuntimeException("An exception occurred: " + throwable.getClass().getName());
            }
        } else {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
            responseException = new RuntimeException("An exception occurred: " + ex.getClass().getName());
        }

        responseException.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(responseException);
        return ResponseEntity.status(status).body(errorMessage);
    }

    /**
     * Handle user exceptions
     */
    @ExceptionHandler(UserException.class)
    public ResponseEntity<ErrorMessage> handleUserException(UserException ex) {
        logException(ex);
        // Create new message to prevent sending error information to client
        RuntimeException sanitizedException = new RuntimeException(ex.getMessage());
        sanitizedException.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(sanitizedException);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorMessage);
    }

    /**
     * Handle all other exceptions (fallback)
     * Replaces: GenericExceptionMapper default case
     */
    @ExceptionHandler(Throwable.class)
    public ResponseEntity<ErrorMessage> handleGenericException(Throwable ex) {
        logException(ex);
        // Create new message to prevent sending error information to client
        RuntimeException sanitizedException = new RuntimeException("An exception occurred: " + ex.getClass().getName());
        sanitizedException.setStackTrace(new StackTraceElement[0]);
        ErrorMessage errorMessage = new ErrorMessage(sanitizedException);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(errorMessage);
    }

    /**
     * Extract the target exception from UndeclaredThrowableException
     */
    private Throwable getThrowable(UndeclaredThrowableException ex) {
        if (Objects.nonNull(ex.getUndeclaredThrowable()) && ex.getUndeclaredThrowable() instanceof InvocationTargetException) {
            InvocationTargetException ite = (InvocationTargetException) ex.getUndeclaredThrowable();
            return ite.getTargetException();
        }
        return null;
    }

    /**
     * Log exception with stack trace (formatted by Logback)
     */
    private void logException(Throwable ex) {
        LOGGER.error(ex.toString(), ex);
    }
}
