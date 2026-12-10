# SettingsEidFix

> HyperOS（小米澎湃 OS）**外置 eSIM 卡（可插拔 eUICC）原生管理解锁** + 设置里 **EID 弹窗修复**。
> 无需改固件、无需第三方 eSIM 管理类 App —— 全程使用系统自带的 LPA（`com.miui.euicc`）。

**English TL;DR:** On HyperOS 4 EEA builds (tested on Redmi Turbo 5 Max / POCO X8 Pro Max `dash`), the entire native eSIM stack ships in the firmware and is in Xiaomi's official removable-eSIM whitelist — the *only* gate is one `Settings.Secure` key:
`adb shell settings put secure is_enable_esim_for_user 1`. That's it: profile list / enable / disable / delete / download all work in the stock UI with a removable eUICC card (5ber / eSTK.me / 9eSIM / 小白卡). This repo also contains a tiny LSPosed module fixing the one remaining bug — Settings → My device → Status → **EID** shows "Couldn't load" because Xiaomi asks the *internal* eUICC (absent on these devices) instead of the card.

---

## 一、原生管理解锁：一条命令

把**支持 GSMA SGP.22 的可插拔实体 eUICC 卡**（5ber Standard/Premium、eSTK.me、9eSIM、小白卡等）插进卡槽 2，然后：

```bash
adb shell settings put secure is_enable_esim_for_user 1
```

完成。之后：
- 设置 → 移动网络：出现 **「Turn on eSIM」** 总开关（已为 ON）
- 系统原生 **Manage eSIM** 页（设置 → 移动网络入口 / `com.miui.euicc`）：**查看 profile 列表、启用/禁用、删除、扫码下载（Add eSIM）、查看 EID + 二维码** 全部可用，无第三方 App

**回滚**（恢复出厂状态，无任何残留）：

```bash
adb shell settings delete secure is_enable_esim_for_user
```

**验证**：`设置 → 我的设备 → Status → SIM 2 status` 应显示为外置卡的 profile；`pm list features` 应有 `android.hardware.telephony.euicc`。原生命令行探测见 [docs/analysis.md](docs/analysis.md)。

| 恢复前 | 恢复后（原生 UI） |
|---|---|
| ![turn on eSIM](docs/img/turn-on-esim.png) | ![manage eSIM](docs/img/manage-esim.png) |

修复后的「我的设备 → Status → EID」（中段已打码）：

![status eid](docs/img/status-eid.png)

### 适用条件（全部满足才需要这条命令，也都由它解锁）

