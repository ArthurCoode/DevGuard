package com.devguard.shared.web;

import com.devguard.auth.AuthExceptions.EmailAlreadyInUseException;
import com.devguard.auth.AuthExceptions.InvalidCredentialsException;
import com.devguard.auth.AuthExceptions.InvalidRefreshTokenException;
import com.devguard.auth.AuthExceptions.SessionNotFoundException;
import com.devguard.auth.AuthExceptions.TooManyLoginAttemptsException;
import com.devguard.event.ingest.IngestExceptions.EventRejectedException;
import com.devguard.event.ingest.IngestExceptions.InvalidApiKeyException;
import com.devguard.event.ingest.IngestExceptions.PayloadTooLargeException;
import com.devguard.integrity.source.CsvParser.CsvException;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.ForbiddenException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import com.devguard.shared.web.ApiExceptions.PlanLimitException;
import com.devguard.shared.web.ApiExceptions.TooManyRequestsException;
import com.devguard.shared.web.ApiExceptions.UnauthorizedException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "Um ou mais campos são inválidos.");
        problem.setTitle("Dados inválidos");
        problem.setProperty("errors", errors);
        return problem;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleUnreadableBody(HttpMessageNotReadableException ex) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST, "O corpo da requisição está ausente ou não é um JSON válido.");
        problem.setTitle("Requisição inválida");
        return problem;
    }

    @ExceptionHandler(EmailAlreadyInUseException.class)
    public ProblemDetail handleEmailInUse(EmailAlreadyInUseException ex) {
        return problem(HttpStatus.CONFLICT, "E-mail já cadastrado", ex.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ProblemDetail handleInvalidCredentials(InvalidCredentialsException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Falha na autenticação", ex.getMessage());
    }

    @ExceptionHandler(TooManyLoginAttemptsException.class)
    public ProblemDetail handleTooManyAttempts(TooManyLoginAttemptsException ex) {
        return problem(HttpStatus.TOO_MANY_REQUESTS, "Muitas tentativas", ex.getMessage());
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ProblemDetail handleInvalidRefreshToken(InvalidRefreshTokenException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Sessão inválida", ex.getMessage());
    }

    @ExceptionHandler(SessionNotFoundException.class)
    public ProblemDetail handleSessionNotFound(SessionNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Sessão não encontrada", ex.getMessage());
    }

    @ExceptionHandler(NotFoundException.class)
    public ProblemDetail handleNotFound(NotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Não encontrado", ex.getMessage());
    }

    @ExceptionHandler(ForbiddenException.class)
    public ProblemDetail handleForbidden(ForbiddenException ex) {
        return problem(HttpStatus.FORBIDDEN, "Permissão insuficiente", ex.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handleConflict(ConflictException ex) {
        return problem(HttpStatus.CONFLICT, "Conflito", ex.getMessage());
    }

    /** Um id inválido na URL é erro do cliente (400), não 500. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Parâmetro inválido",
                "O valor informado para '" + ex.getName() + "' não está no formato esperado.");
    }

    @ExceptionHandler(BadRequestException.class)
    public ProblemDetail handleBadRequest(BadRequestException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Requisição inválida", ex.getMessage());
    }

    @ExceptionHandler(InvalidApiKeyException.class)
    public ProblemDetail handleInvalidApiKey(InvalidApiKeyException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Chave de API inválida", ex.getMessage());
    }

    /** Todos os erros do evento de uma vez, para o integrador corrigir tudo numa rodada. */
    @ExceptionHandler(EventRejectedException.class)
    public ProblemDetail handleEventRejected(EventRejectedException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, ex.getMessage(),
                "O evento foi rejeitado e registrado em 'eventos rejeitados' do projeto.");
        problem.setProperty("errors", ex.getErrors());
        return problem;
    }

    @ExceptionHandler(PayloadTooLargeException.class)
    public ProblemDetail handlePayloadTooLarge(PayloadTooLargeException ex) {
        return problem(HttpStatus.CONTENT_TOO_LARGE, "Evento grande demais", ex.getMessage());
    }

    @ExceptionHandler(CsvException.class)
    public ProblemDetail handleCsv(CsvException ex) {
        return problem(HttpStatus.BAD_REQUEST, "CSV inválido", ex.getMessage());
    }

    /** Arquivo acima de spring.servlet.multipart.max-file-size. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        return problem(HttpStatus.CONTENT_TOO_LARGE, "Arquivo grande demais", "O arquivo passa do limite de 10 MB.");
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ProblemDetail handleUnauthorized(UnauthorizedException ex) {
        return problem(HttpStatus.UNAUTHORIZED, "Não autorizado", ex.getMessage());
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ProblemDetail> handleTooManyRequests(TooManyRequestsException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.retryAfterSeconds()))
                .body(problem(HttpStatus.TOO_MANY_REQUESTS, "Muitas requisições", ex.getMessage()));
    }

    @ExceptionHandler(PlanLimitException.class)
    public ProblemDetail handlePlanLimit(PlanLimitException ex) {
        ProblemDetail problem = problem(HttpStatus.PAYMENT_REQUIRED, "Limite do plano", ex.getMessage());
        problem.setProperty("limit", ex.limit());
        return problem;
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}
