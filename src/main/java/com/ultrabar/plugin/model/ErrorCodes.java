package com.ultrabar.plugin.model;

public final class ErrorCodes {
    public static final String INVALID_PAYLOAD = "INVALID_PAYLOAD";
    public static final String NO_HANDLER = "NO_HANDLER";
    public static final String HANDLER_EXCEPTION = "HANDLER_EXCEPTION";
    public static final String MISSING_PARAM = "MISSING_PARAM";
    public static final String MISSING_PACKAGE = "MISSING_PACKAGE";
    public static final String NO_SESSION = "NO_SESSION";
    public static final String UNKNOWN_ACTION = "UNKNOWN_ACTION";
    public static final String AMBIGUOUS_ACTION = "AMBIGUOUS_ACTION";
    public static final String AUTH_FAILED = "AUTH_FAILED";
    public static final String NO_SUPPORT_FETURES = "NO_SUPPORT_FETURES";

    /** 服务端未配置图片存储目录或 HTTP 访问前缀 */
    public static final String IMAGE_STORAGE_NOT_CONFIGURED = "IMAGE_STORAGE_NOT_CONFIGURED";
    /** 单张图片超过存储容量上限，无法写入 */
    public static final String IMAGE_STORAGE_FULL = "IMAGE_STORAGE_FULL";
    /** 写盘失败（权限、磁盘等） */
    public static final String IMAGE_WRITE_FAILED = "IMAGE_WRITE_FAILED";

    private ErrorCodes() {}
}
