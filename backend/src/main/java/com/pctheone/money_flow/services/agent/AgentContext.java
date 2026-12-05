package com.pctheone.money_flow.services.agent;

import com.pctheone.money_flow.dto.CaptureResponseDTO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

//---- One agent turn: who is asking, what day it is for them, and what the tools changed (shown in the PWA with undo).
public final class AgentContext {

    private final Integer ownerId;
    private final LocalDate today;
    private final List<CaptureResponseDTO.Transaction> registered = new ArrayList<>();
    private boolean untrustedTextSeen;

    public AgentContext(Integer ownerId, LocalDate today) {
        this.ownerId = ownerId;
        this.today = today;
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
