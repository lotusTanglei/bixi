package com.lotus.bixi.common.mq.reliable;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lotus.bixi.common.core.context.TenantContextHolder;
import jakarta.servlet.http.HttpServletRequest;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MultipartFile;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.Arrays;
import java.util.HexFormat;

/** Applies the shared idempotency protocol to explicitly marked HTTP writes. */
@Aspect
@Order(Ordered.LOWEST_PRECEDENCE - 100)
public final class IdempotencyAspect {

    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String ACTOR_KEY_PREFIX = "actor:";

    private final IdempotencyExecutor executor;
    private final ObjectMapper objectMapper;

    public IdempotencyAspect(IdempotencyExecutor executor, ObjectMapper objectMapper) {
        this.executor = executor;
        this.objectMapper = objectMapper;
    }

    @Around("@annotation(com.lotus.bixi.common.mq.reliable.Idempotent)")
    public Object execute(ProceedingJoinPoint point) throws Throwable {
        String key = requestKey();
        if (key == null) return point.proceed();

        Method method = ((MethodSignature) point.getSignature()).getMethod();
        String className = method.getDeclaringClass().getName();
        if (className.startsWith("com.lotus.bixi.workflow.")
                || Arrays.stream(point.getArgs()).anyMatch(MultipartFile.class::isInstance)) {
            return point.proceed();
        }
        Idempotent annotation = method.getAnnotation(Idempotent.class);
        Long tenantId = TenantContextHolder.get();
        if (tenantId == null) throw new IllegalArgumentException("tenant_required");

        JavaType resultType = objectMapper.getTypeFactory().constructType(method.getGenericReturnType());
        String scope = annotation == null
                ? "http." + method.getDeclaringClass().getSimpleName() + "." + method.getName()
                : annotation.scope();
        return executor.execute(tenantId, scope, key, Arrays.asList(point.getArgs()), resultType,
                () -> proceed(point));
    }

    private Object proceed(ProceedingJoinPoint point) throws Exception {
        try {
            return point.proceed();
        }
        catch (Throwable failure) {
            if (failure instanceof Exception exception) throw exception;
            if (failure instanceof Error error) throw error;
            throw new IllegalStateException(failure);
        }
    }

    private String requestKey() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) return null;
        HttpServletRequest request = servletAttributes.getRequest();
        String key = request.getHeader(IDEMPOTENCY_KEY);
        if (key == null || key.isBlank()) return null;
        // A replay must never let one authenticated caller receive another caller's stored
        // response: this advice runs before @PreAuthorize, so the idempotency key itself is
        // scoped to the caller identity. Hash the actor material so the stored key stays a
        // bounded printable-ASCII value accepted by the store's 191-character key contract.
        String actor = actorMaterial(request);
        if (actor == null) return key;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((actor + "\n" + key).getBytes(StandardCharsets.UTF_8));
            return ACTOR_KEY_PREFIX + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String actorMaterial(HttpServletRequest request) {
        Principal principal = request.getUserPrincipal();
        if (principal != null && principal.getName() != null && !principal.getName().isBlank()) {
            return "principal:" + principal.getName();
        }
        String authorization = request.getHeader("Authorization");
        if (authorization != null && !authorization.isBlank()) {
            return "authorization:" + authorization;
        }
        return null;
    }
}
