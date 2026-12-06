package com.pctheone.money_flow.services.ai;

import com.openai.client.OpenAIClient;
import com.openai.core.RequestOptions;
import com.openai.models.ResponsesModel;
import com.openai.models.audio.transcriptions.TranscriptionCreateParams;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.services.blocking.AudioService;
import com.openai.services.blocking.ResponseService;
import com.openai.services.blocking.audio.TranscriptionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;

//---- The one choke point for OpenAI (guardrails P0). The app's OpenAIClient bean is this wrapper, so every feature
//---- that calls responses().create(...) or audio().transcriptions().create(...) - the agent, capture, the receipt
//---- reader and the statement reader included - goes through the same checks without knowing about them:
//----  - nothing is sent while AI is paused (kill switch or daily budget reached);
//----  - store(false): OpenAI does not keep the response (no 30-day storage of prompts with financial data);
//----  - safety_identifier: a hash of the owner id, so OpenAI can point at an abusive account without getting PII;
//----  - a timeout per feature, so a slow call can't hold a request thread for minutes;
//----  - one ai_usage row per call (owner, feature, model, tokens, estimated cost), success or failure.
//---- Owner and feature come from the current request (token principal and path); other services are passed through.
public final class GuardedOpenAIClient {

    private GuardedOpenAIClient() {}

    public static OpenAIClient wrap(OpenAIClient delegate, AiUsageService usage) {
        return proxy(OpenAIClient.class, delegate, (method, args) -> switch (method.getName()) {
            case "responses" -> proxy(ResponseService.class, delegate.responses(), (m, a) -> guardResponses(delegate.responses(), m, a, usage));
            case "audio" -> proxy(AudioService.class, delegate.audio(), (m, a) -> "transcriptions".equals(m.getName())
                    ? proxy(TranscriptionService.class, delegate.audio().transcriptions(), (tm, ta) -> guardTranscriptions(delegate.audio().transcriptions(), tm, ta, usage))
                    : invoke(delegate.audio(), m, a));
            default -> invoke(delegate, method, args);
        });
    }

    private static Object guardResponses(ResponseService target, Method method, Object[] args, AiUsageService usage) throws Throwable {
        if (!"create".equals(method.getName()) || args == null || args.length == 0 || !(args[0] instanceof ResponseCreateParams params))
            return invoke(target, method, args);
        Integer ownerId = currentOwner();
        AiFeature feature = currentFeature();
        usage.ensureAvailable();
        ResponseCreateParams.Builder guarded = params.toBuilder().store(false);
        if (ownerId != null && params.safetyIdentifier().isEmpty())
            guarded.safetyIdentifier(safetyIdentifier(ownerId));
        RequestOptions options = options(args, feature);
        String requestedModel = params.model().map(GuardedOpenAIClient::modelName).orElse("unknown");
        long start = System.nanoTime();
        try {
            Response response = target.create(guarded.build(), options);
            long input = response.usage().map(u -> u.inputTokens()).orElse(0L);
            long output = response.usage().map(u -> u.outputTokens()).orElse(0L);
            String model = modelName(response.model());
            usage.record(new AiUsageService.Usage(ownerId, feature, model, input, output, usage.tokenCost(model, input, output), elapsed(start), true));
            return response;
        } catch (RuntimeException e) {
            usage.record(new AiUsageService.Usage(ownerId, feature, requestedModel, 0, 0, java.math.BigDecimal.ZERO, elapsed(start), false));
            throw e;
        }
    }

    private static Object guardTranscriptions(TranscriptionService target, Method method, Object[] args, AiUsageService usage) throws Throwable {
        if (!"create".equals(method.getName()) || args == null || args.length == 0 || !(args[0] instanceof TranscriptionCreateParams params))
            return invoke(target, method, args);
        Integer ownerId = currentOwner();
        usage.ensureAvailable();
        String model = params.model().asString();
        long start = System.nanoTime();
        try {
            Object result = target.create(params, options(args, AiFeature.TRANSCRIPTION));
            usage.record(new AiUsageService.Usage(ownerId, AiFeature.TRANSCRIPTION, model, 0, 0, usage.transcriptionCost(), elapsed(start), true));
            return result;
        } catch (RuntimeException e) {
            usage.record(new AiUsageService.Usage(ownerId, AiFeature.TRANSCRIPTION, model, 0, 0, java.math.BigDecimal.ZERO, elapsed(start), false));
            throw e;
        }
    }

    //---- Statements are long PDFs with up to 16k output tokens; everything else answers in seconds.
    static Duration timeoutFor(AiFeature feature) {
        return switch (feature) {
            case AGENT, CAPTURE, TRANSCRIPTION -> Duration.ofSeconds(30);
            case RECEIPT -> Duration.ofSeconds(60);
            case STATEMENT -> Duration.ofSeconds(180);
            case OTHER -> Duration.ofSeconds(60);
        };
    }

    //---- The caller's own options win; otherwise the feature's timeout.
    private static RequestOptions options(Object[] args, AiFeature feature) {
        if (args.length > 1 && args[1] instanceof RequestOptions given && given != RequestOptions.none())
            return given;
        return RequestOptions.builder().timeout(timeoutFor(feature)).build();
    }

    static String safetyIdentifier(Integer ownerId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(("money-flow-owner:" + ownerId).getBytes(StandardCharsets.UTF_8));
            return "mf_" + HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String modelName(ResponsesModel model) {
        if (model == null)
            return "unknown";
        return model.string()
                .or(() -> model.chat().map(chat -> chat.asString()))
                .or(() -> model.only().map(only -> only.asString()))
                .orElse("unknown");
    }

    static Integer currentOwner() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof Integer ownerId ? ownerId : null;
    }

    static AiFeature currentFeature() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            HttpServletRequest request = servlet.getRequest();
            return AiFeature.fromPath(request.getRequestURI());
        }
        return AiFeature.OTHER;
    }

    private static long elapsed(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    @FunctionalInterface
    private interface Handler {
        Object handle(Method method, Object[] args) throws Throwable;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, T target, Handler handler) {
        InvocationHandler invocationHandler = (proxy, method, args) -> {
            if (method.getDeclaringClass() == Object.class)
                return switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "Guarded(" + target + ")";
                    default -> invoke(target, method, args);
                };
            return handler.handle(method, args);
        };
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, invocationHandler);
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
