package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 查询灵动魔方（VivoCube）当前 A2UI 界面版本号的请求
 * （插件 → 服务端，{@code vivocube_a2ui_layout_id}）。
 * <p>
 * 只有模块 id / sn 两个定位字段，具体查什么由消息类型决定。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class VivoCubeA2UILayoutIdQueryPayload implements Payload {

    /** 目标模块 id（与 {@link #sn} 至少填一个） */
    public String moduleId;

    /** 目标模块序列号 sn（与 {@link #moduleId} 至少填一个） */
    public String sn;

    /** 请求产生时间戳（毫秒） */
    public Long timestamp;

    public VivoCubeA2UILayoutIdQueryPayload() {
    }

    public VivoCubeA2UILayoutIdQueryPayload(String moduleId, String sn) {
        this.moduleId = moduleId;
        this.sn = sn;
        this.timestamp = System.currentTimeMillis();
    }
}
