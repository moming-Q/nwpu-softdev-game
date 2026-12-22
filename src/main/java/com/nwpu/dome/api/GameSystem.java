package com.nwpu.dome.api;

import javafx.scene.canvas.GraphicsContext;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;

/**
 * 各业务子系统统一生命周期接口（M2/M3 均实现此接口挂载至 M1 主循环）。
 * writeState/readState 预留自序列化能力，便于确定性回放校验与后期拓展联机快照同步。
 */
public interface GameSystem {

    default void handle(Command command, WorldView world) {
    }

    void update(double dt, WorldView world);

    default void render(GraphicsContext g, WorldView world) {
    }

    default void writeState(DataOutput out) throws IOException {
    }

    default void readState(DataInput in) throws IOException {
    }
}
