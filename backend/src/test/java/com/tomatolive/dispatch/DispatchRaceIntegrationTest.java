package com.tomatolive.dispatch;

import com.tomatolive.order.Order;
import com.tomatolive.order.OrderRepository;
import com.tomatolive.order.OrderStatus;
import com.tomatolive.order.PaymentStatus;
import com.tomatolive.user.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * G1 Integration Test: Real PostgreSQL concurrency stress test proving
 *  - ZERO double assignments (same order accepted by 2 riders concurrently)
 *  - ZERO rider capacity overflows (same rider accepting more offers than max_capacity)
 *
 * Runs automatically whenever Docker/Testcontainers is available.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class DispatchRaceIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("tomato_race_test")
            .withUsername("tomato")
            .withPassword("tomato");

    @DynamicPropertySource
    static void configureProps(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
        registry.add("tomato.eval.hooks-enabled", () -> "true");
        registry.add("tomato.rate-limit.enabled", () -> "false");
    }

    @MockitoBean
    KafkaTemplate<String, String> kafkaTemplate;

    @MockitoBean
    StringRedisTemplate redisTemplate;

    @Autowired DispatchService dispatchService;
    @Autowired DispatchOfferRepository offerRepository;
    @Autowired OrderAssignmentRepository assignmentRepository;
    @Autowired OrderRepository orderRepository;
    @Autowired UserRepository userRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired RestaurantRepository restaurantRepository;
    @Autowired RiderRepository riderRepository;

    @Test
    void concurrentAcceptsNeverExceedCapacityOrDoubleAssign() throws Exception {
        Customer cust = customerRepository.save(new Customer(
                userRepository.save(new User("race_c@t.com", "h", UserRole.CUSTOMER)), "C1", 28.62, 77.21));
        Restaurant rest = restaurantRepository.save(new Restaurant(
                userRepository.save(new User("race_r@t.com", "h", UserRole.RESTAURANT)), "K1", 28.61, 77.20));

        // 1 rider with capacity = 2 competing against 6 simultaneous READY orders
        Rider rider = new Rider(userRepository.save(new User("race_d@t.com", "h", UserRole.RIDER)), "R1", 2);
        rider.setOnline(true);
        rider = riderRepository.save(rider);

        List<DispatchOffer> offers = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Order o = new Order();
            o.setCustomer(cust);
            o.setRestaurant(rest);
            o.setStatus(OrderStatus.READY);
            o.setPaymentStatus(PaymentStatus.PAID);
            o.setTotal(BigDecimal.valueOf(300));
            o.setDeliveryLat(28.62);
            o.setDeliveryLng(77.21);
            o = orderRepository.save(o);
            offers.add(offerRepository.save(new DispatchOffer(
                    o.getId(), rider.getId(), 1, 0.5, false, Instant.now(), Instant.now().plusSeconds(30))));
        }

        ExecutorService pool = Executors.newFixedThreadPool(6);
        CountDownLatch gate = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger rejected = new AtomicInteger();
        Long riderId = rider.getId();

        List<Future<Object>> futures = offers.stream().map(offer -> pool.submit(() -> {
            gate.await();
            try {
                dispatchService.acceptOffer(riderId, offer.getId());
                succeeded.incrementAndGet();
            } catch (Exception ex) {
                rejected.incrementAndGet();
            }
            return null;
        })).toList();

        gate.countDown();
        for (Future<Object> f : futures) {
            f.get(15, TimeUnit.SECONDS);
        }
        pool.shutdown();

        Rider after = riderRepository.findById(riderId).orElseThrow();
        assertEquals(2, succeeded.get(), "Exactly max_capacity (2) orders must succeed");
        assertEquals(4, rejected.get(), "Remaining 4 concurrent accepts must be rejected");
        assertEquals(2, after.getActiveOrdersCount());
        assertEquals(2L, assignmentRepository.countByRiderIdAndReleasedAtIsNull(riderId));
    }
}
