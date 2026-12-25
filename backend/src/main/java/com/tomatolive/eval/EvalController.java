package com.tomatolive.eval;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(name = "tomato.eval.hooks-enabled", havingValue = "true")
@Tag(name = "Eval Hooks", description = "Automated evaluation seeding hook (enabled only via EVAL_HOOKS_ENABLED=true)")
public class EvalController {

    private final EvalActorService evalActorService;

    public EvalController(EvalActorService evalActorService) {
        this.evalActorService = evalActorService;
    }

    @PostMapping("/actors")
    @Operation(summary = "Bulk-create riders, restaurants, and customers near coordinates and return JWTs")
    public ResponseEntity<EvalDtos.CreateActorsResponse> createActors(
            @Valid @RequestBody EvalDtos.CreateActorsRequest request) {
        return ResponseEntity.ok(evalActorService.createActors(request));
    }
}
