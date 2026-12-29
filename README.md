# OneUI Icon Shape

An LSPosed module (libxposed API 101) that forces custom icon shapes on
Samsung One UI Home, Settings, and SystemUI — including legacy
(non-adaptive) icons that One UI normally keeps in its default squircle.

Developed and tested **only on the author's own phone and setup**:
a Samsung Galaxy S26 Ultra (SM-S9480, Android 17 / SDK 37,
One UI Home 18.0.07.53 / versionCode 1800705053,
`com.sec.android.app.launcher`, KernelSU + LSPosed 2.2.3,
libxposed API 101). It has **not**
been tested on any other model, One UI version, or root/LSPosed
setup, so whether it works elsewhere is unknown — other devices may
work, partially work, or not work at all.

## Features

- 15 icon shapes: diagonal cut, circle, rounded square, square, squircle,
  hexagon, octagon, diamond, pentagon, teardrop, leaf, arch, shield,
  heart, star
- Per-shape adjustments: scale, rotation, corner smoothing, and a
  diagonal-cut overlay, each shape remembering its own settings
- Applies to the home screen, app drawer, dock, folders, Settings app
  list, notification shade, and share sheet icons
- Settings UI with Default / Material You theme switch
- Inset/circular icons also get the shape applied
- Biometric prompt icons are shaped too (add the biometrics app to scope)
- Notification and Settings icons compose from the raw app icon,
  avoiding Samsung's squircle inner frame there too
- Defaults: only Master switch and Auto-fit on
- Composes icons from the exact activity icon when available, avoiding
  Samsung's baked-in squircle inner frame (in-app alternate icons are
  preserved; falls back to the DB icon when they differ)
- Custom per-app icons (including system apps) with direct overlay —
  the image is used as-is unless you press **Save settings** to also
  apply the selected shape
- Icon DB tools: clear, rewrite, and restore One UI Home's icon cache
  database, plus a force-restart One UI Home button (root). DB rewrite
  verifies WAL checkpoint and SQLite integrity before writing back,
  and backup/restore keeps the database and its WAL/SHM files as one
  consistent set; push-back copies to a temp file first and aborts
  on failure without touching the live DB or old backup
  consistent set

## How is this different from Good Lock Theme Park?

Samsung's official [Good Lock](https://www.samsung.com) **Theme Park**
module can already change icon shapes without root, so why does this
project exist?

| | Theme Park (Good Lock) | OneUI Icon Shape (this project) |
|---|---|---|
| Root required | No — official Samsung app | Yes — LSPosed module (libxposed API 101) |
| How it works | Creates and applies an icon theme/pack through Samsung's theme system | Hooks One UI Home's icon pipeline directly (generation, cache delivery, DB storage, display) |
| Scope | Whole-device theming: icon packs, colors, effects, plus other theme elements | Icon shape only, but forced at every stage of the pipeline |
| Legacy (non-adaptive) icons | Some icons keep their original look | Recomposed/clipped like adaptive icons, so the shape applies uniformly |
| Where the shape applies | Home screen and app drawer icons | Also Settings app list, notification shade (SystemUI), and share sheet icons |
| Shape controls | Preset shapes, colors, tray color, effects (e.g. glass) | 15 shapes, each with its own scale / rotation / corner smoothing / diagonal-cut adjustments |
| Per-app custom icons | Replace individual icons from gallery or icon packs | Replace any app's icon (including system apps) with direct overlay, no extra processing |
| Icon cache control | None | Clear / rewrite / restore One UI Home's icon DB (root) |
| Source | Closed, Samsung-distributed | Open source (GPL-3.0) |

In short: if you just want rounder icons, use Theme Park — it is
official and needs no root. This module is for rooted devices where
you want the shape enforced everywhere One UI shows an icon, including
legacy icons and system surfaces Theme Park does not reach, with
finer per-shape control.

## Requirements

- Rooted Samsung Galaxy device, Android 15 or newer (minSdk 35),
  with LSPosed supporting libxposed API 101
