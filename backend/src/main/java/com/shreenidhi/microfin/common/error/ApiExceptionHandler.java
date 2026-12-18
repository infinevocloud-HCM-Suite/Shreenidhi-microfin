package com.shreenidhi.microfin.common.error;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;

/** Global controller advice producing RFC 9457 Problem Details for all non-2xx responses. */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    public static final String INTERNAL_ERROR_DETAIL = "Something went wrong. Quote the request id to support.";
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(FieldValidationException.class)
    ResponseEntity<ProblemDetail> handleFieldValidation(FieldValidationException ex, HttpServletRequest request) {
        log.debug("Field validation failure count={}", ex.getErrors().size());
        return respond(ex.getStatus(), ex.getCode(), ex.getMessage(), ProblemDetails.pathOf(request), ex.getErrors());
    }

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ProblemDetail> handleApiException(ApiException ex, HttpServletRequest request) {
        log.debug("API exception code={} status={} message={}", ex.getCode(), ex.getStatus().value(), ex.getMessage());
        List<FieldValidationError> errors = ex.getErrors().isEmpty() ? null : ex.getErrors();
        ProblemDetail pd = ProblemDetails.build(
            ex.getStatus(), ex.getCode(), ex.getMessage(), ProblemDetails.pathOf(request), errors);
        ex.getProperties().forEach(pd::setProperty);
        return ResponseEntity.status(ex.getStatus()).contentType(ProblemDetails.PROBLEM_JSON).body(pd);
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex, HttpServletRequest request) {
        log.debug("Authentication failure: {}", ex.getMessage());
        return respond(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required",
            ProblemDetails.pathOf(request), null);
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        if (CurrentUsers.find().isEmpty()) {
            // @PreAuthorize refused a caller with no logged-in user: that is 401, not 403 (rule 3).
            log.debug("Access denied without an authenticated user: {}", ex.getMessage());
            return respond(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication required",
                ProblemDetails.pathOf(request), null);
        }
        log.debug("Access denied: {}", ex.getMessage());
        return respond(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied", ProblemDetails.pathOf(request), null);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ProblemDetail> handleConstraintViolation(
        ConstraintViolationException ex,
        HttpServletRequest request
    ) {
        List<FieldValidationError> errors = ex.getConstraintViolations().stream()
            .map(cv -> new FieldValidationError(
                cv.getPropertyPath() == null ? "value" : cv.getPropertyPath().toString(),
                toUpperSnake(cv.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName()),
                cv.getMessage()))
            .toList();
        log.debug("Constraint violation count={}", errors.size());
        return respond(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed",
            ProblemDetails.pathOf(request), errors);
    }

    @ExceptionHandler({DataIntegrityViolationException.class, ObjectOptimisticLockingFailureException.class})
    ResponseEntity<ProblemDetail> handleConflict(Exception ex, HttpServletRequest request) {
        log.debug("Conflict exception: {}", ex.getClass().getSimpleName());
        return respond(HttpStatus.CONFLICT, "CONFLICT", "Resource conflict", ProblemDetails.pathOf(request), null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        String requestId = ProblemDetails.currentRequestId();
        log.error("Unhandled exception [requestId={}]", requestId, ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", INTERNAL_ERROR_DETAIL,
            ProblemDetails.pathOf(request), null);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
        MethodArgumentNotValidException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        List<FieldValidationError> errors = fromBindingResult(ex.getBindingResult());
        log.debug("Validation failed fields={}", errors.size());
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
        HandlerMethodValidationException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        List<FieldValidationError> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String paramName = result.getMethodParameter().getParameterName();
            String field = paramName != null ? paramName : "value";
            result.getResolvableErrors().forEach(err -> {
                String code = err.getCodes() != null && err.getCodes().length > 0
                    ? toUpperSnake(lastSegment(err.getCodes()[0]))
                    : "INVALID";
                errors.add(new FieldValidationError(field, code, err.getDefaultMessage()));
            });
        });
        log.debug("Handler validation failed count={}", errors.size());
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
        HttpMessageNotReadableException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        List<FieldValidationError> errors = extractJacksonFieldErrors(ex);
        log.debug("Unreadable HTTP message");
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Malformed request body", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
        org.springframework.beans.TypeMismatchException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        String field = ex.getPropertyName() != null ? ex.getPropertyName() : "value";
        List<FieldValidationError> errors = List.of(
            new FieldValidationError(field, "TYPE_MISMATCH", "Invalid value"));
        log.debug("Type mismatch on field={}", field);
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestParameter(
        MissingServletRequestParameterException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        List<FieldValidationError> errors = List.of(
            new FieldValidationError(ex.getParameterName(), "REQUIRED", "Parameter is required"));
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleMissingPathVariable(
        MissingPathVariableException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        List<FieldValidationError> errors = List.of(
            new FieldValidationError(ex.getVariableName(), "REQUIRED", "Path variable is required"));
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleMissingServletRequestPart(
        MissingServletRequestPartException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        List<FieldValidationError> errors = List.of(
            new FieldValidationError(ex.getRequestPartName(), "REQUIRED", "Part is required"));
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Validation failed", request, errors);
    }

    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(
        ServletRequestBindingException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        return respondObject(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Invalid request binding", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleHttpRequestMethodNotSupported(
        HttpRequestMethodNotSupportedException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        return respondObject(HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED", "Method not allowed", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotAcceptable(
        HttpMediaTypeNotAcceptableException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        return respondObject(HttpStatus.NOT_ACCEPTABLE, "NOT_ACCEPTABLE", "Media type not acceptable", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(
        HttpMediaTypeNotSupportedException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        return respondObject(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
            "Unsupported media type", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleNoHandlerFoundException(
        NoHandlerFoundException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        return respondObject(HttpStatus.NOT_FOUND, "NOT_FOUND", "Endpoint not found", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleNoResourceFoundException(
        NoResourceFoundException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        return respondObject(HttpStatus.NOT_FOUND, "NOT_FOUND", "Resource not found", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
        MaxUploadSizeExceededException ex,
        HttpHeaders headers,
        HttpStatusCode status,
        WebRequest request
    ) {
        log.debug("Upload exceeded Spring multipart limit: {}", ex.getMessage());
        return respondObject(HttpStatus.CONTENT_TOO_LARGE, "FILE_TOO_LARGE",
            "Uploaded file exceeds size limit", request, null);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
        Exception ex,
        Object body,
        HttpHeaders headers,
        HttpStatusCode statusCode,
        WebRequest request
    ) {
        HttpStatus httpStatus = HttpStatus.resolve(statusCode.value());
        if (httpStatus == null) {
            httpStatus = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String code = httpStatus.is5xxServerError() ? "INTERNAL_ERROR" : toUpperSnake(httpStatus.name());
        String detail = httpStatus.is5xxServerError() ? INTERNAL_ERROR_DETAIL : httpStatus.getReasonPhrase();
        if (httpStatus.is5xxServerError()) {
            log.error("Internal Spring MVC exception [requestId={}]", ProblemDetails.currentRequestId(), ex);
        }
        return respondObject(httpStatus, code, detail, request, null);
    }

    private ResponseEntity<ProblemDetail> respond(
        HttpStatus status,
        String code,
        String detail,
        String instancePath,
        List<FieldValidationError> errors
    ) {
        ProblemDetail pd = ProblemDetails.build(status, code, detail, instancePath, errors);
        return ResponseEntity.status(status).contentType(ProblemDetails.PROBLEM_JSON).body(pd);
    }

    private ResponseEntity<Object> respondObject(
        HttpStatus status,
        String code,
        String detail,
        WebRequest request,
        List<FieldValidationError> errors
    ) {
        ProblemDetail pd = ProblemDetails.build(status, code, detail, ProblemDetails.pathOf(request), errors);
        return ResponseEntity.status(status).contentType(ProblemDetails.PROBLEM_JSON).body(pd);
    }

    private static List<FieldValidationError> fromBindingResult(BindingResult bindingResult) {
        List<FieldValidationError> errors = new ArrayList<>();
        for (FieldError fe : bindingResult.getFieldErrors()) {
            errors.add(new FieldValidationError(
                fe.getField(),
                toUpperSnake(fe.getCode()),
                fe.getDefaultMessage()));
        }
        for (ObjectError oe : bindingResult.getGlobalErrors()) {
            errors.add(new FieldValidationError(
                oe.getObjectName(),
                toUpperSnake(oe.getCode()),
                oe.getDefaultMessage()));
        }
        return errors;
    }

    private static List<FieldValidationError> extractJacksonFieldErrors(HttpMessageNotReadableException ex) {
        Throwable cause = ex.getCause();
        if (cause instanceof JacksonException jacksonEx && !jacksonEx.getPath().isEmpty()) {
            StringBuilder path = new StringBuilder();
            for (JacksonException.Reference ref : jacksonEx.getPath()) {
                if (ref.getPropertyName() != null) {
                    if (!path.isEmpty()) {
                        path.append('.');
                    }
                    path.append(ref.getPropertyName());
                } else if (ref.getIndex() >= 0) {
                    path.append('[').append(ref.getIndex()).append(']');
                }
            }
            if (!path.isEmpty()) {
                return List.of(new FieldValidationError(path.toString(), "TYPE_MISMATCH", "Invalid value"));
            }
        }
        return List.of();
    }

    private static String lastSegment(String code) {
        int dot = code.indexOf('.');
        return dot >= 0 ? code.substring(0, dot) : code;
    }

    static String toUpperSnake(String raw) {
        if (raw == null || raw.isBlank()) {
            return "INVALID";
        }
        if (raw.matches("[A-Z0-9_]+")) {
            return raw;
        }
        String withUnderscores = raw
            .replaceAll("([a-z0-9])([A-Z])", "$1_$2")
            .replaceAll("[^A-Za-z0-9]+", "_")
            .replaceAll("^_+|_+$", "");
        return withUnderscores.isEmpty() ? "INVALID" : withUnderscores.toUpperCase(Locale.ROOT);
    }
}

