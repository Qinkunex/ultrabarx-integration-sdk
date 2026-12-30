package com.ultrabar.server;

import com.ultrabar.plugin.model.A2UIRefreshPayload;
import com.ultrabar.plugin.model.A2UIDataResultPayload;
import com.ultrabar.plugin.model.A2UIUpdateDataModelPayload;
import com.ultrabar.plugin.model.A2UIUpdateDataModelResultPayload;
import com.ultrabar.plugin.model.EventPayload;
import com.ultrabar.plugin.model.HotkeyPayload;
import com.ultrabar.plugin.model.HotkeyResultPayload;
import com.ultrabar.plugin.model.MessagePayload;
import com.ultrabar.plugin.model.MessageResultPayload;
import com.ultrabar.plugin.model.ModuleEventPayload;
import com.ultrabar.plugin.model.HostActionRequest;
import com.ultrabar.plugin.model.HostActionResultPayload;
import com.ultrabar.plugin.model.ErrorCodes;
import com.ultrabar.plugin.model.ModuleInfo;
import com.ultrabar.plugin.model.VivoCubeA2UILayoutIdQueryPayload;
import com.ultrabar.plugin.model.VivoCubeA2UILayoutIdResultPayload;
import com.ultrabar.plugin.model.VivoCubeA2UIImagePayload;
import com.ultrabar.plugin.model.VivoCubeA2UIImageResultPayload;
import com.ultrabar.plugin.model.VivoCubeA2UIPayload;
import com.ultrabar.plugin.model.VivoCubeA2UIResultPayload;

import java.util.Collections;
import java.util.List;

public interface PluginServerListener {
    default void onRegistered(PluginSession session) {
    }

    default void onUnregistered(PluginSession session) {
    }

    default void onActionsUpdated(PluginSession session) {
    }

    default void onEventReceived(PluginSession session, EventPayload event) {

    }

    /**
     * 模块事件没有被任何插件消费时的兜底回调。
     */
    default void onModuleEventFallback(ModuleEventPayload event) {

    }

    /**
     * 插件端刷新已存在的 A2UI 视图时触发（{@code PluginClient.refreshA2UI}）。
     * 刷新是局部内容替换，不会覆盖 {@link PluginSession} 缓存的完整卡片定义。
     * 返回值会作为 ack 回传给插件；返回 null 视为成功。
     * 若宿主处理失败（如找不到对应实例），可返回 success=false 的结果告知插件。
     */
    default A2UIDataResultPayload onA2UIRefresh(PluginSession session, A2UIRefreshPayload payload) {
        A2UIDataResultPayload r = new A2UIDataResultPayload();
        r.success = true;
        return r;
    }

    /**
     * 插件端上报 A2UI updateDataModel 时触发。
     * 此时 dataModel 已存入 {@link PluginSession} 中。
     * 返回值会作为 ack 回传给插件；返回 null 视为成功。
     * 若宿主处理失败（如应用 dataModel 出错），可返回 success=false 的结果告知插件。
     */
    default A2UIUpdateDataModelResultPayload onA2UIUpdateDataModel(PluginSession session, A2UIUpdateDataModelPayload payload) {
        A2UIUpdateDataModelResultPayload r = new A2UIUpdateDataModelResultPayload();
        r.success = true;
        return r;
    }

    /**
     * 插件查询模块列表时触发。宿主实现此方法返回模块数据，
     * 在线/离线过滤由服务端统一完成。
     *
     * @param session 发起查询的插件会话
     * @return 模块列表；返回全部模块即可。默认返回空列表。
     */
    default List<ModuleInfo> onQueryModules(PluginSession session) {
        return Collections.emptyList();
    }

