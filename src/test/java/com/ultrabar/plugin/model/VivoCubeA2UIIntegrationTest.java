package com.ultrabar.plugin.model;

import com.ultrabar.plugin.PluginClient;
import com.ultrabar.plugin.callback.PluginListener;
import com.ultrabar.server.PluginRegisterHandler;
import com.ultrabar.server.PluginServer;
import com.ultrabar.server.PluginServerListener;
import com.ultrabar.server.PluginSession;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/**
 * 灵动魔方（VivoCube）A2UI 接口端到端集成测试：真实 Netty server + client。
 * <p>
 * 客户端侧通过 {@code client.vivoCube()} 访问独立 API，与通用 A2UI 方法区分开；
 * 每个操作支持 moduleId / sn 两种定位方式（各一个重载）。
 */
public class VivoCubeA2UIIntegrationTest {

    private static final String PKG = "com.test.vivocube";
    private static final String MODULE_ID = "cube-01";
    private static final String SN = "SN-0001";

    private PluginServer server;
    private PluginClient client;
    private int serverPort;

    @org.junit.Rule
    public final org.junit.rules.TemporaryFolder tempFolder = new org.junit.rules.TemporaryFolder();

    @Before
    public void setUp() throws Exception {
        server = new PluginServer(0);
        server.setAutoPullA2UIDataOnRegister(false);
        server.setRegisterHandler(new PluginRegisterHandler() {
            @Override
            public RegisterResultPayload handleRegister(RegisterPayload request) {
                RegisterResultPayload result = new RegisterResultPayload();
                result.success = true;
                result.configServer = new ConfigServer();
                result.configServer.port = 100;
                result.sessionToken = UUID.randomUUID().toString();
                return result;
            }
        });
        server.start();
        serverPort = server.getPort();
    }