1. **固件自带 LPA 栈**：`/product/priv-app/MIUIEsimLPA/`（`com.miui.euicc`）存在，且 `pm list features` 含 `android.hardware.telephony.euicc` —— HyperOS 4 EEA/Global 固件普遍满足（CN 固件多数不含，可参考 [tehcneko/XiaomiEsimLPA](https://github.com/tehcneko/XiaomiEsimLPA) 注入）
2. **机型在小米官方「外置实体 eSIM 卡」白名单内**：LPA 内部 `BuildUtil` 硬编码列表含 `dash`（POCO X8 Pro Max / Redmi Turbo 5 Max）、`nezha`、`pudding`、`flourite`、`myron`（K90 Pro Max）、`annibale` 等 —— 白名单内的机型，LPA 服务端所有可用性检查都会放行
3. **modem 无内置 eUICC**：`MIPC_GET_ESIM_STATE` 返回负值（如 -3）。此时总开关的 GPIO/换槽逻辑**没有硬件可操作，「eSIM 将替换 SIM 卡 2」的警告在本类机型上是空话**，插在卡 2 的实体卡不受任何影响（这也是与 OnePlus 13T 那类「内置 eUICC 与 SIM2 复用」机型的本质区别——那种机型千万别翻总开关，参考 [oxygenos-euicc-restore](https://github.com/onlymykazari/oxygenos-euicc-restore) 的警告）
4. 所在地区在国家白名单内（EEA 固件 `country_support_esim` 覆盖绝大多数欧洲国家，见 [docs/analysis.md](docs/analysis.md)；即便不在，写入开关值后该检查也会直接放行）

> 实测命令前后 SIM2 通话/数据全程在线；重启后状态保持（该键写入 `Settings.Secure`，持久化）。

## 二、EID 弹窗修复（LSPosed 模块）

解锁后唯一遗留的小 bug：**设置 → 我的设备 → Status → EID 2** 点开报 *"Couldn't load / Couldn't get EID info"*。

**根因**：`SimEidPreferenceController` 取 EID 时硬编码走 `TelephonyManagerEx.getProductEid()` → `MIPC_GET_ESIM_EID`，问 modem 要的是**内置芯片**的 EID；而无内置芯片的机型永远返回空。同一页面里 EID row 能出现，靠的是另一条 `UiccCardInfo.getEid()` 路径（认外置卡）——小米两条路径不一致。

**修复**（本仓库 `module/`，约 130 行的 LSPosed 模块）：
- 仅 hook `com.android.settings` 进程内的 `miui.telephony.TelephonyManagerEx.getProductEid()`
- 优先返回 `UiccCardInfo`（isEuicc 卡 = 外置卡）的 EID，其次 `EuiccManager.getEid()`；查到后跳过原方法（省掉注定失败的 ≤500ms modem 等待），查不到放行原方法（保留内置芯片机型的原厂语义）
- 修复后：EID 2 行内联显示完整 32 位 EID，点击弹出 EID + 二维码

### 安装

1. 下载 [Releases](../../releases) 中的 `SettingsEidFix-v1.1.apk`（或自行构建，见下）
2. LSPosed → 模块 → 启用，作用域勾选 **com.android.settings**（manifest 已预置推荐作用域）
3. `adb shell am force-stop com.android.settings`（无需整机重启）
4. 验证：`adb logcat -d | grep SettingsEidFix` 应有 `hook installed on TelephonyManagerEx.getProductEid`

### 构建

```bash
cd module && ./build.sh    # 需要 JDK 11+ 与 Android SDK（platforms;android-36/37 + build-tools）
```

产物 `SettingsEidFix-v1.1.apk`（zipalign + 本地 keystore 自签）。工程无 Gradle 依赖，`src/` + `stubs/` + `aapt2/d8/apksigner` 直编。注意 `stubs/` 是 compile-only，构建脚本刻意不把 `de.robv.*` 打进 dex（否则模块 classloader 会解析到空壳 stub 导致 hook 静默失效）。

## 三、性能

- 模块作用域**仅 com.android.settings**：其余所有进程不加载模块 dex、不装任何 hook
- Settings 进程内：dex ≈ 4KB，冷启动一次性开销 1–3ms，RSS 增加 < 1MB
- hook 命中频率 = 用户点 EID 行的次数；命中路径（telephony 缓存一次 binder）比原厂实现**更快**（跳过 ≤500ms 的失败 modem 往返）
- 无资源 hook、无 system_server/zygote hook、无高频路径 hook

兼容性提醒（已在实测中踩过）：**不要在 hook 代码里用 `AndroidAppHelper`** —— 经混淆改造的 LSPosed 分支（如配合 zygisk_vector 的隐藏栈）会把经典 API 重映射到不存在的类，导致 `NoClassDefFoundError`。取 Context 一律用 `ActivityThread.currentApplication()` 反射（本模块已如此）。

## 四、实测环境

| 项 | 值 |
|---|---|
| 机型 | Redmi Turbo 5 Max / POCO X8 Pro Max（`dash`），Dimensity 9500s |
| 系统 | HyperOS 4.0.7.0.XPLEUXM（Android 17, CP2A.260605.016） |
| eUICC 卡 | GSMA SGP.22 可插拔实体卡 ×1（卡槽 2） |
| root/框架 | SukiSU + ReZygisk + LSPosed（含混淆改造分支，v1.1 兼容） |
| modem | `MIPC_GET_ESIM_STATE` = -3（无内置 eUICC） |

## 五、注意与免责

- 本仓库仅涉及 **Settings.Secure 一条键值** 与 **内存态 LSPosed hook**，不修改任何分区/固件，全部可逆
- 带**内置 eUICC** 的机型（modem 报 GPIO 0/1）请勿随意翻「Turn on eSIM」总开关：那类硬件上开关会把卡槽 2 切换到内置芯片（OnePlus 13T 实测会弄死 SIM2）；本模块已做保守处理（内置芯片 EID 存在时保持原厂行为）
- 仅供个人研究与自用设备调试，风险自负；与 Xiaomi / GSMA / 各卡商无任何隶属关系

## 六、致谢

- [oxygenos-euicc-restore](https://github.com/onlymykazari/oxygenos-euicc-restore)（cos-esim 的 OxygenOS 移植）：Oplus 侧同类问题的完整解题思路，本仓库的 HAL 门控对照分析来自它
- [tehcneko/XiaomiEsimLPA](https://github.com/tehcneko/XiaomiEsimLPA)：给不带栈的 CN 固件注入 LPA 的先驱
- [esimh4probe](https://github.com/Xposed-Modules-Repo/io.github.jabe1122.esimh4probe)：HyperOS 4 实体卡桥接，大量行为细节参考
- [OpenEUICC](https://github.com/estkme-group/openeuicc) / [EasyEUICC](https://easyeuicc.org/en/)：第三方 LPA 生态

License: [MIT](LICENSE)
