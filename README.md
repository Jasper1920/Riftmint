# Riftmint Launcher · 点金造界

Private development repository for the Riftmint Minecraft Java Edition 1.21.1 NeoForge modpack.

The Windows server manager prepares versioned manifests and incremental updates. It can match mod files by fingerprint with the CurseForge API. The player launcher is planned. Its goal is to keep managed files in sync across skipped releases while preserving personal additions.

## 当前内容

- **管理器** 支持服务器启停、控制台、资源库、版本发布和跨版本增量包。
- **更新工具** 包含本地补丁应用源码。玩家登录、自动更新和自动进服仍在规划中。
- **分发原则** 仅在作者允许时使用第三方下载。密钥留在管理端。仓库不含整合包、游戏、玩家数据或运行配置。

## 构建管理器

在 Windows 上准备 JDK 21 和 Gson 2.10.1。将 gson-2.10.1.jar 放入 manager 目录，进入该目录并创建 classes 文件夹。使用 JDK 运行以下命令。

```powershell
javac -encoding UTF-8 -cp gson-2.10.1.jar -d classes Manager.java Dashboard.java Repo.java
jar cfm Riftmint-Manager-0.3.jar manifest.mf -C classes . -C . web
```

此步骤仅构建管理器。运行还需要本地服务器实例与 win-state 配置。性能监测模组需要单独的 NeoForge 编译环境。详见[发布与更新](manager/发布与更新.md)。
