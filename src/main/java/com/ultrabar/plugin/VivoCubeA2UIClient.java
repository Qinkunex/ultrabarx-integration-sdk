package com.ultrabar.plugin;

import com.ultrabar.plugin.internal.EnvelopeClient;
import com.ultrabar.plugin.model.MessageType;
import com.ultrabar.plugin.model.VivoCubeA2UILayoutIdQueryPayload;
import com.ultrabar.plugin.model.VivoCubeA2UILayoutIdResultPayload;
import com.ultrabar.plugin.model.VivoCubeA2UIImagePayload;
import com.ultrabar.plugin.model.VivoCubeA2UIImageResultPayload;
import com.ultrabar.plugin.model.VivoCubeA2UIPayload;
import com.ultrabar.plugin.model.VivoCubeA2UIResultPayload;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;

/**
 * 灵动魔方（{@code ModuleType.VIVO_CUBE}）模块专用的 A2UI 指令 API。
 * <p>
 * 与 {@link PluginClient} 上的通用 A2UI 方法（{@code refreshA2UI} /
 * {@code sendA2UIUpdateDataModel} 等，由 LineOS 渲染）<b>完全分开</b>：
 * 灵动魔方的布局由模块端自行渲染，插件只下发「打开 / 换布局 / 刷数据 / 关闭」指令。
 * 通过 {@link PluginClient#vivoCube()} 获取本对象：
 *
 * <pre>
 * client.vivoCube().openA2UI("cube-01", layoutJson, dataJson);
 * client.vivoCube().setA2UIDataBySn("SN-0001", dataJson, true);
 * </pre>
 *
 * <p>
 * 每个操作都提供两个版本：按模块 id（{@code moduleId}）定位，或按模块序列号（{@code sn}）定位，
 * 按调用方手上已有的标识<b>二选一</b>即可，无需同时传两个参数。
 * <p>
 * 指令到达 LineOS 后，服务端按操作类型回调 {@code PluginServerListener} 上对应的
 * {@code onVivoCube*} 方法，再由宿主转发给真实模块。
 */
public final class VivoCubeA2UIClient {

    private final EnvelopeClient envelopes;

    VivoCubeA2UIClient(EnvelopeClient envelopes) {
        this.envelopes = envelopes;
    }

    // ==================== open ====================

    /**
     * 按模块 id 唤出 A2UI 浮层，并下发初始布局与（可选）数据。
     *
     * @param moduleId 目标模块 id
     * @param layout   布局 JSON 文本
     * @param data     数据 JSON 文本，可为 null
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> openA2UI(String moduleId, String layout, String data) {
        requireModuleId(moduleId);
        requireText(layout, "layout");
        return requestOperation(VivoCubeA2UIPayload.open(moduleId, null, layout, data));
    }

    /**
     * 按模块序列号 sn 唤出 A2UI 浮层，并下发初始布局与（可选）数据。
     *
     * @param sn     目标模块序列号
     * @param layout 布局 JSON 文本
     * @param data   数据 JSON 文本，可为 null
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> openA2UIBySn(String sn, String layout, String data) {
        requireSn(sn);
        requireText(layout, "layout");
        return requestOperation(VivoCubeA2UIPayload.open(null, sn, layout, data));
    }

    // ==================== layout ====================

    /**
     * 按模块 id 替换当前浮层的布局（已绑定的数据不变），模块端 layoutId 自增。
     *
     * @param moduleId 目标模块 id
     * @param layout   布局 JSON 文本
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> setA2UILayout(String moduleId, String layout) {
        requireModuleId(moduleId);
        requireText(layout, "layout");
        return requestOperation(VivoCubeA2UIPayload.layout(moduleId, null, layout));
    }

    /**
     * 按模块序列号 sn 替换当前浮层的布局。
     *
     * @param sn     目标模块序列号
     * @param layout 布局 JSON 文本
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> setA2UILayoutBySn(String sn, String layout) {
        requireSn(sn);
        requireText(layout, "layout");
        return requestOperation(VivoCubeA2UIPayload.layout(null, sn, layout));
    }

    // ==================== data ====================

    /**
     * 按模块 id 刷新浮层数据，触发模板数据绑定重新求值。
     *
     * @param moduleId 目标模块 id
     * @param data     数据 JSON 文本
     * @param merge    true 合并到已有数据；false 整体替换
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> setA2UIData(String moduleId, String data, boolean merge) {
        requireModuleId(moduleId);
        requireText(data, "data");
        return requestOperation(VivoCubeA2UIPayload.data(moduleId, null, data, merge));
    }

    /**
     * 按模块序列号 sn 刷新浮层数据。
     *
     * @param sn    目标模块序列号
     * @param data  数据 JSON 文本
     * @param merge true 合并到已有数据；false 整体替换
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> setA2UIDataBySn(String sn, String data, boolean merge) {
        requireSn(sn);
        requireText(data, "data");
        return requestOperation(VivoCubeA2UIPayload.data(null, sn, data, merge));
    }

    // ==================== close ====================

    /**
     * 按模块 id 关闭 A2UI 浮层。
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> closeA2UI(String moduleId) {
        requireModuleId(moduleId);
        return requestOperation(VivoCubeA2UIPayload.close(moduleId, null));
    }

    /**
     * 按模块序列号 sn 关闭 A2UI 浮层。
     */
    public CompletableFuture<VivoCubeA2UIResultPayload> closeA2UIBySn(String sn) {
        requireSn(sn);
        return requestOperation(VivoCubeA2UIPayload.close(null, sn));
    }