    /**
     * 插件上报热键时触发（{@code PluginClient.sendHotkey / sendHotkeyDown / sendHotkeyUp}）。
     * <p>
     * {@code payload.action} 只有 down / up 两种，<b>每次热键调用至少回调 2 次</b>（down + up）；
     * {@code payload.pressType} 区分语义：
     * <ul>
     *   <li>short：插件调用 sendHotkey 的短按，down+up 由 SDK 自动补齐，
     *       组合键作为一个整体放在同一条消息的 keys 中，down 按按下顺序、up 按逆序到达</li>
     *   <li>long：插件调用 sendHotkeyDown/sendHotkeyUp 的长按；按住期间可能收到重复的 down
     *       （模拟键盘自动重复，如 PS 中 Ctrl+] 持续放大画笔）；插件 SDK 保证
     *       down 后长时间未 up 会自动补发一次 up</li>
     * </ul>
     * {@code payload.keys} 为原始按键码列表（与宿主平台一致，Windows 为 VK 码），
     * 组合键放在同一条消息的 keys 中一次性发送。
     * <p>
     * 返回值会作为 ack 回传给插件；返回 null 视为成功。
     * 若宿主执行失败，可返回 success=false 的结果告知插件。
     */
    default HotkeyResultPayload onHotkey(PluginSession session, HotkeyPayload payload) {
        HotkeyResultPayload r = new HotkeyResultPayload();
        r.success = true;
        return r;
    }

    /**
     * 插件请求唤出灵动魔方（{@code ModuleType.VIVO_CUBE}）模块的 A2UI 浮层时触发
     * （{@code PluginClient.vivoCube().openA2UI / openA2UIBySn}）。
     * <p>
     * {@code payload.moduleId} / {@code payload.sn} 二选一定位目标模块（另一个为 null）；
     * {@code payload.layout} 为布局 JSON，{@code payload.data} 为可选的初始数据。
     * 宿主需把指令下发给对应模块，并按模块回执返回结果：
     * <ul>
     *   <li>模块 ack：{@code return VivoCubeA2UIResultPayload.ok(layoutId);}</li>
     *   <li>模块 error：{@code return VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.NOT_OPENED);}</li>
     * </ul>
     * <p>
     * <b>必须返回明确结果</b>：默认实现返回 {@code NO_HANDLER} 失败，调用方据此可知宿主未接入。
     */
    default VivoCubeA2UIResultPayload onVivoCubeOpenA2UI(PluginSession session, VivoCubeA2UIPayload payload) {
        return VivoCubeA2UIResultPayload.fail(ErrorCodes.NO_HANDLER,
                "host did not implement onVivoCubeOpenA2UI", false);
    }

    /**
     * 插件请求替换灵动魔方模块 A2UI 布局时触发
     * （{@code PluginClient.vivoCube().setA2UILayout / setA2UILayoutBySn}）。
     * {@code payload.layout} 为新布局 JSON。
     * <p>
     * <b>必须返回明确结果</b>：默认实现返回 {@code NO_HANDLER} 失败。
     */
    default VivoCubeA2UIResultPayload onVivoCubeSetA2UILayout(PluginSession session, VivoCubeA2UIPayload payload) {
        return VivoCubeA2UIResultPayload.fail(ErrorCodes.NO_HANDLER,
                "host did not implement onVivoCubeSetA2UILayout", false);
    }

    /**
     * 插件请求刷新灵动魔方模块 A2UI 数据时触发
     * （{@code PluginClient.vivoCube().setA2UIData / setA2UIDataBySn}）。
     * {@code payload.data} 为新数据 JSON，{@code payload.merge} 为 true 表示合并、false 表示整体替换。
     * <p>
     * 模块未 open 时下发数据会失败，此时应返回
     * {@code VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.NOT_OPENED)}。
     * <p>
     * <b>必须返回明确结果</b>：默认实现返回 {@code NO_HANDLER} 失败。
     */
    default VivoCubeA2UIResultPayload onVivoCubeSetA2UIData(PluginSession session, VivoCubeA2UIPayload payload) {
        return VivoCubeA2UIResultPayload.fail(ErrorCodes.NO_HANDLER,
                "host did not implement onVivoCubeSetA2UIData", false);
    }

