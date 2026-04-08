# Android Studio Mock 插件可行性方案

  ## Summary

  结论：能做，但不能只靠 Android Studio 插件本身来“监听模拟器的所有网络请求并 mock 选中的 API”。
  第一版最可行的形态是：Android Studio 插件负责 UI、设备发现、规则管理和流量展示；真正的抓包与 mock 由“模拟器代理 + 设备端 debug 组件”完成。

  本地仓库已经有一套接近目标的基础能力，可直接复用：

  - 现有 MVP 已支持“抓到 HTTP 流量，选中记录，生成并启用 mock 规则”，见 README.md:6 和 protocol/debug-protocol.md:159。
  - 设备端已实现按 method + path 命中 mock 并记录流量，见 android/debugvpn/src/main/java/com/debugtools/debugvpn/LocalHttpProxyServer.kt:23。
  - 还保留了应用内 OkHttp 拦截兜底方案，见 android/debugkit/src/main/java/com/debugtools/debugkit/DebugMockInterceptor.kt:12。

  官方资料能确认两点：

  - Android Emulator 官方支持把流量导向代理，这是抓包/调试推荐路径，而不是开放一个“IDE 插件直接读取全部流量”的 API。来源：Android Emulator proxy docs
    https://developer.android.com/studio/run/emulator-networking-proxy
  - Android Studio 自带 Network Inspector 能看 app 网络，但它是 Studio 内建能力，未看到官方公开的“第三方插件直接接管/扩展其流量数据源”的 API。相关能力说明：
    https://developer.android.com/studio/debug/network-profiler
  - Android Studio 确实支持 IntelliJ 平台插件开发。来源：JetBrains Plugin SDK
    https://plugins.jetbrains.com/docs/intellij/plugin-compatibility.html

  ## Key Changes

  ### 1. 目标产品形态

  - 做成 Android Studio 插件 + 本机 helper/代理 + app debug SDK 的组合，而不是纯 IDE 插件。
  - 范围限定为：仅当前调试 App，不覆盖整个模拟器里的所有应用。
  - v1 目标：HTTP 全量可见且可 mock；HTTPS 先不解密，只做透传和基础元信息展示。

  ### 2. 架构决策

  - Android Studio 插件：
      - 提供 Tool Window：Traffic、Mock Rules、Devices/Emulators 三个页签。
      - 识别当前运行中的 emulator / app 包名。
      - 配置模拟器代理或引导用户启用代理。
      - 从 helper 拉取流量列表，支持点选一条流量生成 mock。
      - 下发 set_mock / clear_mock / list_mocks 命令。
  - 本机 helper 进程：
      - 作为 HTTP 代理服务，负责接收模拟器流量、转发、记录、应用 mock。
      - 暴露本地控制 API 给 Android Studio 插件，例如：
          - GET /traffic
          - GET /mocks
          - POST /mocks
          - DELETE /mocks/{method}/{path}
          - POST /attach 用于绑定当前 emulator / app
      - 存储最近 N 条流量和 mock 规则。
  - 设备端 debug SDK：
      - 继续复用当前 debugkit/debugvpn 模型。
      - 如果走代理模式，只负责状态暴露、规则同步、可选的 app 内辅助信息。
      - 当业务请求未走系统代理时，可切换到应用内 OkHttp Interceptor 方案兜底。

  ### 3. 流量拦截策略

  - v1 主路径：
      - Android Studio 插件检测 emulator。
      - 插件引导配置 emulator/system proxy 指向本机 helper。
      - helper 记录 HTTP 请求/响应。
      - 用户在插件面板选中某条流量后，生成 method + path mock。
      - 后续匹配请求直接返回 mock 响应。
  - v1 HTTPS 行为：
      - CONNECT 透传，不读 body，不改写响应。
      - UI 中只展示 host、端口、时间、是否命中透传。
  - v2 扩展路径：
      - 若要支持 HTTPS mock，只能增加 MITM：
          - 自建 CA
          - 安装并信任证书到 emulator
          - 处理 debug build 的 network security config
          - 明确不承诺支持 certificate pinning 的 app

  ### 4. 插件与接口定义

  - Android Studio 插件对外行为：
      - 新增 Tool Window 名称：Mock Traffic
      - 用户操作：
          - Start Capture
          - Select Emulator
          - Attach App
          - Mock This API
          - Disable Mock
  - helper API 最小接口：
      - TrafficItem
          - id
          - timestampMs
          - method
          - host
          - path
          - query
          - statusCode
          - requestHeaders
          - requestBodyPreview
          - responseHeaders
          - responseBodyPreview
          - mocked
          - scheme
      - MockRule
          - method
          - hostPattern，v1 默认可空
          - path
          - statusCode
          - headers
          - body
          - enabled
  - 命中规则：
      - v1 默认 method + path
      - 若同 path 多 host 冲突，再升级为 method + host + path

  ## Test Plan

  - 插件安装到 Android Studio 后，Tool Window 能显示本机 emulator 列表。
  - 选定一个 emulator 和当前 debug app 后，插件能成功把 HTTP 流量导向 helper。
  - 发起普通 HTTP GET/POST 请求后，Traffic 列表能看到 method、host、path、status、body 预览。
  - 从某条流量生成 mock 后，同一路径后续请求命中 mock，且 UI 显示 mocked=true。
  - 删除 mock 后，请求恢复走真实上游。
  - HTTPS 请求不会报错，能正常透传；插件中只显示基础元信息，不显示 body。
  - 对未走代理或自定义网络栈的 app，切到 OkHttp Interceptor 方案后仍可 mock。
  - 模拟器重启、app 重启、helper 重启后，插件能重新 attach，不残留错误状态。
  - 多条相同 path 请求连续发出时，mock 命中行为稳定，不出现 UI 状态漂移。

  ## Assumptions

  - 默认只支持 Android Emulator，不把真机作为 v1 目标。
  - 默认只支持 当前调试 App，不覆盖整个模拟器中的其他应用。
  - 默认采用 HTTP 完整能力 + HTTPS 透传，不在 v1 做 MITM。
  - 默认优先复用现有仓库中的 debugkit/debugvpn 协议与流量模型，而不是重写一套新的 mock 内核。
  - “监听所有网络请求”在本方案里解释为：当前调试 App 通过代理层可观测到的全部请求，不是 Android Studio 插件直接从模拟器/内核层读包。

