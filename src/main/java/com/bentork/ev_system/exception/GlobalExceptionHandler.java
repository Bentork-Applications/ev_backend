package com.bentork.ev_system.exception;

import java.io.EOFException;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.sql.SQLException;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Logger;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.validation.BindException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;

import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PessimisticLockException;

import org.springframework.security.authentication.InternalAuthenticationServiceException;

import com.bentork.ev_system.exception.domain.SessionNotFoundException;
import com.bentork.ev_system.exception.domain.ChargerNotFoundException;
import com.bentork.ev_system.exception.domain.ChargerOfflineException;
import com.bentork.ev_system.exception.domain.UserNotFoundException;
import com.bentork.ev_system.exception.domain.ReceiptNotFoundException;
import com.bentork.ev_system.exception.domain.InsufficientBalanceException;
import com.bentork.ev_system.exception.domain.InvalidReceiptStateException;
import com.bentork.ev_system.exception.domain.UnauthorizedSessionAccessException;
import com.bentork.ev_system.exception.domain.RFIDCardException;
import com.bentork.ev_system.exception.domain.StationUnderMaintenanceException;
import com.bentork.ev_system.exception.domain.SlotReservedException;
import com.bentork.ev_system.exception.domain.InvalidExcelFileException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = Logger.getLogger(GlobalExceptionHandler.class.getName());

    // -------- ONE-LINE LOG METHOD -----------
    private void logLine(Exception ex) {
        log.severe(ex.getClass().getSimpleName() + " → " + ex.getMessage());
    }

    private ErrorResponse build(HttpStatus status, String msg) {
        return new ErrorResponse(status.value(), msg);
    }

    // -------- 422 CONSENT ERRORS ----------
    @ExceptionHandler(ConsentRequiredException.class)
    public ResponseEntity<ErrorResponse> consentRequired(ConsentRequiredException ex) {
        logLine(ex);
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(build(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage()));
    }

    // -------- 400 ERRORS ----------
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> validation(MethodArgumentNotValidException ex) {
        logLine(ex);
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> fieldErrors.put(error.getField(), error.getDefaultMessage()));
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", HttpStatus.BAD_REQUEST.value());
        response.put("message", "Validation failed");
        response.put("errors", fieldErrors);
        return new ResponseEntity<>(response, HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ErrorResponse> bind(BindException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST, "Binding error"), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ErrorResponse> missing(MissingServletRequestParameterException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST,
                "Missing parameter: " + ex.getParameterName()), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MissingPathVariableException.class)
    public ResponseEntity<ErrorResponse> missingPath(MissingPathVariableException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST,
                "Missing path variable: " + ex.getVariableName()), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> unreadable(HttpMessageNotReadableException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST, "Malformed JSON"), HttpStatus.BAD_REQUEST);
    }

    // -------- 401 / 403 ----------
    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<ErrorResponse> badCredentials(BadCredentialsException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.UNAUTHORIZED,
                "Invalid username or password"), HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(DisabledException.class)
    public ResponseEntity<ErrorResponse> disabled(DisabledException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.FORBIDDEN,
                ex.getMessage()), HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> denied(AccessDeniedException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.FORBIDDEN, "Access Denied"), HttpStatus.FORBIDDEN);
    }

    // -------- 404 ----------
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<ErrorResponse> noHandler(NoHandlerFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND,
                "Invalid endpoint: " + ex.getRequestURL()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ErrorResponse> entity(EntityNotFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND, ex.getMessage()), HttpStatus.NOT_FOUND);
    }

    // -------- 405 ----------
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> method(HttpRequestMethodNotSupportedException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.METHOD_NOT_ALLOWED,
                "HTTP Method Not Allowed"), HttpStatus.METHOD_NOT_ALLOWED);
    }

    // -------- DATABASE ----------
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ErrorResponse> data(DataAccessException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Database access error"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<ErrorResponse> duplicateKey(DuplicateKeyException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.CONFLICT,
                "Duplicate record already exists"), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(DateTimeParseException.class)
    public ResponseEntity<ErrorResponse> dateParse(DateTimeParseException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST,
                "Invalid date format: " + ex.getParsedString()), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> integrity(DataIntegrityViolationException ex) {
        logLine(ex);
        if (isDuplicateConstraintViolation(ex)) {
            return new ResponseEntity<>(build(HttpStatus.CONFLICT,
                    resolveDuplicateMessage(ex)), HttpStatus.CONFLICT);
        }
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Database constraint violation"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    private String resolveDuplicateMessage(Throwable ex) {
        Throwable curr = ex;
        while (curr != null) {
            String msg = curr.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase();
                if (lower.contains("barcode") || lower.contains("idx_battery_barcode")) {
                    return "Duplicate barcode already exists";
                }
                if (lower.contains("po_number") || lower.contains("receipt_number") || lower.contains("issue_number")) {
                    return "Duplicate procurement or inventory reference number already exists";
                }
                if (lower.contains("uk_lead_") || lower.contains("uk_sales_contact_")) {
                    return "Duplicate mobile number or email already exists";
                }
            }
            curr = curr.getCause();
        }
        return "Duplicate record already exists";
    }

    public static boolean isDuplicateConstraintViolation(Throwable ex) {
        Throwable curr = ex;
        while (curr != null) {
            String msg = curr.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase();
                if (lower.contains("duplicate entry") || lower.contains("unique constraint")
                        || lower.contains("uk_lead_") || lower.contains("uk_sales_contact_")) {
                    return true;
                }
            }
            if (curr instanceof SQLException sqlEx) {
                String state = sqlEx.getSQLState();
                int errCode = sqlEx.getErrorCode();
                if ("23505".equals(state) || errCode == 1062) {
                    return true;
                }
            }
            curr = curr.getCause();
        }
        return false;
    }

    @ExceptionHandler(SQLException.class)
    public ResponseEntity<ErrorResponse> sql(SQLException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "SQL error occurred"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    // -------- FILE / IO ----------
    @ExceptionHandler(IOException.class)
    public ResponseEntity<ErrorResponse> io(IOException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "I/O or hardware error"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(FileNotFoundException.class)
    public ResponseEntity<ErrorResponse> file(FileNotFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND,
                "Requested file not found"), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(EOFException.class)
    public ResponseEntity<ErrorResponse> eof(EOFException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST,
                "Unexpected end of input"), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> upload(MaxUploadSizeExceededException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.PAYLOAD_TOO_LARGE,
                "File size exceeds maximum limit"), HttpStatus.PAYLOAD_TOO_LARGE);
    }

    // -------- JAVA RUNTIME ----------
    @ExceptionHandler(NullPointerException.class)
    public ResponseEntity<ErrorResponse> npe(NullPointerException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Null pointer encountered"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> illegal(IllegalArgumentException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST,
                ex.getMessage()), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> illegalState(IllegalStateException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                ex.getMessage()), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    // -------- 409 CONFLICT (CRM DUPLICATE LEAD) ----------
    @ExceptionHandler(DuplicateLeadException.class)
    public ResponseEntity<Map<String, Object>> duplicateLead(DuplicateLeadException ex) {
        logLine(ex);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", HttpStatus.CONFLICT.value());
        body.put("message", ex.getMessage());
        if (ex.getDuplicateField() != null) {
            body.put("duplicateField", ex.getDuplicateField());
        }
        if (ex.getExistingLeadId() != null) {
            body.put("existingLeadId", ex.getExistingLeadId());
        }
        if (ex.getExistingLeadNumber() != null) {
            body.put("existingLeadNumber", ex.getExistingLeadNumber());
        }
        return new ResponseEntity<>(body, HttpStatus.CONFLICT);
    }

    // -------- SESSION LOCKING ----------
    @ExceptionHandler(ChargerBusyException.class)
    public ResponseEntity<ErrorResponse> chargerBusy(ChargerBusyException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.CONFLICT, ex.getMessage()), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(PessimisticLockException.class)
    public ResponseEntity<ErrorResponse> lockTimeout(PessimisticLockException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.CONFLICT,
                "Resource is currently being updated by another user. Please try again."), HttpStatus.CONFLICT);
    }

    // -------- AUTH INTERNAL ERROR ----------
    @ExceptionHandler(InternalAuthenticationServiceException.class)
    public ResponseEntity<ErrorResponse> authInternal(InternalAuthenticationServiceException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.UNAUTHORIZED,
                "Authentication failed: " + ex.getMessage()), HttpStatus.UNAUTHORIZED);
    }

    // -------- DOMAIN / BUSINESS EXCEPTIONS ----------

    @ExceptionHandler(SessionNotFoundException.class)
    public ResponseEntity<ErrorResponse> sessionNotFound(SessionNotFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND, ex.getMessage()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(ChargerNotFoundException.class)
    public ResponseEntity<ErrorResponse> chargerNotFound(ChargerNotFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND, ex.getMessage()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ErrorResponse> userNotFound(UserNotFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND, ex.getMessage()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(ReceiptNotFoundException.class)
    public ResponseEntity<ErrorResponse> receiptNotFound(ReceiptNotFoundException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.NOT_FOUND, ex.getMessage()), HttpStatus.NOT_FOUND);
    }

    @ExceptionHandler(InsufficientBalanceException.class)
    public ResponseEntity<ErrorResponse> insufficientBalance(InsufficientBalanceException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.PAYMENT_REQUIRED, ex.getMessage()), HttpStatus.PAYMENT_REQUIRED);
    }

    @ExceptionHandler(InvalidReceiptStateException.class)
    public ResponseEntity<ErrorResponse> invalidReceipt(InvalidReceiptStateException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.CONFLICT, ex.getMessage()), HttpStatus.CONFLICT);
    }

    @ExceptionHandler(UnauthorizedSessionAccessException.class)
    public ResponseEntity<ErrorResponse> unauthorizedSession(UnauthorizedSessionAccessException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.FORBIDDEN, ex.getMessage()), HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(ChargerOfflineException.class)
    public ResponseEntity<ErrorResponse> chargerOffline(ChargerOfflineException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage()), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @ExceptionHandler(StationUnderMaintenanceException.class)
    public ResponseEntity<ErrorResponse> stationUnderMaintenance(StationUnderMaintenanceException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage()), HttpStatus.SERVICE_UNAVAILABLE);
    }

    @ExceptionHandler(SlotReservedException.class)
    public ResponseEntity<ErrorResponse> slotReserved(SlotReservedException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.FORBIDDEN, ex.getMessage()), HttpStatus.FORBIDDEN);
    }

    @ExceptionHandler(RFIDCardException.class)
    public ResponseEntity<ErrorResponse> rfidCard(RFIDCardException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST, ex.getMessage()), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(InvalidExcelFileException.class)
    public ResponseEntity<ErrorResponse> invalidExcel(InvalidExcelFileException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.BAD_REQUEST, ex.getMessage()), HttpStatus.BAD_REQUEST);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ErrorResponse> runtime(RuntimeException ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Runtime error"), HttpStatus.INTERNAL_SERVER_ERROR);
    }

    // -------- GENERIC ----------
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> general(Exception ex) {
        logLine(ex);
        return new ResponseEntity<>(build(HttpStatus.INTERNAL_SERVER_ERROR,
                "Internal server error"), HttpStatus.INTERNAL_SERVER_ERROR);
    }
}
