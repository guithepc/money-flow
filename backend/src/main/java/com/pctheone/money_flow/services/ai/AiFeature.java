package com.pctheone.money_flow.services.ai;

import java.util.Optional;

//---- Which part of the app paid for an OpenAI call, read from the request path so callers don't have to say it.
public enum AiFeature {
    AGENT, CAPTURE, TRANSCRIPTION, RECEIPT, STATEMENT, OTHER;

    public static AiFeature fromPath(String path) {
        if (path == null)
            return OTHER;
        if (path.startsWith("/api/agent"))
            return AGENT;
        if (path.startsWith("/api/capture"))
            return CAPTURE;
        if (path.startsWith("/api/portfolio"))
            return RECEIPT;
        if (path.startsWith("/api/imports"))
            return STATEMENT;
        return OTHER;
    }

    //---- Paths whose requests may call OpenAI: limited per IP and closed while AI is paused.
    public static Optional<AiFeature> paidRoute(String method, String path) {
        if (!"POST".equalsIgnoreCase(method) || path == null)
            return Optional.empty();
        if (path.startsWith("/api/agent/") || path.startsWith("/api/capture/"))
            return Optional.of(fromPath(path));
        if (path.equals("/api/portfolio/operations/receipt"))
            return Optional.of(RECEIPT);
        if (path.equals("/api/imports") || path.equals("/api/imports/"))
            return Optional.of(STATEMENT);
        return Optional.empty();
    }
}