    /**
     * 插件请求关闭灵动魔方模块 A2UI 浮层时触发
     * （{@code PluginClient.vivoCube().closeA2UI / closeA2UIBySn}）。
     * <p>
     * <b>必须返回明确结果</b>：默认实现返回 {@code NO_HANDLER} 失败。
     */
    default VivoCubeA2UIResultPayload onVivoCubeCloseA2UI(PluginSession session, VivoCubeA2UIPayload payload) {
        return VivoCubeA2UIResultPayload.fail(ErrorCodes.NO_HANDLER,
                "host did not implement onVivoCubeCloseA2UI", false);
    }

    /**
     * 插件查询灵动魔方模块当前 A2UI 界面版本号时触发
     * （{@code PluginClient.vivoCube().getA2UILayoutId / getA2UILayoutIdBySn}）。
     * <p>
     * 成功返回 {@code return VivoCubeA2UILayoutIdResultPayload.ok(layoutId);}（0 表示未下发过布局）；
     * 模块离线等失败场景返回 {@code VivoCubeA2UILayoutIdResultPayload.fail(VivoCubeA2UIError.NOT_CONNECTED)}。
     * <p>
     * <b>必须返回明确结果</b>：默认实现返回 {@code NO_HANDLER} 失败。
     */
    default VivoCubeA2UILayoutIdResultPayload onVivoCubeGetA2UILayoutId(PluginSession session,
                                                                      VivoCubeA2UILayoutIdQueryPayload payload) {
        return VivoCubeA2UILayoutIdResultPayload.fail(ErrorCodes.NO_HANDLER,
                "host did not implement onVivoCubeGetA2UILayoutId", false);
    }

    /**
     * 插件上传灵动魔方模块的图片资源成功后触发
     * （{@code PluginClient.vivoCube().uploadImage}）。
     * <p>
     * 存储由 {@link PluginServer#configureImageStorage} 配置的目录完成：
     * 落盘、生成访问地址、按容量上限淘汰旧图都由 SDK 处理，宿主无需实现存储逻辑，
     * 这里只用于感知上传结果（记录业务日志、同步界面等）。
     * <p>
     * {@code payload.imageId} 为布局引用的资源 id，{@code payload.data} 为图片原始字节，
     * {@code result.url} 为可访问地址。本回调抛异常不会影响已返回给插件的结果。
     */
    default void onVivoCubeImageUploaded(PluginSession session, VivoCubeA2UIImagePayload payload,
                                         VivoCubeA2UIImageResultPayload result) {
    }

    /**
     * 插件向指定实例发送消息时触发（{@code PluginClient.sendMessage}）。
     * <p>
     * {@code payload.destination} 为消息透传目的地（{@code MessageDestination} 枚举，
     * 默认 ULTRA_WORKSPACE_PLUGIN，即透传到 Ultra WorkSpace PLUGIN 端；其他透传场景由插件在 payload 中指定）；
     * {@code payload.pluginId} 为目标插件实例 id（由接收端定义与解释），
     * {@code payload.message} 为消息内容，类型为 {@code Object}
     * （字符串按原样传输，Map / List / POJO 等序列化为 JSON 结构）。
     * <p>
     * 返回值会作为 ack 回传给插件；返回 null 视为成功。
     * 若处理失败，可返回 success=false 的结果告知插件。
     */
    default MessageResultPayload onMessage(PluginSession session, MessagePayload payload) {
        MessageResultPayload r = new MessageResultPayload();
        r.success = true;
        return r;
    }

    /**
     * 插件请求在宿主（PC）端执行动作时触发（{@code PluginClient.sendHostAction}）。
     * <p>
     * 通过 {@code request.action}（{@code HostAction} 枚举）准确区分动作类型：
     * OPEN_FILE / START_APP / OPEN_BROWSER / INPUT_TEXT / EXEC_CMD；
     * {@code request.params} 为该动作的参数集合（如 path / url / text / cmd / launchMode），
     * 各动作的参数键由 {@code HostActionRequest} 的 Builder 保证。
     * <p>
     * 返回值会作为 ack 回传给插件；返回 null 视为成功。
     * 若执行失败，可返回 success=false 的结果告知插件。
     */
    default HostActionResultPayload onHostAction(PluginSession session, HostActionRequest request) {
        HostActionResultPayload r = new HostActionResultPayload();
        r.success = true;
        return r;
    }

}
