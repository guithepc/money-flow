package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.dto.AgentResponseDTO;
import com.pctheone.money_flow.services.WebOnboardingService;
import com.pctheone.money_flow.services.agent.AgentService;
import com.pctheone.money_flow.services.ai.AiPausedException;
import com.pctheone.money_flow.services.agent.AgentService.Turn;
import com.pctheone.money_flow.services.capture.VoiceTranscriptionService;
import com.pctheone.money_flow.services.capture.VoiceUsageService;
import com.pctheone.money_flow.utils.Json;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

//---- The voice agent's way in (PCT-116): a question or a statement, typed or recorded. Same daily limits as capture.
@RestController
@RequestMapping("/api/agent")
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);

    static final int MAX_TEXT_LENGTH = 500;

    public record AgentTextRequest(String text, List<Turn> history, String today, String language) {}

    @Autowired
    AgentService agentService;

    @Autowired
    VoiceTranscriptionService voiceTranscriptionService;

    @Autowired
    VoiceUsageService voiceUsageService;

    @Autowired
    WebOnboardingService webOnboardingService;

    @Autowired
    Clock clock;

    @PostMapping("/text")
    public ResponseEntity<AgentResponseDTO> text(@RequestBody AgentTextRequest request) {
        Integer ownerId = ownerId();
        String text = request == null || request.text() == null ? "" : request.text().trim();
        if (text.isEmpty() || text.length() > MAX_TEXT_LENGTH)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Text must have between 1 and " + MAX_TEXT_LENGTH + " characters");
        log.info("Agent text received from owner {} ({} chars).", ownerId, text.length());

        VoiceUsageService.Quota quota = voiceUsageService.consumeText(ownerId);
        if (!quota.allowed())
            return limitReached();
        return ResponseEntity.ok(ask(ownerId, text, null, request.history(), request.today(), request.language(), quota.remaining()));
    }

    @PostMapping("/voice")
    public ResponseEntity<AgentResponseDTO> voice(@RequestParam("audio") MultipartFile audio,
                                                  @RequestParam(value = "history", required = false) String history,
                                                  @RequestParam(value = "today", required = false) String today,
                                                  @RequestParam(value = "language", required = false) String language) throws IOException {
        Integer ownerId = ownerId();
        if (audio.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Audio is empty");
        String extension = CaptureController.extensionOf(audio.getContentType())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported audio format"));
        log.info("Agent voice received from owner {} ({} bytes, {}).", ownerId, audio.getSize(), extension);

        //---- Counted before transcribing: over the daily limit, OpenAI is never called.
        VoiceUsageService.Quota quota = voiceUsageService.consume(ownerId);
        if (!quota.allowed())
            return limitReached();
        String transcription;
        try {
            transcription = voiceTranscriptionService.transcribe(audio.getBytes(), extension);
        } catch (IOException e) {
            throw unavailable(e);
        }
        if (transcription == null || transcription.isBlank())
            return ResponseEntity.ok(new AgentResponseDTO("NOT_UNDERSTOOD", "", null, List.of(), quota.remaining()));
        return ResponseEntity.ok(ask(ownerId, transcription.trim(), transcription.trim(), parseHistory(history), today, language, quota.remaining()));
    }

    private AgentResponseDTO ask(Integer ownerId, String message, String transcription, List<Turn> history, String today,
                                 String language, int remaining) {
        AgentService.Reply reply;
        try {
            reply = agentService.ask(ownerId, message, history, today(today), language);
        } catch (AiPausedException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw unavailable(e);
        }
        //---- The first transaction registered during onboarding finishes it, as in capture.
        if (!reply.registered().isEmpty())
            webOnboardingService.transactionRegistered(ownerId);
        return new AgentResponseDTO(reply.interrupted() ? "INTERRUPTED" : "ANSWERED", transcription, reply.answer(), reply.registered(), remaining);
    }

    //---- The phone's own date (near midnight the server's day can differ); anything more than a day off is ignored.
    LocalDate today(String clientToday) {
        LocalDate serverToday = LocalDate.now(clock);
        if (clientToday == null || clientToday.isBlank())
            return serverToday;
        try {
            LocalDate parsed = LocalDate.parse(clientToday.trim());
            return Math.abs(parsed.toEpochDay() - serverToday.toEpochDay()) <= 1 ? parsed : serverToday;
        } catch (DateTimeParseException e) {
            return serverToday;
        }
    }

    static List<Turn> parseHistory(String history) {
        if (history == null || history.isBlank())
            return List.of();
        try {
            return Json.MAPPER.readValue(history, new TypeReference<List<Turn>>() {});
        } catch (JacksonException e) {
            return List.of();
        }
    }

    private static ResponseEntity<AgentResponseDTO> limitReached() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(new AgentResponseDTO("LIMIT_REACHED", null, null, List.of(), 0));
    }

    private static ResponseStatusException unavailable(Exception e) {
        log.error("Agent failed while calling OpenAI: {}", e.getClass().getSimpleName());
        return new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not process the message right now");
    }

    private static Integer ownerId() {
        return (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }
}
