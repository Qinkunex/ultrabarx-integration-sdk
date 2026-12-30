package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 灵动魔方（VivoCube）A2UI 指令的操作应答（{@code vivocube_a2ui_result}）。
 * <p>
 * 每条指令都必须有明确结果：
 * <ul>
 *   <li>{@code success = true} —— 模块已受理（对应设备 ack）</li>
 *   <li>{@code success = false} —— 失败，{@link #error} 里带错误码与错误描述
 *       （对应设备 error，或宿主本地发送失败）</li>
 * </ul>
 *
 * <p>
 * 推荐用静态工厂构造，避免漏填错误信息：
 *
 * <pre>
 * // 成功，可选回填指令生效后的界面版本号
 * return VivoCubeA2UIResultPayload.ok(layoutId);
 * // 失败：直接用设备错误码
 * return VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.NOT_OPENED);
 * // 失败：设备错误码 + 自己的补充说明
 * return VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.INVALID_LAYOUT, "card 缺少 title 字段");
 * </pre>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class VivoCubeA2UIResultPayload extends ReplyPayload {

    /**
     * 本次指令生效后的 A2UI 界面版本号（宿主知道时可填）。
     * <p>
     * 填了之后，插件不需要再调一次 {@code getA2UILayoutId}；{@code null} 表示宿主未提供。
     */
    public Integer layoutId;

    public VivoCubeA2UIResultPayload() {
    }

    public VivoCubeA2UIResultPayload(boolean success) {
        this.success = success;
    }

    /** 成功，不带版本号。 */
    public static VivoCubeA2UIResultPayload ok() {
        return new VivoCubeA2UIResultPayload(true);
    }

    /**
     * 成功，并回填指令生效后的界面版本号。
     *
     * @param layoutId 当前界面版本号，可为 null
     */
    public static VivoCubeA2UIResultPayload ok(Integer layoutId) {
        VivoCubeA2UIResultPayload r = new VivoCubeA2UIResultPayload(true);
        r.layoutId = layoutId;
        return r;
    }

    /** 失败，错误码与描述由调用方给出（如 {@link ErrorCodes#NO_HANDLER}）。 */
    public static VivoCubeA2UIResultPayload fail(String code, String message, boolean retryable) {
        VivoCubeA2UIResultPayload r = new VivoCubeA2UIResultPayload(false);
        r.error = ErrorInfo.of(code, message, retryable, null);
        return r;
    }

    /** 失败，使用设备端标准错误码与其默认描述。 */
    public static VivoCubeA2UIResultPayload fail(VivoCubeA2UIError error) {
        VivoCubeA2UIResultPayload r = new VivoCubeA2UIResultPayload(false);
        r.error = error == null ? null : error.toErrorInfo();
        return r;
    }

    /** 失败，使用设备端标准错误码，并补充自己的说明。 */
    public static VivoCubeA2UIResultPayload fail(VivoCubeA2UIError error, String message) {
        VivoCubeA2UIResultPayload r = new VivoCubeA2UIResultPayload(false);
        r.error = error == null ? null : error.toErrorInfo(message);
        return r;
    }
}
