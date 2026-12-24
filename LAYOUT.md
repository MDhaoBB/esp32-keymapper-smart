# HYA 识图版 3.0.9-layout.2

2026-12-22，基于 Gzzsfs/esp32-keymapper 的 feature/p4 分支 ca51521b4301e3dcb262fa948becd9594883fcaa。
上游：https://github.com/Gzzsfs/esp32-keymapper 。本地修改版，沿用原项目 GPL-3.0 许可证，见 LICENSE。

## 使用

安装 `HYA-Layout-2.apk`。与上一版识图版包名 `com.diy.keymapper.layout`、签名相同，可覆盖安装。
旧配置的尺寸数据不会被批量改写。要使用新比例，请重新识别。与上游原版 APP 不共享本地数据。

### 悬浮窗识别

1. 开启识图版悬浮球，进入游戏的横屏自定义布局页，把游戏按键调好，收起遮挡按键的设置面板。
2. 点悬浮球 →「自动识别当前页面」。在系统弹窗中允许本次截屏；如有范围选项，选整个屏幕。
   此时请保持游戏页面不动，不要切换应用或旋转手机。系统可能把授权称为录屏或共享屏幕。
3. APP 暂时隐藏自己的悬浮层，只读取一帧，然后停止截屏，在手机内存中识别，不保存或上传画面。
4. 在原游戏界面检查预览。「取消」恢复原键位，「新建配置」在手机上新增并选中一套键位。
   可以继续用悬浮编辑器调整。识别或新建都不自动写板，原编辑器的「保存」仍会尝试写入开发板。
5. 若没有弹出授权，请检查系统是否允许识图版在后台弹窗。若系统限制截屏、得到黑屏或匹配不足，
   本次不生成配置。可以用下方选图入口导入已有的布局图。

### 从相册选图

1. 在识图版「控制」页点「暗区突围 · 截图识别键位」，选择横屏布局原图，不加手绘圈、悬浮层，不裁边。
2. 检查圆圈，拖动调整中心，点选后可以缩放或移除。在「按键」中选择待补动作，再点图中位置补上。
3. 点「新建配置」→「保存到手机」。不替换已有配置；通过选图保存时，已有悬浮球运行则不自动切换。

需要用板子时，先关闭原版悬浮球、停止原版 APP，再重新插拔，选 HYA 识图版并授予 USB 权限。
两个 APP 不能同时占用同一 USB 接口。不需要刷固件。两个 APP 共用同一块板的当前配置，
写入前确认原配置在原 APP 有本地备份。不要把“读取”当作自动识别。

## 范围

- 模板匹配支持所给 2412×1080 中文布局的 27 个目标（含移动轮盘与冲刺），
  根据每个图标的匹配比例独立估算外圈，映射直径取估算值的 82%（上版 88%），并非逐像素测量轮廓。
  视角区域为预设矩形，非图像识别结果。普通圆圈大小不修改触点参数。
- WASD、左 Shift、C、Z、空格、Q/E、Caps、R、左键、右键、中键、Tab、M、G、T、1/2/3、
  四处 F、两处 B。单键协议不支持组合键，倍率及检查弹匣分别用鼠标后、前侧键，可在原编辑器改。
  同一键的多个位置会同时触发，不是运行中按画面切换。若游戏里存在重叠的其他控件，可在预览里移除对应位置。
- 近战 4、检视 U、面罩 N、拔销 R 未得到独立明确样本，先做成手动补点。
  拔销与换弹如果同时启用，会共享 R。背包只设普通 Tab，未臆测关闭位置。
- 只处理用户主动发起的一次画面或选图。不同语言、版本、透明度、图标风格或尺寸变化很大时可能错漏。
  如有两个相同开火图标，优先右边的强匹配。画面方向跟随保存时的横屏方向，若布局不同请复核。
  未经实体手机或板子联调。仅在允许外设的环境测试，遵守游戏规则。

## 构建及测试

安装 JDK 17、Android SDK Platform 34 和 Build Tools 34.0.0，从源码目录使用 PowerShell 7：

```powershell
./android-app/build-layout.ps1 -Jdk $env:JAVA_HOME -Sdk $env:ANDROID_HOME -Platform android-34
```

