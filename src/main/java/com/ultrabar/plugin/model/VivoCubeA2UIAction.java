package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/**
 * 灵动魔方（VivoCube）A2UI 操作类型，对应设备端 IP 文本通道指令：
 * <ul>
 *   <li>{@link #OPEN} — 唤出浮层 + 下发布局（可同时绑定数据）</li>
 *   <li>{@link #LAYOUT} — 只替换布局（设备自增 layoutId）</li>
 *   <li>{@link #DATA} — 刷新数据（触发 ${data.xxx} 重新绑定）</li>
 *   <li>{@link #CLOSE} — 关闭浮层</li>
 * </ul>
 */
public enum VivoCubeA2UIAction {

    OPEN("open"),
    LAYOUT("layout"),
    DATA("data"),
    CLOSE("close");

    private final String wireName;

    VivoCubeA2UIAction(String wireName) {
        this.wireName = wireName;
    }

    @JsonValue
    public String wireName() {
        return wireName;
    }

    @JsonCreator
    public static VivoCubeA2UIAction fromWire(String value) {
        if (value == null) {
            return null;
        }
        for (VivoCubeA2UIAction a : values()) {
            if (a.wireName.equals(value)) {
                return a;
            }
        }
        throw new IllegalArgumentException("unknown vivocube a2ui action: " + value);
    }
}
