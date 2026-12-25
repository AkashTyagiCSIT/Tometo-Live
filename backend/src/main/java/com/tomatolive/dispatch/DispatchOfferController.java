package com.tomatolive.dispatch;

import com.tomatolive.auth.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Dispatch & Offers", description = "Rider delivery offers and atomic 30s acceptance")
public class DispatchOfferController {

    private final DispatchService dispatchService;

    public DispatchOfferController(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @GetMapping("/{id}/offers")
    @Operation(summary = "Get active pending delivery offers for a rider (exact eval hook format)")
    public ResponseEntity<DispatchDtos.RiderOffersResponse> getOffers(@PathVariable Long id) {
        SecurityUtils.requireRiderSelfOrAdmin(SecurityUtils.requirePrincipal(), id);
        return ResponseEntity.ok(dispatchService.getActiveOffers(id));
    }

    @GetMapping("/{id}/offers/detailed")
    @Operation(summary = "Get active delivery offers with distance, expiry timestamp, and coordinates for Rider UI")
    public ResponseEntity<List<DispatchDtos.DetailedRiderOfferItem>> getDetailedOffers(@PathVariable Long id) {
        SecurityUtils.requireRiderSelfOrAdmin(SecurityUtils.requirePrincipal(), id);
        return ResponseEntity.ok(dispatchService.getDetailedActiveOffers(id));
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    @Operation(summary = "Accept a delivery offer atomically within the 30-second acceptance window")
    public ResponseEntity<DispatchDtos.AcceptOfferResponse> acceptOffer(
            @PathVariable Long id,
            @PathVariable Long offerId) {
        SecurityUtils.requireRiderSelfOrAdmin(SecurityUtils.requirePrincipal(), id);
        return ResponseEntity.ok(dispatchService.acceptOffer(id, offerId));
    }
}
