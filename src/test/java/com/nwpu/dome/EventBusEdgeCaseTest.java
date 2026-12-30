package com.nwpu.dome;

import com.nwpu.dome.api.Element;
import com.nwpu.dome.api.GameEvent;
import com.nwpu.dome.engine.SimpleEventBus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 同步事件总线边界补充测试。验证订阅快照、清理和空参数行为。
 */
class EventBusEdgeCaseTest {

    @Test
    void subscribeRejectsNullEventTypeAndHandler() {
        SimpleEventBus bus = new SimpleEventBus();
        assertThrows(NullPointerException.class, () -> bus.subscribe(null, event -> { }));
        assertThrows(NullPointerException.class,
                () -> bus.subscribe(GameEvent.DamageRequest.class, null));
    }

    @Test
    void publishRejectsNullEvent() {
        SimpleEventBus bus = new SimpleEventBus();
        assertThrows(NullPointerException.class, () -> bus.publish(null));
    }

    @Test
    void allSubscribersReceiveEventsInRegistrationOrder() {
        SimpleEventBus bus = new SimpleEventBus();
        List<Integer> order = new ArrayList<>();
        GameEvent.DamageRequest event =
                new GameEvent.DamageRequest(7, 18, Element.PURIFY_HEAT, true);

        bus.subscribe(GameEvent.DamageRequest.class, e -> order.add(1));
        bus.subscribe(GameEvent.DamageRequest.class, e -> order.add(2));
        bus.subscribe(GameEvent.DamageRequest.class, e -> order.add(3));

        bus.publish(event);

        assertEquals(List.of(1, 2, 3), order);
    }

    @Test
    void clearStopsDeliveryUntilNewSubscription() {
        SimpleEventBus bus = new SimpleEventBus();
        AtomicInteger calls = new AtomicInteger();
        bus.subscribe(GameEvent.BeaconDamaged.class, e -> calls.incrementAndGet());

        bus.publish(new GameEvent.BeaconDamaged(5, 95));
        bus.clear();
        bus.publish(new GameEvent.BeaconDamaged(5, 90));
        assertEquals(1, calls.get());

        bus.subscribe(GameEvent.BeaconDamaged.class, e -> calls.incrementAndGet());
        bus.publish(new GameEvent.BeaconDamaged(5, 85));
        assertEquals(2, calls.get());
    }

    @Test
    void listenerRegisteredDuringPublishRunsOnNextPublishOnly() {
        SimpleEventBus bus = new SimpleEventBus();
        AtomicInteger firstHandlerCalls = new AtomicInteger();
        AtomicInteger lateHandlerCalls = new AtomicInteger();

        bus.subscribe(GameEvent.DamageRequest.class, event -> {
            if (firstHandlerCalls.incrementAndGet() == 1) {
                bus.subscribe(GameEvent.DamageRequest.class,
                        lateEvent -> lateHandlerCalls.incrementAndGet());
            }
        });

        GameEvent.DamageRequest event =
                new GameEvent.DamageRequest(1, 10, Element.SONIC_STUN, false);
        bus.publish(event);

        assertEquals(1, firstHandlerCalls.get());
        assertEquals(0, lateHandlerCalls.get());

        bus.publish(event);
        assertEquals(2, firstHandlerCalls.get());
        assertEquals(1, lateHandlerCalls.get());
    }

    @Test
    void differentEventTypesDoNotCrossDeliver() {
        SimpleEventBus bus = new SimpleEventBus();
        AtomicInteger damageCalls = new AtomicInteger();
        AtomicInteger beaconCalls = new AtomicInteger();

        bus.subscribe(GameEvent.DamageRequest.class, e -> damageCalls.incrementAndGet());
        bus.subscribe(GameEvent.BeaconDamaged.class, e -> beaconCalls.incrementAndGet());

        bus.publish(new GameEvent.DamageRequest(2, 12, Element.GALE_KNOCKBACK, false));

        assertEquals(1, damageCalls.get());
        assertEquals(0, beaconCalls.get());
    }
}
