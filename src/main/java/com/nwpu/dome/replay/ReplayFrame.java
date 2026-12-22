package com.nwpu.dome.replay;

import com.nwpu.dome.api.Command;

import java.util.List;

/**
 * 确定性回放单 tick 指令帧（M1 负责）。
 */
public record ReplayFrame(long tick, List<Command> commands) {
}