- Root access for applying shape changes (the module clears One UI
  Home's icon cache and restarts the launcher/settings)

## Install

1. Install the APK.
2. Enable the module in LSPosed and check the scopes:
   One UI Home, Settings, and SystemUI. Also check IntentResolver
   if you want share sheet icons shaped too.
3. Open the module app, pick a shape, and tap **Save settings**. No
   reboot needed: Save settings clears the icon cache and restarts the
   launcher and Settings. Notification shade icons apply after SystemUI
   restarts (a reboot or soft reboot is the easiest way, but not
   required).

## Build

With Gradle (Android Gradle Plugin 8.7.3, JDK 17, compileSdk 35):

```bash
gradle assembleDebug
```

libxposed API/service 101.0.0 are pulled from Maven Central.

`build-manual.sh` is an alternative no-Gradle build
(javac → d8 → aapt2 → zipalign → apksigner) used during development.
It expects the libxposed jars under `libs/` (extracted from the
101.0.0 AARs) and JDK/Android SDK paths via `JAVA_HOME` /
`ANDROID_SDK_ROOT`.

## How it works

One UI Home does not use AOSP Launcher3's icon factory. Icons flow
through Samsung's honeyspace pipeline and are delivered and cached as
bitmaps (`Icon.db`), so intercepting only icon generation is not
enough. The module hooks, among others:

- `LauncherActivityInfoWrapper.semGetBadgedIconForIconTray` and
  `SemWrapperKt.semGetApplicationIconForIconTray` (icon generation)
- `IconAndLabel.getIcon` (cached icon delivery)
- `IconData` constructor (icons are stored already shaped, so cache
  regeneration does not restore the default shape)
- `IconViewImpl.setIcon` (final display point, for custom icons)
- `ApplicationPackageManager` icon methods in Settings/SystemUI

Adaptive icons are recomposed from their original background/foreground
layers (no Samsung plate border baked in), then clipped with the
selected shape mask. Custom/themed icons set by the user are detected
and preserved.

## Known issues and possible visual glitches

This module rewrites icon bitmaps inside One UI Home's pipeline, so
visual glitches ("broken" icons) can happen. Known cases:

- **Inner ring / leftover frame**: icons whose artwork already has a
  squircle plate or frame baked in (some themed/custom icons) may keep
  a faint inner outline after clipping, because the original border is
  part of the artwork itself.
- **Gradient and ray artwork**: icons with gradients or lines running
  to the edge (e.g. Instagram's gradient, ray patterns) can show color
  mismatch or cut-off lines at the clipped corners.
- **Transparent corners**: custom icons with transparent corners are
  overlaid as-is; depending on the surface, a residual frame/shadow
  from the previously cached icon may still be visible until the icon
  cache is cleared and the launcher restarts.
- **Stale cache**: One UI Home caches icons in `Icon.db`. After
  changing shape or custom icons, some icons may keep the old look
  until you tap **Save settings** or **Clear icon DB** in the module
  app (this restarts the launcher and Settings).
- **Long-press shortcuts**: deep-shortcut popup icons are not shaped
  yet and keep the default look.
- **Folders**: folder background shaping is best-effort and may not
  match the app icons inside on every One UI version.
- **Only tested on one device**: the author's Galaxy S26 Ultra
  (SM-S9480), Android 17 / SDK 37, One UI Home 18.0.07.53,
  KernelSU + LSPosed 2.2.3. No other
  model, One UI version, or environment has been tested, so behavior
  elsewhere is uncertain. The module hooks internal (non-public)
  One UI classes, so a Samsung update may break it even on the same
  device.
- **Settings sync**: a few toggles rely on LSPosed remote preferences,
  which can occasionally fail to sync; toggling the switch and tapping
  **Save settings** again usually fixes it.

- **DB rewrite may crash One UI Home**: after **Rewrite DB icons to
  diagonal (root)**, One UI Home may crash or keep restarting.
  Recommended: right after tapping **Rewrite DB icons to diagonal
  (root)**, immediately tap **Clear icon DB + restart launcher &
  settings (root)** as well. This deletes the rewritten icon DB and
  lets One UI Home regenerate icons from scratch, avoiding the crash.
  If One UI Home is already crashing, tapping **Clear icon DB +
  restart launcher & settings (root)** once is also the recovery step.

If icons look broken, use **Restore DB icons** in the module app to go
back to the original icons, or disable the module in LSPosed and
reboot. Please report glitches with a screenshot, your device model,
One UI Home version, and the module log (View log button in the app).

## Disclaimer

This module modifies system UI behavior on a rooted device. Use at
your own risk. Changing only the displayed icon does not modify any
app's APK or signature; the module warns before customizing the icons
of Google Play services, Play Store, and Google Services Framework.

## License

GPL-3.0. See [LICENSE](LICENSE).

---

# OneUI Icon Shape（繁體中文）

一個 LSPosed 模組（libxposed API 101），強制 Samsung One UI Home、
設定與 SystemUI 的圖示套用自訂形狀——包括 One UI 平常會保留預設
squircle 形狀的傳統（非自適應）圖示。

本模組**僅在作者本人的手機與環境測試過**：Samsung Galaxy S26 Ultra
（SM-S9480、Android 17／SDK 37、One UI Home 18.0.07.53／
versionCode 1800705053、`com.sec.android.app.launcher`、
KernelSU + LSPosed 2.2.3、libxposed API 101）。其他機型、One UI 版本或 root／LSPosed 環境
皆未測試，在其他裝置上可能可用、部分可用，或完全不能用。

## 功能

- 15 種圖示形狀：斜切、圓形、圓角方形、正方形、squircle、六角形、
  八角形、菱形、五角形、水滴、葉形、拱形、盾形、心形、星形
- 每種形狀可個別調整：縮放、旋轉、圓角平滑、斜切疊加，每種形狀
  各自記住自己的設定
- 套用範圍：主畫面、程式集、Dock、資料夾、設定 app 列表、通知欄、
  分享面板圖示
- 設定介面可切換 Default／Material You 主題
- 內縮／圓形圖示也會套用形狀
- 生物辨識視窗圖示也會套形狀（作用域需勾生物辨識 app）
- 通知欄與設定列表圖示用原始 app 圖示合成，同樣避開 squircle 內框
- 預設只開 Master switch 與 Auto-fit
- 優先用 exact activity 圖示合成，避開三星預設 squircle 內框
  （app 內自訂替代圖示會保留，差異大時退回 DB 圖示）
- 自訂個別 app 圖示（含 system app），直接覆蓋——圖片原樣使用，
  按 **Save settings** 後才會一併套用選定的形狀
- 恢復預設圖示：逐 app 移除自訂圖、回復原圖，形狀照常套用
- 圖示 DB 工具：清除、改寫、復原 One UI Home 的圖示快取資料庫，另有強制重啟 One UI Home 按鈕（需 root）。DB 改寫寫回前會驗證 WAL checkpoint 與 SQLite 完整性，備份／還原將資料庫與 WAL/SHM 檔案保持同一組一致狀態；寫回先複製到暫存檔，失敗就中止、不動現有 DB 與舊備份

## 與 Good Lock Theme Park 有何不同？

三星官方 [Good Lock](https://www.samsung.com) 的 **Theme Park**
模組不用 root 就能改圖示形狀，那這個專案存在的理由是什麼？

| | Theme Park（Good Lock） | OneUI Icon Shape（本專案） |
|---|---|---|
| 需要 root | 否——三星官方 app | 是——LSPosed 模組（libxposed API 101） |
| 運作方式 | 透過三星主題系統建立並套用圖示主題／圖示包 | 直接 Hook One UI Home 的圖示管線（生成、快取交付、DB 儲存、顯示） |
| 範圍 | 全機主題：圖示包、顏色、特效與其他主題元素 | 只管圖示形狀，但在管線每個階段強制套用 |
| 傳統（非自適應）圖示 | 部分圖示保留原樣 | 與自適應圖示一樣重新合成／裁切，形狀統一 |
| 形狀套用位置 | 主畫面與程式集圖示 | 另外涵蓋設定 app 列表、通知欄（SystemUI）與分享面板圖示 |
| 形狀控制 | 預設形狀、顏色、底板色、特效（如玻璃） | 15 種形狀，每種可調縮放／旋轉／圓角平滑／斜切 |
| 自訂個別圖示 | 從相簿或圖示包更換個別圖示 | 更換任何 app 圖示（含 system app），直接覆蓋、不額外加工 |
| 圖示快取控制 | 無 | 清除／改寫／復原 One UI Home 圖示 DB（root） |
| 原始碼 | 封閉，三星發行 | 開源（GPL-3.0） |

簡單說：如果只是想要圓一點的圖示，用 Theme Park 就好——官方出品、
不用 root。本模組是給已 root 的裝置，在 One UI 顯示圖示的每個地方
強制套用形狀，包括傳統圖示和 Theme Park 觸及不到的系統介面，
並提供更細的逐形狀調整。

## 系統需求

- 已 root 的 Samsung Galaxy 裝置，Android 15 以上（minSdk 35），
  LSPosed 支援 libxposed API 101
- 套用形狀變更需要 root 權限（模組會清除 One UI Home 圖示快取並
  重啟桌面／設定）

## 安裝

1. 安裝 APK。
2. 在 LSPosed 啟用模組並勾選作用域：One UI Home、設定、SystemUI。
   分享面板圖示也要變形的話，再勾 IntentResolver。
3. 打開模組 app，選形狀後按 **Save settings**。不需要重開機：
   Save settings 會清除圖示快取並重啟桌面與設定。通知欄圖示要等
   SystemUI 重啟後才套用（重開機或軟重啟是最省事的方式，但不是必須）。

## 編譯

用 Gradle（Android Gradle Plugin 8.7.3、JDK 17、compileSdk 35）：

```bash
gradle assembleDebug
```

libxposed API／service 101.0.0 由 Maven Central 取得。

`build-manual.sh` 是開發時用的免 Gradle 替代編譯方式
（javac → d8 → aapt2 → zipalign → apksigner），需要 `libs/` 下的
libxposed jar（由 101.0.0 AAR 解出），JDK／Android SDK 路徑經
`JAVA_HOME`／`ANDROID_SDK_ROOT` 指定。

## 運作原理

One UI Home 不用 AOSP Launcher3 的圖示工廠。圖示走三星 honeyspace
管線，以 Bitmap 形式交付並快取（`Icon.db`），所以只攔截圖示生成
是不夠的。本模組 Hook 的點包括：

- `LauncherActivityInfoWrapper.semGetBadgedIconForIconTray` 與
  `SemWrapperKt.semGetApplicationIconForIconTray`（圖示生成）
- `IconAndLabel.getIcon`（快取圖示交付）
- `IconData` 建構子（圖示存入 DB 前先套形狀，快取重生不會還原預設形狀）
- `IconViewImpl.setIcon`（最終顯示點，處理自訂圖示）
- 設定／SystemUI 的 `ApplicationPackageManager` 圖示方法

自適應圖示以原始背景／前景圖層重新合成（不帶三星底板邊框），再以
選定形狀遮罩裁切。使用者設定的自訂／主題圖示會被偵測並保留。

## 已知問題與可能的破圖情況

本模組會改寫 One UI Home 管線內的圖示 Bitmap，破圖情況可能發生。
已知案例：

- **內圈／殘留外框**：素材本身已烘入 squircle 底板或外框的圖示
  （部分主題／自訂圖示），裁切後可能留下一圈淡淡的內框，因為原始
  邊框就是素材的一部分。
- **漸層與放射線條素材**：漸層或線條延伸到邊緣的圖示（如
  Instagram 漸層、放射圖案），裁切角落可能出現顏色對不上或線條被截斷。
- **透明角落**：透明角落的自訂圖示原樣覆蓋；視顯示位置而定，
  先前快取圖示的殘影／外框可能要清快取並重啟桌面後才消失。
- **快取未更新**：One UI Home 把圖示快取在 `Icon.db`。改形狀或
  自訂圖示後，部分圖示可能保留舊樣子，直到在模組 app 按
  **Save settings** 或 **Clear icon DB**（會重啟桌面與設定）。
- **長按捷徑**：長按彈出的深層捷徑圖示尚未套形狀，保留預設樣子。
- **資料夾**：資料夾背景形狀為盡力而為，在部分 One UI 版本可能與
  裡面的 app 圖示不一致。
- **僅測試一台裝置**：作者的 Galaxy S26 Ultra（SM-S9480）、
  Android 17／SDK 37、One UI Home 18.0.07.53、
  KernelSU + LSPosed 2.2.3。其他機型、One UI
  版本或環境皆未測試，行為不確定。本模組 Hook One UI 內部（非公開）
  類別，三星更新後即使同一台裝置也可能失效。
- **設定同步**：少數開關依賴 LSPosed remote preferences，偶爾同步
  失敗；重新切換開關並再按一次 **Save settings** 通常可修復。

- **DB 改寫可能導致 One UI Home crash**：按 **Rewrite DB icons to
  diagonal (root)** 後，One UI Home 可能 crash 或不斷重啟。推薦做法：
  按完 **Rewrite DB icons to diagonal (root)** 後，緊接著再按
  **Clear icon DB + restart launcher & settings (root)**，刪掉改寫過的
  圖示 DB、讓 One UI Home 重新生成圖示，避免 crash。若 One UI Home
  已經在 crash，按一次 **Clear icon DB + restart launcher & settings
  (root)** 也是復原步驟。

圖示破圖時，可在模組 app 用 **Restore DB icons** 回到原始圖示，
或在 LSPosed 停用模組後重開機。回報破圖請附截圖、裝置型號、
One UI Home 版本與模組 log（app 內的 View log 按鈕）。

## 免責聲明

本模組會修改已 root 裝置的系統介面行為，使用風險自負。僅更改顯示
圖示不會修改任何 app 的 APK 或簽名；自訂 Google Play services、
Play Store 與 Google Services Framework 的圖示前，模組會跳出警告。

## 授權

GPL-3.0，見 [LICENSE](LICENSE)。
