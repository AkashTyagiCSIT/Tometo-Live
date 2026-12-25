package com.tomatolive.location;

import com.tomatolive.auth.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Rider Location", description = "High-frequency GPS ingestion backed by Redis GEO")
public class LocationController {

    private final LocationIngestionService locationService;

    public LocationController(LocationIngestionService locationService) {
        this.locationService = locationService;
    }

    @PostMapping("/{id}/location")
    @Operation(summary = "Ingest rider GPS ping (every ~5s); marks rider online in Redis GEO + heartbeat ZSET")
    public ResponseEntity<LocationDtos.LocationUpdateResponse> updateLocation(
            @PathVariable Long id,
            @Valid @RequestBody LocationDtos.LocationUpdateRequest request) {
        return ResponseEntity.ok(locationService.ingest(id, request, SecurityUtils.requirePrincipal()));
    }
}