    // ==================== layoutId ====================

    /**
     * 按模块 id 查询当前 A2UI 界面版本号。
     * <p>
     * open / setA2UILayout 每成功下发一次布局，模块端 layoutId 自增；返回 0 表示还没下发过布局。
     * 可与模块回传事件里的 layoutId 比对，丢弃过期界面产生的事件。
     */
    public CompletableFuture<VivoCubeA2UILayoutIdResultPayload> getA2UILayoutId(String moduleId) {
        requireModuleId(moduleId);
        return requestLayoutId(moduleId, null);
    }

    /**
     * 按模块序列号 sn 查询当前 A2UI 界面版本号。
     */
    public CompletableFuture<VivoCubeA2UILayoutIdResultPayload> getA2UILayoutIdBySn(String sn) {
        requireSn(sn);
        return requestLayoutId(null, sn);
    }

    // ==================== 图片上传 ====================

    /**
     * 上传一张图片资源（从本地文件读取字节）。
     * <p>
     * 语义与 {@link #uploadImage(String, byte[])} 完全一致，只是省去调用方自己读文件。
     * 文件不存在或读取失败时同步抛出异常，不会发起请求。
     *
     * @param imageId 图片资源 id（必填，布局里用它引用）
     * @param file    本地图片文件
     * @return 成功时 {@code result.url} 可直接用于布局的图片 {@code src}
     * @throws IllegalArgumentException 文件为 null、不存在或不是普通文件
     * @throws java.io.UncheckedIOException 读取文件失败
     */
    public CompletableFuture<VivoCubeA2UIImageResultPayload> uploadImage(String imageId, File file) {
        requireText(imageId, "imageId");
        if (file == null) {
            throw new IllegalArgumentException("file must not be null");
        }
        if (!file.isFile()) {
            throw new IllegalArgumentException("file does not exist or is not a regular file: " + file);
        }
        byte[] data;
        try {
            data = Files.readAllBytes(file.toPath());
        } catch (IOException e) {
            throw new UncheckedIOException("failed to read image file: " + file, e);
        }
        return uploadImage(imageId, data);
    }
    /**
     * 上传一张图片资源，返回服务端存储后的 HTTP 访问地址。
     * <p>
     * 图片由 LineOS 服务端落盘（目录、访问前缀、容量上限由
     * {@code PluginServer.configureImageStorage} 配置），超出容量时服务端会
     * 按修改时间从旧到新删除旧图后再写入。重复上传同一个 {@code imageId} 表示覆盖。
     * <p>
     * 图片属于服务端资源，与具体模块无关，因此不需要模块定位参数。
     *
     * @param imageId 图片资源 id（必填，布局里用它引用）
     * @param data    图片原始字节（自动 Base64 传输）
     * @return 成功时 {@code result.url} 可直接用于布局的图片 {@code src}
     */
    public CompletableFuture<VivoCubeA2UIImageResultPayload> uploadImage(String imageId, byte[] data) {
        requireText(imageId, "imageId");
        requireData(data);
        return requestUploadImage(new VivoCubeA2UIImagePayload(imageId, data));
    }

    // ==================== 内部实现 ====================

    private CompletableFuture<VivoCubeA2UIImageResultPayload> requestUploadImage(VivoCubeA2UIImagePayload payload) {
        return envelopes.request(MessageType.VIVOCUBE_A2UI_IMAGE, payload, VivoCubeA2UIImageResultPayload.class);
    }

    private static void requireData(byte[] data) {
        if (data == null || data.length == 0) {
            throw new IllegalArgumentException("data must not be empty");
        }
    }

    private CompletableFuture<VivoCubeA2UIResultPayload> requestOperation(VivoCubeA2UIPayload payload) {
        return envelopes.request(MessageType.VIVOCUBE_A2UI, payload, VivoCubeA2UIResultPayload.class);
    }

    private CompletableFuture<VivoCubeA2UILayoutIdResultPayload> requestLayoutId(String moduleId, String sn) {
        return envelopes.request(MessageType.VIVOCUBE_A2UI_LAYOUT_ID,
                new VivoCubeA2UILayoutIdQueryPayload(moduleId, sn),
                VivoCubeA2UILayoutIdResultPayload.class);
    }

    private static void requireModuleId(String moduleId) {
        if (isBlank(moduleId)) {
            throw new IllegalArgumentException("moduleId must not be empty");
        }
    }

    private static void requireSn(String sn) {
        if (isBlank(sn)) {
            throw new IllegalArgumentException("sn must not be empty");
        }
    }

    private static void requireText(String value, String name) {
        if (isBlank(value)) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
