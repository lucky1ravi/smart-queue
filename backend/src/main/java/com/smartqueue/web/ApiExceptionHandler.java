package com.smartqueue.web;
import com.smartqueue.service.ApiException;
import org.slf4j.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Map<String, String>> api(ApiException e) { return ResponseEntity.status(e.status()).body(Map.of("error", e.getMessage())); }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String, String>> invalid(MethodArgumentNotValidException e) {
        var fe = e.getBindingResult().getFieldError();
        String msg = fe == null ? "Invalid request" : (fe.getDefaultMessage() != null && fe.getDefaultMessage().length() > 25 ? "" : fe.getField() + " ") + fe.getDefaultMessage();
        return ResponseEntity.badRequest().body(Map.of("error", msg.trim()));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, java.time.format.DateTimeParseException.class, IllegalArgumentException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class})
    ResponseEntity<Map<String, String>> unreadable(Exception e) { return ResponseEntity.badRequest().body(Map.of("error", "Malformed request: " + e.getMessage())); }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, String>> integrity(DataIntegrityViolationException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", "This item is in use or duplicates an existing one, so the change was refused."));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, String>> other(Exception e) {
        if (e instanceof org.springframework.security.access.AccessDeniedException ad) throw ad;
        log.error("Unhandled", e);
        return ResponseEntity.status(500).body(Map.of("error", "Something went wrong on the server"));
    }
}
