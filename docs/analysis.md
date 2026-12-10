# HyperOS 4 EEA 外置 eUICC 解锁原理与完整门控链分析

本文记录在 Redmi Turbo 5 Max / POCO X8 Pro Max（`dash`）+ HyperOS 4.0.7.0.XPLEUXM（Android 17）上
逆向得到的全部门控点。所有结论均可通过 adb 只读操作复现。

## 1. 固件自带的全套原生栈

EEA 固件（`OS4.0.7.0.XPLEUXM`）内含：

| 组件 | 位置 | 说明 |
|---|---|---|
| 小米 LPA | `/product/priv-app/MIUIEsimLPA/MIUIEsimLPA.apk` = `com.miui.euicc` | `XmLPAService`（`android.service.euicc.EuiccService`），v5.1.2.1，内置完整 SGP.22 实现 |
| Google LPA | `/product/priv-app/EuiccGoogle_arm64/` = `com.google.android.euicc` | 备选（`ro.vendor.miui.use_google_lpa` 时启用） |
| 系统特性 | `pm list features` | `android.hardware.telephony.euicc` **与** `.mep` |
| 入口 prop | `ro.vendor.miui.support_esim` | EEA 固件上**默认 true** |
| 框架服务 | `service list` | MIUI 把 EuiccController 注册为 **`econtroller`**；phone 侧为 `miui.radio.extphone` |

## 2. 门控链（从 UI 到 modem）

```
设置入口   SettingsFeatures.isNeedESIMFeature()
           = (support_esim || use_google_lpa) && TelephonyManagerEx.isSupportEsimForCountry(region)

LPA 可用性  com.miui.euicc EuiccDeviceHelper.isEsimAvailable()
           = Settings.Secure "is_enable_esim_for_user" == 1
           （白名单机型另有 BuildUtil.x() 逃生通道：Build.DEVICE ∈ {nezha, pudding, flourite,
             dash, myron, annibale} → 服务端方法即使不可用也继续执行）

国家白名单  phone 侧 MiuiEsimManagerBase.isSupportEsimForCountry():
           - is_enable_esim_for_user != -1 → true（写开关即全局放行）
           - 否则 EEA/global 固件查 country_support_esim 列表
             （/product/etc/cust_features/cust_features.xml，GB/FR/DE/IT/... 全欧洲）

硬件门      TelephonyManagerEx.getEsimGPIOState()
           → MtkTeleService MiuiEsimManager.getEsimGPIOState() → MIPC_GET_ESIM_STATE
           - 0/1 = 有内置 eUICC（0=启用, 1=停用；`MIPC_GET_ESIM_EID` 取其 EID）
           - 负值（实测 -3）= **无内置 eUICC**
           - 总开关 setEsimState() → MIPC_SET_ESIM_STATE（写操作，勿在无内置芯片的
             探测中调用；开机同步 recoveryForInit() 仅在设置值==GPIO 值时才写硬件，
             无芯片（-3）时永不触发）
```

**唯一必须手动打开的锁**：`Settings.Secure is_enable_esim_for_user`（出厂为空）。
它同时解锁 LPA 可用性检查与国家白名单检查。

```bash
# 解锁
adb shell settings put secure is_enable_esim_for_user 1
# 回滚
adb shell settings delete secure is_enable_esim_for_user
```

## 3. 只读诊断命令（复现用）

`IMiuiTelephony`（服务名 `miui.radio.extphone`）对 EID/GPIO 相关读操作**无权限校验**，
shell 可直接探测（transaction 号从 `miui-framework.jar` 的 AIDL stub 提取）：

```bash
service call miui.radio.extphone 76            # getEsimGPIOState（-3=无内置芯片）
service call miui.radio.extphone 77            # getProductEid（内置芯片 EID，无芯片为空）
service call miui.radio.extphone 79 s16 GB     # isSupportEsimForCountry
service call miui.radio.extphone 85 i32 1      # isPsim2EsimAvailable（pSIM 转换，与本题无关）
service call miui.radio.extphone 235           # isEsimEnabled
# ⚠️ transaction 75 = setEsimState，写硬件，勿调用
```

其他有用观测点：

```bash
pm list features | grep euicc
dumpsys econtroller            # EuiccConnector 状态与已绑定的 LPA 组件
dumpsys isub                   # 订阅信息；外置 eUICC 卡的订阅 isEmbedded=1，cardString 为其 EID
# 日志 tag：MiuiEsimManager / Euicc-XmLPAService / SettingsFeatures / SimEidPreferenceController
```

## 4. EID 弹窗 bug 的完整调用链

「我的设备 → Status → EID」row 与弹窗使用了**两个不一致的数据源**：

- **row 的显示/隐藏**：`SimEidPreference.getEidMetadata()` → `UiccCardInfo.getEid()` /
  `EuiccManager.createForCardId().getEid()` —— 这条路径认识外置卡（modem 已把该卡标记为
  euicc，`UiccCardInfo.isEuicc=true`），所以 row 能出现
- **点击弹窗**：`SimEidPreferenceController` 协程硬编码
  `TelephonyManagerEx.getProductEid()` → binder → `MiuiEsimManager.getProductEid()`
  → `MIPC_GET_ESIM_EID` —— 只问**内置芯片**；无芯片机型返回空 → "Couldn't get EID info"

修复即本仓库 module：hook `getProductEid`（仅 `com.android.settings` 进程），外置卡 EID
存在时直接返回并跳过原方法（同时省掉原实现 ≤500ms 的阻塞式 MIPC 等待），否则放行。

真实设备时间线（adb logcat）：hook 在设置进程冷启动时装载成功，每次点击 EID 行命中一次；
v1.0 因使用 `AndroidAppHelper` 在混淆改造的 LSPosed 分支上抛
`NoClassDefFoundError`（该分支把经典 API 重映射到不存在的类名），v1.1 改用
`ActivityThread.currentApplication()` 反射后全链路通过。

## 5. 与 OnePlus（ColorOS/OxygenOS）方案的对照

| | OnePlus 13T（oxygenos-euicc-restore） | HyperOS 4 EEA（本仓库） |
|---|---|---|
| LPA | EuiccGoogle 已内置 | com.miui.euicc（小米自研）+ EuiccGoogle 已内置 |
| 入口门 | `ro.vendor.oplus.esim.support=2` 需补 | `ro.vendor.miui.support_esim=true` 原厂即开 |
| 硬件门 | `IOplusEsim.getEsimGpio()` 永远禁用 → 需二进制 patch HAL | `MIPC_GET_ESIM_STATE` = -3（无芯片），门不存在 |
| 机型门 | 无 | BuildUtil 白名单含本机（逃生通道） |
| 总开关风险 | 翻开关 = GPIO 切到内置芯片，SIM2 死 | 无内置芯片 → 无实际切换（文本警告仍是原厂的） |
| 最终解锁手段 | patch HAL + prop | **一条 Settings.Secure 命令** |
