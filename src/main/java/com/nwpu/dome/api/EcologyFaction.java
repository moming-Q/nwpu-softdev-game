package com.nwpu.dome.api;

/**
 * 《地穹之上》双生态派系枚举。
 * 决定打牌对灰纹值（0-100）的增减方向及最终结算结局分支。
 */
public enum EcologyFaction {
    /** 白垩净化线：高伤害、降低灰纹值 */
    CHALK_PURIFY,
    /** 苔庭共生线：强控制/转化、提升灰纹值 */
    MOSS_SYMBIOSIS,
    /** 通用工业线：中性效果、不偏移灰纹值 */
    NEUTRAL
}
