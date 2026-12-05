package com.pctheone.money_flow.services.capture;

import com.openai.client.OpenAIClient;
import com.openai.models.audio.transcriptions.TranscriptionCreateParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

//---- Transcribes a voice note recorded and uploaded by the PWA with Whisper.
@Service
public class VoiceTranscriptionService {

    private static final Logger log = LoggerFactory.getLogger(VoiceTranscriptionService.class);

    @Lazy
    @Autowired
    OpenAIClient openAIClient;

    //---- The extension tells the API the format: Safari on iPhone records .mp4, Chrome .webm.
    public String transcribe(byte[] audio, String extension) throws IOException {
        Path tempFile = Files.createTempFile("voice_", extension);
        try {
            Files.write(tempFile, audio);

            log.info("Sending audio to Whisper for transcription");
            var result = openAIClient.audio().transcriptions().create(
                    TranscriptionCreateParams.builder()
                            .file(tempFile)
                            .model("gpt-transcribe")
                            .build());

            String transcription = result.asTranscription().text();
            log.info("Whisper transcription received ({} chars).", transcription == null ? 0 : transcription.length());
            return transcription;
        } finally {
            deleteTempFile(tempFile);
        }
    }

    private void deleteTempFile(Path tempFile){
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException e) {
            log.error("Failed to delete temp voice file {}: {}", tempFile, e.getMessage());
        }
    }
}
