package com.pctheone.money_flow.services.agent;

import com.pctheone.money_flow.dto.CaptureResponseDTO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

//---- One agent turn: who is asking, what day it is for them, and what the tools changed (shown in the PWA with undo).
public record AgentContext(Integer ownerId, LocalDate today, List<CaptureResponseDTO.Transaction> registered) {

    public AgentContext(Integer ownerId, LocalDate today) {
        this(ownerId, today, new ArrayList<>());
    }
}
