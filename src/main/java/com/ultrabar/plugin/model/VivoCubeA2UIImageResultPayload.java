package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 灵动魔方（VivoCube）A2UI 图片上传应答（{@code vivocube_a2ui_image_result}）。
 * <p>
 * {@code success = true} 表示宿主已把图片完整下发到模块；
 * {@code success = false} 时 {@link #error} 带错误码与描述（见 {@link VivoCubeA2UIError}）。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class VivoCubeA2UIImageResultPayload extends ReplyPayload {

    /** 上传的图片资源 id，回显用于与请求对应 */
    public String imageId;

    /**
     * 图片的 HTTP 访问地址（服务端存储目录 + 配置的访问前缀拼成），
     * 可直接用于布局中的图片 {@code src}。
     */
    public String url;

    public VivoCubeA2UIImageResultPayload() {
    }

    public VivoCubeA2UIImageResultPayload(String imageId) {
        this.success = true;
        this.imageId = imageId;
    }

    /** 成功，回显图片 id 与访问地址。 */
    public static VivoCubeA2UIImageResultPayload ok(String imageId, String url) {
        VivoCubeA2UIImageResultPayload r = new VivoCubeA2UIImageResultPayload(imageId);
        r.url = url;
        return r;
    }

    /** 成功，只回显图片 id（用于宿主自行存储的场景）。 */
    public static VivoCubeA2UIImageResultPayload ok(String imageId) {
        return new VivoCubeA2UIImageResultPayload(imageId);
    }

    /** 失败，错误码与描述由调用方给出（如 {@link ErrorCodes#NO_HANDLER}）。 */
    public static VivoCubeA2UIImageResultPayload fail(String code, String message, boolean retryable) {
        VivoCubeA2UIImageResultPayload r = new VivoCubeA2UIImageResultPayload();
        r.success = false;
        r.error = ErrorInfo.of(code, message, retryable, null);
        return r;
    }

    /** 失败，使用设备端标准错误码与其默认描述。 */
    public static VivoCubeA2UIImageResultPayload fail(VivoCubeA2UIError error) {
        VivoCubeA2UIImageResultPayload r = new VivoCubeA2UIImageResultPayload();
        r.success = false;
        r.error = error == null ? null : error.toErrorInfo();
        return r;
    }

    /** 失败，使用设备端标准错误码，并补充自己的说明。 */
    public static VivoCubeA2UIImageResultPayload fail(VivoCubeA2UIError error, String message) {
        VivoCubeA2UIImageResultPayload r = new VivoCubeA2UIImageResultPayload();
        r.success = false;
        r.error = error == null ? null : error.toErrorInfo(message);
        return r;
    }
}
