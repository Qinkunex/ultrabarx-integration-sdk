# Ultrabar プラグイン SDK 利用ガイド

> 言語: [中文](./README_zh.md) | [English](./README.md) | **日本語**

> 対象バージョン：ultrabarIntegrated 1.1.0+（プロトコル version = 2）
> 対象読者：LineOS（Ultrabar）に接続するサードパーティのプラグイン開発者
> 前提条件：Android Service、Gradle の依存関係設定に習熟していること

---

## 目次

1. [SDK の概要](#1-sdk-の概要)
2. [クイックスタート](#2-クイックスタート)
3. [中核概念と通信モデル](#3-中核概念と通信モデル)
4. [シーンアプリ機能（アクションの登録と実行）](#4-シーンアプリ機能アクションの登録と実行)
5. [A2UI 生成 UI](#5-a2ui-生成-ui)
6. [モジュールイベント（DOT_KEY / KNOB_KEY）](#6-モジュールイベントdot_key--knob_key--vivo_cube)
7. [ホットキーとメッセージ](#7-ホットキーとメッセージ)
8. [コールバック早見表](#8-コールバック早見表)
9. [注意事項とよくある質問](#9-注意事項とよくある質問)

---

## 1. SDK の概要

Ultrabar プラグイン SDK は Netty をベースに実装されており、プラグイン App と LineOS の間の双方向通信を提供します。転送プロトコルは**1 行 1 つの UTF-8 JSON**（`\n` によるフレーミング）で、すべてのリクエスト／レスポンスは非同期モデル（`CompletableFuture`）です。

| 役割                     | クラス                             | 責務                                                                          |
| ------------------------ | ---------------------------------- | ----------------------------------------------------------------------------- |
| プラグイン側（あなたの App） | `com.ultrabar.plugin.PluginClient` | 登録、Actions の報告、describe / get_options / call の処理、A2UI データの報告 |
| LineOS 側               | `com.ultrabar.server.PluginServer` | プラグインセッションの管理、プラグインへの呼び出し、A2UI データのキャッシュ   |

**サードパーティ開発者として、あなたが統合する必要があるのは `PluginClient` だけです。** LineOS は `AndroidManifest.xml` で宣言されたプラグインサービスを定期的にスキャンし、自動的に起動します（既に起動済みの場合はスキップされます）。

プラグイン SDK は 4 つの主要機能を提供します：

1. **シーンアプリ機能**：プラグインが LineOS に対して「何ができるか」（再生、一時停止など）を宣言し、ユーザーの操作を契機に LineOS がプラグインをコールバックして実行させます。
2. **A2UI 生成 UI**：プラグインが JSON で UI 構造とデータを記述し、LineOS がネイティブ画面としてレンダリングし、ユーザー操作をプラグインへ返します。
3. **モジュールイベント**：LineOS のハードウェアモジュール（DOT_KEY ボタン、KNOB_KEY ノブなど）のリアルタイムイベントを受信します。
4. **ホットキーとメッセージ**：PC 側へキーを注入（単キー／組み合わせキー／長押し）、または LineOS と双方向にメッセージをやり取りします（文字列と構造化オブジェクトに対応）。

---

## 2. クイックスタート

### 2.1 依存関係の導入

`build.gradle`：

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

> ⚠️ `packagingOptions` の 2 つの `exclude` は**必ず設定してください**。設定しないとパッケージング時に Netty のリソースファイルが競合し、ビルドが失敗します。

### 2.2 AndroidManifest の設定

バックグラウンドサービスを 1 つ宣言します。LineOS はこのサービスを通じてあなたのプラグインを検出し、起動します：

```xml
<manifest ...>
    <!-- ネットワーク権限（ローカルループバック通信にも必要） -->
    <uses-permission android:name="android.permission.INTERNET" />

    <application ...>
        <service
            android:name=".service.BackgroundService"
            android:enabled="true"
            android:exported="true"
            android:permission="com.ultrabar.plugin.SERVER_REGISER_PERMISSION">
            <!-- value はあなたの applicationId と等しくなければなりません -->
            <meta-data android:name="ultrabar.plugin" android:value="com.example.music" />
        </service>
    </application>
</manifest>
```

**3 つの必須要件：**

| 設定                      | 説明                                                                                   |
| ------------------------- | -------------------------------------------------------------------------------------- |
| `meta-data android:value` | `applicationId` と等しくなければなりません。LineOS はこれをプラグインの一意な識別子（packageName）として使用します |
| `android:exported="true"` | エクスポート必須です。設定しないと LineOS がサービスを起動できません                   |
| `android:permission`      | `com.ultrabar.plugin.SERVER_REGISER_PERMISSION` に固定します。他のアプリによるなりすましを防ぐためです |

### 2.3 最小構成の動作するデモ

サービスの `onCreate()` 内で `PluginClient` の初期化と起動を完了します：

```java
public class BackgroundService extends Service {
    private static final String TAG = "BackgroundService";
    private static final String CHANNEL_ID = "plugin_bg_channel";

    private PluginClient client;

    @Override
    public void onCreate() {
        super.onCreate();

        // Android 8.0+ のフォアグラウンドサービス要件：通知チャンネル + startForeground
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

        // 1. 登録情報：name は表示名、packageName は applicationId と等しくなければなりません
        RegisterPayload rp = new RegisterPayload();
        rp.name = "示例音乐插件";
        rp.packageName = "com.example.music";
        client.setRegisterConfig(rp);

        // 2. サポートする Action リストを宣言
        ActionSummary play = new ActionSummary();
        play.actionId = "music.play";
        play.name = "播放";
        play.description = "在指定设备上播放音乐";

        ActionSummary pause = new ActionSummary();
        pause.actionId = "music.pause";
        pause.name = "暂停";
        pause.description = "暂停指定设备的播放";

        client.setActionsConfig(new ActionsPayload(Arrays.asList(play, pause)));

        // 3. リスナーを設定（すべてのコールバックは任意で override 可能）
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
                    // 再生を実行……
                }
                responder.sendSuccess(null);
            }
        });

        // 4. 非同期起動：接続 → 登録 → Actions 報告まで全自動で完了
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

以上の 3 ステップを完了すれば、あなたのプラグインは LineOS から検出され、通信できるようになります。

---

## 3. 中核概念と通信モデル

### 3.1 接続ライフサイクル

```
startAsync()
   │
   ▼
REGISTER ─────────► LineOS が packageName を検証
   ◄───────── REGISTER_RESULT（sessionId / sessionToken / configServer.port）
   │
   ▼
ACTIONS ──────────► アクションリストを報告
   ◄───────── ACTIONS_RESULT（success / receivedCount）
   │
   ▼
セッション準備完了 ◄──── onRegisterSuccess が発火済み
   │
   ▼
ハートビートによるキープアライブ（自動）＋ 切断時の自動再接続（再接続後は自動で再登録し Actions を再報告）
```

**ポイント：**

- `startAsync()` は `CompletableFuture<Void>` を返し、接続が確立した時点で完了します。登録結果は `onRegisterSuccess` / `onRegisterFailed` コールバックで通知されます。
- SDK にはハートビートと自動再接続が組み込まれています。**再接続に成功すると自動で再登録と Actions の再報告が行われるため、手動での処理は不要です。**
- `onRegisterSuccess` の `payload.configServer.port` は LineOS が割り当てた HTTP デバッグポートです。プラグインのデバッグページを提供する場合は、このポートで自身の HTTP Server を起動してください。

### 3.2 sessionToken のセキュリティ

`onRegisterSuccess` は `sessionToken` を発行します。これは現在のデバッグセッションの身分証明書です。LineOS があなたのデバッグページを開く際にこれを付与します。

> ⚠️ **Token の正当性は必ず自身で検証してください**。Token を伴うリクエストを無条件に信頼してはいけません。

### 3.3 スレッドモデル

`PluginListener` のすべてのコールバックは SDK のコールバック用スレッドプール上で実行されます（Android のメインスレッドではありません）。**UI 操作を伴う場合は自身でメインスレッドへ切り替えてください：**

```java
new Handler(Looper.getMainLooper()).post(() -> {
    // UI 操作
});
```

### 3.4 セッションの一意性

LineOS は `packageName` によってプラグインセッションを一意に識別します。同じ `packageName` で再登録すると、古い接続は置き換えられます。

---

## 4. シーンアプリ機能（アクションの登録と実行）

Action はプラグインが LineOS に公開する「機能ポイント」です。全体の流れは 4 ステップです：

```
プラグインが actionId リストを報告 ──► LineOS がパラメータ記述を問い合わせ(onDescribe)
   ──► （任意）LineOS が動的オプションを取得(onOptions) ──► ユーザー操作後に LineOS が実行をコールバック(onCall)
```

### 4.1 アクションの登録

```java
ActionSummary play = new ActionSummary();
play.actionId = "music.play";        // グローバルに一意な ID、"ドメイン.動詞" 形式を推奨
play.name = "播放";                   // LineOS での表示名
play.description = "在指定设备上播放音乐";

client.setActionsConfig(new ActionsPayload(Arrays.asList(play, pause, stop)));
```

実行時にアクションリストが変化した場合は次を呼び出します：

```java
client.updateActions(new ActionsPayload(newList));
```

報告結果は `onActionsAck(ActionsResultPayload ack)` で通知されます：

```java
@Override
public void onActionsAck(ActionsResultPayload ack) {
    // ack.success     —— LineOS が正常に受信したか
    // ack.receivedCount —— 実際に受信されたアクション数
    // 注意：これは「設定同期」の ACK であり、onCall の実行結果ではありません
}
```

### 4.2 パラメータ記述 onDescribe

LineOS は Action を呼び出す前に、まず `onDescribe` を通じてその Action に必要なパラメータを取得します（設定画面のレンダリングに使用）：

```java
@Override
public void onDescribe(DescribePayload payload, DescribeResponder responder) {
    DescribeResultPayload result = new DescribeResultPayload();
    result.actionId = payload.actionId;
    result.success = true;
    result.parameters = new ArrayList<>();

    if ("music.play".equals(payload.actionId)) {
        // パラメータ 1：デバイス選択（静的オプション）
        DescribeResultPayload.ParameterSpec device = new DescribeResultPayload.ParameterSpec();
        device.id = "deviceId";            // ★ 重要：onCall ではこの id で値を取得します
        device.name = "设备";
        device.placeholder = "请选择设备";
        device.required = true;
        device.type = ParameterType.SELECT;

        DescribeResultPayload.OptionSpec deviceOpts = new DescribeResultPayload.OptionSpec();
        deviceOpts.provider = OptionProvider.STATIC;   // 静的オプション。記述と一緒に送信されます
        deviceOpts.searchable = false;
        deviceOpts.items = new ArrayList<>();
        deviceOpts.items.add(new Label("客厅播放器", "test01"));
        deviceOpts.items.add(new Label("卧室播放器", "test02"));
        device.options = deviceOpts;

        // パラメータ 2：曲名（テキスト入力）
        DescribeResultPayload.ParameterSpec title = new DescribeResultPayload.ParameterSpec();
        title.id = "title";
        title.name = "歌曲名称";
        title.placeholder = "输入歌曲名称";
        title.required = true;
        title.type = ParameterType.TEXT;

        // パラメータ 3：入力ソース（動的オプション、deviceId に依存）
        DescribeResultPayload.ParameterSpec source = new DescribeResultPayload.ParameterSpec();
        source.id = "source";
        source.name = "输入源";
        source.required = true;
        source.type = ParameterType.SELECT;
        DescribeResultPayload.OptionSpec sourceOpts = new DescribeResultPayload.OptionSpec();
        sourceOpts.provider = OptionProvider.REMOTE;   // 動的オプション。onOptions コールバックを発火します
        sourceOpts.searchable = false;
        source.options = sourceOpts;
        source.dependsOn = new ArrayList<>();
        source.dependsOn.add("deviceId");              // 依存パラメータ：deviceId の変化時に再取得します

        result.parameters.add(device);
        result.parameters.add(title);
        result.parameters.add(source);
    }

    responder.sendSuccess(result);
}
```

### 4.3 動的オプション onOptions

パラメータが `OptionProvider.REMOTE` を宣言している場合にのみ、LineOS はこのメソッドをコールバックしてオプションを取得します：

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

- `payload.actionId`：現在の Action、`payload.describeId`：現在のパラメータの id。
- オプションが多い場合は、`hasMore = true` + `nextCursor` でページングを実装します。LineOS がページをめくる際、リクエストに `cursor` を付与します。

### 4.4 実行コールバック onCall

ユーザーが LineOS で Action をトリガーすると、ここがコールバックされます：

```java
@Override
public void onCall(CallPayload payload, CallResponder responder) {
    Map<String, Object> params = payload.params;

    if ("music.play".equals(payload.actionId)) {
        String deviceId = (String) params.get("deviceId"); // key は ParameterSpec.id と一致している必要があります
        String title = (String) params.get("title");
        String source = (String) params.get("source");
        // TODO: 実際の再生ロジックを実行
    }

    // 戻り値（任意）。LineOS はこの Map を受け取れます
    Map<String, Object> data = new HashMap<>();
    data.put("status", "ok");
    responder.sendSuccess(data);

    // 失敗時：
    // responder.sendError("PLAY_FAILED", "设备离线", false);
}
```

> ⚠️ **`params` の key は `onDescribe` で定義した `ParameterSpec.id` と完全に一致しなければなりません**。これは両者間の暗黙の契約です。

---

## 5. A2UI 生成 UI

A2UI はプラグインが JSON で UI を記述し、LineOS がそれをネイティブ画面としてレンダリングする仕組みです：

- **プラグイン → LineOS**：UI 構造（surface の作成／コンポーネントツリー）を報告し、データモデルを更新
- **LineOS → プラグイン**：ユーザー操作（ボタンクリックなど）を action 形式で返送

> 📖 **重要：プロトコルとレンダリングの詳細は元ライブラリのドキュメントに従ってください**
>
> 本 SDK（ultrabarIntegrated）は**プラグイン ↔ LineOS 間の A2UI メッセージ伝送チャネル**のみを担当します。A2UI JSON のフォーマット仕様、コンポーネントカタログ、データバインディング構文、Action のセマンティクスは、LineOS が統合しているレンダリングライブラリ **[a2ui-android](https://github.com/Qinkunex/ultrabarx-a2ui)** が実装・定義しています。
>
> **A2UI JSON を書く前に、必ず元ライブラリのドキュメントをお読みください：[https://github.com/Qinkunex/ultrabarx-a2ui](https://github.com/Qinkunex/ultrabarx-a2ui)**
>
> - プロトコルバージョン：**A2UI v0.9.1**
> - 公式仕様：[A2UI v0.9.1 Specification](https://a2ui.org/specification/v0.9-a2ui/)
> - Basic Catalog は全 **18 種類のコンポーネント**：レイアウト（Row、Column、List、Card、Tabs、Modal）、表示（Text、Image、Icon、Video、AudioPlayer、Divider）、入力（Button、TextField、CheckBox、ChoicePicker、Slider、DateTimeInput）

> ⚠️ **プロトコルバージョンの必須要件**：すべての A2UI JSON は **v0.9.1** 形式でなければならず、各 envelope には `"version": "v0.9.1"` フィールドが必要です。v0.8 の `beginRendering` / `surfaceUpdate` / `dataModelUpdate` というメッセージ名は使用しないでください。

### 5.1 A2UI の有効化

登録時に `supportsA2UI = true` を宣言します：

```java
RegisterPayload rp = new RegisterPayload();
rp.name = "示例插件";
rp.packageName = "com.example.music";
rp.supportsA2UI = true;   // ★ 重要なスイッチ
client.setRegisterConfig(rp);
```

**宣言しない場合の影響：** LineOS が `callA2UIAction` / `queryA2UIData` / `notifyA2UIRender` を呼び出すとサーバー側で直接拒否されます。ただし、プラグインが自発的に LineOS へデータを報告する操作は影響を受けません。

### 5.2 A2UI メッセージ種別の対応表

| Envelope key       | 方向          | SDK API                   | 用途                             |
| ------------------ | ------------- | ------------------------- | -------------------------------- |
| `createSurface`    | プラグイン→LineOS | `refreshA2UI`             | UI surface の作成               |
| `updateComponents` | プラグイン→LineOS | `refreshA2UI`             | コンポーネントツリーの定義／更新 |
| `updateDataModel`  | プラグイン→LineOS | `sendA2UIUpdateDataModel` | データモデルの書き込み／更新／削除 |
| `deleteSurface`    | プラグイン→LineOS | `refreshA2UI`             | surface の削除                  |
| `action`（event）  | LineOS→プラグイン | コールバック `onA2UIActionCall` | ユーザー操作の返送         |
| レンダリング通知     | LineOS→プラグイン | コールバック `onA2UIRender` | カード初回レンダリング／更新通知 |

### 5.3 既存ビューの更新 refreshA2UI

`refreshA2UI` は**すでに存在する** A2UI ビューを更新するために使用します。`instanceId + layoutId` でレンダリング済みのビューインスタンスを特定し、新しい `ui` データでその内容を置き換えます。
（カードの初回定義はサーバー側の `queryA2UIData` で取得され、プラグインは `onA2UIDataRequest` で完全な `A2UIItem` を返します。§5.4 を参照してください。）

```java
// A2UIRefreshItem: instanceId（インスタンス ID）+ layoutId（レイアウト ID）+ ui（A2UI メッセージリスト）
// 3 つの引数は作成時にすべて渡す必要があります。ui は JSON 配列（List<Map<String, Object>>）：
//   [{createSurface...}, {updateComponents...}, {updateDataModel}...]
// ui はオーバーロード可能：構造化配列を直接渡すか、JSON 文字列を渡すと SDK 内部で解析されます
//（単一の JSON オブジェクト文字列も自動的に 1 要素の配列にラップされます）
String ui = "["
    + "{\"version\":\"v0.9.1\",\"updateComponents\":{"
    + "   \"surfaceId\":\"example-focus\","
    + "   \"components\":["
    + "     {\"id\":\"root\",\"component\":\"Card\",\"child\":\"content\"},"
    + "     {\"id\":\"content\",\"component\":\"Text\","
    + "      \"text\":{\"path\":\"/headline\"},\"variant\":\"h3\"}"
    + "   ]}}"
    + "]";

// 方法 1：文字列（内部で自動的に JSON 配列に解析されます）
client.refreshA2UI(new A2UIRefreshItem("inst-example", "example-focus", ui))
      .thenAccept(ack -> Log.d(TAG, "刷新结果: " + ack.success));

// 方法 2：構造化配列を直接構築（推奨。文字列連結によるミスを避けられます）
Map<String, Object> updateComponents = new HashMap<>();
// ... A2UI メッセージ構造を設定
client.refreshA2UI(new A2UIRefreshItem("inst-example", "example-focus", uiList));

// 複数ビューの一括更新：
// client.refreshA2UI(Arrays.asList(item1, item2));
```

サーバー側は受信後に `PluginServerListener.onA2UIRefresh(session, payload)` コールバックを発火します。更新は部分的な内容の置き換えであり、`PluginSession` がキャッシュしている完全なカード定義（`a2uiData`）を**上書きはしません**。

**記述のポイント（詳細は元ライブラリのドキュメントを参照）：**

- ルートコンポーネントの ID は**必ず `root`** にします。コンポーネント間は ID で参照します（例：`Card.child = "content"`）
- `catalogId` は v0.9.1 Basic Catalog を使用します：`https://a2ui.org/specification/v0_9_1/catalogs/basic/catalog.json`
- `createSurface.theme.primaryColor` は v0.9.1 のテーマフィールド（`#RRGGBB` / `#AARRGGBB`）で、Icon、Button、Tabs および入力コントロールの選択／フォーカス状態に作用します。省略時は `#3F51B5` です
- `createSurface.sendDataModel = true` は、操作の返送時に dataModel 全体のスナップショットを付与することを意味します

**推奨タイミング：** `onRegisterSuccess` コールバック内で現在の UI スナップショットを報告し、LineOS が最新状態を取得できるようにします。

### 5.4 データバインディング（概要）

各 Surface は内部に JSON オブジェクト `dataModel` を保持します。コンポーネントの動的プロパティは `{ "path": "/xxx" }` で dataModel のフィールドにバインドされ、`updateDataModel` の更新後、バインドされたコンポーネントは自動的に再レンダリングされます。

**path は [RFC 6901 JSON Pointer](https://tools.ietf.org/html/rfc6901) に従います：**

| 記法               | 意味                                       |
| ------------------ | ------------------------------------------ |
| `"/message"`       | ルートオブジェクトの `message` フィールド  |
| `"/user/name"`     | `user` オブジェクト配下の `name` フィールド |
| `"/items/0/title"` | 配列 `items` の 0 番目の要素の `title`     |
| `"/items/-"`       | 配列末尾への追加位置（書き込み時のみ）     |

エスケープ規則：`~` は `~0`、`/` は `~1` と書きます。

**2 種類のバインディング記法（使用場面の違いに注意）：**

| 記法           | 形式                        | 適用箇所                                                                     |
| -------------- | --------------------------- | ---------------------------------------------------------------------------- |
| オブジェクト形式 | `{ "path": "/form/email" }` | コンポーネントのプロパティ（`Text.text`、`Image.url`、`Slider.value` など）  |
| 文字列省略形    | `"#/form/email"`            | **限定**：`action.event.context` と `action.functionCall.args` のみ          |

**リストの動的レンダリング：** `Row`/`Column`/`List` の `children` は `{ "path": "/配列パス", "componentId": "テンプレートコンポーネントID" }` をサポートし、エンジンが配列を走査して各要素に対してテンプレートインスタンスを生成します。テンプレートコンポーネント内部では**相対パス**（先頭に `/` を付けない）を記述でき、現在の配列要素のパスに自動的に連結されます。

> 📖 完全な説明は元ライブラリのドキュメント「[データバインディング](https://github.com/Qinkunex/ultrabarx-a2ui#4-数据绑定data-model-binding)」の章を参照してください。

### 5.5 データ更新 sendA2UIUpdateDataModel

UI 構造は変えずバインドされたデータだけを更新する場合、envelope 全体を再送する必要はありません。`updateDataModel` メッセージ本体には `surfaceId`（必須）、`path`（任意）、`value`（任意）の 3 つのフィールドがあり、3 通りの使い方に対応します。

メソッドシグネチャ：`sendA2UIUpdateDataModel(instanceId, layoutId, dataModel)`。このほかに `incremental` を伴うオーバーロードもあります（デフォルト `true` で差分マージ、`false` で全体置換）：

```java
// 使い方 1：path を渡さず、value をオブジェクトにする → dataModel を全体置換
String full = "{\"version\":\"v0.9.1\",\"updateDataModel\":{"
    + "\"surfaceId\":\"example-focus\","
    + "\"value\":{\"headline\":\"新的标题\",\"progress\":\"2 / 3\"}"
    + "}}";
client.sendA2UIUpdateDataModel("inst-example", "example-focus", full);

// 使い方 2：path + value → 指定パスのみ更新（中間パスが存在しない場合は自動生成）
String partial = "{\"version\":\"v0.9.1\",\"updateDataModel\":{"
    + "\"surfaceId\":\"example-focus\","
    + "\"path\":\"/progress\",\"value\":\"3 / 3\"}}";
client.sendA2UIUpdateDataModel("inst-example", "example-focus", partial);

// 配列に要素を追加（path に /items/- を使用）：
// "{\"path\":\"/items/-\",\"value\":{\"title\":\"新任务\"}}"

// 使い方 3：path があり value がない → そのパスを削除
String del = "{\"version\":\"v0.9.1\",\"updateDataModel\":{"
    + "\"surfaceId\":\"example-focus\",\"path\":\"/progress\"}}";
client.sendA2UIUpdateDataModel("inst-example", "example-focus", del);

// 全体置換（古いデータをマージしない）：
// client.sendA2UIUpdateDataModel("inst-example", "example-focus", full, false);
```

**処理結果の確認：** 戻り値 `A2UIUpdateDataModelResultPayload` の `success=false` は LineOS 側での処理失敗を意味します。プラグイン側は盲目的に成功と判断せず、ack を確認してください：

```java
client.sendA2UIUpdateDataModel("inst-example", "example-focus", update).thenAccept(ack -> {
    if (!ack.success) {
        Log.e(TAG, "データ更新が LineOS に拒否されました: " + (ack.error != null ? ack.error.message : "unknown"));
    }
});
```

### 5.6 イベント返送 onA2UIActionCall

A2UI コンポーネントの `action` には**3 つの形式**があり、プラグインに返送されるのは `event` 形式だけです：

| 形式           | トリガーするコンポーネント                           | 実行主体                                                                     | プラグインへ返送されるか       |
| -------------- | ---------------------------------------------------- | ---------------------------------------------------------------------------- | ------------------------------ |
| `event`        | Button / Modal trigger                               | LineOS → **プラグインへ転送**                                                 | ✅ `onA2UIActionCall` 経由      |
| `functionCall` | Button / 任意のコンポーネント                        | Surface の組み込み／登録関数（`formatString`、`formatCurrency` など）        | ❌ レンダリング層の内部で実行   |
| `input`        | TextField / CheckBox / Slider などの入力コントロール | Surface 内部（dataModel へ書き戻し）                                         | ❌ 自動的に dataModel へ書き戻し |

**プラグインがユーザー操作を受け取るには、`event` 形式を使用する必要があります：**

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

**フィールドの対応関係（event → A2UIActionCallPayload）：**

| A2UI event フィールド | プラグイン側 payload フィールド | 説明                                                                                     |
| --------------------- | ------------------------------- | ---------------------------------------------------------------------------------------- |
| `event.name`          | `payload.actionName`            | イベント名。例：`"submitForm"`                                                           |
| `event.context`       | `payload.context`               | `Map<String, Object>`。ここでの `#/path` 参照は**すでに dataModel の実際の値に置換済み**で、再解析は不要です |
| `surfaceId`           | `payload.layoutId`              | イベント発生元のレイアウト id                                                            |
| ——                    | `payload.instanceId`            | イベント発生元のカードインスタンス id                                                    |
| ——                    | `payload.cardId`                | イベント発生元のカード id                                                                |

プラグイン側での受信：

```java
@Override
public void onA2UIActionCall(A2UIActionCallPayload payload, A2UIActionCallResponder responder) {
    String actionName = payload.actionName;          // event.name。例："submitForm"
    Map<String, Object> context = payload.context;   // event.context（#/path は実値に解析済み）
    String instanceId = payload.instanceId;          // 発生元のカードインスタンス
    String layoutId = payload.layoutId;              // 発生元の surfaceId

    if ("submitForm".equals(actionName)) {
        String email = context == null ? null : (String) context.get("email");
        // TODO: 操作ロジックを処理

        Map<String, Object> reply = new HashMap<>();
        reply.put("handled", true);
        responder.sendSuccess(reply);

        // 処理完了後は通常、画面を更新する必要があります：
        // client.sendA2UIUpdateDataModel(instanceId, layoutId, updateJson);
        return;
    }

    // 未知の action：NO_HANDLER を返すと、LineOS はフォールバックロジックを実行できます
    responder.sendError("NO_HANDLER", "no handler for " + actionName, false);
}
```

> 📖 3 種類の action の完全なセマンティクス、組み込み関数一覧、カスタム関数の登録については、元ライブラリのドキュメント「[Action の使い方](https://github.com/Qinkunex/ultrabarx-a2ui#34-action-用法button-交互)」の章を参照してください。

### 5.7 LineOS からの取得要求 onA2UIDataRequest

プラグインからの能動的なプッシュとは別に、LineOS もプラグインの現在の A2UI データを能動的に取得します（たとえば登録成功後に 1 回自動取得します）。このコールバックを実装して現在のスナップショットを返します：

```java
@Override
public List<A2UIItem> onA2UIDataRequest() {
    List<A2UIItem> items = new ArrayList<>();
    // A2UIItem の 4 引数は必須：layoutId / cardId / name / ui
    items.add(new A2UIItem("example-focus", "card-example", "示例", currentUiJson));
    return items;   // null または空リストを返すと、現在データなしを意味します
}
```

> 📌 取得に成功すると、LineOS は自動的にデータをプラグインセッションへキャッシュします。このコールバックを実装しない場合、デフォルトで空リストが返ります。

#### A2UIItem の 8 つのコンストラクタ

`ui` には 2 つの形態があります：構造化配列（`List<Map<String, Object>>`）または JSON 文字列（`String`。SDK 内部で解析され、`[...]` 配列と単一の `{...}` オブジェクトの両方をサポート）です。`width` はカードの幅（ピクセル）で、指定しない場合はデフォルト値 `A2UIItem.DEFAULT_WIDTH`（261）になります。`args` は任意のパラメータスキーマ（5.8 を参照）で、`null` でも構いません。

```java
// ① 4 引数：ui は JSON 文字列、幅はデフォルトの 261、args なし
new A2UIItem("example-focus", "card-example", "示例", currentUiJson)

// ② 5 引数：4 引数 + args、幅はデフォルトの 261
new A2UIItem("example-focus", "card-example", "示例", currentUiJson, args)

// ③ 5 引数：幅を指定、ui は JSON 文字列、args なし
new A2UIItem("example-focus", "card-example", "示例", 400, currentUiJson)

// ④ 6 引数：幅を指定 + args、ui は JSON 文字列
new A2UIItem("example-focus", "card-example", "示例", 400, currentUiJson, args)

// ⑤ 4 引数：ui は構造化配列、幅はデフォルトの 261、args なし
new A2UIItem("example-focus", "card-example", "示例", currentUi)

// ⑥ 5 引数：ui は構造化配列 + args、幅はデフォルトの 261
new A2UIItem("example-focus", "card-example", "示例", currentUi, args)

// ⑦ 5 引数：幅を指定、ui は構造化配列、args なし
new A2UIItem("example-focus", "card-example", "示例", 400, currentUi)

// ⑧ 6 引数：幅を指定 + args、ui は構造化配列
new A2UIItem("example-focus", "card-example", "示例", 400, currentUi, args)
```

| 引数の順序      | 必須 | 説明                                                     |
| --------------- | ---- | -------------------------------------------------------- |
| `layoutId`      | ✅    | レイアウト id                                            |
| `cardId`        | ✅    | カード id                                                |
| `name`          | ✅    | レイアウト名。表示／識別に使用します                     |
| `width`         | ❌    | カードの幅（ピクセル）。省略時は 261                     |
| `ui` / `uiJson` | ✅    | UI データ（A2UI メッセージ列）。配列または JSON 文字列   |
| `args`          | ❌    | パラメータスキーマ。省略または `null` でパラメータなし   |

> 📌 `name` / `cardId` / `layoutId` が空文字列または `null` の場合は `IllegalArgumentException` がスローされます。`uiJson` が正しい JSON でない場合も同様に例外がスローされます。

### 5.8 カードパラメータスキーマ（args）

`A2UIItem.args` は、ユーザーがどのフィールドを設定でき、どのコントロールでレンダリングするかを宣言するために使用します。6 種類の型にはそれぞれ**専用の Builder** があり、その型自身のフィールドしか設定できません（コンパイル時に分離されているため、相互に設定することはできません）：

| 型       | Builder       | 設定可能                                                                           |
| -------- | ------------- | ---------------------------------------------------------------------------------- |
| `int`    | `intArg()`    | `label` `required` `defaultValue(int)` `min(int)` `max(int)`                       |
| `float`  | `floatArg()`  | `label` `required` `defaultValue(double)` `min(double)` `max(double)`              |
| `bool`   | `boolArg()`   | `label` `required` `defaultValue(boolean)`                                         |
| `string` | `stringArg()` | `label` `required` `defaultValue(String)`                                          |
| `select` | `selectArg()` | `label` `required` `defaultValue(String)` `option(value)` / `option(value, label)` |
| `object` | `objectArg()` | `label` `required` `property(name, A2UIArgSpec)`（再帰的にネスト可能）             |

```java
A2UIArgs args = A2UIArgs.create()
        .arg("title", A2UIArgSpec.stringArg().label("标题").defaultValue("参数演示").build())
        .arg("count", A2UIArgSpec.intArg().label("数量").defaultValue(3).min(1).max(99).build())
        .arg("level", A2UIArgSpec.selectArg().label("等级").defaultValue("normal")
                .option("low", "低").option("normal", "中").build())
        .arg("headers", A2UIArgSpec.objectArg().label("嵌套参数组")
                .property("retries", A2UIArgSpec.intArg().defaultValue(3).max(10).build())
                .build());

// A2UIItem は onA2UIDataRequest の照会結果で使用（args パラメータスキーマを含む）
new A2UIItem("example-focus", "card-example", "示例", ui, args);
```

**動的スキーマ**：パラメータをプラグインがリアルタイムに決定する場合は、`dynamic + schemaGetter` を宣言します。LineOS はフォームをレンダリングする前にパラメータを取得し、プラグインは `PluginListener.onA2UIArgsSchemaRequest(schemaGetter)` で直接 `A2UIArgs` を返します：

```java
// プラグイン側の宣言：動的パラメータ
A2UIArgs args = A2UIArgs.dynamic("schema.argsdemo");

// プラグイン側：取得要求に応答し、リアルタイムに A2UIArgs を生成
@Override
public A2UIArgs onA2UIArgsSchemaRequest(String schemaGetter) {
    return A2UIArgs.create()
            .arg("fieldA", A2UIArgSpec.stringArg().label("字段A").defaultValue("v1").build())
            .arg("fieldB", A2UIArgSpec.intArg().label("字段B").min(1).max(100).build());
    // null を返すと設定可能なパラメータがないことを意味し、サーバー側は空の A2UIArgs に正規化します
}
```

静的フィールドと動的宣言は共存できます。固定フィールドが先にレンダリングされ、動的フィールドは getter が返すスキーマがマージされて追加されます。

### 5.9 レンダリング通知 onA2UIRender

LineOS はカードの**初回レンダリング**時と**更新レンダリング**時に、プラグインへ能動的に通知します（`PluginServer.notifyA2UIRender`）。プラグインは `PluginListener.onA2UIRender` で受信します：

```java
@Override
public void onA2UIRender(A2UIRenderPayload payload, A2UIRenderResponder responder) {
    // payload.instanceId  カードインスタンス id
    // payload.layoutId    レイアウト id
    // payload.cardId      カード id
    // payload.args        今回のレンダリングで有効な args パラメータ値（Map、null の場合あり）
    // payload.stage       FIRST_RENDER 初回レンダリング / REFRESH 更新レンダリング

    if (payload.stage == A2UIRenderStage.FIRST_RENDER) {
        // 初回レンダリング：必要に応じて初期データを取得し、内容を更新するなど
    }

    responder.sendSuccess();
}
```

サーバー側の呼び出し：

```java
server.notifyA2UIRender(packageName, instanceId, layoutId, cardId, argsMap,
        A2UIRenderStage.FIRST_RENDER);
```

> 📌 このコールバックを実装しない場合、デフォルトで `NO_HANDLER` が返ります。通知を受け取るには、プラグインが `supportsA2UI=true` を宣言している必要があります。

### 5.10 インテリジェントキューブ（VivoCube）A2UI 命令

インテリジェントキューブ（`ModuleType.VIVO_CUBE`）は、**モジュール側で自ら A2UI をレンダリングする**デバイスです。レイアウトはモジュール内蔵のレンダラーが直接描画し、LineOS はレンダリングに関与しません。
プラグインは「開く／レイアウト変更／データ更新／閉じる」の 4 つの命令を指定モジュールへ送信するだけで済みます。

> 📌 これら 5 つの操作はインテリジェントキューブ**固有**の機能で、他のモジュールタイプはサポートしていません。
> これらの API は独立したオブジェクト **`client.vivoCube()`（`VivoCubeA2UIClient`）** に配置されており、
> LineOS がレンダリングする汎用 A2UI メソッド（`refreshA2UI` / `sendA2UIUpdateDataModel` など）とは**完全に分離**されていて、混在しません。
>
> 1 つのプラグインが複数のキューブモジュールに同時にサービスする可能性があるため、各操作には**2 つのバージョン**（`moduleId` で特定する版と `sn` で特定する版）が用意されています。
> 呼び出し側が手元に持っている識別子に応じて**どちらか一方を選択**すればよく、2 つの引数を同時に渡す必要はありません。

#### クライアント API

```java
// インテリジェントキューブ専用 API：汎用 A2UI メソッド（refreshA2UI / sendA2UIUpdateDataModel など）とは分離
VivoCubeA2UIClient cube = client.vivoCube();

// 1. オーバーレイを呼び出し + 初期レイアウトを送信（data は null 可）
cube.openA2UI(String moduleId, String layout, String data);
cube.openA2UIBySn(String sn, String layout, String data);

// 2. レイアウトのみ置換（既にバインドされたデータは変更しない）。モジュール側の layoutId はインクリメントされます
cube.setA2UILayout(String moduleId, String layout);
cube.setA2UILayoutBySn(String sn, String layout);

// 3. データを更新し、${data.xxx} の再評価をトリガー。merge=true でマージ、false で全体置換
cube.setA2UIData(String moduleId, String data, boolean merge);
cube.setA2UIDataBySn(String sn, String data, boolean merge);

// 4. オーバーレイを閉じる
cube.closeA2UI(String moduleId);
cube.closeA2UIBySn(String sn);

// 5. 現在の画面バージョン番号を取得（0 はレイアウト未送信を意味します）
cube.getA2UILayoutId(String moduleId);
cube.getA2UILayoutIdBySn(String sn);
```

呼び出し例：

```java
// moduleId で特定
client.vivoCube().openA2UI("cube-01", layoutJson, dataJson)
      .thenAccept(ack -> {
          if (!ack.succeeded()) {
              log.warn("open に失敗: {}", ack.error.code);
          }
      });

// sn で特定
client.vivoCube().setA2UIDataBySn("SN-0001", "{\"title\":\"新标题\"}", true);

// オーバーレイを閉じる
client.vivoCube().closeA2UI("cube-01");

// バージョン番号を取得し、古い画面から発生したイベントを破棄するために使用
client.vivoCube().getA2UILayoutId("cube-01").thenAccept(r -> {
    if (r.succeeded()) {
        int layoutId = r.layoutId == null ? 0 : r.layoutId;
    }
});
```

#### 画像アップロード uploadImage

画像は **LineOS サーバー側でディスクに保存**され、サーバー内蔵の HTTP サービス経由で外部に公開されます。プラグインはバイト列をアップロードしてアドレスを受け取るだけで済みます。

**プラグイン側のアップロード：**

```java
// バイト列を渡す
client.vivoCube().uploadImage(String imageId, byte[] data);
// ファイルを渡す（SDK 内部でバイト列として読み込むため、セマンティクスは同じ）
client.vivoCube().uploadImage(String imageId, java.io.File file);
```

```java
// File を直接渡し、自分でファイルを読む手間を省く
client.vivoCube().uploadImage("album-cover", new File("/sdcard/cover.png")).thenAccept(ack -> {
    if (ack.succeeded()) {
        String url = ack.url;   // http://192.168.1.10:8080/a2ui-images/album-cover.png のような形式
        // レイアウト内では {"type":"image","src":url} を使用
    } else {
        log.warn("アップロード失敗: {} {}", ack.error.code, ack.error.message);
    }
});
```

- 画像は**サーバー側のリソース**であり特定のモジュールとは無関係なため、`moduleId` / `sn` 引数は不要です；
- 2 つのオーバーロードは最終的に同じ保存経路を通ります。`File` 版はファイルが null、存在しない、または読み取りに失敗した場合に同期的に例外をスローし、リクエストを発行しません；
- `data` は画像の生バイト列で、SDK が envelope 内で自動的に Base64 変換して転送するため、自身でエンコードする必要はありません；
- サーバーはファイルヘッダーから形式を自動判定し（png / jpg / gif / webp / bmp、不明な場合は `.bin`）、ファイル名を生成します；
- 同じ `imageId` で再アップロードすると上書きとなり、容量を重複して消費しません；
- **容量の淘汰**：書き込み後、ディレクトリの総サイズが上限を超えた場合、ファイルの更新時刻に基づいて**古い順に削除**し、今回のファイルを格納できるまで続けます。
  1 枚の画像自体が上限を超えている場合は直接拒否し（`IMAGE_STORAGE_FULL`）、既存データは削除しません；
- 失敗時のエラーコード：`IMAGE_STORAGE_NOT_CONFIGURED`（ディレクトリ／プレフィックス未設定）、`IMAGE_STORAGE_FULL`（容量超過）、`IMAGE_WRITE_FAILED`（ディスク書き込み失敗、`retryable=true`）。

#### 結果とエラーコード

プラグイン側が受け取る応答構造：

| フィールド        | 型        | 説明                                                                                                     |
| ----------------- | --------- | -------------------------------------------------------------------------------------------------------- |
| `success`         | `Boolean` | モジュールが今回の命令を受け付けたか（デバイスの ack に対応）                                            |
| `error.code`      | `String`  | 失敗時のエラーコード。デバイスエラーは元の数値で返され（`"-1"`、`"409"` など）、ホスト側の判定では `NO_HANDLER` などの文字列コードを使用 |
| `error.message`   | `String`  | エラーの説明。ログ用途のみ                                                                               |
| `error.retryable` | `Boolean` | 再試行に値するか（リンク系のエラーは true）                                                              |
| `layoutId`        | `Integer` | 操作系の応答にのみ存在。ホストは今回の命令適用後のバージョン番号を埋め戻せます。`null` は未提供を意味します |

デバイス側のエラーコードは `VivoCubeA2UIError` と 1 対 1 で対応します：

| code | 列挙             | 意味                                             | 再試行可能か |
| ---- | ---------------- | ------------------------------------------------ | ------------ |
| -1   | `NOT_CONNECTED`  | IP チャネル未接続。命令が送信されていない        | はい         |
| 400  | `INVALID_PARAM`  | パラメータが不正：JSON 解析失敗、フィールド欠落、type 非対応 | いいえ |
| 408  | `FRAME_TIMEOUT`  | フレーミングタイムアウト。デバイスが破棄済み     | はい         |
| 409  | `NOT_OPENED`     | オーバーレイを呼び出していないのに data 命令を受信 | いいえ     |
| 413  | `TOO_LARGE`      | メッセージが上限超過。結合後にデバイスの 16KB を超えている | いいえ |
| 422  | `INVALID_LAYOUT` | レイアウト構造が不正：コントロール型が非対応、必須フィールド欠落 | いいえ |

プラグイン側の判定例：

```java
client.vivoCube().setA2UIData("cube-01", dataJson, true).thenAccept(ack -> {
    if (ack.succeeded()) {
        return;
    }
    switch (ack.error.code) {
        case "-1":  // デバイス未接続。再接続後に再送し、リトライストームを起こさないこと
        case "408": // フレーミングタイムアウト。メッセージ全体を再送可能
            scheduleRetry();
            break;
        case "409": // 先に open してから setData する
            client.vivoCube().openA2UI("cube-01", layoutJson, dataJson);
            break;
        case "413": // データを削減するか、複数回の setData に分割する
            break;
        default:    // 400 / 422 / NO_HANDLER：コードまたはレイアウトの問題。ログで特定する
            log.warn("vivocube a2ui failed: {} {}", ack.error.code, ack.error.message);
    }
});
```

#### 命令フィールドとバリデーション

| action   | 使用フィールド             | サーバー側の必須チェック              |
| -------- | -------------------------- | ------------------------------------- |
| `open`   | `layout` 必須、`data` 任意 | `layout` が空 → `INVALID_PAYLOAD`     |
| `layout` | `layout` 必須              | `layout` が空 → `INVALID_PAYLOAD`     |
| `data`   | `data` 必須、`merge` 任意  | `data` が空 → `INVALID_PAYLOAD`       |
| `close`  | なし                       | —                                     |

クライアントは使用する特定用パラメータ（`moduleId` または `sn`）が空でないことを検証し、サーバー側も同様に両者のうち少なくとも一方が空でないことを検証します。
サーバー側の失敗はすべて `VivoCubeA2UIResultPayload.error`（または `VivoCubeA2UILayoutIdResultPayload.error`）を通じてプラグインへ返されます。

#### layoutId の用途

モジュール側で `open` / `setA2UILayout` が 1 回成功するたびに、画面バージョン番号 `layoutId` が 1 つインクリメントされます。
モジュールが返送するユーザー操作イベントには、そのイベント発生時の `layoutId` が付与されます。プラグインは `getA2UILayoutId` で現在値を取得して比較し、
**バージョン番号が古いイベントを破棄**できます（古い画面は既に無効であり、その操作がビジネス状態に影響を与えてはいけません）。

### 5.11 参考資料

| 資料                  | リンク                                                                           | 説明                                                                 |
| --------------------- | -------------------------------------------------------------------------------- | -------------------------------------------------------------------- |
| a2ui-android レンダリングライブラリ | [github.com/Qinkunex/ultrabarx-a2ui](https://github.com/Qinkunex/ultrabarx-a2ui) | **A2UI JSON 記述の権威あるドキュメント**：コンポーネントカタログ、スタイル、データバインディング、Action、関数 |
| A2UI 公式仕様         | [a2ui.org/specification/v0.9-a2ui](https://a2ui.org/specification/v0.9-a2ui/)    | プロトコル仕様の原文                                                 |
| RFC 6901 JSON Pointer | [tools.ietf.org/html/rfc6901](https://tools.ietf.org/html/rfc6901)               | データバインディングの path 構文                                     |

---

## 6. モジュールイベント（DOT_KEY / KNOB_KEY / VIVO_CUBE）

LineOS のハードウェアモジュール（ボタン、ノブなど）が生成するイベントを、プラグインへリアルタイムに配信できます。

### 6.1 モジュールイベントの購読

```java
// 可変長引数。必要なモジュールタイプを渡します
client.subscribeModuleEvents(ModuleType.DOT_KEY, ModuleType.KNOB_KEY,ModuleType.VIVO_CUBE);

// 購読解除
// client.unsubscribeModuleEvents(ModuleType.DOT_KEY);
```

> 📌 購読関係は LineOS 側のセッションに保存されます。切断後の再接続時には SDK が自動で再購読するため、手動での処理は不要です。

### 6.2 配信ルール（重要）

モジュールイベントは**ブロードキャストではなく**、LineOS が優先度順に**シリアルなユニキャスト**で配信します。候補プラグインのリストを順に問い合わせ、いずれかのプラグインがそのイベントを「消費」するまで続きます。誰も消費しない場合はフォールバックフローに入ります。

完全な配信フロー：

```
モジュールイベントの発生（ボタン押下 / ノブ回転）
   │
   ▼
① 候補プラグインの絞り込み
   · subscribeModuleEvents でその ModuleType を購読済み
   · かつ現在の接続が生きている
   │
   ▼
② 候補のソート（優先度の高い順）
   · フォアグラウンドのプラグインを優先。複数のフォアグラウンドプラグインは「最近フォアグラウンドになった時刻」の降順
   · バックグラウンドのプラグインは後。複数のバックグラウンドプラグインは「最近のアクティブ時刻」の降順
   │
   ▼
③ シリアルユニキャスト：ソート順に候補プラグインへ順次送信
   · 各プラグインが受け取るイベントの appState フィールドは「それ自身の」フォア／バック
     グラウンド状態（foreground / background）を表します
   · 各候補には独立した応答タイムアウトがあります（デフォルト 1000ms）
   │
   ├── プラグインが responder.consume() を呼ぶ ──► ④a 配信終了
   │                                              結果：handled。消費したパッケージ名を記録
   │
   ├── プラグインが responder.ignore() を呼ぶ ───► 次の候補を試行
   │
   └── タイムアウトで無応答（ignore とみなす）───► 次の候補を試行
   │
   ▼（すべての候補が消費しなかった）
⑤ フォールバックフロー：イベントの appState を none に設定
   ├── その ModuleType に registerFallback コールバックが登録されている場合
   │   ──► 登録済みのすべてのフォールバックコールバックを順に実行
   └── そうでない場合 ──► PluginServerListener.onModuleEventFallback(event)
```

**ルールのポイント：**

| ルール               | 説明                                                                                                            |
| -------------------- | --------------------------------------------------------------------------------------------------------------- |
| ユニキャストでありブロードキャストではない | 1 つのイベントは最大 1 つのプラグインにしか消費されません。先に並んだプラグインが `consume()` した後、後続のプラグインはそのイベントを**受け取れません** |
| 優先度               | フォアグラウンド > バックグラウンド。同種では最近フォアグラウンドになった／最近アクティブだったものが優先されます。 |
| appState のセマンティクス | イベント内の `appState` は**受信者自身の状態**（foreground/background）であり、イベント発生源の状態ではありません。フォールバック時は `none` です |
| 無応答 = ignore      | `onModuleEvent` で `consume()` も `ignore()` も呼ばない場合、タイムアウト（デフォルト 1s）後に自動的に放棄とみなされ、イベントは次の候補へ流れます |

### 6.3 イベントの受信 onModuleEvent

```java
@Override
public void onModuleEvent(ModuleEventPayload payload, ModuleEventResponder responder) {
    // payload.appState は現在のプラグイン自身のフォア／バックグラウンド状態です（6.2 の配信ルールを参照）
    if (ModuleEventPayload.APP_STATE_FOREGROUND.equals(payload.appState)) {
        // フォアグラウンド：イベントを消費。配信は即座に終了し、後続のプラグインとフォールバックフローはトリガーされません
        responder.consume();
        // TODO: ボタン／ノブイベント payload.event を処理
    } else {
        // バックグラウンド：明示的に放棄。イベントは即座に次の候補へ流れます（1s のタイムアウト待ちを回避）
        responder.ignore(null);
    }
}
```

**イベント処理のルール：**

- `responder.consume()` —— プラグインがそのイベントを消費し、配信を終了します
- `responder.ignore(null)` —— 明示的に放棄し、**即座に**次の候補へ流れます
- どちらも呼ばない —— タイムアウト（デフォルト 1s）後に受動的に放棄され、同様に次の候補へ流れます。**配信チェーン全体を遅らせないよう、明示的な ignore を推奨します**

### 6.4 イベントデータ形式

**DOT_KEY（ボタン）：**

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

- `event.action`：1=押下、0=離上
- `event.keyCode`：キーコード。値は 0 / 1 / 2
- `event.repeatCount`：長押しでインクリメント

**KNOB_KEY（ノブ + ボタン）：**

```json
// ノブイベント（速く回すほど頻繁に報告されます）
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

- `action`：`button`=ボタン（形式は DOT_KEY と同じ）、`rotate`=回転
- `event.value`：1=時計回り、-1=反時計回り

**SENSE_CUBE（多機能センシングキューブ）：**

光感（`action = "illuminance"`）：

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

温度（`action = "temperature"`）：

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

存在検知（`action = "presence"`）：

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

湿度（`action = "humidity"`）：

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

- `action`：`illuminance`=光感、`temperature`=温度、`presence`=存在検知、`humidity`=湿度
- `event.value`：現在のセンサー値（`presence` は `boolean` で、true=人がいる）
- `event.unit`：計量単位（Lux / °F / %）
- `event.level`：体感／照度レベル（`BRIGHT`、`MILD` など）。一部のイベントにのみ存在します



**VIVO CUBE ：**

a2ui widget event：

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

key event： 

```json
{
    "action": "a2ui_key",
    "appState": "background",
    "event": {
        "layoutId": 1,
        "action": 1,  //  1=押下、0=離上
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

ack event：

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



error event：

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



### 6.5 モジュール一覧の取得 queryModules

```java
// すべて取得
client.queryModules().thenAccept(result -> {
    for (ModuleInfo m : result.modules) {
        Log.d(TAG, m.module + " / " + m.moduleId + " / " + m.name
                + " / online=" + m.online + " / sn=" + m.sn);
    }
});

// オンライン / オフラインのみ取得
// client.queryModules(ModuleOnlineFilter.ONLINE);
// client.queryModules(ModuleOnlineFilter.OFFLINE);
```

戻り値の構造：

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

> 現在サポートしているのは `DOT_KEY`、`KNOB_KEY`、`SENSE_CUBE`、`VIVO_CUBE` の 4 種類のモジュールのみです。

---

## 7. ホットキーとメッセージ

本章では、プラグイン ↔ PC 間の 2 つの直接連携機能を紹介します：

- **ホットキー**：PC 側へキーボード入力を注入します。単キー、組み合わせキー、長押しに対応します（Windows の Ctrl+C コピーを模擬するなど）；
- **メッセージチャネル**：プラグインと LineOS の間で双方向にメッセージをやり取りします（インスタンス id でアドレッシングし、内容は文字列と構造化オブジェクトに対応）。

### 7.1 キーコードの取り決め

ホットキー API の引数は**生のキーコード（int）**で、ホストプラットフォームと一致します。PC 側では Windows の VK 仮想キーコードです。キーコードの完全な対照表は [hidKey.md](./hidKey.md) を参照してください。

### 7.2 短押し sendHotkey

`sendHotkey(int... keys)` は 1 回の完全な「押下と離上」を表し、**SDK 内部で down + up を自動的に補完**するため、ペアで呼び出す必要はありません：

```java
// 単キー：F1 を 1 回押す
client.sendHotkey(0x70);

// 組み合わせキー：Windows のコピー Ctrl+V を模擬（修飾キーを先に）
client.sendHotkey(0xE0, 0x19).thenAccept(ack -> {
    if (!ack.success) {
        Log.e(TAG, "ホットキーの実行に失敗: " + ack.error.message);
    }
});
```

セマンティクスのルール：

- 組み合わせキーは 1 つのまとまりとして**一括で**送信されます（keys 配列が同じメッセージにパッケージされます）。down は引数の順序、up は**逆順**です（修飾キーは先に押して後に離すため、実際のキーボードと同じ挙動になります）；
- 各呼び出しはサーバー側で 2 回のコールバック（1 つの down + 1 つの up）を生成し、メッセージの `pressType = short` になります；
- 返される `CompletableFuture` は up の受領通知です（channel の書き込みは順序保証されるため、先行する down は到着済みです）。`success=false` はホスト側の実行失敗を意味します。

### 7.3 長押し sendHotkeyDown / sendHotkeyUp

「押し続ける」セマンティクスが必要な場合は、`sendHotkeyDown` / `sendHotkeyUp` を明示的にペアで使用します。メッセージは `pressType = long` になります：

```java
client.sendHotkeyDown(0x5E);   // 押下（離上しない）
// ...長押し中...
client.sendHotkeyUp(0x5E);     // 離上
```

**自動補完の保護**：`sendHotkeyDown` の後、3000ms を超えても（`client.setHotkeyAutoReleaseMs(...)` で調整可能、0 で無効化）`sendHotkeyUp` が呼ばれない場合、SDK は自動的に up を 1 回補完し、システム側でキーが押されたまま固まるのを防ぎます。明示的な `sendHotkeyUp` はこのタスクをキャンセルします。

**継続的に効かせるシナリオ**（PS で Ctrl+] を押し続けるとブラシが線形に拡大し続けるなど）：実際のキーボードの「継続的な効果」はハードウェアの自動リピートに由来します。押し続けると down イベントが継続的に発生するためです。SDK の注入は down を 1 回しか送らないため自動リピートは行われず、一定間隔で繰り返し送信する必要があります：

```java
client.setHotkeyAutoReleaseMs(0);          // 押している間は自動補完を無効化
client.sendHotkeyDown(0x11);                   // 1. Ctrl を押下。1 回だけ送信

while (holding) {                          // 2. 押している間：80ms ごとに ] の down を繰り返し送信
    client.sendHotkeyDown(0xDD);               //    キーボードの自動リピートを模擬 → ブラシが継続的に拡大
    Thread.sleep(80);
}

client.sendHotkeyUp(0x11, 0xDD);               // 3. 終了：引数は down と同じ順序。SDK 内部で逆順に離上（先に ] 次に Ctrl）
```

> 同じキーに対して `sendHotkeyDown` を繰り返すと、自動補完のタイマーが**リセット**されます。繰り返し間隔が補完のしきい値より短ければ、デフォルト設定でも誤って補完が発動することはありません。

### 7.4 メッセージ送信 sendMessage

指定したプラグインインスタンスへメッセージを送信します（`message` は `Object` で、文字列、Map、List、POJO など任意のシリアライズ可能なオブジェクトに対応）。デフォルトでは Ultra WorkSpace PLUGIN 側へ透過的に転送されます：

```java
// デフォルトの宛先 ULTRA_WORKSPACE_PLUGIN —— 文字列を送信
client.sendMessage("plugin-001", "开始播放")
      .thenAccept(ack -> {
          if (!ack.success) {
              Log.e(TAG, "メッセージの配送に失敗: " + ack.error.message);
          }
      });

// 構造化オブジェクトを送信（受信側では Map として受け取られます）
Map<String, Object> body = new HashMap<>();
body.put("action", "play");
body.put("trackId", 42);
client.sendMessage("plugin-001", body);

// 透過転送の宛先を明示的に指定（MessageDestination 列挙）
client.sendMessage(MessageDestination.ULTRA_WORKSPACE_PLUGIN, "plugin-002", "切换频道");
```

- `destination` は `MessageDestination` 列挙です（現在は `ULTRA_WORKSPACE_PLUGIN` を含みます）。今後宛先を追加する場合は列挙を拡張するだけで、API は変わりません；
- `pluginId` が空、または `message` / `destination` が null の場合、クライアント側でローカルに `IllegalArgumentException` がスローされ、リクエストは発行されません。空文字列 `""` は正当なメッセージ内容です；
- サーバー側は受信後に `PluginServerListener.onMessage` をコールバックし、その戻り値が ack として返されます。`success=false` はホスト側の処理失敗を意味します。

### 7.5 LineOS からのメッセージ受信 onMessage

メッセージチャネルは双方向です。LineOS 側が `PluginServer.sendMessage(packageName, pluginId, message)` を呼び出すと、プラグインは `PluginListener.onMessage` で受信します：

```java
client.setPluginListener(new PluginListener() {
    @Override
    public void onMessage(MessagePayload payload, MessageResponder responder) {
        String pluginId = payload.pluginId;       // 対象のプラグインインスタンス id
        Object message = payload.message;         // メッセージ内容（String / Map / List などの可能性）
        // payload.destination はこの方向では null です（プラグイン→LineOS 方向でのみ使用）

        if (message instanceof String) {
            String text = (String) message;
        } else if (message instanceof Map) {
            Map<String, Object> body = (Map<String, Object>) message;
        }

        // 処理後は必ず応答する必要があります。次のいずれかを選択：
        responder.sendSuccess();
        // responder.sendError("NOT_SUPPORTED", "このインスタンスはメッセージをサポートしていません", false);
    }
});
```

> デフォルト実装は `NO_HANDLER` エラーを返します。この機能が不要な場合は override する必要はありません。

### 7.6 ホストへのアクション実行要求 sendHostAction

ファイルを開く、アプリを起動する、ブラウザを開く、テキストを入力する、コマンドを実行するという 5 種類の操作は**1 つのメソッド**に統一されています。各アクションには**専用の Builder** があり、そのアクション自身の引数しか設定できません（コンパイル時に分離されているため、相互に設定することはできません）。引数のキーは SDK が内部に隠蔽するため、呼び出し側はプロトコルのフィールド名を意識する必要がありません：

```java
// 1. ファイルまたはフォルダを開く（path のみ設定可能）
client.sendHostAction(HostActionRequest.openFile()
        .path("C:/Users/kid/Desktop/ap")
        .build());

// 2. アプリを起動（path と launchMode のみ設定可能）
client.sendHostAction(HostActionRequest.startApp()
        .path("C:\\Users\\kid\\AppData\\Local\\SourceTree\\app-3.4.30\\SourceTree.exe")
        .launchMode(HostActionRequest.HostLaunchMode.ACTIVATE_OR_START)  // 任意
        .build());

// 3. ブラウザを開く（url のみ設定可能）
client.sendHostAction(HostActionRequest.openBrowser()
        .url("google.com")
        .build());

// 4. テキストを入力（text のみ設定可能）
client.sendHostAction(HostActionRequest.inputText()
        .text("hello")
        .build());

// 5. コマンドを実行（cmd のみ設定可能）
client.sendHostAction(HostActionRequest.execCmd()
        .cmd("notepad")
        .build())
      .thenAccept(ack -> {
          if (!ack.success) {
              Log.e(TAG, "実行に失敗: " + ack.error.message);
          }
      });
```

**launchMode（起動方式）**（`HostActionRequest.HostLaunchMode` 列挙）：

| 列挙値              | ワイヤ値 | 意味                                                     |
| ------------------- | -------- | -------------------------------------------------------- |
| `NEW_PROCESS`       | 0        | 常に新しいプロセスを起動する                             |
| `ACTIVATE_ONLY`     | 1        | アクティブ化のみ行う（新規プロセスは起動せず、実行中のプロセスのみアクティブ化） |
| `ACTIVATE_OR_START` | 2        | プロセスが未起動なら起動し、起動済みのプロセスがあればアクティブ化する |

- アクション種別は `HostAction` 列挙で区別し、サーバー側は `PluginServerListener.onHostAction` をコールバックします。`request.action` でアクションを正確に判別し、`request.params` で引数を取得します；
- 各専用 Builder の `build()` は必須引数を検証します（例：`openFile()` は `path` が必須）。欠落している場合は `IllegalArgumentException` をスローします。新しいアクションを追加する場合は列挙と Builder を拡張するだけで、**新しい送信メソッドを追加する必要はありません**；
- 戻り値の `success=false` はホスト側の実行失敗を意味します。

---

## 8. コールバック早見表

`PluginListener` のすべてのメソッドは `default` の空実装で、必要に応じて override します：

| コールバック                                                       | トリガーのタイミング                                      | 実装の要否         |
| ------------------------------------------------------------------ | --------------------------------------------------------- | ------------------ |
| `onRegisterSuccess(RegisterResultPayload)`                         | 登録成功（configServer.port / sessionToken を取得可能）   | 推奨               |
| `onRegisterFailed(Throwable)`                                      | 登録失敗                                                  | 推奨               |
| `onActionsAck(ActionsResultPayload)`                               | Action 設定同期の ACK                                     | 任意               |
| `onActionsFailed(Throwable)`                                       | Action 報告の失敗                                         | 任意               |
| `onActionsUpdate(ActionsPayload)`                                  | LineOS がアクションリストの変更をプッシュ                 | 任意               |
| `onDescribe(DescribePayload, DescribeResponder)`                   | LineOS が Action の引数定義を問い合わせ                   | 引数あり Action では必須 |
| `onOptions(GetOptionsPayload, OptionsResponder)`                   | REMOTE 型の引数オプションを取得                           | REMOTE 引数ありでは必須 |
| `onCall(CallPayload, CallResponder)`                               | Action の実行                                             | **必須**           |
| `onModuleEvent(ModuleEventPayload, ModuleEventResponder)`          | モジュールのハードウェアイベント                          | モジュールを購読した場合は必須 |
| `onA2UIActionCall(A2UIActionCallPayload, A2UIActionCallResponder)` | A2UI ユーザー操作の返送（デフォルトは NO_HANDLER を返す） | インタラクティブなコンポーネントがある場合は必須 |
| `onA2UIDataRequest()`                                              | LineOS からの A2UI データ取得要求（デフォルトは空リスト） | A2UI プラグインでは推奨 |
| `onA2UIRender(A2UIRenderPayload, A2UIRenderResponder)`             | カードの初回／更新レンダリング通知（デフォルトは NO_HANDLER を返す） | A2UI プラグインでは任意 |
| `onMessage(MessagePayload, MessageResponder)`                      | LineOS からのメッセージ受信（デフォルトは NO_HANDLER を返す） | 任意           |

`PluginServerListener` のインテリジェントキューブ（VivoCube）A2UI コールバック（いずれも `default` 実装で、デフォルトは成功）：

| コールバック                                                                                       | トリガーのタイミング                                           |
| -------------------------------------------------------------------------------------------------- | -------------------------------------------------------------- |
| `onVivoCubeOpenA2UI(PluginSession, VivoCubeA2UIPayload)`                                           | `client.vivoCube().openA2UI(...)` / `...BySn(...)`             |
| `onVivoCubeSetA2UILayout(PluginSession, VivoCubeA2UIPayload)`                                      | `client.vivoCube().setA2UILayout(...)` / `...BySn(...)`        |
| `onVivoCubeSetA2UIData(PluginSession, VivoCubeA2UIPayload)`                                        | `client.vivoCube().setA2UIData(...)` / `...BySn(...)`          |
| `onVivoCubeCloseA2UI(PluginSession, VivoCubeA2UIPayload)`                                          | `client.vivoCube().closeA2UI(...)` / `...BySn(...)`            |
| `onVivoCubeGetA2UILayoutId(PluginSession, VivoCubeA2UILayoutIdQueryPayload)`                       | `client.vivoCube().getA2UILayoutId(...)` / `...BySn(...)`      |
| `onVivoCubeImageUploaded(PluginSession, VivoCubeA2UIImagePayload, VivoCubeA2UIImageResultPayload)` | `client.vivoCube().uploadImage(...)`（通知。保存はサーバー側で完了） |

**Responder の共通規約：**

- `responder.sendSuccess(data)` —— 成功。`data` は null でも構いません
- `responder.sendError(code, message, retryable)` —— 失敗。`retryable=true` は LineOS が再試行可能であることを示します

---

## 9. 注意事項とよくある質問

### 9.1 ビルドと統合

1. **`packagingOptions` で Netty のメタファイルを必ず除外してください**（2.1 を参照）。除外しないとパッケージング時に競合します。
2. `meta-data` の `android:value` は**必ず `applicationId` と等しくしてください**。これは LineOS がプラグインを識別する一意な識別子であり、一致しないと登録後のセッションが噛み合いません。
3. サービスは `android:exported="true"` であり、かつ固定の permission を持つ必要があります。どちらも欠かせません。

### 9.2 実行時の挙動

4. **フォアグラウンドサービスの要件**：`onCreate()` 内で数秒以内に `startForeground()` を呼び出す必要があります。さもないとシステムが ANR を発生させたりプロセスを kill したりします。
5. **コールバックのスレッドはメインスレッドではありません**：`PluginListener` のすべてのコールバックは SDK のスレッドプール上で実行されるため、UI 操作は自身で `Looper.getMainLooper()` を使って切り替えてください。
6. **切断時の自動再接続**：SDK は自動的に再接続し、再登録と Actions の再報告を行います。ただし **A2UI の UI データは自動再送されません**。LineOS は登録成功後に `onA2UIDataRequest` を通じて 1 回能動的に取得するため、このコールバックを正しく実装していれば再接続後の UI データは復元されます。
7. **sessionToken は自身で検証する必要があります**：これはデバッグセッションの資格情報であり、HTTP インターフェースで検証なしに信頼してはいけません。
8. **ホットキーの down/up は必ずペアにしてください**：`sendHotkeyDown` の後に `sendHotkeyUp` を忘れると、SDK がタイムアウト後に自動で up を補完します（デフォルト 3000ms）。ただし補完のタイミングはあなたが制御できません。正確な長押しセマンティクスが必要な場合は自身でペアを保証してください。[7.3](#73-長押し-sendhotkeydown--sendhotkeyup) を参照してください。

### 9.3 プロトコルの契約

8. **引数 id の一致性**：`onDescribe` の `ParameterSpec.id` は `onCall` の `params` の key そのものです。両者は必ず一致させてください。
9. **A2UI のバージョンは必ず v0.9.1**：各 envelope に `"version": "v0.9.1"` を付与してください。
10. **`supportsA2UI=true` は LineOS からの逆方向呼び出しの前提条件**：宣言していない場合でもプラグインは能動的なデータ報告を行えますが、LineOS の `callA2UIAction` / `queryA2UIData` は拒否されます。
11. **報告結果の ack を確認してください**：`refreshA2UI` / `sendA2UIUpdateDataModel` の戻り値の `success=false` は LineOS 側の処理失敗を意味します。プラグイン側にはログや再試行の戦略を用意してください。
12. **モジュールイベントはシリアルユニキャストであり、無応答は放棄と同じです**：`onModuleEvent` で `consume()` も `ignore()` も呼ばない場合、1 秒のタイムアウトを無駄に消費してから次のプラグインに回ります。処理する予定がない場合は**明示的に `ignore()` してください**。詳細な配信ルールは [6.2](#62-配信ルール重要) を参照してください。

### 9.4 よくある質問（FAQ）

**Q：`onRegisterSuccess` の後、なぜ LineOS から私の Action が見えないのですか？**
A：`setActionsConfig` を `startAsync()` より前に呼び出しているか確認してください。また、`onActionsAck` の `receivedCount` が期待値と一致しているか確認してください。

**Q：開発段階ではどのように自己テストすればよいですか？**
A：開発期間中は自身の App 内で手動で `startService()` を呼び出して `BackgroundService` を起動し、フローを検証できます。正式な環境では LineOS が Manifest をスキャンして自動的に起動します。

---
