package com.pctheone.money_flow.services.agent;

import com.pctheone.money_flow.dto.CaptureResponseDTO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

//---- One agent turn: who is asking, what day it is for them, and what the tools changed (shown in the PWA with undo).
public final class AgentContext {

    private final Integer ownerId;
    private final LocalDate today;
    //---- What the owner really said this turn (and in their previous message, for "sim" after a confirmation
    //---- question). Amounts the agent registers must come from here, never only from the model's own words.
    private final List<String> ownerWords;
    private final List<CaptureResponseDTO.Transaction> registered = new ArrayList<>();
    private boolean untrustedTextSeen;

    public AgentContext(Integer ownerId, LocalDate today) {
        this(ownerId, today, List.of());
    }

    public AgentContext(Integer ownerId, LocalDate today, List<String> ownerWords) {
        this.ownerId = ownerId;
        this.today = today;
        this.ownerWords = List.copyOf(ownerWords);
    }

    public List<String> ownerWords() {
        return ownerWords;
    }

    public Integer ownerId() {
        return ownerId;
    }

    public LocalDate today() {
        return today;
    }

    public List<CaptureResponseDTO.Transaction> registered() {
        return registered;
    }

    public boolean untrustedTextSeen() {
        return untrustedTextSeen;
    }

    void markUntrustedTextSeen() {
        untrustedTextSeen = true;
    }
}
