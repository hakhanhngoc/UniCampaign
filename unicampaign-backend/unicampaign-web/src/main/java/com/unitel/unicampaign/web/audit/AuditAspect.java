package com.unitel.unicampaign.web.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.unitel.unicampaign.api.common.ApiResponse;
import com.unitel.unicampaign.api.common.ClientInfos;
import com.unitel.unicampaign.api.common.CurrentUser;
import com.unitel.unicampaign.api.common.WorkspaceContext;
import com.unitel.unicampaign.domain.audit.AuditStatus;
import com.unitel.unicampaign.domain.audit.AuditWriter;
import com.unitel.unicampaign.domain.audit.Auditable;
import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.web.advice.GlobalExceptionHandler;
import com.unitel.unicampaign.web.filter.RequestIdFilter;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.MDC;
import org.springframework.context.expression.MethodBasedEvaluationContext;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.Ordered;
import org.springframework.core.ParameterNameDiscoverer;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.InputStreamSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.expression.EvaluationContext;
import org.springframework.expression.Expression;
import org.springframework.expression.ExpressionParser;
import org.springframework.expression.spel.standard.SpelExpressionParser;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.BindingResult;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * AOP {@code @Around @Auditable} (adapt từ BOC AuditAspect): resolve actor / entityId / workspaceId / summary bằng
 * SpEL, dựng detailJson (tham số + kết quả, đã che password/token/secret/ticket), rồi {@link AuditWriter#writeAsync}
 * — không block request. Lỗi trong aspect chỉ log warn, không ảnh hưởng response.
 *
 * <p>QA DEV-001: ghi cả thao tác thất bại. Method ném exception → ghi một bản ghi FAILED kèm {@code errorCode} =
 * statusCode client nhận (UniCampaignException → mã của nó, từ chối quyền → FORBIDDEN, …), rồi ném lại exception
 * nguyên vẹn. {@link #ORDER} nằm giữa {@code ExposeInvocationInterceptor} ({@code HIGHEST_PRECEDENCE + 1}, phải chạy
 * trước để bind tham số {@code @annotation(auditable)}) và interceptor {@code @PreAuthorize}
 * ({@code HIGHEST_PRECEDENCE + 200}) — aspect bọc NGOÀI kiểm tra quyền nên request bị 403 / {@code @perm} trả 400
 * cũng được ghi (xem AuditAspectOrderTest).
 * Lỗi {@code @Valid} (400 trước khi vào method) không đi qua proxy nên không ghi.
 */
@Aspect
@Component
@Order(AuditAspect.ORDER)
@RequiredArgsConstructor
@Slf4j
public class AuditAspect {

    static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    static final String MASK = "***";
    static final int MAX_DETAIL = 8000;
    private static final Pattern SENSITIVE = Pattern.compile("(?i).*(password|token|secret|ticket).*");
    private static final ExpressionParser PARSER = new SpelExpressionParser();
    private static final ParameterNameDiscoverer NAMES = new DefaultParameterNameDiscoverer();

    private final AuditWriter auditWriter;
    private final ObjectMapper objectMapper;
    private final Map<String, Expression> expressionCache = new ConcurrentHashMap<>();

    @Around("@annotation(auditable)")
    public Object intercept(ProceedingJoinPoint jp, Auditable auditable) throws Throwable {
        Object result;
        try {
            result = jp.proceed();
        } catch (Throwable ex) {
            record(jp, auditable, null, ex);
            throw ex;
        }
        record(jp, auditable, result, null);
        return result;
    }

    private void record(ProceedingJoinPoint jp, Auditable auditable, Object result, Throwable error) {
        try {
            Method method = ((MethodSignature) jp.getSignature()).getMethod();
            HttpServletRequest req = currentRequest();
            AuditWriter.AuditEvent ev = buildEvent(method, jp.getArgs(), auditable, result, error,
                    CurrentUser.orNull(),
                    req == null ? null : parseLong(req.getHeader(WorkspaceContext.HEADER)),
                    req == null ? null : ClientInfos.clientIp(req),
                    req == null ? null : req.getHeader("User-Agent"),
                    MDC.get(RequestIdFilter.MDC_KEY));
            auditWriter.writeAsync(ev);
        } catch (Exception e) {
            log.warn("[AUDIT] aspect post-process failed: {}", e.getMessage());
        }
    }

    /** Bản ghi thao tác thành công. */
    AuditWriter.AuditEvent buildEvent(Method method, Object[] args, Auditable ann, Object result,
                                      AuthUser currentUser, Long workspaceHeader,
                                      String ip, String userAgent, String requestId) {
        return buildEvent(method, args, ann, result, null, currentUser, workspaceHeader, ip, userAgent, requestId);
    }

    /** {@code error} khác null → bản ghi FAILED ({@code #result} = null trong SpEL). */
    AuditWriter.AuditEvent buildEvent(Method method, Object[] args, Auditable ann, Object result, Throwable error,
                                      AuthUser currentUser, Long workspaceHeader,
                                      String ip, String userAgent, String requestId) {
        boolean failed = error != null;
        Object data = failed ? null : unwrap(result);
        MethodBasedEvaluationContext ctx = new MethodBasedEvaluationContext(null, method, args, NAMES);
        ctx.setVariable("result", data);
        ctx.setVariable("currentUser", currentUser);
        ctx.setVariable("workspaceHeader", workspaceHeader);

        String actionType = firstNonBlank(asString(eval(ann.actionTypeExpr(), ctx, failed)), ann.actionType());
        String actor = firstNonBlank(asString(eval(ann.actor(), ctx, failed)),
                currentUser == null ? "anonymous" : currentUser.username());
        Long actorId = asLong(eval(ann.actorId(), ctx, failed));
        if (actorId == null && currentUser != null && ann.actor().isBlank()) {
            actorId = currentUser.id();
        }
        String entityId = ann.entityId().isBlank() ? reflectId(data) : asString(eval(ann.entityId(), ctx, failed));
        Long workspaceId = asLong(eval(ann.workspaceId(), ctx, failed));
        String summary = asString(eval(ann.summary(), ctx, failed));

        return new AuditWriter.AuditEvent(actor, actorId, actionType, ann.entityType(), entityId, workspaceId,
                summary, detailJson(method, args, data, result), ip, userAgent, requestId, Instant.now(),
                failed ? AuditStatus.FAILED : AuditStatus.SUCCESS, failed ? errorCodeOf(error) : null);
    }

    /**
     * statusCode client nhận cho exception này — khớp GlobalExceptionHandler / EnvelopeAuthHandler.
     * Không phân loại được → INTERNAL_ERROR.
     */
    static String errorCodeOf(Throwable ex) {
        ErrorCode code;
        if (ex instanceof UniCampaignException u) {
            code = u.getCode();
        } else if (ex instanceof AccessDeniedException) {
            code = ErrorCode.FORBIDDEN;
        } else if (ex instanceof AuthenticationException) {
            code = ErrorCode.UNAUTHORIZED;
        } else if (ex instanceof jakarta.validation.ConstraintViolationException) {
            code = ErrorCode.VALIDATION_ERROR;
        } else if (ex instanceof DataIntegrityViolationException || ex instanceof OptimisticLockingFailureException) {
            code = ErrorCode.CONFLICT;
        } else if (ex instanceof CannotCreateTransactionException || ex instanceof DataAccessResourceFailureException
                || GlobalExceptionHandler.isDbConnectionFailure(ex)) {
            code = ErrorCode.DB_UNAVAILABLE;
        } else {
            code = ErrorCode.INTERNAL_ERROR;
        }
        return code.name();
    }

    /** {@code quiet}: thao tác thất bại — biểu thức dùng {@code #result} lỗi là bình thường, chỉ log debug. */
    private Object eval(String expr, EvaluationContext ctx, boolean quiet) {
        if (expr == null || expr.isBlank()) {
            return null;
        }
        try {
            return expressionCache.computeIfAbsent(expr, PARSER::parseExpression).getValue(ctx);
        } catch (Exception e) {
            if (quiet) {
                log.debug("[AUDIT] SpEL (thao tác thất bại) '{}': {}", expr, e.getMessage());
            } else {
                log.warn("[AUDIT] SpEL lỗi '{}': {}", expr, e.getMessage());
            }
            return null;
        }
    }

    /** {"params": {...}, "result": ...} — đã che field nhạy cảm, cắt ≤ {@value #MAX_DETAIL} ký tự. */
    String detailJson(Method method, Object[] args, Object data, Object rawResult) {
        try {
            Map<String, Object> params = new LinkedHashMap<>();
            String[] names = NAMES.getParameterNames(method);
            for (int i = 0; i < args.length; i++) {
                Object a = args[i];
                if (a == null || a instanceof ServletRequest || a instanceof ServletResponse
                        || a instanceof BindingResult || a instanceof InputStreamSource || a instanceof byte[]) {
                    continue;
                }
                params.put(names != null && i < names.length ? names[i] : "arg" + i, a);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("params", params);
            if (data != null && !(rawResult instanceof ResponseEntity<?>) && !(data instanceof byte[])) {
                detail.put("result", data);
            }
            JsonNode tree = objectMapper.valueToTree(detail);
            mask(tree);
            String json = objectMapper.writeValueAsString(tree);
            return json.length() > MAX_DETAIL ? json.substring(0, MAX_DETAIL) : json;
        } catch (Exception e) {
            return "{\"error\":\"serialization-failed\"}";
        }
    }

    static void mask(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (SENSITIVE.matcher(e.getKey()).matches() && !e.getValue().isNull()) {
                    e.setValue(TextNode.valueOf(MASK));
                } else {
                    mask(e.getValue());
                }
            }
        } else if (node instanceof ArrayNode arr) {
            arr.forEach(AuditAspect::mask);
        }
    }

    private static Object unwrap(Object result) {
        if (result instanceof ApiResponse<?> r) {
            return r.data();
        }
        if (result instanceof ResponseEntity<?> re) {
            Object body = re.getBody();
            return body instanceof ApiResponse<?> r ? r.data() : null;
        }
        return result;
    }

    private static String reflectId(Object data) {
        if (data == null) {
            return null;
        }
        for (String name : new String[]{"id", "getId"}) {
            try {
                Object v = data.getClass().getMethod(name).invoke(data);
                if (v != null) {
                    return v.toString();
                }
            } catch (ReflectiveOperationException ignored) {
                // không có accessor id — bỏ qua
            }
        }
        return null;
    }

    private static HttpServletRequest currentRequest() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes sra) {
            return sra.getRequest();
        }
        return null;
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    private static String asString(Object o) {
        return o == null ? null : o.toString();
    }

    private static Long asLong(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        return o == null ? null : parseLong(o.toString());
    }

    private static Long parseLong(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
