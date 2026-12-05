package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.dto.PortfolioMovementDTO;
import com.pctheone.money_flow.dto.PortfolioMovementRequestDTO;
import com.pctheone.money_flow.dto.PortfolioPositionDTO;
import com.pctheone.money_flow.dto.PortfolioPositionRequestDTO;
import com.pctheone.money_flow.dto.PortfolioSummaryDTO;
import com.pctheone.money_flow.services.portfolio.PortfolioService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;

//---- Investment portfolio (PCT-117). The owner always comes from the token.
@RestController
@RequestMapping("/api/portfolio")
@RequiredArgsConstructor
public class PortfolioController {

    private final PortfolioService portfolioService;

    @GetMapping
    ResponseEntity<PortfolioSummaryDTO> summary() {
        return ResponseEntity.ok(portfolioService.summary(ownerId()));
    }

    @PostMapping("/positions")
    ResponseEntity<PortfolioPositionDTO> createPosition(@RequestBody PortfolioPositionRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(portfolioService.createPosition(ownerId(), request));
    }

    @DeleteMapping("/positions/{id}")
    ResponseEntity<Void> deletePosition(@PathVariable Integer id) {
        portfolioService.deletePosition(ownerId(), id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/positions/{id}/movements")
    ResponseEntity<List<PortfolioMovementDTO>> movements(@PathVariable Integer id) {
        return ResponseEntity.ok(portfolioService.movementsOf(ownerId(), id));
    }

    @PostMapping("/positions/{id}/movements")
    ResponseEntity<PortfolioMovementDTO> addMovement(@PathVariable Integer id, @RequestBody PortfolioMovementRequestDTO request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(portfolioService.addMovement(ownerId(), id, request));
    }

    @DeleteMapping("/movements/{id}")
    ResponseEntity<Void> deleteMovement(@PathVariable Integer id) {
        portfolioService.deleteMovement(ownerId(), id);
        return ResponseEntity.noContent().build();
    }

    private static Integer ownerId() {
        return (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }
}
