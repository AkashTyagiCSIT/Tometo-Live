package com.tomatolive.support;

import com.tomatolive.auth.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/support")
@Tag(name = "AI Support", description = "Grounded AI order assistant using real backend tool calls")
public class SupportController {

    private final SupportAiService supportAiService;

    public SupportController(SupportAiService supportAiService) {
        this.supportAiService = supportAiService;
    }

    @PostMapping("/ask")
    @Operation(summary = "Ask 'where is my order?' or 'why is it late?' grounded strictly in live DB/Redis tool calls")
    public ResponseEntity<SupportDtos.AskResponse> ask(@Valid @RequestBody SupportDtos.AskRequest request) {
        return ResponseEntity.ok(supportAiService.ask(request, SecurityUtils.requirePrincipal()));
    }
}
