package com.nwpu.dome.api;

import java.util.function.Consumer;

/**
 * 同步事件总线契约（由 M1 实现，所有子系统通过构造注入使用）。
 */
public interface EventBus {

    void publish(GameEvent event);

    <T extends GameEvent> void subscribe(Class<T> eventType, Consumer<T> handler);

    void clear();
}
