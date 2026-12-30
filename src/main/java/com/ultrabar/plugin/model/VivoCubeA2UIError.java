package com.ultrabar.plugin.model;

/**
 * 灵动魔方（VivoCube）A2UI 指令的设备端错误码，与设备报文 {@code params.type = "error"}
 * 中的 {@code code} 一一对应。
 * <p>
 * 宿主（LineOS）把指令转发给模块后，模块回 error 时用本枚举构造应答，
 * 插件端通过 {@code VivoCubeA2UIResultPayload.error} 拿到结果：
 *
 * <pre>
 * return VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.NOT_OPENED);
 * </pre>
 *
 * 业务判断<b>请只依赖错误码</b>，{@link #description()} 仅用于日志。
 */
public enum VivoCubeA2UIError {

    /** -1：IP 文本通道未连接，指令没有发出去（本地发送失败） */
    NOT_CONNECTED(-1, true, "IP 通道未连接，指令没有发出去"),

    /** 400：参数非法——JSON 解析失败、缺字段、params.type 不支持 */
    INVALID_PARAM(400, false, "参数非法：JSON 解析失败、缺字段或 type 不支持"),

    /** 408：分帧超时——分片没收齐，设备已丢弃 */
    FRAME_TIMEOUT(408, true, "分帧超时：分片没收齐，设备已丢弃"),

    /** 409：未唤出浮层却收到 data 指令 */
    NOT_OPENED(409, false, "未唤出浮层却收到 data 指令"),

    /** 413：消息超限——拼接后超过设备 16KB */
    TOO_LARGE(413, false, "消息超限：拼接后超过设备 16KB"),

    /** 422：布局结构非法——控件类型不支持、必填字段缺失等 */
    INVALID_LAYOUT(422, false, "布局结构非法：控件类型不支持或必填字段缺失");

    private final int code;
    private final boolean retryable;
    private final String description;

    VivoCubeA2UIError(int code, boolean retryable, String description) {
        this.code = code;
        this.retryable = retryable;
        this.description = description;
    }

    /** 设备侧原始错误码 */
    public int code() {
        return code;
    }

    /** 是否值得重试（链路类错误可重试，参数/布局类错误重试无用） */
    public boolean retryable() {
        return retryable;
    }

    /** 错误说明，仅用于日志 */
    public String description() {
        return description;
    }

    /**
     * 转成协议统一的错误结构，错误码按设备原始数字回传（如 {@code "-1"}、{@code "409"}），
     * 便于与设备抓包日志直接比对。
     */
    public ErrorInfo toErrorInfo() {
        return toErrorInfo(description);
    }

    /**
     * 同 {@link #toErrorInfo()}，但用宿主提供的补充说明替换默认描述。
     *
     * @param message 补充说明，可为 null（为 null 时用默认描述）
     */
    public ErrorInfo toErrorInfo(String message) {
        return ErrorInfo.of(String.valueOf(code),
                message == null || message.trim().isEmpty() ? description : message,
                retryable, null);
    }

    /**
     * 按设备错误码反查枚举，未知码返回 {@code null}。
     */
    public static VivoCubeA2UIError fromCode(int code) {
        for (VivoCubeA2UIError e : values()) {
            if (e.code == code) {
                return e;
            }
        }
        return null;
    }
}
