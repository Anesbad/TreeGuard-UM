# M2 模拟器端到端验证记录

执行日期：2026-12-25；负责人：Chen Haomai；分支：feature/m2-reporting。

## 范围与环境

使用当前正式项目源码、Android Debug 构建，在 emulator-5554（Android 16 / API 36）实测；没有使用 TreeGuard-M2-Auto 等独立 QA 应用。原包 com.example.treeguardum 的签名与本机 Debug 签名不同，保留原应用及其数据，先备份数据，再通过仓库外 Gradle init 脚本临时添加 applicationIdSuffix=.m2verify。验证包为 com.example.treeguardum.m2verify，namespace 和业务源码不变。没有在仓库加入测试 Application 或修改正式 applicationId。

测试使用仓库 createFixture() 创建独立的 PGlite + PostGIS 内存服务，仅绑定 Windows 127.0.0.1:8787；原本 8786 服务未停止。所有账号和照片为 fixture 账号及模拟器虚拟相机图像。测试代理 8788 仅将签名照片 URL 还原为 App 要求的设备端 8786 地址；没有放宽 App 的照片来源限制。

## 实测结果

| 项目 | 结果 | 证据 |
|---|---|---|
| 在线拍照并提交 | 通过，POST 201，客户端 Synced | 02-online-result.png、fixture.log |
| 断网提交 | 通过，飞行模式启用、Wi-Fi/数据关闭、ADB reverse 通道移除；客户端 Pending sync，服务端无该 UUID | 04-offline-pending.png、server-before-reconnect.json |
| 杀进程 | 使用 am force-stop，PID 消失；未清除数据 | persistence.log |
| 离线重开 | 同一 UUID、payload、pending 状态恢复，照片随后能正常上传 | 05-offline-after-relaunch.png、before-kill.json、after-kill.json、after-relaunch.json |
| 联网自动同步 | 无点击 Retry；恢复连接后服务端 3.650 秒 POST 201，独立快照在 21.232006 秒内确认客户端 sent | timing.json、fixture.log、after-reconnect-final.json |
| 同步 UI | 自动变为 Synced (last known)；手动 Refresh 后去掉 last known 并显示当前服务器状态 | 06-after-reconnect.png、07-refreshed-synced.png |
| M6 队列 | 两个报告 UUID 各出现一次，has_photo=true，备注及类别匹配 | 08-admin-queue.png、admin-queue.json |
| M6 照片 | 两份报告的详情均显示真实上传照片和 Temporary access；下载验证为 JPEG | 10-admin-offline-photo.png、11-admin-online-photo.png |

在线报告 UUID：b2f9eda7-3bda-4b3e-bd1b-e9fe5abc3c7a。

离线/杀进程恢复报告 UUID：446a3c26-07b7-4707-8996-c82dab74a332。

计时起点：2026-12-25T04:03:36.667216Z，在执行恢复 reverse、关闭飞行模式、启用 Wi-Fi/数据命令之前计时，因此包含连接恢复的耗时。服务端成功日志：04:03:40.317Z；客户端独立快照确认 sent：04:03:57.899222Z。采样脚本在第一条 pending 样本后遇到 Windows SQLite shm 文件锁，已修正采样连接关闭方式。21.232006 秒是客户端完成时间的保守上限，不是精确完成耗时；本次确定低于 120 秒。

## 发现及处理

- 原包签名不同：不卸载、不覆盖原数据，使用同源码临时包名隔离验证。
- 测试服务返回 8787 照片 URL，被 M6 的固定 loopback 地址检查拒绝：仅修正仓库外测试代理；确认使用规范 8786 URL 后照片正常。不是正式项目缺陷，未放宽安全检查。
- UIAutomation 采集曾因并发调用产生注册异常，后续串行采集；没有观察到业务 App 崩溃。
- 本次没有发现需要修改业务代码的缺陷，因此仅新增本验证记录。

## 回归及限制

最终恢复标准 applicationId 的 APK 输出，重新执行 assembleDebug、testDebugUnitTest、lintDebug，全部成功。Android 单元测试 27 项通过；Lint 0 错误、42 条警告。完整最终日志：final-regression.log。

这是一次模拟器 + 本地 fixture 实测，验证了离线队列到 M6 的本地链路及本次 120 秒目标。不是线上 Firebase/Supabase 端到端验收，也不代表不同设备、电池限制、网络条件下的统计 SLA。线上账号/桶/Edge Function、真机与更长离线场景仍需验收。

完整截图、XML、数据库快照、日志、测试脚本与验证 APK 位于本机 D:\桌面\2007\M2-Emulator-Evidence。测试数据及大文件未放进仓库。

本记录完成时尚未 Commit、Push 或开 PR；后续代码提交状态以 GitHub PR 为准。

## 测试结束清理

已停止本次创建的 8787/8788 测试服务及临时验证包进程，恢复原 reverse tcp:8786 -> tcp:8786，移除本次 8787 映射；飞行模式关闭、移动数据开启、Wi-Fi 关闭，与测试前仅蜂窝网络连接状态一致。原 8786 服务和旧应用数据保留。验证包仍安装，可通过保存的验证 APK 及脚本复测；内存服务已停止，重新启动将重新生成 fixture 数据。
