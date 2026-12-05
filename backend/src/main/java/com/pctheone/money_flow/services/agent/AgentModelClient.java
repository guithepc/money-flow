package com.pctheone.money_flow.services.agent;

import com.openai.client.OpenAIClient;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

//---- The one OpenAI call of the agent loop, behind a seam so tests can script the model's answers.
@Service
public class AgentModelClient {

    @Lazy
    @Autowired
    OpenAIClient openAIClient;

    public Response create(ResponseCreateParams params) {
        return openAIClient.responses().create(params);
    }
}
