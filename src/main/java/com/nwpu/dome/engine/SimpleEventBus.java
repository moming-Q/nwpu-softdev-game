package com.nwpu.dome.engine;

import com.nwpu.dome.api.EventBus;
import com.nwpu.dome.api.GameEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * M1 核心事件总线实现（单线程固定步长调度，避免并发锁开销）。
 */
public final class SimpleEventBus implements EventBus {

    private final Map<Class<? extends GameEvent>, List<Consumer<? extends GameEvent>>> listeners = new HashMap<>();

    @Override
    public <T extends GameEvent> void subscribe(Class<T> eventType, Consumer<T> handler) {
        Objects.requireNonNull(eventType, "eventType 不能为空");
        Objects.requireNonNull(handler, "handler 不能为空");
        listeners.computeIfAbsent(eventType, k -> new ArrayList<>()).add(handler);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void publish(GameEvent event) {
        Objects.requireNonNull(event, "event 不能为空");
        List<Consumer<? extends GameEvent>> handlers = listeners.get(event.getClass());
        if (handlers == null || handlers.isEmpty()) {
            return;
        }
        // 遍历快照防止回调内动态订阅引发 ConcurrentModificationException
        for (Consumer<? extends GameEvent> raw : List.copyOf(handlers)) {
            ((Consumer<GameEvent>) raw).accept(event);
        }
    }

    @Override
    public void clear() {
        listeners.clear();
    }
}
