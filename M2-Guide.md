# TreeGuard UM · M2 上报功能运行与测试

## 先在 Windows 跑起来

1. 把完整 ZIP 解压到较短的路径，例如 D:\TreeGuard-UM-M2。找到同一层包含 settings.gradle.kts、app、tools 和 Run-M2.cmd 的目录。保留原项目。
2. 准备 Android Studio、Android SDK Platform-Tools 和 Node.js 24 LTS（含 npm）。在 PowerShell 输入 `node -v` 和 `npm.cmd -v` 检查。模拟器需要 Android 7.0 / API 24 及以上，建议用 API 34 或更高的 Pixel。
3. 打开 Android Studio 的 Device Manager，点一台模拟器旁边的 ▶，等它进入桌面。只开一台。用模拟器拍一张测试照片，或把无个人信息的图片拖进去供相册选择。
4. 双击 Run-M2.cmd。首次需要联网下载 Node 依赖。脚本将模拟器的 8786 端口转发给本机，启动临时数据库和接口，安装随包的调试 APK，打开 App。看到 TreeGuard fixture ready 后保留命令窗口。结束时按 Ctrl+C。
5. 点 **Use fixture Reporter**，等登录成功，再点 **Report a hazard**。如果只在 Android Studio 点绿色运行键，尚未启动的本地服务器不会自动启动。

## 第一条测试记录

1. 点 **Take photo** 拍照或 **Choose photo** 选图。相册照片确认真实拍摄时间。使用最近 24 小时拍摄的测试图，预览后勾选分享同意框。
2. 在地图上点 UM 校园内的一处，或输入 Latitude `3.12846` 和 Longitude `101.65057`，点 **Use coordinates**。看见 Manual pin 即可。模拟器默认 GPS 可能在海外。
3. 选择 **Fallen tree**，可填一条短备注，点 **Submit report**。进入 **My reports**，记下新的 Report ID，等 Pending sync 变为 Synced。点 **Refresh** 获取当前状态。新地点通常显示 Community reported。
4. 返回首页，点 **Use fixture Admin → Open Admin Triage → Queue**，按刚才的编号或时间找到记录，打开照片。只用虚拟数据测试隐藏照片。再切回 Reporter 打开 **My reports → Refresh**，检查 Photo hidden。
5. 校验测试可用坐标 0, 0、漏勾分享同意、漏选分类、过期照片。每次只改一个条件，检查是否阻止提交。拒绝定位权限后应仍可手动选点。

## 断网测试要自行计时

每轮先在线登录 Reporter，记录 ID 和界面，再开飞行模式并关闭 Wi-Fi、移动数据。保持电脑端演示服务运行。提交后先看到 Pending sync，再恢复网络并开始计时。目标是 120 秒内自动变成 Synced，同一编号只出现一次且管理员能打开一张对应照片。不要把目标当作实测结果填写。

| 轮次 | 操作 | 报告编号 | 恢复至同步（秒） | 同编号记录数、照片数 | 结果及截图 |
|---|---|---|---|---|---|
| 1 | 断网提交，直接恢复网络 | | | | |
| 2 | 断网提交，划掉 App，重新打开确认队列仍在，再联网 | | | | |
| 3 | 启用下方丢回执模式，断网提交，再联网等待重试 | | | | |

每轮完成并保存证据后，可以停止并重启本地服务。演示用户每小时限 3 条，样例通常已占 1 条。重启会清空服务器新增记录，手机上保留的 last known 是旧回执。测试期间别清除 App 数据。

第 3 轮先关闭上一轮服务。在项目文件夹打开 PowerShell 后执行以下两行。

~~~powershell
$env:M2_DROP_ACK="1"
.\Run-M2.cmd
~~~

查看电脑端输出。第一次写入应为 201，随后模拟丢失回执。重试应为同一 ID 的 200。不要手动再建一条。停止服务后执行 `Remove-Item Env:M2_DROP_ACK`，或关掉这个 PowerShell 窗口。模拟器通过 USB 调试隧道仍可能访问本地接口，主要观察 WorkManager 是否检测到网络断开并延后上传。最终验收还应在小组测试服务器上复测。

## 从源码构建

Android Studio 中选择 File → Open，打开包含 settings.gradle.kts 的目录。允许 Gradle 同步，按提示安装 SDK 37。项目的 Gradle daemon 配置指定 JDK 25。若自动下载失败，在 Android Studio 设置中安装并选择 JDK 25。关闭之前的演示窗口，在项目根目录的 PowerShell 中执行以下命令。最后一条会使用你本机新编译的 APK。

~~~powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
npm.cmd --prefix tools/admin-demo ci --ignore-scripts
npm.cmd --prefix tools/admin-demo test
npm.cmd --prefix tools/admin-demo run review
~~~

改代码后也可以执行 `.\Run-M2.cmd build`。双击默认运行随包 APK，无法反映你后续的修改。

- 出现 INSTALL_FAILED_UPDATE_INCOMPATIBLE 通常说明 APK 签名不同。优先换一台新模拟器。确认无待同步数据后，才考虑卸载旧版 TreeGuard 再安装。
- 找不到 adb 时，在 Android Studio 的 SDK Manager 检查 Platform-Tools。若 SDK 非默认路径，在当前 PowerShell 里设置 `$env:ANDROID_HOME="D:\你的SDK目录"` 后再运行脚本。
- 端口占用时先检查是否已有演示窗口。确认旧服务已关闭且只开了一台模拟器后，可执行 `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" reverse --remove tcp:8786` 再重试。
- 登录不成功时，检查命令窗口是否提示 ready。首次登录需要可用的本地服务。HTTP 429 表示达到演示提交限额，等待或在保存证据后重启演示服务。

## 把改动放到自己的 Git 分支

完整 ZIP 已含 M2。另附补丁只用于原始 Git 仓库，不要对完整成品包重复打补丁。补丁以小组 main 的 449bae5 为基础。在下载文件夹保存 TreeGuard-M2.patch，进入从小组仓库 clone 的本地目录。确认 git status 为空、当前为你准备使用的基线，且没有同名分支。逐行执行，任何一步报错就停下。

~~~powershell
git status
git log -1 --oneline
git switch -c feature/m2-reporting
git apply --check "$HOME\Downloads\TreeGuard-M2.patch"
git apply --index "$HOME\Downloads\TreeGuard-M2.patch"
git diff --cached --stat
~~~

如果 main 已有其他人新改动，先在新基线上做 --check，遇到冲突应逐文件合并并保留队友的工作。确认暂存内容并跑完前面的源码测试后，再按组内流程提交、推送和开 PR。不要提交 demo-apk、node_modules、密钥或 local.properties。

~~~powershell
git commit -m "Implement M2 hazard reporting, offline sync and report history"
git push -u origin feature/m2-reporting
~~~

GitHub 里选择 base 为 main、compare 为你的分支。附上真实测试结果并关联小组任务，等组员 review。以上 Git 命令需要你在本机执行。

## 和组员联调前

本地版本采用测试账号、独立离线选点地图和 M3 离线分类建议（支持手选）。正式环境还需接 M1 登录、共享数据库及私有存储和 M4 的最终校界。见 docs/M2.md。小组的 AI Usage Log 中保留真实提示词、生成代码范围、你检查过的逻辑和实际测试记录。只填你确实验证过的结果。