    @After
    public void tearDown() throws Exception {
        if (client != null) {
            try {
                client.stop();
            } catch (Exception ignored) {
            }
            client = null;
        }
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    /** 启动 client 并完成注册，注册后把 listener 换成传入的实现。 */
    private void startClient(final PluginServerListener target) throws Exception {
        final CountDownLatch registered = new CountDownLatch(1);
        server.setListener(new PluginServerListener() {
            @Override
            public void onRegistered(PluginSession session) {
                registered.countDown();
            }
        });

        client = new PluginClient("127.0.0.1", serverPort);
        RegisterPayload rp = new RegisterPayload();
        rp.name = "VivoCubeTestPlugin";
        rp.packageName = PKG;
        client.setRegisterConfig(rp);
        client.setPluginListener(new PluginListener() {
            @Override
            public void onRegisterSuccess(RegisterResultPayload payload) {
            }

            @Override
            public void onCall(CallPayload payload, com.ultrabar.plugin.callback.CallResponder responder) {
            }
        });

        client.startAsync().get(5, TimeUnit.SECONDS);
        assertTrue("client 注册超时", registered.await(5, TimeUnit.SECONDS));
        server.setListener(target);
    }

    /** 记录所有 VivoCube A2UI 回调的 listener。 */
    private static class RecordingListener implements PluginServerListener {
        final List<VivoCubeA2UIPayload> operations = new ArrayList<VivoCubeA2UIPayload>();
        VivoCubeA2UILayoutIdQueryPayload layoutIdQuery;
        boolean failAll;
        int layoutId = 7;

        @Override
        public synchronized VivoCubeA2UIResultPayload onVivoCubeOpenA2UI(PluginSession session,
                                                                        VivoCubeA2UIPayload payload) {
            operations.add(payload);
            return result();
        }

        @Override
        public synchronized VivoCubeA2UIResultPayload onVivoCubeSetA2UILayout(PluginSession session,
                                                                             VivoCubeA2UIPayload payload) {
            operations.add(payload);
            return result();
        }

        @Override
        public synchronized VivoCubeA2UIResultPayload onVivoCubeSetA2UIData(PluginSession session,
                                                                            VivoCubeA2UIPayload payload) {
            operations.add(payload);
            return result();
        }

        @Override
        public synchronized VivoCubeA2UIResultPayload onVivoCubeCloseA2UI(PluginSession session,
                                                                          VivoCubeA2UIPayload payload) {
            operations.add(payload);
            return result();
        }

        @Override
        public synchronized VivoCubeA2UILayoutIdResultPayload onVivoCubeGetA2UILayoutId(
                PluginSession session, VivoCubeA2UILayoutIdQueryPayload payload) {
            layoutIdQuery = payload;
            if (failAll) {
                VivoCubeA2UILayoutIdResultPayload r = new VivoCubeA2UILayoutIdResultPayload();
                r.success = false;
                r.error = ErrorInfo.of("MODULE_OFFLINE", "模块未连接", false, null);
                return r;
            }
            return new VivoCubeA2UILayoutIdResultPayload(layoutId);
        }

        private VivoCubeA2UIResultPayload result() {
            if (!failAll) {
                return new VivoCubeA2UIResultPayload(true);
            }
            VivoCubeA2UIResultPayload r = new VivoCubeA2UIResultPayload(false);
            r.error = ErrorInfo.of("MODULE_OFFLINE", "模块未连接", false, null);
            return r;
        }

        synchronized VivoCubeA2UIPayload last() {
            return operations.isEmpty() ? null : operations.get(operations.size() - 1);
        }
    }

    // ====== 1. 按 moduleId open：layout + data 完整透传到服务端 ======

    @Test
    public void testOpenA2UIByModuleId() throws Exception {
        RecordingListener listener = new RecordingListener();
        startClient(listener);

        String layout = "{\"type\":\"column\",\"children\":[]}";
        String data = "{\"title\":\"天气\"}";
        VivoCubeA2UIResultPayload ack = client.vivoCube()
                .openA2UI(MODULE_ID, layout, data)
                .get(3, TimeUnit.SECONDS);

        assertTrue("open 应成功", ack.success);
        VivoCubeA2UIPayload p = listener.last();
        assertNotNull("服务端应收到 open 回调", p);
        assertEquals(VivoCubeA2UIAction.OPEN, p.action);
        assertEquals(MODULE_ID, p.moduleId);
        assertNull("按 moduleId 定位时不应携带 sn", p.sn);
        assertEquals(layout, p.layout);
        assertEquals(data, p.data);
        assertNotNull(p.timestamp);
    }

    // ====== 2. 按 sn open：只带 sn，不带 moduleId ======

    @Test
    public void testOpenA2UIBySn() throws Exception {
        RecordingListener listener = new RecordingListener();
        startClient(listener);

        assertTrue(client.vivoCube().openA2UIBySn(SN, "{\"type\":\"row\"}", null)
                .get(3, TimeUnit.SECONDS).success);

        VivoCubeA2UIPayload p = listener.last();
        assertEquals(VivoCubeA2UIAction.OPEN, p.action);
        assertEquals(SN, p.sn);
        assertNull(p.moduleId);
        assertNull("未传 data 时不应携带", p.data);
    }

    // ====== 3. layout / data / close 分别命中各自回调 ======

    @Test
    public void testLayoutDataCloseDispatch() throws Exception {
        RecordingListener listener = new RecordingListener();
        startClient(listener);

        String layout2 = "{\"type\":\"row\"}";
        assertTrue(client.vivoCube().setA2UILayout(MODULE_ID, layout2).get(3, TimeUnit.SECONDS).success);

        String data2 = "{\"title\":\"新标题\"}";
        assertTrue(client.vivoCube().setA2UIDataBySn(SN, data2, true).get(3, TimeUnit.SECONDS).success);

        assertTrue(client.vivoCube().closeA2UI(MODULE_ID).get(3, TimeUnit.SECONDS).success);

        assertEquals("三次操作应各回调一次", 3, listener.operations.size());

        VivoCubeA2UIPayload layoutOp = listener.operations.get(0);
        assertEquals(VivoCubeA2UIAction.LAYOUT, layoutOp.action);
        assertEquals(MODULE_ID, layoutOp.moduleId);
        assertEquals(layout2, layoutOp.layout);

        VivoCubeA2UIPayload dataOp = listener.operations.get(1);
        assertEquals(VivoCubeA2UIAction.DATA, dataOp.action);
        assertEquals(SN, dataOp.sn);
        assertEquals(data2, dataOp.data);
        assertEquals(Boolean.TRUE, dataOp.merge);

        VivoCubeA2UIPayload closeOp = listener.operations.get(2);
        assertEquals(VivoCubeA2UIAction.CLOSE, closeOp.action);
        assertNull(closeOp.layout);
        assertNull(closeOp.data);
    }

    // ====== 4. *BySn 重载：layout / data / close ======

    @Test
    public void testBySnOverloads() throws Exception {
        RecordingListener listener = new RecordingListener();
        startClient(listener);

        assertTrue(client.vivoCube().setA2UILayoutBySn(SN, "{\"type\":\"row\"}")
                .get(3, TimeUnit.SECONDS).success);
        assertTrue(client.vivoCube().setA2UIDataBySn(SN, "{}", false)
                .get(3, TimeUnit.SECONDS).success);
        assertTrue(client.vivoCube().closeA2UIBySn(SN).get(3, TimeUnit.SECONDS).success);

        assertEquals(3, listener.operations.size());
        for (VivoCubeA2UIPayload p : listener.operations) {
            assertEquals("BySn 重载只应带 sn", SN, p.sn);
            assertNull(p.moduleId);
        }
        assertEquals(VivoCubeA2UIAction.LAYOUT, listener.operations.get(0).action);
        assertEquals(VivoCubeA2UIAction.DATA, listener.operations.get(1).action);
        assertEquals(Boolean.FALSE, listener.operations.get(1).merge);
        assertEquals(VivoCubeA2UIAction.CLOSE, listener.operations.get(2).action);
    }

    // ====== 5. getA2UILayoutId：返回宿主提供的版本号 ======

    @Test
    public void testGetA2UILayoutId() throws Exception {
        RecordingListener listener = new RecordingListener();
        listener.layoutId = 42;
        startClient(listener);

        VivoCubeA2UILayoutIdResultPayload ack = client.vivoCube()
                .getA2UILayoutId(MODULE_ID)
                .get(3, TimeUnit.SECONDS);

        assertTrue(ack.success);
        assertEquals(Integer.valueOf(42), ack.layoutId);
        assertNotNull("服务端应收到查询回调", listener.layoutIdQuery);
        assertEquals(MODULE_ID, listener.layoutIdQuery.moduleId);
        assertNull(listener.layoutIdQuery.sn);
        assertNotNull(listener.layoutIdQuery.timestamp);
        assertTrue("查询不应触发操作类回调", listener.operations.isEmpty());
    }

    // ====== 6. getA2UILayoutIdBySn ======

    @Test
    public void testGetA2UILayoutIdBySn() throws Exception {
        RecordingListener listener = new RecordingListener();
        listener.layoutId = 9;
        startClient(listener);

        VivoCubeA2UILayoutIdResultPayload ack = client.vivoCube()
                .getA2UILayoutIdBySn(SN)
                .get(3, TimeUnit.SECONDS);

        assertTrue(ack.success);
        assertEquals(Integer.valueOf(9), ack.layoutId);
        assertEquals(SN, listener.layoutIdQuery.sn);
        assertNull(listener.layoutIdQuery.moduleId);
    }

    // ====== 7. 宿主失败回传 ======

    @Test
    public void testHostFailurePropagates() throws Exception {
        RecordingListener listener = new RecordingListener();
        listener.failAll = true;
        startClient(listener);

        VivoCubeA2UIResultPayload ack = client.vivoCube()
                .openA2UI(MODULE_ID, "{}", null)
                .get(3, TimeUnit.SECONDS);
        assertFalse("宿主失败应回传", ack.success);
        assertEquals("MODULE_OFFLINE", ack.error.code);

        VivoCubeA2UILayoutIdResultPayload idAck = client.vivoCube()
                .getA2UILayoutId(MODULE_ID)
                .get(3, TimeUnit.SECONDS);
        assertFalse(idAck.success);
        assertEquals("MODULE_OFFLINE", idAck.error.code);
    }

    // ====== 8. 客户端参数校验：定位标识与 layout/data 必填 ======

    @Test
    public void testClientValidation() throws Exception {
        RecordingListener listener = new RecordingListener();
        startClient(listener);

        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().openA2UI(null, "{}", null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().openA2UIBySn("  ", "{}", null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().openA2UI(MODULE_ID, null, null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().setA2UILayout(MODULE_ID, "  ");
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().setA2UIDataBySn(SN, null, false);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().closeA2UI("");
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().getA2UILayoutId(null);
            }
        });

        assertTrue("校验失败不应发请求", listener.operations.isEmpty());
        assertNull(listener.layoutIdQuery);
    }

    // ====== 9. 服务端兜底回调：宿主未实现时必须明确失败（不能静默成功） ======

    @Test
    public void testDefaultListenerReturnsNoHandler() throws Exception {
        startClient(new PluginServerListener() {
        });

        VivoCubeA2UIResultPayload openAck = client.vivoCube()
                .openA2UI(MODULE_ID, "{}", null).get(3, TimeUnit.SECONDS);
        assertFalse("未实现回调不应返回成功", openAck.success);
        assertEquals(ErrorCodes.NO_HANDLER, openAck.error.code);
        assertNotNull("失败必须带错误描述", openAck.error.message);

        VivoCubeA2UIResultPayload layoutAck = client.vivoCube()
                .setA2UILayout(MODULE_ID, "{}").get(3, TimeUnit.SECONDS);
        assertFalse(layoutAck.success);
        assertEquals(ErrorCodes.NO_HANDLER, layoutAck.error.code);

        VivoCubeA2UIResultPayload dataAck = client.vivoCube()
                .setA2UIData(MODULE_ID, "{}", false).get(3, TimeUnit.SECONDS);
        assertFalse(dataAck.success);
        assertEquals(ErrorCodes.NO_HANDLER, dataAck.error.code);

        VivoCubeA2UIResultPayload closeAck = client.vivoCube()
                .closeA2UI(MODULE_ID).get(3, TimeUnit.SECONDS);
        assertFalse(closeAck.success);
        assertEquals(ErrorCodes.NO_HANDLER, closeAck.error.code);

        VivoCubeA2UILayoutIdResultPayload idAck = client.vivoCube()
                .getA2UILayoutId(MODULE_ID).get(3, TimeUnit.SECONDS);
        assertFalse("未实现查询不应返回成功", idAck.success);
        assertEquals(ErrorCodes.NO_HANDLER, idAck.error.code);
        assertNull(idAck.layoutId);
    }

    // ====== 10. 设备错误码与 layoutId 回填：结果可区分成功/失败原因 ======

    @Test
    public void testDeviceErrorCodeAndLayoutIdEcho() throws Exception {
        startClient(new PluginServerListener() {
            @Override
            public VivoCubeA2UIResultPayload onVivoCubeOpenA2UI(PluginSession session,
                                                               VivoCubeA2UIPayload payload) {
                // 成功并回填版本号，插件无需再查一次
                return VivoCubeA2UIResultPayload.ok(Integer.valueOf(5));
            }

            @Override
            public VivoCubeA2UIResultPayload onVivoCubeSetA2UIData(PluginSession session,
                                                                   VivoCubeA2UIPayload payload) {
                // 未 open 就刷数据：设备 409
                return VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.NOT_OPENED);
            }

            @Override
            public VivoCubeA2UIResultPayload onVivoCubeSetA2UILayout(PluginSession session,
                                                                     VivoCubeA2UIPayload payload) {
                // 布局非法 422，附加自己的定位信息
                return VivoCubeA2UIResultPayload.fail(VivoCubeA2UIError.INVALID_LAYOUT, "card 缺少 title 字段");
            }

            @Override
            public VivoCubeA2UILayoutIdResultPayload onVivoCubeGetA2UILayoutId(
                    PluginSession session, VivoCubeA2UILayoutIdQueryPayload payload) {
                return VivoCubeA2UILayoutIdResultPayload.fail(VivoCubeA2UIError.NOT_CONNECTED);
            }
        });

        VivoCubeA2UIResultPayload openAck = client.vivoCube()
                .openA2UI(MODULE_ID, "{}", null).get(3, TimeUnit.SECONDS);
        assertTrue(openAck.success);
        assertEquals("open 应回填指令生效后的 layoutId", Integer.valueOf(5), openAck.layoutId);

        VivoCubeA2UIResultPayload dataAck = client.vivoCube()
                .setA2UIData(MODULE_ID, "{}", false).get(3, TimeUnit.SECONDS);
        assertFalse(dataAck.success);
        assertEquals("设备错误码应以数字回传", "409", dataAck.error.code);
        assertEquals(VivoCubeA2UIError.NOT_OPENED.description(), dataAck.error.message);
        assertEquals(Boolean.FALSE, dataAck.error.retryable);

        VivoCubeA2UIResultPayload layoutAck = client.vivoCube()
                .setA2UILayout(MODULE_ID, "{}").get(3, TimeUnit.SECONDS);
        assertFalse(layoutAck.success);
        assertEquals("422", layoutAck.error.code);
        assertEquals("card 缺少 title 字段", layoutAck.error.message);

        VivoCubeA2UILayoutIdResultPayload idAck = client.vivoCube()
                .getA2UILayoutId(MODULE_ID).get(3, TimeUnit.SECONDS);
        assertFalse(idAck.success);
        assertEquals("-1", idAck.error.code);
        assertEquals(Boolean.TRUE, idAck.error.retryable);
    }

