package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 灵动魔方（VivoCube）模块的 A2UI 操作请求（插件 → 服务端，{@code vivocube_a2ui}）。
 * <p>
 * 该能力仅灵动魔方模块支持：布局由模块端 ESP32 直接渲染，插件通过本消息
 * 下发打开 / 换布局 / 刷数据 / 关闭指令。
 * <p>
 * 通过 {@link #action} 区分操作类型，各操作使用的字段：
 * <table>
 *   <tr><th>action</th><th>使用字段</th></tr>
 *   <tr><td>open</td><td>{@link #layout}（必填）、{@link #data}（可选）</td></tr>
 *   <tr><td>layout</td><td>{@link #layout}（必填）</td></tr>
 *   <tr><td>data</td><td>{@link #data}（必填）、{@link #merge}（可选，默认 false 整体替换）</td></tr>
 *   <tr><td>close</td><td>无</td></tr>
 * </table>
 * 服务端收到后按 action 分别回调 {@code PluginServerListener} 上的对应方法。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class VivoCubeA2UIPayload implements Payload {

    /** 目标模块 id（与 {@link #sn} 至少填一个） */
    public String moduleId;

    /** 目标模块序列号 sn（与 {@link #moduleId} 至少填一个） */
    public String sn;

    /** 操作类型 */
    public VivoCubeA2UIAction action;

    /** 布局 JSON 文本（action=open / layout 时必填） */
    public String layout;

    /** 数据 JSON 文本（action=open 可选、action=data 必填） */
    public String data;

    /** action=data 时为 true 表示合并到已有数据，false/null 表示整体替换 */
    public Boolean merge;

    /** 请求产生时间戳（毫秒） */
    public Long timestamp;

    public VivoCubeA2UIPayload() {
    }

    public VivoCubeA2UIPayload(String moduleId, String sn, VivoCubeA2UIAction action) {
        this.moduleId = moduleId;
        this.sn = sn;
        this.action = action;
        this.timestamp = System.currentTimeMillis();
    }

    /** open 操作：唤出浮层 + 布局 +（可选）数据 */
    public static VivoCubeA2UIPayload open(String moduleId, String sn, String layout, String data) {
        VivoCubeA2UIPayload p = new VivoCubeA2UIPayload(moduleId, sn, VivoCubeA2UIAction.OPEN);
        p.layout = layout;
        p.data = data;
        return p;
    }

    /** layout 操作：只替换布局 */
    public static VivoCubeA2UIPayload layout(String moduleId, String sn, String layout) {
        VivoCubeA2UIPayload p = new VivoCubeA2UIPayload(moduleId, sn, VivoCubeA2UIAction.LAYOUT);
        p.layout = layout;
        return p;
    }

    /** data 操作：刷新数据 */
    public static VivoCubeA2UIPayload data(String moduleId, String sn, String data, boolean merge) {
        VivoCubeA2UIPayload p = new VivoCubeA2UIPayload(moduleId, sn, VivoCubeA2UIAction.DATA);
        p.data = data;
        p.merge = merge;
        return p;
    }

    /** close 操作：关闭浮层 */
    public static VivoCubeA2UIPayload close(String moduleId, String sn) {
        return new VivoCubeA2UIPayload(moduleId, sn, VivoCubeA2UIAction.CLOSE);
    }
}
