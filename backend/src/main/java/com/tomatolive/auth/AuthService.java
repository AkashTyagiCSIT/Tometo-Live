package com.tomatolive.auth;

import com.tomatolive.common.exception.ApiException;
import com.tomatolive.common.exception.ErrorCode;
import com.tomatolive.common.util.GeoMath;
import com.tomatolive.user.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final CustomerRepository customerRepository;
    private final RestaurantRepository restaurantRepository;
    private final RiderRepository riderRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(UserRepository userRepository,
                       CustomerRepository customerRepository,
                       RestaurantRepository restaurantRepository,
                       RiderRepository riderRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.userRepository = userRepository;
        this.customerRepository = customerRepository;
        this.restaurantRepository = restaurantRepository;
        this.riderRepository = riderRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthDtos.AuthResponse register(AuthDtos.RegisterRequest req) {
        String email = req.email().trim().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_EXISTS, "Email is already registered: " + email);
        }

        User user = userRepository.save(new User(email, passwordEncoder.encode(req.password()), req.role()));
        Long actorId = switch (req.role()) {
            case CUSTOMER -> {
                Double lat = req.latitude() != null ? req.latitude() : 28.6139;
                Double lng = req.longitude() != null ? req.longitude() : 77.2090;
                GeoMath.validateCoordinates(lat, lng);
                yield customerRepository.save(new Customer(user, req.name().trim(), lat, lng)).getId();
            }
            case RESTAURANT -> {
                double lat = req.latitude() != null ? req.latitude() : 28.6139;
                double lng = req.longitude() != null ? req.longitude() : 77.2090;
                GeoMath.validateCoordinates(lat, lng);
                yield restaurantRepository.save(new Restaurant(user, req.name().trim(), lat, lng)).getId();
            }
            case RIDER -> {
                int cap = req.riderCapacity() != null ? req.riderCapacity() : 2;
                yield riderRepository.save(new Rider(user, req.name().trim(), cap)).getId();
            }
            case ADMIN -> null;
        };

        UserPrincipal principal = new UserPrincipal(user.getId(), user.getEmail(), user.getRole(), actorId);
        String token = jwtService.generateToken(principal);
        return new AuthDtos.AuthResponse(token, user.getId(), actorId, user.getRole(), user.getEmail(), req.name().trim());
    }

    @Transactional(readOnly = true)
    public AuthDtos.AuthResponse login(AuthDtos.LoginRequest req) {
        String email = req.email().trim().toLowerCase();
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ApiException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password"));

        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            throw new ApiException(ErrorCode.INVALID_CREDENTIALS, "Invalid email or password");
        }

        Long actorId = resolveActorId(user);
        String name = resolveActorName(user);
        UserPrincipal principal = new UserPrincipal(user.getId(), user.getEmail(), user.getRole(), actorId);
        String token = jwtService.generateToken(principal);
        return new AuthDtos.AuthResponse(token, user.getId(), actorId, user.getRole(), user.getEmail(), name);
    }

    @Transactional(readOnly = true)
    public AuthDtos.AuthResponse me(UserPrincipal principal) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "User not found"));
        return new AuthDtos.AuthResponse(null, user.getId(), principal.actorId(),
                user.getRole(), user.getEmail(), resolveActorName(user));
    }

    private Long resolveActorId(User user) {
        return switch (user.getRole()) {
            case CUSTOMER -> customerRepository.findByUserId(user.getId()).map(Customer::getId).orElse(null);
            case RESTAURANT -> restaurantRepository.findByUserId(user.getId()).map(Restaurant::getId).orElse(null);
            case RIDER -> riderRepository.findByUserId(user.getId()).map(Rider::getId).orElse(null);
            case ADMIN -> null;
        };
    }

    private String resolveActorName(User user) {
        return switch (user.getRole()) {
            case CUSTOMER -> customerRepository.findByUserId(user.getId()).map(Customer::getFullName).orElse(user.getEmail());
            case RESTAURANT -> restaurantRepository.findByUserId(user.getId()).map(Restaurant::getName).orElse(user.getEmail());
            case RIDER -> riderRepository.findByUserId(user.getId()).map(Rider::getFullName).orElse(user.getEmail());
            case ADMIN -> "Platform Admin";
        };
    }
}
