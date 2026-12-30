# Ultrabar Plugin SDK Guide

> Language: [中文](./README_zh.md) | **English** | [日本語](./README_ja.md)

> Applicable version: ultrabarIntegrated 1.1.0+ (protocol version = 2)
> Target readers: third-party plugin developers integrating with LineOS (Ultrabar)
> Prerequisites: familiar with Android Service and Gradle dependency configuration

---

## Table of Contents

1. [SDK Overview](#1-sdk-overview)
2. [Quick Start](#2-quick-start)
3. [Core Concepts and Communication Model](#3-core-concepts-and-communication-model)
4. [Scenario App Capabilities (Action Registration and Execution)](#4-scenario-app-capabilities-action-registration-and-execution)
5. [A2UI Generative UI](#5-a2ui-generative-ui)
6. [Module Events (DOT_KEY / KNOB_KEY)](#6-module-events-dot_key--knob_key--vivo_cube)
7. [Hotkeys and Messages](#7-hotkeys-and-messages)
8. [Callback Quick Reference](#8-callback-quick-reference)
9. [Notes and FAQ](#9-notes-and-faq)

---

## 1. SDK Overview

The Ultrabar plugin SDK is built on Netty and implements bidirectional communication between the plugin App and LineOS. The transport protocol is **one UTF-8 JSON per line** (`\n` framing), and all requests/responses use an asynchronous model (`CompletableFuture`).

| Role                        | Class                              | Responsibility                                                                                     |
| --------------------------- | ---------------------------------- | -------------------------------------------------------------------------------------------------- |
| Plugin side (your App)      | `com.ultrabar.plugin.PluginClient` | Register, report Actions, handle describe / get_options / call, report A2UI data                   |
| LineOS side                 | `com.ultrabar.server.PluginServer` | Manage plugin sessions, initiate calls to plugins, cache A2UI data                                 |

**As a third-party developer, you only need to integrate `PluginClient`.** LineOS periodically scans the plugin services declared in `AndroidManifest.xml` and starts them automatically (already-running ones are skipped).

The plugin SDK provides four major capabilities:

1. **Scenario app capabilities**: the plugin declares to LineOS "what I can do" (e.g. play, pause), and LineOS calls back into the plugin to execute when the user triggers it.
2. **A2UI generative UI**: the plugin describes UI structure and data in JSON, LineOS renders it as native UI, and user interactions are passed back to the plugin.
3. **Module events**: receive real-time events from LineOS hardware modules (DOT_KEY buttons, KNOB_KEY knob, etc.).
4. **Hotkeys and messages**: inject key presses into the PC side (single key / key combination / long press), or exchange messages bidirectionally with LineOS (supporting strings and structured objects).

---

## 2. Quick Start

### 2.1 Add the Dependency

`build.gradle`:

```groovy
repositories {
    maven { url 'https://jitpack.io' }
}

dependencies {
    implementation 'com.github.Qinkunex:ultrabarx-integration-sdk:1.1.1'
    implementation "io.netty:netty-all:4.1.94.Final"
    implementation "com.fasterxml.jackson.core:jackson-databind:2.15.2"
    implementation "org.slf4j:slf4j-simple:2.0.7"
}

android {
    packagingOptions {
        exclude 'META-INF/INDEX.LIST'
        exclude 'META-INF/io.netty.versions.properties'
    }
}
```

> ⚠️ Both `exclude` entries in `packagingOptions` **must be configured**, otherwise Netty resource file conflicts cause the build to fail during packaging.

### 2.2 Configure AndroidManifest

Declare a background service; LineOS discovers and launches your plugin through this service:

```xml
<manifest ...>
    <!-- Network permission (required even for local loopback communication) -->
    <uses-permission android:name="android.permission.INTERNET" />

    <application ...>
        <service
            android:name=".service.BackgroundService"
            android:enabled="true"
            android:exported="true"
            android:permission="com.ultrabar.plugin.SERVER_REGISER_PERMISSION">
            <!-- value must equal your applicationId -->
            <meta-data android:name="ultrabar.plugin" android:value="com.example.music" />
        </service>
    </application>
</manifest>
```

**Three mandatory requirements:**

| Configuration             | Description                                                                                                 |
| ------------------------- | ----------------------------------------------------------------------------------------------------------- |
| `meta-data android:value` | Must equal `applicationId`; LineOS uses it as the plugin's unique identifier (packageName)                  |
| `android:exported="true"` | Must be exported, otherwise LineOS cannot launch the service                                               |
| `android:permission`      | Fixed to `com.ultrabar.plugin.SERVER_REGISER_PERMISSION` to prevent other apps from impersonating it        |

### 2.3 Minimal Runnable Demo

Initialize and start `PluginClient` in the service's `onCreate()`:

```java
public class BackgroundService extends Service {
    private static final String TAG = "BackgroundService";
    private static final String CHANNEL_ID = "plugin_bg_channel";

    private PluginClient client;

    @Override
    public void onCreate() {
        super.onCreate();

        // Android 8.0+ foreground service requirement: notification channel + startForeground
        createNotificationChannel();
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("插件服务运行中")
                .setSmallIcon(android.R.drawable.ic_menu_info_details)
                .build();
        startForeground(1001, notification);

        startPluginClient();
    }

    private void startPluginClient() {
        client = new PluginClient();

        // 1. Registration info: name is the display name; packageName must equal applicationId
        RegisterPayload rp = new RegisterPayload();
        rp.name = "示例音乐插件";
        rp.packageName = "com.example.music";
        client.setRegisterConfig(rp);

        // 2. Declare the supported Action list
        ActionSummary play = new ActionSummary();
        play.actionId = "music.play";
        play.name = "播放";
        play.description = "在指定设备上播放音乐";

        ActionSummary pause = new ActionSummary();
        pause.actionId = "music.pause";
        pause.name = "暂停";
        pause.description = "暂停指定设备的播放";

        client.setActionsConfig(new ActionsPayload(Arrays.asList(play, pause)));

        // 3. Set the listener (all callbacks are optional overrides)
        client.setPluginListener(new PluginListener() {
            @Override
            public void onRegisterSuccess(RegisterResultPayload result) {
                Log.d(TAG, "注册成功, 调试端口: " + result.configServer.port);
            }

            @Override
            public void onRegisterFailed(Throwable t) {
                Log.e(TAG, "注册失败: " + t.getMessage());
            }

            @Override
            public void onCall(CallPayload call, CallResponder responder) {
                if ("music.play".equals(call.actionId)) {
                    // Perform playback...
                }
                responder.sendSuccess(null);
            }
        });

        // 4. Start asynchronously: connect → register → report Actions, all handled automatically
        client.startAsync();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "插件后台服务", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        }
    }

    @Override
    public void onDestroy() {
        if (client != null) client.stop();
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
```

After completing these three steps, your plugin can be discovered by and communicate with LineOS.

---

## 3. Core Concepts and Communication Model

### 3.1 Connection Lifecycle

```
startAsync()
   │
   ▼
REGISTER ─────────► LineOS validates packageName
   ◄───────── REGISTER_RESULT (sessionId / sessionToken / configServer.port)
   │
   ▼
ACTIONS ──────────► report the action list
   ◄───────── ACTIONS_RESULT (success / receivedCount)
   │
   ▼
session ready ◄──── onRegisterSuccess already triggered
   │
   ▼
heartbeat keep-alive (automatic) + automatic reconnect on disconnect (re-registers and re-reports Actions after reconnecting)
```

**Key points:**

- `startAsync()` returns `CompletableFuture<Void>` which completes once the connection is established; the registration result is delivered through the `onRegisterSuccess` / `onRegisterFailed` callbacks.
- The SDK has built-in heartbeat and automatic reconnect. **After a successful reconnect it automatically re-registers and re-reports Actions; no manual handling is needed.**
- `payload.configServer.port` in `onRegisterSuccess` is the HTTP debug port assigned by LineOS. If you want to expose a plugin debug page, start your HTTP server on that port.

### 3.2 sessionToken Security

`onRegisterSuccess` delivers `sessionToken` — the identity credential of the current debug session. LineOS carries it when opening your debug page.

> ⚠️ **You must validate the token yourself**; never trust any request carrying a token by default.

### 3.3 Threading Model

All `PluginListener` callbacks run on the SDK's callback thread pool (not the Android main thread). **Switch to the main thread yourself for any UI work:**

```java
new Handler(Looper.getMainLooper()).post(() -> {
    // UI operations
});
```

### 3.4 Session Uniqueness

LineOS identifies a plugin session uniquely by `packageName`. Registering again with the same `packageName` replaces the old connection.

---

## 4. Scenario App Capabilities (Action Registration and Execution)

An Action is a "capability point" that a plugin exposes to LineOS. The full chain consists of four steps:

```
Plugin reports actionId list ──► LineOS asks for the parameter description (onDescribe)
   ──► (optional) LineOS fetches dynamic options (onOptions) ──► after the user triggers it, LineOS calls back for execution (onCall)
```

### 4.1 Registering Actions

```java
ActionSummary play = new ActionSummary();
play.actionId = "music.play";        // Globally unique ID; the "domain.verb" format is recommended
play.name = "播放";                   // Display name in LineOS
play.description = "在指定设备上播放音乐";

client.setActionsConfig(new ActionsPayload(Arrays.asList(play, pause, stop)));
```

Call this when the action list changes at runtime:

```java
client.updateActions(new ActionsPayload(newList));
```

The report result is delivered through `onActionsAck(ActionsResultPayload ack)`:

```java
@Override
public void onActionsAck(ActionsResultPayload ack) {
    // ack.success     —— whether LineOS received it successfully
    // ack.receivedCount —— the number of actions actually received
    // Note: this is the ACK of "configuration sync", not the execution result of onCall
}
```

### 4.2 Parameter Description onDescribe

Before invoking an Action, LineOS first calls `onDescribe` to obtain which parameters the Action needs (used to render the configuration UI):

```java
@Override
public void onDescribe(DescribePayload payload, DescribeResponder responder) {
    DescribeResultPayload result = new DescribeResultPayload();
    result.actionId = payload.actionId;
    result.success = true;
    result.parameters = new ArrayList<>();

    if ("music.play".equals(payload.actionId)) {
        // Parameter 1: device selection (static options)
        DescribeResultPayload.ParameterSpec device = new DescribeResultPayload.ParameterSpec();
        device.id = "deviceId";            // ★ Key: use this id to read the value in onCall
        device.name = "设备";
        device.placeholder = "请选择设备";
        device.required = true;
        device.type = ParameterType.SELECT;

        DescribeResultPayload.OptionSpec deviceOpts = new DescribeResultPayload.OptionSpec();
        deviceOpts.provider = OptionProvider.STATIC;   // Static options, delivered together with the description
        deviceOpts.searchable = false;
        deviceOpts.items = new ArrayList<>();
        deviceOpts.items.add(new Label("客厅播放器", "test01"));
        deviceOpts.items.add(new Label("卧室播放器", "test02"));
        device.options = deviceOpts;

        // Parameter 2: song title (text input)
        DescribeResultPayload.ParameterSpec title = new DescribeResultPayload.ParameterSpec();
        title.id = "title";
        title.name = "歌曲名称";
        title.placeholder = "输入歌曲名称";
        title.required = true;
        title.type = ParameterType.TEXT;

        // Parameter 3: input source (dynamic options, depends on deviceId)
        DescribeResultPayload.ParameterSpec source = new DescribeResultPayload.ParameterSpec();
        source.id = "source";
        source.name = "输入源";
        source.required = true;
        source.type = ParameterType.SELECT;
        DescribeResultPayload.OptionSpec sourceOpts = new DescribeResultPayload.OptionSpec();
        sourceOpts.provider = OptionProvider.REMOTE;   // Dynamic options, triggers the onOptions callback
        sourceOpts.searchable = false;
        source.options = sourceOpts;
        source.dependsOn = new ArrayList<>();
        source.dependsOn.add("deviceId");              // Dependency: re-fetched when deviceId changes

        result.parameters.add(device);
        result.parameters.add(title);
        result.parameters.add(source);
    }

    responder.sendSuccess(result);
}
```

### 4.3 Dynamic Options onOptions

Only when a parameter declares `OptionProvider.REMOTE` will LineOS invoke this method to fetch the options:

```java
@Override
public void onOptions(GetOptionsPayload payload, OptionsResponder responder) {
    GetOptionsResultPayload result = new GetOptionsResultPayload();
    result.success = true;
    result.hasMore = false;
    result.nextCursor = null;

    if ("music.play".equals(payload.actionId) && "source".equals(payload.describeId)) {
        result.items = new ArrayList<>();
        result.items.add(new Label("QQ 音乐", "qq"));
        result.items.add(new Label("网易云音乐", "163"));
    }

    responder.sendSuccess(result);
}
```

- `payload.actionId`: the current Action; `payload.describeId`: the id of the current parameter.
- When there are many options, use `hasMore = true` + `nextCursor` for pagination; when LineOS pages, it includes `cursor` in the request.

### 4.4 Execution Callback onCall

This is called back after the user triggers an Action in LineOS:

```java
@Override
public void onCall(CallPayload payload, CallResponder responder) {
    Map<String, Object> params = payload.params;

    if ("music.play".equals(payload.actionId)) {
        String deviceId = (String) params.get("deviceId"); // key must match ParameterSpec.id
        String title = (String) params.get("title");
        String source = (String) params.get("source");
        // TODO: perform the real playback logic
    }

    // Return value (optional); LineOS can receive this Map
    Map<String, Object> data = new HashMap<>();
    data.put("status", "ok");
    responder.sendSuccess(data);

    // On failure:
    // responder.sendError("PLAY_FAILED", "设备离线", false);
}
```

> ⚠️ **The keys of `params` must exactly match the `ParameterSpec.id` defined in `onDescribe`** — this is an implicit contract between the two sides.

---

## 5. A2UI Generative UI

A2UI lets plugins describe UI in JSON, which LineOS renders as native UI:

- **Plugin → LineOS**: report the UI structure (surface creation / component tree), update the data model
- **LineOS → plugin**: user interactions (button clicks, etc.) are passed back as actions

> 📖 **Important: for protocol and rendering details, the original library documentation is authoritative**
>
> This SDK (ultrabarIntegrated) is only responsible for the **A2UI message transport channel between the plugin and LineOS**. The A2UI JSON format specification, component catalog, data binding syntax, and Action semantics are implemented and defined by the rendering library integrated in LineOS: **[a2ui-android](https://github.com/Qinkunex/ultrabarx-a2ui)**.
>
> **Before writing A2UI JSON, be sure to read the original library documentation: [https://github.com/Qinkunex/ultrabarx-a2ui](https://github.com/Qinkunex/ultrabarx-a2ui)**
>
> - Protocol version: **A2UI v0.9.1**
> - Official specification: [A2UI v0.9.1 Specification](https://a2ui.org/specification/v0.9-a2ui/)
> - The Basic Catalog contains **18 components**: layout (Row, Column, List, Card, Tabs, Modal), display (Text, Image, Icon, Video, AudioPlayer, Divider), input (Button, TextField, CheckBox, ChoicePicker, Slider, DateTimeInput)

> ⚠️ **Mandatory protocol version**: all A2UI JSON must be in **v0.9.1** format, and every envelope must carry the `"version": "v0.9.1"` field. Do not use the v0.8 message names `beginRendering` / `surfaceUpdate` / `dataModelUpdate`.

### 5.1 Enable A2UI

Declare `supportsA2UI = true` at registration:

```java
RegisterPayload rp = new RegisterPayload();
rp.name = "示例插件";
rp.packageName = "com.example.music";
rp.supportsA2UI = true;   // ★ key switch
client.setRegisterConfig(rp);
```

**Consequences of not declaring it:** calls from LineOS to `callA2UIAction` / `queryA2UIData` / `notifyA2UIRender` are rejected directly by the server; however, the plugin proactively reporting data to LineOS is unaffected.

### 5.2 A2UI Message Type Reference

| Envelope key       | Direction       | SDK API                   | Purpose                                 |
| ------------------ | --------------- | ------------------------- | --------------------------------------- |
| `createSurface`    | Plugin→LineOS   | `refreshA2UI`             | Create a UI surface                     |
| `updateComponents` | Plugin→LineOS   | `refreshA2UI`             | Define/update the component tree         |
| `updateDataModel`  | Plugin→LineOS   | `sendA2UIUpdateDataModel` | Write/update/delete the data model       |
| `deleteSurface`    | Plugin→LineOS   | `refreshA2UI`             | Delete a surface                         |
| `action` (event)   | LineOS→Plugin   | callback `onA2UIActionCall`   | User interaction pass-back              |
| Render notification | LineOS→Plugin  | callback `onA2UIRender`       | Card first-render/refresh notification  |

### 5.3 Refresh an Existing View: refreshA2UI

`refreshA2UI` refreshes **already existing** A2UI views: it locates the rendered view instance by `instanceId + layoutId` and replaces its content with the new `ui` data.
(The card is first defined by the server fetching `queryA2UIData`; the plugin returns the complete `A2UIItem` in `onA2UIDataRequest`, see §5.4.)

```java
// A2UIRefreshItem: instanceId (instance ID) + layoutId (layout ID) + ui (list of A2UI messages)
// All 3 parameters must be passed when creating; ui is a JSON array (List<Map<String, Object>>):
//   [{createSurface...}, {updateComponents...}, {updateDataModel}...]
// ui is overloaded: pass a structured array directly, or a JSON string that the SDK parses internally
// (a single JSON object string is also automatically wrapped into a single-element array)
String ui = "["
    + "{\"version\":\"v0.9.1\",\"updateComponents\":{"
    + "   \"surfaceId\":\"example-focus\","
    + "   \"components\":["
    + "     {\"id\":\"root\",\"component\":\"Card\",\"child\":\"content\"},"
    + "     {\"id\":\"content\",\"component\":\"Text\","
    + "      \"text\":{\"path\":\"/headline\"},\"variant\":\"h3\"}"
    + "   ]}}"
    + "]";

// Option 1: string (automatically parsed into a JSON array internally)
client.refreshA2UI(new A2UIRefreshItem("inst-example", "example-focus", ui))
      .thenAccept(ack -> Log.d(TAG, "刷新结果: " + ack.success));

// Option 2: build a structured array directly (recommended, avoids string concatenation mistakes)
Map<String, Object> updateComponents = new HashMap<>();
// ... fill in the A2UI message structure
client.refreshA2UI(new A2UIRefreshItem("inst-example", "example-focus", uiList));

// Refresh multiple views in batch:
// client.refreshA2UI(Arrays.asList(item1, item2));
```

After the server receives it, the `PluginServerListener.onA2UIRefresh(session, payload)` callback is triggered; a refresh replaces partial content and **does not** overwrite the complete card definition (`a2uiData`) cached in `PluginSession`.

**Authoring key points (see the original library documentation for details):**

- The root component ID **must be `root`**; components reference each other by ID (e.g. `Card.child = "content"`)
- `catalogId` uses the v0.9.1 Basic Catalog: `https://a2ui.org/specification/v0_9_1/catalogs/basic/catalog.json`
- `createSurface.theme.primaryColor` is a v0.9.1 theme field (`#RRGGBB` / `#AARRGGBB`); it applies to Icon, Button, Tabs and the selected/focused states of input controls; defaults to `#3F51B5`
- `createSurface.sendDataModel = true` means the whole dataModel snapshot is included when interactions are passed back

**Recommended timing:** report the current UI snapshot inside the `onRegisterSuccess` callback so that LineOS gets the latest state.

### 5.4 Data Binding (Quick Look)

Each Surface maintains a JSON object `dataModel` internally. A component's dynamic properties bind to dataModel fields via `{ "path": "/xxx" }`; after `updateDataModel` updates the data, the bound components re-render automatically.

**path follows [RFC 6901 JSON Pointer](https://tools.ietf.org/html/rfc6901):**

| Form               | Meaning                                       |
| ------------------ | --------------------------------------------- |
| `"/message"`       | The `message` field of the root object        |
| `"/user/name"`     | The `name` field of the `user` object         |
| `"/items/0/title"` | The `title` of item 0 in the `items` array    |
| `"/items/-"`       | Append position at the end of the array (write only) |

Escaping rules: write `~` as `~0` and `/` as `~1`.

**Two binding forms (mind the different usage scenarios):**

| Form              | Syntax                      | Where it applies                                                                  |
| ----------------- | --------------------------- | --------------------------------------------------------------------------------- |
| Object form       | `{ "path": "/form/email" }` | Component properties (`Text.text`, `Image.url`, `Slider.value`, etc.)             |
| String shorthand  | `"#/form/email"`            | **Only** in `action.event.context` and `action.functionCall.args`                 |

**Dynamic list rendering:** the `children` of `Row`/`Column`/`List` supports `{ "path": "/array path", "componentId": "template component ID" }`; the engine iterates the array and generates a template instance for each item; inside the template component you can write **relative paths** (without a leading `/`), which are automatically prepended with the current array item path.

> 📖 For the full description, see the "[Data Binding](https://github.com/Qinkunex/ultrabarx-a2ui#4-数据绑定data-model-binding)" chapter of the original library documentation.

### 5.5 Update Data: sendA2UIUpdateDataModel

When the UI structure stays the same and only the bound data changes, there is no need to resend the whole envelope. The `updateDataModel` message body has three fields: `surfaceId` (required), `path` (optional), `value` (optional), which correspond to three usages.

Method signature: `sendA2UIUpdateDataModel(instanceId, layoutId, dataModel)`, plus an overload with `incremental` (default `true` for incremental merge, `false` for full replacement):

```java
// Usage 1: no path, value is an object → replace the whole dataModel
String full = "{\"version\":\"v0.9.1\",\"updateDataModel\":{"
    + "\"surfaceId\":\"example-focus\","
    + "\"value\":{\"headline\":\"新的标题\",\"progress\":\"2 / 3\"}"
    + "}}";
client.sendA2UIUpdateDataModel("inst-example", "example-focus", full);

// Usage 2: path + value → update only the given path (intermediate paths are created if missing)
String partial = "{\"version\":\"v0.9.1\",\"updateDataModel\":{"
    + "\"surfaceId\":\"example-focus\","
    + "\"path\":\"/progress\",\"value\":\"3 / 3\"}}";
client.sendA2UIUpdateDataModel("inst-example", "example-focus", partial);

// Append an element to an array (use /items/- for path):
// "{\"path\":\"/items/-\",\"value\":{\"title\":\"新任务\"}}"

// Usage 3: path without value → delete that path
String del = "{\"version\":\"v0.9.1\",\"updateDataModel\":{"
    + "\"surfaceId\":\"example-focus\",\"path\":\"/progress\"}}";
client.sendA2UIUpdateDataModel("inst-example", "example-focus", del);

// Full replacement (do not merge with existing data):
// client.sendA2UIUpdateDataModel("inst-example", "example-focus", full, false);
```

**Checking the processing result:** `success=false` in the returned `A2UIUpdateDataModelResultPayload` means LineOS failed to process it; the plugin should check the ack instead of blindly assuming success:

```java
client.sendA2UIUpdateDataModel("inst-example", "example-focus", update).thenAccept(ack -> {
    if (!ack.success) {
        Log.e(TAG, "数据更新被LineOS 拒绝: " + (ack.error != null ? ack.error.message : "unknown"));
    }
});
```

### 5.6 Event Pass-back: onA2UIActionCall

The `action` of an A2UI component has **three forms**, and only the `event` form is passed back to the plugin:

| Form           | Triggering components                            | Executed by                                                          | Passed back to the plugin? |
| -------------- | ------------------------------------------------ | -------------------------------------------------------------------- | -------------------------- |
| `event`        | Button / Modal trigger                           | LineOS → **forwarded to the plugin**                                 | ✅ via `onA2UIActionCall`  |
| `functionCall` | Button / any component                           | Surface built-in/registered functions (e.g. `formatString`, `formatCurrency`) | ❌ executed inside the rendering layer |
| `input`        | Input controls such as TextField / CheckBox / Slider | Inside the Surface (writes back to dataModel)                   | ❌ automatically written back to dataModel |

**To receive user interactions, the plugin must use the `event` form:**

```json
{
  "id": "submit",
  "component": "Button",
  "variant": "filled",
  "child": "submitText",
  "action": {
    "event": {
      "name": "submitForm",
      "context": {
        "email": "#/form/email",
        "agreed": "#/form/agreed"
      }
    }
  }
}
```

**Field mapping (event → A2UIActionCallPayload):**

| A2UI event field | Plugin-side payload field | Description                                                                                    |
| ---------------- | ------------------------- | ---------------------------------------------------------------------------------------------- |
| `event.name`     | `payload.actionName`      | Event name, e.g. `"submitForm"`                                                                |
| `event.context`  | `payload.context`         | `Map<String, Object>`; the `#/path` references **have already been replaced with actual dataModel values**, no second parsing needed |
| `surfaceId`      | `payload.layoutId`        | Layout id of the event source                                                                  |
| ——               | `payload.instanceId`      | Card instance id of the event source                                                           |
| ——               | `payload.cardId`          | Card id of the event source                                                                    |

Receiving on the plugin side:

```java
@Override
public void onA2UIActionCall(A2UIActionCallPayload payload, A2UIActionCallResponder responder) {
    String actionName = payload.actionName;          // event.name, e.g. "submitForm"
    Map<String, Object> context = payload.context;   // event.context (#/path already resolved to actual values)
    String instanceId = payload.instanceId;          // source card instance
    String layoutId = payload.layoutId;              // source surfaceId

    if ("submitForm".equals(actionName)) {
        String email = context == null ? null : (String) context.get("email");
        // TODO: handle the interaction logic

        Map<String, Object> reply = new HashMap<>();
        reply.put("handled", true);
        responder.sendSuccess(reply);

        // After handling, you usually need to refresh the UI:
        // client.sendA2UIUpdateDataModel(instanceId, layoutId, updateJson);
        return;
    }

    // Unknown action: return NO_HANDLER so LineOS can run its fallback logic
    responder.sendError("NO_HANDLER", "no handler for " + actionName, false);
}
```

> 📖 For the complete semantics of the three action forms, the built-in function list, and custom function registration, see the "[Action Usage](https://github.com/Qinkunex/ultrabarx-a2ui#34-action-用法button-交互)" chapter of the original library documentation.

### 5.7 LineOS Pulling Data: onA2UIDataRequest

Besides the plugin pushing data proactively, LineOS also pulls the plugin's current A2UI data on its own (for example, it pulls once automatically after a successful registration). Implement this callback to return the current snapshot:

```java
@Override
public List<A2UIItem> onA2UIDataRequest() {
    List<A2UIItem> items = new ArrayList<>();
    // A2UIItem requires 4 parameters: layoutId / cardId / name / ui
    items.add(new A2UIItem("example-focus", "card-example", "示例", currentUiJson));
    return items;   // Returning null or an empty list means there is currently no data
}
```

> 📌 After a successful pull, LineOS automatically caches the data in the plugin session. If this callback is not implemented, an empty list is returned by default.

#### The 8 A2UIItem Constructors

`ui` has two forms: a structured array (`List<Map<String, Object>>`) or a JSON string (`String`, parsed internally by the SDK, supporting both a `[...]` array and a single `{...}` object); `width` is the card width in pixels, and when omitted the default `A2UIItem.DEFAULT_WIDTH` (261) is used; `args` is the optional parameter schema (see 5.8) and may be `null`.

```java
// ① 4 params: ui is a JSON string, default width 261, no args
new A2UIItem("example-focus", "card-example", "示例", currentUiJson)

// ② 5 params: 4 params + args, default width 261
new A2UIItem("example-focus", "card-example", "示例", currentUiJson, args)

// ③ 5 params: custom width, ui is a JSON string, no args
new A2UIItem("example-focus", "card-example", "示例", 400, currentUiJson)

// ④ 6 params: custom width + args, ui is a JSON string
new A2UIItem("example-focus", "card-example", "示例", 400, currentUiJson, args)

// ⑤ 4 params: ui is a structured array, default width 261, no args
new A2UIItem("example-focus", "card-example", "示例", currentUi)

// ⑥ 5 params: ui is a structured array + args, default width 261
new A2UIItem("example-focus", "card-example", "示例", currentUi, args)

// ⑦ 5 params: custom width, ui is a structured array, no args
new A2UIItem("example-focus", "card-example", "示例", 400, currentUi)

// ⑧ 6 params: custom width + args, ui is a structured array
new A2UIItem("example-focus", "card-example", "示例", 400, currentUi, args)
```

| Parameter order | Required | Description                                             |
| --------------- | -------- | ------------------------------------------------------- |
| `layoutId`      | ✅        | Layout id                                               |
| `cardId`        | ✅        | Card id                                                 |
| `name`          | ✅        | Layout name, used for display/identification            |
| `width`         | ❌        | Card width in pixels; 261 when omitted                  |
| `ui` / `uiJson` | ✅        | UI data (A2UI message sequence), array or JSON string   |
| `args`          | ❌        | Parameter schema; omit or pass `null` for no parameters |

> 📌 An empty string or `null` for `name` / `cardId` / `layoutId` throws `IllegalArgumentException`; an invalid JSON `uiJson` also throws.

### 5.8 Card Parameter Schema (args)

`A2UIItem.args` declares which fields the user can configure and which control renders them. Each of the 6 types has its **own Builder**, which can only set that type's own fields (compile-time isolation, no cross-setting):

| Type     | Builder       | Settable                                                                            |
| -------- | ------------- | ----------------------------------------------------------------------------------- |
| `int`    | `intArg()`    | `label` `required` `defaultValue(int)` `min(int)` `max(int)`                        |
| `float`  | `floatArg()`  | `label` `required` `defaultValue(double)` `min(double)` `max(double)`               |
| `bool`   | `boolArg()`   | `label` `required` `defaultValue(boolean)`                                          |
| `string` | `stringArg()` | `label` `required` `defaultValue(String)`                                           |
| `select` | `selectArg()` | `label` `required` `defaultValue(String)` `option(value)` / `option(value, label)`  |
| `object` | `objectArg()` | `label` `required` `property(name, A2UIArgSpec)` (recursive nesting)                |

```java
A2UIArgs args = A2UIArgs.create()
        .arg("title", A2UIArgSpec.stringArg().label("标题").defaultValue("参数演示").build())
        .arg("count", A2UIArgSpec.intArg().label("数量").defaultValue(3).min(1).max(99).build())
        .arg("level", A2UIArgSpec.selectArg().label("等级").defaultValue("normal")
                .option("low", "低").option("normal", "中").build())
        .arg("headers", A2UIArgSpec.objectArg().label("嵌套参数组")
                .property("retries", A2UIArgSpec.intArg().defaultValue(3).max(10).build())
                .build());

// A2UIItem used for the onA2UIDataRequest query response (with the args parameter schema)
new A2UIItem("example-focus", "card-example", "示例", ui, args);
```

**Dynamic schema**: when the parameters are decided by the plugin at runtime, declare `dynamic + schemaGetter`; LineOS pulls the parameters before rendering the form, and the plugin returns `A2UIArgs` directly in `PluginListener.onA2UIArgsSchemaRequest(schemaGetter)`:

```java
// Plugin declaration: dynamic parameters
A2UIArgs args = A2UIArgs.dynamic("schema.argsdemo");

// Plugin side: respond to the pull and generate A2UIArgs on the fly
@Override
public A2UIArgs onA2UIArgsSchemaRequest(String schemaGetter) {
    return A2UIArgs.create()
            .arg("fieldA", A2UIArgSpec.stringArg().label("字段A").defaultValue("v1").build())
            .arg("fieldB", A2UIArgSpec.intArg().label("字段B").min(1).max(100).build());
    // Returning null means there are no configurable parameters; the server normalizes it to empty A2UIArgs
}
```

Static fields and dynamic declarations can coexist: fixed fields render first, and the dynamic fields are merged and appended from the schema returned by the getter.

### 5.9 Render Notification: onA2UIRender

When a card is **rendered for the first time** and when it is **refreshed**, LineOS notifies the plugin proactively (`PluginServer.notifyA2UIRender`); the plugin receives it in `PluginListener.onA2UIRender`:

```java
@Override
public void onA2UIRender(A2UIRenderPayload payload, A2UIRenderResponder responder) {
    // payload.instanceId  card instance id
    // payload.layoutId    layout id
    // payload.cardId      card id
    // payload.args        args parameter values in effect for this render (Map, may be null)
    // payload.stage       FIRST_RENDER first render / REFRESH refresh render

    if (payload.stage == A2UIRenderStage.FIRST_RENDER) {
        // First render: fetch initial data as needed, refresh the content, etc.
    }

    responder.sendSuccess();
}
```

Call on the server side:

```java
server.notifyA2UIRender(packageName, instanceId, layoutId, cardId, argsMap,
        A2UIRenderStage.FIRST_RENDER);
```

> 📌 When this callback is not implemented, `NO_HANDLER` is returned by default; the plugin must declare `supportsA2UI=true` to receive the notification.

### 5.10 Vivo Cube (VivoCube) A2UI Commands

Vivo Cube (`ModuleType.VIVO_CUBE`) is a device that **renders A2UI on the module side itself**: the layout is drawn directly by the renderer built into the module, LineOS does not take part in rendering,
and the plugin only needs to deliver the four commands "open / change layout / refresh data / close" to the given module.

> 📌 These 5 operations are capabilities **unique** to Vivo Cube; other module types do not support them.
> Their APIs live on a separate object **`client.vivoCube()` (`VivoCubeA2UIClient`)**,
> **completely separate** from the general LineOS-rendered A2UI methods (`refreshA2UI` / `sendA2UIUpdateDataModel`, etc.), so they are never mixed up.
>
> Because one plugin may serve several cube modules at the same time, every operation offers **two versions**: one addressed by `moduleId` and one addressed by `sn`.
> Just pick **either one** based on the identifier you already have at hand; there is no need to pass both parameters.

#### Client API

```java
// Vivo Cube dedicated API: separate from the general A2UI methods (refreshA2UI / sendA2UIUpdateDataModel, etc.)
VivoCubeA2UIClient cube = client.vivoCube();

// 1. Bring up the overlay + push the initial layout (data may be null)
cube.openA2UI(String moduleId, String layout, String data);
cube.openA2UIBySn(String sn, String layout, String data);

// 2. Replace the layout only (bound data is unchanged); layoutId increments on the module side
cube.setA2UILayout(String moduleId, String layout);
cube.setA2UILayoutBySn(String sn, String layout);

// 3. Refresh data, triggering re-evaluation of ${data.xxx}; merge=true merges, false replaces entirely
cube.setA2UIData(String moduleId, String data, boolean merge);
cube.setA2UIDataBySn(String sn, String data, boolean merge);

// 4. Close the overlay
cube.closeA2UI(String moduleId);
cube.closeA2UIBySn(String sn);

// 5. Query the current UI version number (0 means no layout has been pushed yet)
cube.getA2UILayoutId(String moduleId);
cube.getA2UILayoutIdBySn(String sn);
```

Call examples:

```java
// Locate by moduleId
client.vivoCube().openA2UI("cube-01", layoutJson, dataJson)
      .thenAccept(ack -> {
          if (!ack.succeeded()) {
              log.warn("open 失败: {}", ack.error.code);
          }
      });

// Locate by sn
client.vivoCube().setA2UIDataBySn("SN-0001", "{\"title\":\"新标题\"}", true);

// Close the overlay
client.vivoCube().closeA2UI("cube-01");

// Query the version number, used to discard events produced by stale UIs
client.vivoCube().getA2UILayoutId("cube-01").thenAccept(r -> {
    if (r.succeeded()) {
        int layoutId = r.layoutId == null ? 0 : r.layoutId;
    }
});
```

#### Image Upload: uploadImage

Images are **persisted by the LineOS server** and served through its built-in HTTP service; the plugin only needs to upload the bytes and get the address back.

**Uploading on the plugin side:**

```java
// Pass bytes
client.vivoCube().uploadImage(String imageId, byte[] data);
// Pass a file (the SDK reads it into bytes internally, same semantics)
client.vivoCube().uploadImage(String imageId, java.io.File file);
```

```java
// Pass a File directly, no need to read the file yourself
client.vivoCube().uploadImage("album-cover", new File("/sdcard/cover.png")).thenAccept(ack -> {
    if (ack.succeeded()) {
        String url = ack.url;   // e.g. http://192.168.1.10:8080/a2ui-images/album-cover.png
        // Use {"type":"image","src":url} in the layout
    } else {
        log.warn("上传失败: {} {}", ack.error.code, ack.error.message);
    }
});
```

- Images are **server resources** and unrelated to any specific module, so no `moduleId` / `sn` parameter is needed;
- Both overloads end up on the same storage path; the `File` version throws synchronously when the file is null, does not exist, or cannot be read, and sends no request;
- `data` is the raw image bytes; the SDK Base64-encodes it automatically in the envelope, so you do not need to encode it yourself;
- The server detects the format from the file header (png / jpg / gif / webp / bmp, unknown becomes `.bin`) and generates the file name;
- Uploading the same `imageId` again means overwrite; it does not consume extra capacity;
- **Capacity eviction**: after writing, if the total directory size exceeds the limit, files are **deleted from oldest to newest** by modification time until this file fits;
  if a single image itself exceeds the limit it is rejected outright (`IMAGE_STORAGE_FULL`) and existing data is not deleted;
- Failure error codes: `IMAGE_STORAGE_NOT_CONFIGURED` (directory/prefix not configured), `IMAGE_STORAGE_FULL` (over capacity), `IMAGE_WRITE_FAILED` (disk write failed, `retryable=true`).

#### Results and Error Codes

The response structure the plugin receives:

| Field             | Type      | Description                                                                                                            |
| ----------------- | --------- | ---------------------------------------------------------------------------------------------------------------------- |
| `success`         | `Boolean` | Whether the module accepted this command (corresponds to the device ack)                                               |
| `error.code`      | `String`  | Failure error code; device errors are returned with their original numeric values (`"-1"`, `"409"`, etc.), while host-level failures use string codes such as `NO_HANDLER` |
| `error.message`   | `String`  | Error description, for logging only                                                                                    |
| `error.retryable` | `Boolean` | Whether a retry is worthwhile (true for link-level errors)                                                             |
| `layoutId`        | `Integer` | Only present on operation responses; the host may fill in the version number in effect after this command, `null` means not provided |

Device-side error codes map one-to-one to `VivoCubeA2UIError`:

| code | Enum             | Meaning                                                        | Retryable |
| ---- | ---------------- | -------------------------------------------------------------- | --------- |
| -1   | `NOT_CONNECTED`  | IP channel not connected, the command was never sent           | Yes       |
| 400  | `INVALID_PARAM`  | Invalid parameters: JSON parse failure, missing field, unsupported type | No |
| 408  | `FRAME_TIMEOUT`  | Framing timeout, the device has discarded it                   | Yes       |
| 409  | `NOT_OPENED`     | A data command arrived without the overlay being opened        | No        |
| 413  | `TOO_LARGE`      | Message too large, exceeds the device's 16KB after assembly    | No        |
| 422  | `INVALID_LAYOUT` | Invalid layout structure: unsupported control type, missing required field | No |

Plugin-side decision example:

```java
client.vivoCube().setA2UIData("cube-01", dataJson, true).thenAccept(ack -> {
    if (ack.succeeded()) {
        return;
    }
    switch (ack.error.code) {
        case "-1":  // device not connected; resend after reconnect, avoid a retry storm
        case "408": // framing timeout; the whole message can be resent
            scheduleRetry();
            break;
        case "409": // open first, then setData
            client.vivoCube().openA2UI("cube-01", layoutJson, dataJson);
            break;
        case "413": // trim the data or split it into several setData calls
            break;
        default:    // 400 / 422 / NO_HANDLER: code or layout problem, log it and investigate
            log.warn("vivocube a2ui failed: {} {}", ack.error.code, ack.error.message);
    }
});
```

#### Command Fields and Validation

| action   | Fields used                        | Required validation on the server            |
| -------- | ---------------------------------- | -------------------------------------------- |
| `open`   | `layout` required, `data` optional | Empty `layout` → `INVALID_PAYLOAD`           |
| `layout` | `layout` required                  | Empty `layout` → `INVALID_PAYLOAD`           |
| `data`   | `data` required, `merge` optional  | Empty `data` → `INVALID_PAYLOAD`             |
| `close`  | none                               | —                                            |

The client validates that the addressing parameter in use (`moduleId` or `sn`) is non-empty, and the server likewise validates that at least one of the two is non-empty;
server-side failures are all returned to the plugin through `VivoCubeA2UIResultPayload.error` (or `VivoCubeA2UILayoutIdResultPayload.error`).

#### Purpose of layoutId

Each time the module successfully executes `open` / `setA2UILayout`, the UI version number `layoutId` increments by one.
User interaction events returned by the module carry the `layoutId` at the time the event occurred; the plugin can call `getA2UILayoutId` to obtain the current value and compare it,
**discarding events whose version number is behind** (the old UI is no longer valid, so its interactions should no longer affect business state).

### 5.11 References

| Resource                | Link                                                                             | Description                                                                                  |
| ----------------------- | -------------------------------------------------------------------------------- | -------------------------------------------------------------------------------------------- |
| a2ui-android render lib | [github.com/Qinkunex/ultrabarx-a2ui](https://github.com/Qinkunex/ultrabarx-a2ui) | **The authoritative document for writing A2UI JSON**: component catalog, styles, data binding, actions, functions |
| A2UI official spec      | [a2ui.org/specification/v0.9-a2ui](https://a2ui.org/specification/v0.9-a2ui/)    | The protocol specification itself                                                             |
| RFC 6901 JSON Pointer   | [tools.ietf.org/html/rfc6901](https://tools.ietf.org/html/rfc6901)               | The path syntax used for data binding                                                         |

---

## 6. Module Events (DOT_KEY / KNOB_KEY / VIVO_CUBE)

Events generated by LineOS hardware modules (buttons, knob, etc.) can be distributed to plugins in real time.

### 6.1 Subscribe to Module Events

```java
// Varargs: pass the module types you need
client.subscribeModuleEvents(ModuleType.DOT_KEY, ModuleType.KNOB_KEY,ModuleType.VIVO_CUBE);

// Unsubscribe
// client.unsubscribeModuleEvents(ModuleType.DOT_KEY);
```

> 📌 The subscription is stored in the session on the LineOS side; after a reconnect the SDK re-subscribes automatically, so no manual handling is needed.

### 6.2 Dispatch Rules (Key Points)

Module events are **not broadcast**; LineOS performs **serial unicast** according to priority: it asks the candidate plugins one by one until one plugin "consumes" the event; if nobody consumes it, the fallback flow runs.

The complete dispatch flow:

```
Module event generated (button press / knob rotation)
   │
   ▼
① Filter candidate plugins
   · have called subscribeModuleEvents to subscribe to this ModuleType
   · and the current connection is alive
   │
   ▼
② Sort candidates (priority from high to low)
   · foreground plugins first; among several foreground plugins, by "most recent foreground time" descending
   · background plugins after; among several background plugins, by "most recent active time" descending
   │
   ▼
③ Serial unicast: send to the candidates in that order
   · the appState field in each event a plugin receives marks "that plugin's own"
     foreground / background state (foreground / background)
   · each candidate has its own reply timeout (1000ms by default)
   │
   ├── plugin calls responder.consume() ──► ④a dispatch ends
   │                                        result: handled, the consuming package name is recorded
   │
   ├── plugin calls responder.ignore() ───► try the next candidate
   │
   └── timeout without reply (treated as ignore) ──────► try the next candidate
   │
   ▼ (no candidate consumed it)
⑤ Fallback flow: the event's appState is set to none
   ├── if a registerFallback callback was registered for this ModuleType
   │   ──► all registered fallback callbacks run in sequence
   └── otherwise ──► PluginServerListener.onModuleEventFallback(event)
```

**Key rules:**

| Rule                   | Description                                                                                                          |
| ---------------------- | -------------------------------------------------------------------------------------------------------------------- |
| Unicast, not broadcast | An event is consumed by at most one plugin; after an earlier plugin calls `consume()`, later plugins **do not receive** the event |
| Priority               | Foreground > background; within the same class, the most recently foreground / most recently active wins.            |
| appState semantics     | The `appState` in the event is **the receiver's own state** (foreground/background), not the state of the event source; it is `none` during fallback |
| No reply = ignore      | If `onModuleEvent` neither calls `consume()` nor `ignore()`, the event is automatically treated as declined after the timeout (1s by default) and moves on to the next candidate |

### 6.3 Receiving Events: onModuleEvent

```java
@Override
public void onModuleEvent(ModuleEventPayload payload, ModuleEventResponder responder) {
    // payload.appState is this plugin's own foreground/background state (see 6.2 dispatch rules)
    if (ModuleEventPayload.APP_STATE_FOREGROUND.equals(payload.appState)) {
        // Foreground: consume the event; dispatch ends immediately, later plugins and the fallback flow no longer run
        responder.consume();
        // TODO: handle the button/knob event payload.event
    } else {
        // Background: decline explicitly, the event immediately moves to the next candidate (avoids the 1s timeout wait)
        responder.ignore(null);
    }
}
```

**Event handling rules:**

- `responder.consume()` — the plugin consumes the event and dispatch terminates
- `responder.ignore(null)` — decline explicitly, the event moves to the next candidate **immediately**
- Call neither — it is passively declined after the timeout (1s by default) and likewise moves to the next candidate; **explicitly calling ignore is recommended to avoid slowing down the whole dispatch chain**

### 6.4 Event Data Format

**DOT_KEY (button):**

```json
{
    "appState": "foreground",
    "module": "DOT_KEY",
    "action": "button",
    "event": {
        "action": 1,
        "downTime": 169360339,
        "eventTime": 169360339,
        "keyCode": 2,
        "repeatCount": 0
    },
    "moduleId": "4",
    "sn": "xxxxx",
    "timestamp": 1793002523558
}
```

- `event.action`: 1=pressed, 0=released
- `event.keyCode`: key code, values 0 / 1 / 2
- `event.repeatCount`: increments during a long press

**KNOB_KEY (knob + button):**

```json
// Knob event (the faster you turn, the more frequently it reports)
{
    "appState": "foreground",
    "module": "KNOB_KEY",
    "action": "rotate",
    "event": { "value": 1 },
    "moduleId": "6",
    "sn": "xxxx",
    "timestamp": 1793005179031
}
```

- `action`: `button`=button (same format as DOT_KEY), `rotate`=rotation
- `event.value`: 1=clockwise, -1=counter-clockwise

**SENSE_CUBE (multi-function sensor cube):**

Illuminance (`action = "illuminance"`):

```json
{
    "action": "illuminance",
    "appState": "background",
    "event": {
        "level": "BRIGHT",
        "unit": "Lux",
        "value": 122
    },
    "module": "SENSE_CUBE",
    "moduleId": "26",
    "sn": "0000019F20E45C31",
    "timestamp": 1794449768487
}
```

Temperature (`action = "temperature"`):

```json
{
    "action": "temperature",
    "appState": "background",
    "event": {
        "level": "MILD",
        "unit": "°F",
        "value": 74.66
    },
    "module": "SENSE_CUBE",
    "moduleId": "26",
    "sn": "0000019F20E45C31",
    "timestamp": 1794449766512
}
```

Presence detection (`action = "presence"`):

```json
{
    "action": "presence",
    "appState": "background",
    "event": true,
    "module": "SENSE_CUBE",
    "moduleId": "26",
    "sn": "0000019F20E45C31",
    "timestamp": 1794449766412
}
```

Humidity (`action = "humidity"`):

```json
{
    "action": "humidity",
    "appState": "background",
    "event": {
        "unit": "%",
        "value": 38.9
    },
    "module": "SENSE_CUBE",
    "moduleId": "26",
    "sn": "0000019F20E45C31",
    "timestamp": 1794450176184
}
```

- `action`: `illuminance`=illuminance, `temperature`=temperature, `presence`=presence detection, `humidity`=humidity
- `event.value`: the current sensor value (`presence` is a `boolean`, true=someone is present)
- `event.unit`: unit of measurement (Lux / °F / %)
- `event.level`: comfort/illuminance level (e.g. `BRIGHT`, `MILD`); only some events have this field



**VIVO CUBE:**

a2ui widget event:

```json

{
    "action": "a2ui_widget",
    "appState": "background",
    "event": {
        "args": "{}",
        "control": "button",
        "id": "ok",
        "event": "tap",
        "layoutId": 1
    },
    "module": "VIVO_CUBE",
    "moduleId": "4",
    "sn": "0000019E4F8822C0",
    "timestamp": 1798622264032
}
```

key event:

```json
{
    "action": "a2ui_key",
    "appState": "background",
    "event": {
        "layoutId": 1,
        "action": 1,  // 1=pressed, 0=released
        "downTime": 169360339,
        "eventTime": 169360339,
        "keyCode": 2,
        "repeatCount": 0
    },
    "module": "VIVO_CUBE",
    "moduleId": "4",
    "sn": "0000019E4F8822C0",
    "timestamp": 1798622318568
}
```

ack event:

```json
{
    "action": "a2ui_ack",
    "appState": "background",
    "event": {
        "replyTo": 1,
        "cmd": "open"  //open,close
    },
    "module": "VIVO_CUBE",
    "moduleId": "4",
    "sn": "0000019E4F8822C0",
    "timestamp": 1798622586562
}
```



error event:

```json
{
    "action": "a2ui_error",
    "appState": "background",
    "event": {
        "replyTo": 1,
        "code":xxx  
        "msg":"xxxx"
    },
    "module": "VIVO_CUBE",
    "moduleId": "4",
    "sn": "0000019E4F8822C0",
    "timestamp": 1798622586562
}
```



### 6.5 Query the Module List: queryModules

```java
// Query all
client.queryModules().thenAccept(result -> {
    for (ModuleInfo m : result.modules) {
        Log.d(TAG, m.module + " / " + m.moduleId + " / " + m.name
                + " / online=" + m.online + " / sn=" + m.sn);
    }
});

// Query only online / offline
// client.queryModules(ModuleOnlineFilter.ONLINE);
// client.queryModules(ModuleOnlineFilter.OFFLINE);
```

Return structure:

```json
{
    "modules": [
        {
            "module": "DOT_KEY",
            "moduleId": "37",
            "name": "Dot Key",
            "online": true,
            "sn": "0000019E4F84ABEF"
        }
    ],
    "success": true
}
```

> Currently only 4 module types are supported: `DOT_KEY`, `KNOB_KEY`, `SENSE_CUBE`, `VIVO_CUBE`.

---

## 7. Hotkeys and Messages

This chapter covers two direct plugin ↔ PC capabilities:

- **Hotkeys**: inject keyboard keys into the PC side, supporting single keys, key combinations and long press (e.g. simulating Windows Ctrl+C to copy);
- **Message channel**: exchange messages bidirectionally between the plugin and LineOS (addressed by instance id; content supports strings and structured objects).

### 7.1 Key Code Convention

The hotkey API parameters are **raw key codes (int)**, consistent with the host platform — on the PC side these are Windows VK virtual-key codes. The complete key code table is in [hidKey.md](./hidKey.md).

### 7.2 Short Press: sendHotkey

`sendHotkey(int... keys)` represents one complete "press and release"; **the SDK appends down + up automatically**, so no paired call is needed:

```java
// Single key: press F1 once
client.sendHotkey(0x70);

// Key combination: simulate Windows copy Ctrl+V (modifier keys first)
client.sendHotkey(0xE0, 0x19).thenAccept(ack -> {
    if (!ack.success) {
        Log.e(TAG, "热键执行失败: " + ack.error.message);
    }
});
```

Semantic rules:

- A key combination is sent **as a whole, in one message** (the keys array is packed into a single message); down follows the parameter order and up follows the **reverse order** (modifier keys are pressed first and released last, like a real keyboard);
- Each call produces 2 callbacks on the server side (one down + one up), with `pressType = short`;
- The returned `CompletableFuture` is the receipt of the up event (channel writes are ordered, so the preceding down has already been delivered); `success=false` means the host execution failed.

### 7.3 Long Press: sendHotkeyDown / sendHotkeyUp

When you need "hold down" semantics, use `sendHotkeyDown` / `sendHotkeyUp` as an explicit pair, with `pressType = long`:

```java
client.sendHotkeyDown(0x5E);   // press (do not release)
// ...holding...
client.sendHotkeyUp(0x5E);     // release
```

**Automatic release protection**: if `sendHotkeyUp` is still not called 3000ms after `sendHotkeyDown` (adjustable via `client.setHotkeyAutoReleaseMs(...)`, set 0 to disable), the SDK automatically sends an up once to prevent the key from getting stuck on the system side. An explicit `sendHotkeyUp` cancels that task.

**Continuous-effect scenarios** (e.g. in PS, holding Ctrl+] keeps growing the brush): the "continuous effect" of a real keyboard comes from hardware auto-repeat — holding the key keeps generating down events. An SDK injection sends down only once and does not repeat automatically, so you need to resend it at a fixed interval:

```java
client.setHotkeyAutoReleaseMs(0);          // disable automatic release while holding
client.sendHotkeyDown(0x11);                   // 1. press Ctrl, send only once

while (holding) {                          // 2. while holding: resend the down of ] every 80ms
    client.sendHotkeyDown(0xDD);               //    simulate keyboard auto-repeat → the brush keeps growing
    Thread.sleep(80);
}

client.sendHotkeyUp(0x11, 0xDD);               // 3. finish: pass the same order as for down; the SDK releases in reverse (] first, then Ctrl)
```

> Repeating `sendHotkeyDown` for the same key **resets** the automatic release timer — as long as the repeat interval is shorter than the release threshold, the automatic release will not fire accidentally under the default configuration either.

### 7.4 Sending Messages: sendMessage

Sends a message to the given plugin instance (`message` is `Object`, supporting strings, Map, List, POJO and any other serializable object); by default it is passed through to the Ultra WorkSpace PLUGIN side:

```java
// Default destination ULTRA_WORKSPACE_PLUGIN — send a string
client.sendMessage("plugin-001", "开始播放")
      .thenAccept(ack -> {
          if (!ack.success) {
              Log.e(TAG, "消息投递失败: " + ack.error.message);
          }
      });

// Send a structured object (the receiver gets a Map)
Map<String, Object> body = new HashMap<>();
body.put("action", "play");
body.put("trackId", 42);
client.sendMessage("plugin-001", body);

// Explicitly specify the pass-through destination (MessageDestination enum)
client.sendMessage(MessageDestination.ULTRA_WORKSPACE_PLUGIN, "plugin-002", "切换频道");
```

- `destination` is a `MessageDestination` enum (currently containing `ULTRA_WORKSPACE_PLUGIN`); adding a destination later only requires extending the enum, the API stays unchanged;
- An empty `pluginId`, or a null `message` / `destination`, throws `IllegalArgumentException` locally on the client without sending a request; an empty string `""` is a legal message content;
- After receiving it, the server calls `PluginServerListener.onMessage` and returns its return value as the ack — `success=false` means host processing failed.

### 7.5 Receiving Messages from LineOS: onMessage

The message channel is bidirectional. When the LineOS side calls `PluginServer.sendMessage(packageName, pluginId, message)`, the plugin receives it through `PluginListener.onMessage`:

```java
client.setPluginListener(new PluginListener() {
    @Override
    public void onMessage(MessagePayload payload, MessageResponder responder) {
        String pluginId = payload.pluginId;       // target plugin instance id
        Object message = payload.message;         // message content (may be String / Map / List, etc.)
        // payload.destination is null in this direction (only used in the plugin→LineOS direction)

        if (message instanceof String) {
            String text = (String) message;
        } else if (message instanceof Map) {
            Map<String, Object> body = (Map<String, Object>) message;
        }

        // You must respond after handling; pick one:
        responder.sendSuccess();
        // responder.sendError("NOT_SUPPORTED", "该实例不支持消息", false);
    }
});
```

> The default implementation replies with a `NO_HANDLER` error; if you do not need this capability, you can simply not override it.

### 7.6 Requesting Host Actions: sendHostAction

The 5 operation types — open file, start app, open browser, input text, execute command — are unified into **a single method**, and each action has its **own dedicated Builder** that can only set that action's own parameters (compile-time isolation, no cross-setting); the parameter keys are encapsulated inside the SDK, so callers do not need to care about protocol field names:

```java
// 1. Open a file or folder (only path can be set)
client.sendHostAction(HostActionRequest.openFile()
        .path("C:/Users/kid/Desktop/ap")
        .build());

// 2. Start an app (only path and launchMode can be set)
client.sendHostAction(HostActionRequest.startApp()
        .path("C:\\Users\\kid\\AppData\\Local\\SourceTree\\app-3.4.30\\SourceTree.exe")
        .launchMode(HostActionRequest.HostLaunchMode.ACTIVATE_OR_START)  // optional
        .build());

// 3. Open a browser (only url can be set)
client.sendHostAction(HostActionRequest.openBrowser()
        .url("google.com")
        .build());

// 4. Input text (only text can be set)
client.sendHostAction(HostActionRequest.inputText()
        .text("hello")
        .build());

// 5. Execute a command (only cmd can be set)
client.sendHostAction(HostActionRequest.execCmd()
        .cmd("notepad")
        .build())
      .thenAccept(ack -> {
          if (!ack.success) {
              Log.e(TAG, "执行失败: " + ack.error.message);
          }
      });
```

**launchMode startup mode** (`HostActionRequest.HostLaunchMode` enum):

| Enum value          | Wire value | Meaning                                                              |
| ------------------- | ---------- | -------------------------------------------------------------------- |
| `NEW_PROCESS`       | 0          | Always start a new process                                           |
| `ACTIVATE_ONLY`     | 1          | Only activate (do not start a new process, only activate a running one) |
| `ACTIVATE_OR_START` | 2          | Start it if no process has been started; activate it if one already has been |

- The action type is distinguished by the `HostAction` enum; the server calls back `PluginServerListener.onHostAction`, uses `request.action` to identify the action precisely and `request.params` to read the parameters;
- Each dedicated Builder's `build()` validates its required parameters (e.g. `openFile()` requires `path`), throwing `IllegalArgumentException` when missing; when adding an action, only the enum and the Builder need extending — **no new send method is needed**;
- `success=false` in the return value means the host execution failed.

---

## 8. Callback Quick Reference

All methods of `PluginListener` are `default` empty implementations; override them as needed:

| Callback                                                           | When it fires                                                  | Required                      |
| ------------------------------------------------------------------ | -------------------------------------------------------------- | ----------------------------- |
| `onRegisterSuccess(RegisterResultPayload)`                         | Registration succeeded (gives access to configServer.port / sessionToken) | Recommended          |
| `onRegisterFailed(Throwable)`                                      | Registration failed                                            | Recommended                   |
| `onActionsAck(ActionsResultPayload)`                               | Action configuration sync ACK                                  | Optional                      |
| `onActionsFailed(Throwable)`                                       | Action report failed                                           | Optional                      |
| `onActionsUpdate(ActionsPayload)`                                  | LineOS pushes an action list change                            | Optional                      |
| `onDescribe(DescribePayload, DescribeResponder)`                   | LineOS asks for the Action parameter definitions               | Required for Actions with parameters |
| `onOptions(GetOptionsPayload, OptionsResponder)`                   | Fetches options for REMOTE parameters                          | Required if a REMOTE parameter exists |
| `onCall(CallPayload, CallResponder)`                               | Executes an Action                                             | **Required**                  |
| `onModuleEvent(ModuleEventPayload, ModuleEventResponder)`          | Module hardware events                                         | Required if you subscribe to modules |
| `onA2UIActionCall(A2UIActionCallPayload, A2UIActionCallResponder)` | A2UI user interaction pass-back (replies NO_HANDLER by default) | Required if you have interactive components |
| `onA2UIDataRequest()`                                              | LineOS proactively pulls A2UI data (returns an empty list by default) | Recommended for A2UI plugins |
| `onA2UIRender(A2UIRenderPayload, A2UIRenderResponder)`             | Card first-render/refresh-render notification (replies NO_HANDLER by default) | Optional for A2UI plugins |
| `onMessage(MessagePayload, MessageResponder)`                      | LineOS delivers a message (replies NO_HANDLER by default)      | Optional                      |

The Vivo Cube (VivoCube) A2UI callbacks of `PluginServerListener` (all `default` implementations that succeed by default):

| Callback                                                                                           | When it fires                                                   |
| -------------------------------------------------------------------------------------------------- | --------------------------------------------------------------- |
| `onVivoCubeOpenA2UI(PluginSession, VivoCubeA2UIPayload)`                                           | `client.vivoCube().openA2UI(...)` / `...BySn(...)`             |
| `onVivoCubeSetA2UILayout(PluginSession, VivoCubeA2UIPayload)`                                      | `client.vivoCube().setA2UILayout(...)` / `...BySn(...)`        |
| `onVivoCubeSetA2UIData(PluginSession, VivoCubeA2UIPayload)`                                        | `client.vivoCube().setA2UIData(...)` / `...BySn(...)`          |
| `onVivoCubeCloseA2UI(PluginSession, VivoCubeA2UIPayload)`                                          | `client.vivoCube().closeA2UI(...)` / `...BySn(...)`            |
| `onVivoCubeGetA2UILayoutId(PluginSession, VivoCubeA2UILayoutIdQueryPayload)`                       | `client.vivoCube().getA2UILayoutId(...)` / `...BySn(...)`      |
| `onVivoCubeImageUploaded(PluginSession, VivoCubeA2UIImagePayload, VivoCubeA2UIImageResultPayload)` | `client.vivoCube().uploadImage(...)` (notification; storage is done by the server) |

**Responder general conventions:**

- `responder.sendSuccess(data)` — success; `data` may be null
- `responder.sendError(code, message, retryable)` — failure; `retryable=true` hints that LineOS may retry

---

## 9. Notes and FAQ

### 9.1 Build and Integration

1. **`packagingOptions` must exclude the Netty metadata files** (see 2.1), otherwise packaging conflicts occur.
2. The `android:value` of `meta-data` **must equal `applicationId`**; it is the unique identifier by which LineOS recognizes the plugin, and a mismatch will cause the session to be unmatched after registration.
3. The service must have `android:exported="true"` and carry the fixed permission; both are mandatory.

### 9.2 Runtime Behavior

4. **Foreground service requirement**: `startForeground()` must be called within a few seconds in `onCreate()`, otherwise the system raises an ANR or kills the process.
5. **Callback threads are not the main thread**: all `PluginListener` callbacks run on the SDK thread pool; switch with `Looper.getMainLooper()` yourself for UI work.
6. **Automatic reconnect**: the SDK reconnects, re-registers and re-reports Actions automatically; however, **A2UI UI data is not re-sent automatically** — LineOS proactively pulls once after a successful registration (via `onA2UIDataRequest`), so implementing that callback well is enough to guarantee UI data recovery after a reconnect.
7. **sessionToken must be validated by yourself**: it is a debug session credential; do not trust it without validation in your HTTP endpoints.
8. **Hotkey down/up must be paired**: if you forget `sendHotkeyUp` after `sendHotkeyDown`, the SDK automatically sends an up after the timeout (3000ms by default), but you do not control the timing of that release; if you need precise long-press semantics, guarantee the pairing yourself, see [7.3](#73-long-press-sendhotkeydown--sendhotkeyup).

### 9.3 Protocol Contract

8. **Parameter id consistency**: `ParameterSpec.id` in `onDescribe` is the key used in `params` in `onCall`; both sides must match.
9. **The A2UI version must be v0.9.1**: every envelope carries `"version": "v0.9.1"`.
10. **`supportsA2UI=true` is the prerequisite for LineOS's reverse calls**: without declaring it the plugin can still report data proactively, but LineOS's `callA2UIAction` / `queryA2UIData` will be rejected.
11. **Check the ack of report results**: `success=false` in the return value of `refreshA2UI` / `sendA2UIUpdateDataModel` means LineOS failed to process it; the plugin should have logging or a retry strategy.
12. **Module events are serial unicast; no reply equals giving up**: if `onModuleEvent` neither calls `consume()` nor `ignore()`, a full 1 second of the timeout is wasted before the next plugin gets its turn — if you do not intend to handle the event, **call `ignore()` explicitly**. See [6.2](#62-dispatch-rules-key-points) for the detailed dispatch rules.

### 9.4 Frequently Asked Questions (FAQ)

**Q: Why can't LineOS see my Actions after `onRegisterSuccess`?**
A: Check whether `setActionsConfig` is called before `startAsync()`; check whether `receivedCount` in `onActionsAck` matches your expectation.

**Q: How can I test this myself during development?**
A: During development you can manually call `startService()` from your own App to launch `BackgroundService` and verify the flow; in production, LineOS scans the Manifest and launches it automatically.

---
