package com.pctheone.money_flow.dto;

import java.util.List;

//---- What the PWA gets back from the voice agent. status: ANSWERED, NOT_UNDERSTOOD (empty transcription),
//---- LIMIT_REACHED, or INTERRUPTED (OpenAI failed after something was registered: no answer, transactions kept). transactions: what this message registered, each with an id for Undo.
public record AgentResponseDTO(
        String status,
        String transcription,
        String answer,
        List<CaptureResponseDTO.Transaction> transactions,
        Integer remainingToday) {
}
