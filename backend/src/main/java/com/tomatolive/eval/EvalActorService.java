package com.tomatolive.eval;

import com.tomatolive.auth.JwtService;
import com.tomatolive.auth.UserPrincipal;
import com.tomatolive.common.util.GeoMath;
import com.tomatolive.location.RiderGeoRepository;
import com.tomatolive.user.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@Service
@ConditionalOnProperty(name = "tomato.eval.hooks-enabled", havingValue = "true")
public class EvalActorService {

    private final UserRepository userRepository;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final CustomerRepository customerRepository;
    private final RiderGeoRepository riderGeoRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public EvalActorService(UserRepository userRepository,
                            RiderRepository riderRepository,
                            RestaurantRepository restaurantRepository,
                            CustomerRepository customerRepository,
                            RiderGeoRepository riderGeoRepository,
                            PasswordEncoder passwordEncoder,
                            JwtService jwtService) {
        this.userRepository = userRepository;
        this.riderRepository = riderRepository;
        this.restaurantRepository = restaurantRepository;
        this.customerRepository = customerRepository;
        this.riderGeoRepository = riderGeoRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public EvalDtos.CreateActorsResponse createActors(EvalDtos.CreateActorsRequest req) {
        double baseLat = req.near().lat();
        double baseLng = req.near().lng();
        GeoMath.validateCoordinates(baseLat, baseLng);

        int capacity = req.riderCapacity() != null ? req.riderCapacity() : 2;
        String batchTag = UUID.randomUUID().toString().substring(0, 8);
        String hashedPwd = passwordEncoder.encode("eval-" + batchTag);
        Instant now = Instant.now();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        List<EvalDtos.RiderActor> riderActors = new ArrayList<>(req.riders());
        for (int i = 1; i <= req.riders(); i++) {
            double lat = baseLat + rng.nextDouble(-0.015, 0.015);
            double lng = baseLng + rng.nextDouble(-0.015, 0.015);

            User user = userRepository.save(new User("eval_rider_" + batchTag + "_" + i + "@tomato.test",
                    hashedPwd, UserRole.RIDER));
            Rider rider = new Rider(user, "Eval Rider " + i, capacity);
            rider.setOnline(true);
            rider.setLastLatitude(lat);
            rider.setLastLongitude(lng);
            rider.setLastLocationAt(now);
            rider = riderRepository.save(rider);

            riderGeoRepository.upsertLocation(rider.getId(), lat, lng, 22.0, now.toEpochMilli());
            String token = jwtService.generateToken(
                    new UserPrincipal(user.getId(), user.getEmail(), UserRole.RIDER, rider.getId()));
            riderActors.add(new EvalDtos.RiderActor(rider.getId(), token, capacity));
        }

        List<EvalDtos.SimpleActor> restaurantActors = new ArrayList<>(req.restaurants());
        for (int i = 1; i <= req.restaurants(); i++) {
            double lat = baseLat + rng.nextDouble(-0.01, 0.01);
            double lng = baseLng + rng.nextDouble(-0.01, 0.01);

            User user = userRepository.save(new User("eval_rest_" + batchTag + "_" + i + "@tomato.test",
                    hashedPwd, UserRole.RESTAURANT));
            Restaurant rest = restaurantRepository.save(new Restaurant(user, "Eval Kitchen " + i, lat, lng));
            String token = jwtService.generateToken(
                    new UserPrincipal(user.getId(), user.getEmail(), UserRole.RESTAURANT, rest.getId()));
            restaurantActors.add(new EvalDtos.SimpleActor(rest.getId(), token));
        }

        List<EvalDtos.SimpleActor> customerActors = new ArrayList<>(req.customers());
        for (int i = 1; i <= req.customers(); i++) {
            double lat = baseLat + rng.nextDouble(-0.02, 0.02);
            double lng = baseLng + rng.nextDouble(-0.02, 0.02);

            User user = userRepository.save(new User("eval_cust_" + batchTag + "_" + i + "@tomato.test",
                    hashedPwd, UserRole.CUSTOMER));
            Customer cust = customerRepository.save(new Customer(user, "Eval Customer " + i, lat, lng));
            String token = jwtService.generateToken(
                    new UserPrincipal(user.getId(), user.getEmail(), UserRole.CUSTOMER, cust.getId()));
            customerActors.add(new EvalDtos.SimpleActor(cust.getId(), token));
        }

        return new EvalDtos.CreateActorsResponse(riderActors, restaurantActors, customerActors);
    }
}
