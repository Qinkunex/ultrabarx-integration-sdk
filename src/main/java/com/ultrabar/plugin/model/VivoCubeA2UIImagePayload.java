package com.ultrabar.plugin.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 灵动魔方（VivoCube）A2UI 图片上传请求（插件 → 服务端，{@code vivocube_a2ui_image}）。
 * <p>
 * 图片由服务端落盘并通过自带的 HTTP 服务对外提供访问，与具体模块无关，
 * 因此只带图片标识与字节，不需要 moduleId / sn。
 * {@link #data} 为图片原始字节，信封序列化时自动转成 Base64 字符串传输。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class VivoCubeA2UIImagePayload implements Payload {

    /** 图片资源 id，布局中用它引用；重复上传同一 id 表示覆盖 */
    public String imageId;

    /** 图片原始字节（传输时自动 Base64 编码） */
    public byte[] data;

    /** 请求产生时间戳（毫秒） */
    public Long timestamp;

    public VivoCubeA2UIImagePayload() {
    }

    public VivoCubeA2UIImagePayload(String imageId, byte[] data) {
        this.imageId = imageId;
        this.data = data;
        this.timestamp = System.currentTimeMillis();
    }
}