本次使用 `android-34-ext10`。输出在 `android-app/build/HYA-Layout.apk`。脚本生成本地测试签名，
不包含本次测试的私钥。不同签名不能直接覆盖安装。请勿使用测试密钥发布正式版本。
本版不向用户提供上游 APK 覆盖更新，保留原固件版本查询。安卓识图不需要更新板子，网页识图需要单独构建 P4 固件。

`android-app/src/com/diy/keymapper/LayoutScan.java` 是识别和配置生成逻辑，`LayoutActivity.java` 是导入和预览。
`ScreenScan.java` 处理单次系统截屏及授权；`OverlayService.java` 负责悬浮预览与确认。
`android-app/res/raw/layout_features.bin` 是参考截图中各控件的灰度特征，不含完整截图。
桌面检查需要自备参考布局原始 JPG，不需要连接 USB：

```powershell
javac -encoding UTF-8 -d checks -sourcepath android-app/src tests/java/com/diy/keymapper/LayoutCheck.java
java -cp checks com.diy.keymapper.LayoutCheck reference.jpg --test other.jpg
```

`other.jpg` 为不含游戏布局的负样本。使用 `--train` 替换 `--test` 会按代码中的标注重新提取特征。
参考图和由它生成的变体只能验证基准行为，不能证明所有独立截图的识别准确率。

## P4 网页识图（2026-12-24）

仅适用于本分支的 P4 单板固件，保留上游 USB、映射和配置序列化逻辑。开发板内置网页由构建过程嵌入，更新 APK 或刷新旧网页不会更新它。刷机前先备份原配置。刷回上游固件会恢复原网页。

1. iPhone / iPad 接 FUSB，按 BOOT 进入调键位模式，青灯常亮后用 Safari 打开 `http://192.168.4.1/CHY.html`。选择正确的手机系统和方向。
2. 「上傳截圖」选择完整横屏自定义布局原图，再点「暗區突圍 · 智能識別」。也可在全屏工具栏点「智能識別」。
3. 「取消」丢弃识别草稿；「套用鍵位」替换当前编辑草稿，不会向板子新增第二份配置。可立即「復原」或手动调整。原上传操作会更新画面尺寸，浏览器会按原逻辑在本地缓存压缩截图。
4. 确认后再点「保存」「寫入」或「回遊戲」。回游戏也可能自动写入未保存的更改。不要在两台设备上同时编辑。

网页使用 Web Worker 与安卓共用的 LAY1 样本，不向远程服务发送图片。四个 F 和两个 B 为多点绑定，不是按当前场景自动切换。少于四项匹配不允许套用；漏识别和缺样本的动作需要用原编辑器手动补。圆圈为编辑辅助，普通按键的显示大小不写入板子协议，重新读取后可能改变。

在 GitHub 的 Actions 页面选择 **Build P4 Smart**，手动运行 main 分支。成功后在该次运行的 Artifacts 中下载 P4-Smart 压缩包。此工作流只构建，不发布或刷写。合并镜像包含引导程序和分区表，不是单独的应用分区文件。确认板型、芯片版本及备份前不要刷写。

本地构建可在 ESP-IDF 5.5.6 环境从仓库根目录运行 `idf.py -C p4-single build`。只验证前端可用以下命令，需 Python 3、Node.js 和 Playwright：

```sh
python p4-single/web_p4.py touch-side/web/CHY.html p4-single/build/web/CHY.html
npm install --no-save --package-lock=false playwright
npx playwright install webkit chromium
node tests/layout-web.cjs
```

测试模拟开发板，使用灰度特征合成的测试图，可在命令最后追加一张实际布局图的路径。模拟测试不能代替真机验证。

### 同步上游

在新克隆的仓库中，保留自己的 main，首次执行 `git remote add upstream https://github.com/Gzzsfs/esp32-keymapper.git`。
每次更新在干净的 main 上执行 `git fetch upstream`，新建测试分支后运行 `git merge upstream/feature/p4`，解决冲突并验证安卓与 P4 后再合并回 main。
重点检查上游编辑器 API、构建脚本、按键编码和网页元素是否变化，不要强制推送覆盖本地功能。
