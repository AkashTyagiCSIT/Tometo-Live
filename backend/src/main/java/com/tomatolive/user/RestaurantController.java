package com.tomatolive.user;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/restaurants")
@Tag(name = "Restaurants", description = "Restaurant directory for customer ordering")
public class RestaurantController {

    private final RestaurantRepository restaurantRepository;

    public RestaurantController(RestaurantRepository restaurantRepository) {
        this.restaurantRepository = restaurantRepository;
    }

    public record RestaurantSummary(Long id, String name, double latitude, double longitude, boolean open) {}

    @GetMapping
    @Operation(summary = "List open restaurants")
    public List<RestaurantSummary> listOpen() {
        return restaurantRepository.findByOpenTrue().stream()
                .map(r -> new RestaurantSummary(r.getId(), r.getName(), r.getLatitude(), r.getLongitude(), r.isOpen()))
                .toList();
    }
}
