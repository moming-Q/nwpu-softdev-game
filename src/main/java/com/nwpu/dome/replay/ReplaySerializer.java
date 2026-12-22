package com.nwpu.dome.replay;

import com.nwpu.dome.api.Command;
import com.nwpu.dome.api.GameMode;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 确定性回放二进制序列化工具类（纯 JDK {@link DataOutputStream}/{@link DataInputStream}，零第三方依赖）。
 *
 * <p><b>职责：</b>负责将 {@link ReplayLog} 编码为紧凑的自定义二进制格式（魔数头 {@code DOME} + 版本号 + 元数据 + 帧指令流），
 * 以及从二进制流或文件中安全反序列化并校验完整性，同时提供可读的文本诊断摘要 {@link #toDiagnosticSummary(ReplayLog)}。</p>
 *
 * <p><b>设计原因：</b>
 * <ul>
 *   <li>零第三方依赖：仅使用 JDK 标准库，避免引入 JSON/Protobuf 等外部包，构建更轻量、跨平台稳定。</li>
 *   <li>自校验文件头：4 字节魔数 {@code DOME} 与显式版本号 {@code FORMAT_VERSION} 可第一时间拒绝损坏或版本不兼容的回放文件。</li>
 *   <li>编译期穷尽性保障：配合 Java 21 密封接口 {@link Command} 与穷尽 {@code switch} 模式匹配，
 *       未来只要新增一种指令类型，编译器会立即报错提醒补全序列化分支，杜绝“漏写字段”的隐蔽 Bug。</li>
 * </ul>
 * </p>
 *
 * <p><b>答辩怎么讲：</b>可以重点介绍“协议头校验 + 密封类穷尽匹配”两大亮点：
 * 二进制协议用魔数 {@code DOME} 和版本号防错，用 1 字节 opcode 紧凑编码 11 种指令；
 * 因为 {@code Command} 是 {@code sealed interface}，Java 21 编译器帮我们保证序列化不会遗漏任何一种指令，工程可靠性非常高。</p>
 */
public final class ReplaySerializer {

    /** 二进制文件魔数头：{@code DOME} */
    private static final byte[] MAGIC = {'D', 'O', 'M', 'E'};

    /** 当前回放二进制格式版本号 */
    public static final int FORMAT_VERSION = 1;

    /** 诊断摘要中默认展示的最大帧数 */
    private static final int DIAGNOSTIC_MAX_FRAMES = 20;

    private static final int OP_MOVE = 1;
    private static final int OP_JUMP = 2;
    private static final int OP_DASH = 3;
    private static final int OP_ATTACK = 4;
    private static final int OP_DRAW_CARD = 5;
    private static final int OP_CAST_CARD = 6;
    private static final int OP_MERGE_CARD = 7;
    private static final int OP_SELECT_BRANCH = 8;
    private static final int OP_CAST_ULTIMATE = 9;
    private static final int OP_USE_SUPPRESSOR = 10;
    private static final int OP_TOGGLE_AI_ASSIST = 11;

    private ReplaySerializer() {
    }

    /**
     * 将 {@link ReplayLog} 以二进制格式写入指定输出流（不会关闭调用方传入的流）。
     *
     * @param log 待序列化的回放日志，不可为 {@code null}
     * @param out 目标输出流，不可为 {@code null}
     * @throws IOException 写入失败或日志内容非法时抛出
     */
    public static void write(ReplayLog log, OutputStream out) throws IOException {
        Objects.requireNonNull(log, "log 不能为 null");
        Objects.requireNonNull(out, "out 不能为 null");

        GameMode mode = log.getMode();
        if (mode == null) {
            throw new IOException("ReplayLog 的 GameMode 不能为 null");
        }

        DataOutputStream dos = new DataOutputStream(out);
        dos.write(MAGIC);
        dos.writeInt(FORMAT_VERSION);
        dos.writeInt(log.getLevelId());
        dos.writeLong(log.getRandomSeed());
        dos.writeUTF(mode.name());
        dos.writeLong(log.getFinalTick());
        dos.writeLong(log.getExpectedStateHash());
        dos.writeBoolean(log.isCompleted());

        List<ReplayFrame> frames = log.getFrames();
        dos.writeInt(frames.size());
        for (ReplayFrame frame : frames) {
            dos.writeLong(frame.tick());
            List<Command> commands = frame.commands() == null ? List.of() : frame.commands();
            dos.writeInt(commands.size());
            for (Command command : commands) {
                writeCommand(dos, command);
            }
        }
        dos.flush();
    }

    /**
     * 从二进制输入流反序列化 {@link ReplayLog}（不会关闭调用方传入的流）。
     *
     * @param in 输入流，不可为 {@code null}
     * @return 反序列化并校验通过的 {@link ReplayLog}
     * @throws IOException 魔数不匹配、版本号不支持、枚举未知、opcode 非法、负数长度或流截断时抛出
     */
    public static ReplayLog read(InputStream in) throws IOException {
        Objects.requireNonNull(in, "in 不能为 null");

        DataInputStream dis = new DataInputStream(in);
        byte[] magic = new byte[MAGIC.length];
        dis.readFully(magic);
        for (int i = 0; i < MAGIC.length; i++) {
            if (magic[i] != MAGIC[i]) {
                throw new IOException("非法的回放文件魔数头（期望 DOME）");
            }
        }

        int version = dis.readInt();
        if (version != FORMAT_VERSION) {
            throw new IOException("不支持的回放文件版本: " + version + "（期望 " + FORMAT_VERSION + "）");
        }

        int levelId = dis.readInt();
        long randomSeed = dis.readLong();
        String modeName = dis.readUTF();
        GameMode mode;
        try {
            mode = GameMode.valueOf(modeName);
        } catch (IllegalArgumentException e) {
            throw new IOException("未知的 GameMode 枚举值: " + modeName, e);
        }

        long finalTick = dis.readLong();
        long expectedStateHash = dis.readLong();
        boolean completed = dis.readBoolean();

        int frameCount = dis.readInt();
        if (frameCount < 0) {
            throw new IOException("非法的帧数量（不能为负数）: " + frameCount);
        }

        ReplayLog log = new ReplayLog(levelId, randomSeed, mode);
        for (int i = 0; i < frameCount; i++) {
            long tick = dis.readLong();
            int cmdCount = dis.readInt();
            if (cmdCount < 0) {
                throw new IOException("第 " + i + " 帧包含非法的指令数量（不能为负数）: " + cmdCount);
            }
            List<Command> commands = new ArrayList<>(cmdCount);
            for (int j = 0; j < cmdCount; j++) {
                commands.add(readCommand(dis));
            }
            if (!commands.isEmpty()) {
                log.record(tick, commands);
            }
        }

        if (completed) {
            log.markCompleted(finalTick, expectedStateHash);
        }
        return log;
    }

    /**
     * 将 {@link ReplayLog} 保存到指定文件路径，若父目录不存在则自动创建。
     *
     * @param log  待保存的回放日志，不可为 {@code null}
     * @param path 目标文件路径，不可为 {@code null}
     * @throws IOException 创建目录或写入文件失败时抛出
     */
    public static void saveToFile(ReplayLog log, Path path) throws IOException {
        Objects.requireNonNull(log, "log 不能为 null");
        Objects.requireNonNull(path, "path 不能为 null");

        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(path))) {
            write(log, out);
        }
    }

    /**
     * 从指定文件路径读取并反序列化 {@link ReplayLog}。
     *
     * @param path 回放文件路径，不可为 {@code null}
     * @return 解析后的 {@link ReplayLog}
     * @throws IOException 文件不存在、读取失败或格式校验不通过时抛出
     */
    public static ReplayLog loadFromFile(Path path) throws IOException {
        Objects.requireNonNull(path, "path 不能为 null");

        try (InputStream in = new BufferedInputStream(Files.newInputStream(path))) {
            return read(in);
        }
    }

    /**
     * 生成便于调试与答辩演示的可读诊断摘要（含元数据、哈希及前 20 帧指令概览）。
     *
     * @param log 回放日志，不可为 {@code null}
     * @return 多行中文诊断文本
     */
    public static String toDiagnosticSummary(ReplayLog log) {
        Objects.requireNonNull(log, "log 不能为 null");

        List<ReplayFrame> frames = log.getFrames();
        StringBuilder sb = new StringBuilder();
        sb.append("=== 地穹之上 回放诊断摘要 ===").append(System.lineSeparator());
        sb.append("关卡 ID: ").append(log.getLevelId()).append(System.lineSeparator());
        sb.append("随机种子: ").append(log.getRandomSeed()).append(System.lineSeparator());
        sb.append("运行模式: ").append(log.getMode()).append(System.lineSeparator());
        sb.append("录制状态: ").append(log.isCompleted() ? "已完结" : "未完结").append(System.lineSeparator());
        sb.append("总 tick: ").append(log.getFinalTick()).append(System.lineSeparator());
        sb.append("帧数: ").append(frames.size()).append(System.lineSeparator());
        sb.append("指令总数: ").append(log.getTotalCommandCount()).append(System.lineSeparator());
        sb.append("校验哈希: ").append(String.format("0x%016X", log.getExpectedStateHash())).append(System.lineSeparator());

        int previewCount = Math.min(frames.size(), DIAGNOSTIC_MAX_FRAMES);
        sb.append("--- 前 ").append(previewCount).append(" 帧摘要 ---").append(System.lineSeparator());
        if (previewCount == 0) {
            sb.append("(无指令帧)").append(System.lineSeparator());
        } else {
            for (int i = 0; i < previewCount; i++) {
                ReplayFrame frame = frames.get(i);
                sb.append("  #").append(i + 1)
                        .append(" [tick=").append(frame.tick()).append("] ")
                        .append(frame.commands())
                        .append(System.lineSeparator());
            }
            if (frames.size() > DIAGNOSTIC_MAX_FRAMES) {
                sb.append("  ... 其余 ").append(frames.size() - DIAGNOSTIC_MAX_FRAMES)
                        .append(" 帧已省略").append(System.lineSeparator());
            }
        }
        return sb.toString();
    }

    private static void writeCommand(DataOutputStream dos, Command command) throws IOException {
        if (command == null) {
            throw new IOException("回放帧包含 null 指令");
        }
        // Java 21 对 sealed interface 的穷尽 switch 模式匹配，新增 Command 子类时编译期强制补全
        switch (command) {
            case Command.Move(int dir) -> {
                dos.writeByte(OP_MOVE);
                dos.writeInt(dir);
            }
            case Command.Jump() -> dos.writeByte(OP_JUMP);
            case Command.Dash() -> dos.writeByte(OP_DASH);
            case Command.Attack() -> dos.writeByte(OP_ATTACK);
            case Command.DrawCard() -> dos.writeByte(OP_DRAW_CARD);
            case Command.CastCard(int slotIndex, double targetX, double targetY, boolean enchantLower) -> {
                dos.writeByte(OP_CAST_CARD);
                dos.writeInt(slotIndex);
                dos.writeDouble(targetX);
                dos.writeDouble(targetY);
                dos.writeBoolean(enchantLower);
            }
            case Command.MergeCard(int fromSlot, int toSlot) -> {
                dos.writeByte(OP_MERGE_CARD);
                dos.writeInt(fromSlot);
                dos.writeInt(toSlot);
            }
            case Command.SelectBranch(int slotIndex, int branchIndex) -> {
                dos.writeByte(OP_SELECT_BRANCH);
                dos.writeInt(slotIndex);
                dos.writeInt(branchIndex);
            }
            case Command.CastUltimate() -> dos.writeByte(OP_CAST_ULTIMATE);
            case Command.UseSuppressor() -> dos.writeByte(OP_USE_SUPPRESSOR);
            case Command.ToggleAiAssist(boolean upperAi, boolean lowerAi) -> {
                dos.writeByte(OP_TOGGLE_AI_ASSIST);
                dos.writeBoolean(upperAi);
                dos.writeBoolean(lowerAi);
            }
        }
    }

    private static Command readCommand(DataInputStream dis) throws IOException {
        int opcode = dis.readUnsignedByte();
        return switch (opcode) {
            case OP_MOVE -> new Command.Move(dis.readInt());
            case OP_JUMP -> new Command.Jump();
            case OP_DASH -> new Command.Dash();
            case OP_ATTACK -> new Command.Attack();
            case OP_DRAW_CARD -> new Command.DrawCard();
            case OP_CAST_CARD -> new Command.CastCard(
                    dis.readInt(),
                    dis.readDouble(),
                    dis.readDouble(),
                    dis.readBoolean()
            );
            case OP_MERGE_CARD -> new Command.MergeCard(dis.readInt(), dis.readInt());
            case OP_SELECT_BRANCH -> new Command.SelectBranch(dis.readInt(), dis.readInt());
            case OP_CAST_ULTIMATE -> new Command.CastUltimate();
            case OP_USE_SUPPRESSOR -> new Command.UseSuppressor();
            case OP_TOGGLE_AI_ASSIST -> new Command.ToggleAiAssist(dis.readBoolean(), dis.readBoolean());
            default -> throw new IOException("非法的指令操作码 (opcode): " + opcode);
        };
    }
}
