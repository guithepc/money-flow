package com.pctheone.money_flow.services.agent;

import tools.jackson.databind.JsonNode;

import java.util.Map;

//---- One action the voice agent can take. The owner always comes from the context (the token), never from the
//---- arguments the model sends: a tool must not accept an owner, an account id or a transaction id from the model.
public interface AgentTool {

    String name();

    String description();

    //---- JSON schema of the arguments (strict mode: every property listed in "required", nullable ones typed
    //---- ["string", "null"], additionalProperties false).
    Map<String, Object> parameters();

    //---- The result goes back to the model as JSON text. Errors the model can explain are returned, not thrown.
    Object execute(JsonNode arguments, AgentContext context);

    //---- Changes the owner's data (registers, creates).
    default boolean writes() {
        return false;
    }

    //---- Returns free text the owner did not type in this message (transaction descriptions, and with statement
    //---- import, merchant names from the bank). After such a result, write tools are refused for the rest of the
    //---- turn, so text planted in a description can't make the model write on its own.
    default boolean returnsUntrustedText() {
        return false;
    }
}
