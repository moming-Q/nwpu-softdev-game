package com.nwpu.dome.api;

import java.util.List;

/**
 * 统一指令来源接口。
 * 本地键鼠、规则 AI 托管、回放文件播放器（及预留的网络队友）均实现此接口。
 */
public interface CommandSource {

    List<Command> poll(WorldView world, long tick);
}