    // ====== 11. 图片上传：byte[] 原样到达服务端，返回处理结果 ======

    @Test
    public void testUploadImage() throws Exception {
        final List<VivoCubeA2UIImagePayload> images = new ArrayList<VivoCubeA2UIImagePayload>();
        startClient(new PluginServerListener() {
            @Override
            public synchronized void onVivoCubeImageUploaded(PluginSession session,
                                                             VivoCubeA2UIImagePayload payload,
                                                             VivoCubeA2UIImageResultPayload result) {
                images.add(payload);
            }
        });
        File dir = tempFolder.newFolder("images");
        server.configureImageStorage(dir, "http://127.0.0.1:8080/a2ui-images", 8L * 1024 * 1024);

        byte[] bytes = new byte[]{1, 2, 3, 4, 5, (byte) 0xFF};
        VivoCubeA2UIImageResultPayload ack = client.vivoCube()
                .uploadImage("album-cover", bytes)
                .get(3, TimeUnit.SECONDS);

        assertTrue("上传应成功", ack.success);
        assertEquals("album-cover", ack.imageId);
        assertEquals("应按前缀拼出访问地址",
                "http://127.0.0.1:8080/a2ui-images/album-cover.bin", ack.url);
        assertTrue("文件应落盘", new File(dir, "album-cover.bin").isFile());
        assertArrayEquals("字节应无损耗落盘", bytes,
                java.nio.file.Files.readAllBytes(new File(dir, "album-cover.bin").toPath()));

        assertEquals(1, images.size());
        VivoCubeA2UIImagePayload p = images.get(0);
        assertEquals("album-cover", p.imageId);
        assertNotNull(p.timestamp);

        // PNG 头自动识别扩展名
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 9, 9};
        VivoCubeA2UIImageResultPayload pngAck = client.vivoCube()
                .uploadImage("logo", png).get(3, TimeUnit.SECONDS);
        assertTrue(pngAck.success);
        assertEquals("http://127.0.0.1:8080/a2ui-images/logo.png", pngAck.url);
        assertTrue(new File(dir, "logo.png").isFile());
        assertEquals("logo", images.get(1).imageId);
    }

    // ====== 12. 图片上传：未配置存储 / 超出容量都要明确失败 ======

    @Test
    public void testUploadImageFailure() throws Exception {
        startClient(new PluginServerListener() {
        });

        // 未配置存储
        VivoCubeA2UIImageResultPayload notConfigured = client.vivoCube()
                .uploadImage("cover", new byte[]{1}).get(3, TimeUnit.SECONDS);
        assertFalse(notConfigured.success);
        assertEquals(ErrorCodes.IMAGE_STORAGE_NOT_CONFIGURED, notConfigured.error.code);
        assertNotNull(notConfigured.error.message);

        // 单张图片就超过容量上限
        File dir = tempFolder.newFolder("images-small");
        server.configureImageStorage(dir, "http://127.0.0.1:8080/a2ui-images", 4L);
        VivoCubeA2UIImageResultPayload tooBig = client.vivoCube()
                .uploadImage("big", new byte[]{1, 2, 3, 4, 5}).get(3, TimeUnit.SECONDS);
        assertFalse(tooBig.success);
        assertEquals(ErrorCodes.IMAGE_STORAGE_FULL, tooBig.error.code);
        assertEquals("拒绝写入时不应留下文件", 0, dir.list().length);
    }

    // ====== 12b. 容量超限：按修改时间删除较早上传的文件 ======

    @Test
    public void testUploadImageEvictsOldest() throws Exception {
        startClient(new PluginServerListener() {
        });
        File dir = tempFolder.newFolder("images-evict");
        // 每个文件 10 字节，目录上限 25 字节 → 最多容纳 2 个
        server.configureImageStorage(dir, "http://127.0.0.1:8080/a2ui-images", 25L);

        byte[] a = new byte[10];
        byte[] b = new byte[10];
        byte[] c = new byte[10];
        a[0] = 1;
        b[0] = 2;
        c[0] = 3;

        assertTrue(client.vivoCube().uploadImage("first", a).get(3, TimeUnit.SECONDS).success);
        Thread.sleep(20);
        assertTrue(client.vivoCube().uploadImage("second", b).get(3, TimeUnit.SECONDS).success);
        assertEquals(2, dir.list().length);

        Thread.sleep(20);
        assertTrue(client.vivoCube().uploadImage("third", c).get(3, TimeUnit.SECONDS).success);

        assertFalse("最早上传的文件应被清除", new File(dir, "first.bin").exists());
        assertTrue(new File(dir, "second.bin").isFile());
        assertTrue(new File(dir, "third.bin").isFile());
        assertEquals("目录不应超过上限", 2, dir.list().length);
    }

    // ====== 12c. 重复 imageId 覆盖，不重复占用容量 ======

    @Test
    public void testUploadImageOverwrite() throws Exception {
        startClient(new PluginServerListener() {
        });
        File dir = tempFolder.newFolder("images-overwrite");
        server.configureImageStorage(dir, "http://127.0.0.1:8080/a2ui-images/", 100L);

        assertTrue(client.vivoCube().uploadImage("cover", new byte[]{1, 1})
                .get(3, TimeUnit.SECONDS).success);
        VivoCubeA2UIImageResultPayload second = client.vivoCube()
                .uploadImage("cover", new byte[]{2, 2, 2})
                .get(3, TimeUnit.SECONDS);

        assertTrue(second.success);
        assertEquals("前缀末尾的 / 不应重复", "http://127.0.0.1:8080/a2ui-images/cover.bin",
                second.url);
        assertEquals("同 id 应覆盖而不是新增", 1, dir.list().length);
        assertEquals(3, new File(dir, "cover.bin").length());
    }

    // ====== 13. 图片上传：客户端参数校验 ======

    @Test
    public void testUploadImageValidation() throws Exception {
        startClient(new PluginServerListener() {
        });

        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().uploadImage("  ", new byte[]{1});
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().uploadImage("cover", (byte[]) null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().uploadImage("cover", new byte[0]);
            }
        });
    }

    // ====== 13b. uploadImage(File) 重载：读文件后走同一存储链路 ======

    @Test
    public void testUploadImageFromFile() throws Exception {
        startClient(new PluginServerListener() {
        });
        File dir = tempFolder.newFolder("images-file");
        server.configureImageStorage(dir, "http://127.0.0.1:8080/a2ui-images", 1024L);

        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};
        File source = tempFolder.newFile("source.png");
        java.nio.file.Files.write(source.toPath(), png);

        VivoCubeA2UIImageResultPayload ack = client.vivoCube()
                .uploadImage("logo", source).get(3, TimeUnit.SECONDS);

        assertTrue("从文件上传应成功", ack.success);
        assertEquals("logo", ack.imageId);
        assertEquals("http://127.0.0.1:8080/a2ui-images/logo.png", ack.url);
        assertArrayEquals("文件内容应原样落盘", png,
                java.nio.file.Files.readAllBytes(new File(dir, "logo.png").toPath()));

        // 文件不存在 / 为 null 时同步报错，不发请求
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().uploadImage("logo", new File(source.getParentFile(), "not-exists.png"));
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().uploadImage("logo", (File) null);
            }
        });
        assertIllegalArgument(new Runnable() {
            @Override
            public void run() {
                client.vivoCube().uploadImage("  ", source);
            }
        });
    }

    // ====== 14. 错误码枚举与设备码双向一致 ======

    @Test
    public void testErrorCodeLookup() {
        assertEquals(VivoCubeA2UIError.NOT_CONNECTED, VivoCubeA2UIError.fromCode(-1));
        assertEquals(VivoCubeA2UIError.INVALID_PARAM, VivoCubeA2UIError.fromCode(400));
        assertEquals(VivoCubeA2UIError.FRAME_TIMEOUT, VivoCubeA2UIError.fromCode(408));
        assertEquals(VivoCubeA2UIError.NOT_OPENED, VivoCubeA2UIError.fromCode(409));
        assertEquals(VivoCubeA2UIError.TOO_LARGE, VivoCubeA2UIError.fromCode(413));
        assertEquals(VivoCubeA2UIError.INVALID_LAYOUT, VivoCubeA2UIError.fromCode(422));
        assertNull("未知错误码应返回 null", VivoCubeA2UIError.fromCode(999));

        assertTrue(VivoCubeA2UIError.NOT_CONNECTED.retryable());
        assertFalse(VivoCubeA2UIError.INVALID_LAYOUT.retryable());
        assertEquals("422", VivoCubeA2UIError.INVALID_LAYOUT.toErrorInfo().code);
    }

    private static void assertIllegalArgument(Runnable action) {
        try {
            action.run();
            fail("应抛 IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // ok
        }
    }
}
