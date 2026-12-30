package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 查询灵动魔方（VivoCube）当前 A2UI 界面版本号的应答
 * （{@code vivocube_a2ui_layout_id_result}）。
 * <p>
 * {@link #layoutId} 为最近一次 open / setA2UILayout 自增后的版本号；
 * {@code 0} 表示还没有下发过布局。可用于与模块回传事件里的 {@code layoutId}
 * 比对，丢弃过期界面的事件。
 * <p>
 * 查询失败时 {@code success = false}，{@link #error} 带错误码与描述，此时 {@link #layoutId} 无意义。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class VivoCubeA2UILayoutIdResultPayload extends ReplyPayload {

    /** 当前 A2UI 界面版本号；0 表示未下发过布局 */
    public Integer layoutId;

    public VivoCubeA2UILayoutIdResultPayload() {
    }

    public VivoCubeA2UILayoutIdResultPayload(int layoutId) {
        this.success = true;
        this.layoutId = layoutId;
    }

    /** 查询成功。 */
    public static VivoCubeA2UILayoutIdResultPayload ok(int layoutId) {
        return new VivoCubeA2UILayoutIdResultPayload(layoutId);
    }

    /** 查询失败，错误码与描述由调用方给出（如 {@link ErrorCodes#NO_HANDLER}）。 */
    public static VivoCubeA2UILayoutIdResultPayload fail(String code, String message, boolean retryable) {
        VivoCubeA2UILayoutIdResultPayload r = new VivoCubeA2UILayoutIdResultPayload();
        r.success = false;
        r.error = ErrorInfo.of(code, message, retryable, null);
        return r;
    }

    /** 查询失败，使用设备端标准错误码与其默认描述。 */
    public static VivoCubeA2UILayoutIdResultPayload fail(VivoCubeA2UIError error) {
        VivoCubeA2UILayoutIdResultPayload r = new VivoCubeA2UILayoutIdResultPayload();
        r.success = false;
        r.error = error == null ? null : error.toErrorInfo();
        return r;
    }

    /** 查询失败，使用设备端标准错误码，并补充自己的说明。 */
    public static VivoCubeA2UILayoutIdResultPayload fail(VivoCubeA2UIError error, String message) {
        VivoCubeA2UILayoutIdResultPayload r = new VivoCubeA2UILayoutIdResultPayload();
        r.success = false;
        r.error = error == null ? null : error.toErrorInfo(message);
        return r;
    }
}
