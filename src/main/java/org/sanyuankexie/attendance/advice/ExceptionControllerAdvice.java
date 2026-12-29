package org.sanyuankexie.attendance.advice;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.sanyuankexie.attendance.common.api.ResultVO;
import org.sanyuankexie.attendance.common.exception.CExceptionEnum;
import org.sanyuankexie.attendance.common.exception.ServiceException;
import org.sanyuankexie.attendance.common.helper.ResultHelper;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
@Slf4j
public class ExceptionControllerAdvice {

    @ExceptionHandler(ServiceException.class)
    public ResponseEntity<ResultVO<Object>> customExceptionHandler(ServiceException e) {
        log.warn("Service exception [{}]: {}", e.getCode(), e.getMsg());
        HttpStatus status = switch (e.getCode()) {
            case -403 -> HttpStatus.FORBIDDEN;
            case -401 -> HttpStatus.UNAUTHORIZED;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(status).body(ResultHelper.error(e.getCode(), e.getMsg()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultVO<Object> methodArgumentNotValidHandler(MethodArgumentNotValidException e) {
        String message = extractFirstFieldError(e);
        log.warn("Validation failed: {}", message);
        return ResultHelper.error(CExceptionEnum.INVALID_PARAM.getCode(), message);
    }

    @ExceptionHandler(BindException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultVO<Object> bindExceptionHandler(BindException e) {
        String message = extractFirstFieldError(e);
        log.warn("Request binding failed: {}", message);
        return ResultHelper.error(CExceptionEnum.INVALID_PARAM.getCode(), message);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultVO<Object> missingParamHandler(MissingServletRequestParameterException e) {
        String message = "缺少必要参数: " + e.getParameterName();
        log.warn("Missing request parameter: {}", e.getParameterName());
        return ResultHelper.error(CExceptionEnum.INVALID_PARAM.getCode(), message);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultVO<Object> constraintViolationHandler(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .map(ConstraintViolation::getMessage)
                .findFirst()
                .orElse(CExceptionEnum.INVALID_PARAM.getMsg());
        log.warn("Constraint violation: {}", message);
        return ResultHelper.error(CExceptionEnum.INVALID_PARAM.getCode(), message);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestPartException.class,
            ServletRequestBindingException.class
    })
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ResultVO<Object> badRequestHandler(Exception e) {
        log.warn("Malformed request: {}", e.getMessage());
        return ResultHelper.error(CExceptionEnum.INVALID_PARAM.getCode(), CExceptionEnum.INVALID_PARAM.getMsg());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ResultVO<Object> notFoundHandler(Exception e) {
        log.warn("Resource not found: {}", e.getMessage());
        return ResultHelper.error(-HttpStatus.NOT_FOUND.value(), "资源不存在");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ResultVO<Object>> methodNotSupportedHandler(HttpRequestMethodNotSupportedException e) {
        log.warn("Method not allowed: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .headers(e.getHeaders())
                .body(ResultHelper.error(-HttpStatus.METHOD_NOT_ALLOWED.value(), "不支持的请求方法"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public ResultVO<Object> maxUploadSizeExceededHandler(MaxUploadSizeExceededException e) {
        log.warn("Upload size exceeded: {}", e.getMessage());
        return ResultHelper.error(-HttpStatus.PAYLOAD_TOO_LARGE.value(), "上传文件大小超过限制");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ResultVO<Object>> mediaTypeNotSupportedHandler(HttpMediaTypeNotSupportedException e) {
        log.warn("Unsupported media type: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE)
                .headers(e.getHeaders())
                .body(ResultHelper.error(-HttpStatus.UNSUPPORTED_MEDIA_TYPE.value(), "不支持的媒体类型"));
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ResultVO<Object>> mediaTypeNotAcceptableHandler(HttpMediaTypeNotAcceptableException e) {
        log.warn("Not acceptable media type: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE)
                .headers(e.getHeaders())
                .body(ResultHelper.error(-HttpStatus.NOT_ACCEPTABLE.value(), "不支持的响应类型"));
    }

    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ResultVO<Object>> errorResponseExceptionHandler(ErrorResponseException e) {
        HttpStatusCode statusCode = e.getStatusCode();
        int statusValue = statusCode.value();
        String detail = e.getBody().getDetail();
        String message = (detail != null && !detail.isBlank()) ? detail : e.getMessage();
        if (statusCode.is5xxServerError()) {
            log.error("Error response exception [{}]: {}", statusValue, message, e);
            message = CExceptionEnum.UNKNOWN.getMsg();
        } else {
            log.warn("Error response exception [{}]: {}", statusValue, message);
            if (message == null || message.isBlank()) {
                message = CExceptionEnum.INVALID_PARAM.getMsg();
            }
        }
        return ResponseEntity.status(statusCode)
                .headers(e.getHeaders())
                .body(ResultHelper.error(-statusValue, message));
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ResultVO<Object> exceptionHandler(Exception e) {
        log.error("Unhandled exception", e);
        return ResultHelper.error(CExceptionEnum.UNKNOWN.getCode(), CExceptionEnum.UNKNOWN.getMsg());
    }

    private String extractFirstFieldError(BindException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        if (fieldError != null && fieldError.getDefaultMessage() != null && !fieldError.getDefaultMessage().isBlank()) {
            return fieldError.getDefaultMessage();
        }
        return CExceptionEnum.INVALID_PARAM.getMsg();
    }
}
