package com.pctheone.money_flow.controllers;

import com.pctheone.money_flow.config.AdminAccess;
import com.pctheone.money_flow.dto.AdminFunnelDTO;
import com.pctheone.money_flow.dto.AdminMetricsDTO;
import com.pctheone.money_flow.services.AdminFunnelService;
import com.pctheone.money_flow.services.AdminMetricsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import com.pctheone.money_flow.services.ai.AiUsageService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final AdminMetricsService metricsService;
    private final AdminFunnelService funnelService;
    private final AdminAccess adminAccess;

    @org.springframework.beans.factory.annotation.Autowired
    AiUsageService aiUsageService;

    public AdminController(AdminMetricsService metricsService, AdminFunnelService funnelService, AdminAccess adminAccess) {
        this.metricsService = metricsService;
        this.funnelService = funnelService;
        this.adminAccess = adminAccess;
    }

    @GetMapping("/metrics")
    public ResponseEntity<AdminMetricsDTO> metrics() {
        Integer ownerId = (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        adminAccess.require(ownerId);
        log.info("Admin metrics requested by ownerId={}", ownerId);
        return ResponseEntity.ok(metricsService.collect());
    }

    //---- Activation funnel per signup week (PCT-67).
    @GetMapping("/funnel")
    public ResponseEntity<AdminFunnelDTO> funnel() {
        Integer ownerId = (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        adminAccess.require(ownerId);
        log.info("Admin funnel requested by ownerId={}", ownerId);
        return ResponseEntity.ok(funnelService.collect());
    }

    //---- AI guardrails: today's estimated OpenAI spend against the budget, per feature and top 10 owners.
    @GetMapping("/ai-usage")
    public ResponseEntity<AiUsageService.Summary> aiUsage() {
        Integer ownerId = (Integer) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        adminAccess.require(ownerId);
        log.info("Admin AI usage requested by ownerId={}", ownerId);
        return ResponseEntity.ok(aiUsageService.summary());
    }
}
