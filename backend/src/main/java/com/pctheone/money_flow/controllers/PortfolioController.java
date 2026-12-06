package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.dto.BtcReceiptDTO;
import com.pctheone.money_flow.dto.PortfolioOperationDTO;
import com.pctheone.money_flow.dto.PortfolioOperationRequestDTO;
import com.pctheone.money_flow.dto.PortfolioSummaryDTO;
import com.pctheone.money_flow.services.capture.VoiceUsageService;
import com.pctheone.money_flow.services.portfolio.BtcReceiptReader;
import com.pctheone.money_flow.services.portfolio.PortfolioService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.List;
import java.util.Set;

//---- Bitcoin investments (PCT-117). The owner always comes from the token.
@Slf4j
@RestController
@RequestMapping("/api/portfolio")
@RequiredArgsConstructor
public class PortfolioController {

    //---- What the vision model accepts. iPhone screenshots are PNG; photos from the share sheet come as JPEG.
    private static final Set<String> IMAGE_TYPES = Set.of("image/png", "image/jpeg", "image/webp");

    private final PortfolioService portfolioService;
    private final BtcReceiptReader receiptReader;
    private final VoiceUsageService usageService;

    @GetMapping
    ResponseEntity<PortfolioSummaryDTO> summary() {
        return ResponseEntity.ok(portfolioService.summary(ownerId()));
    }

    @GetMapping("/operations")
    ResponseEntity<List<PortfolioOperationDTO>> operations() {
        return ResponseEntity.ok(portfolioService.operations(ownerId()));
    }

    @PostMapping("/operations")
    ResponseEntity<PortfolioOperationDTO> addOperation(@RequestBody PortfolioOperationRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(portfolioService.addOperation(ownerId(), request));
    }

    @DeleteMapping("/operations/{id}")
    ResponseEntity<Void> deleteOperation(@PathVariable Integer id) {
        portfolioService.deleteOperation(ownerId(), id);
        return ResponseEntity.noContent().build();
    }

    //---- Reads a receipt screenshot and returns its fields; saves nothing (the owner confirms in the form).
    //---- Counts against the daily cap of typed messages, since each read is a paid model call.
    //---- 422 when the image is not a Bitcoin receipt.
    @PostMapping("/operations/receipt")
    ResponseEntity<BtcReceiptDTO> readReceipt(@RequestParam("image") MultipartFile image) throws IOException {
        Integer ownerId = ownerId();
        String type = image.getContentType() == null ? "" : image.getContentType().toLowerCase();
        if (image.isEmpty() || !IMAGE_TYPES.contains(type)) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Send a PNG, JPEG or WebP image of the receipt");
        }
        if (!usageService.consumeText(ownerId).allowed()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Daily limit reached");
        }
        log.info("Receipt read requested by owner {} ({} bytes, {}).", ownerId, image.getSize(), type);
        try {
            return receiptReader.read(image.getBytes(), type)
                    .map(ResponseEntity::ok)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "This image is not a Bitcoin receipt"));
        } catch (ResponseStatusException e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Receipt read failed for owner {}: {}", ownerId, e.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not read the receipt now");
        }
    }

    private static Integer ownerId() {
        return (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }
}
