## MybatisX idea 快速开发插件

# ORM 简化开发

- [Mybatis-Plus Gitee](https://gitee.com/baomidou/mybatis-plus)
- [Mybatis-Plus GitCode](https://gitcode.com/baomidou/mybatis-plus)
- [Mybatis-Plus GitHub](https://github.com/baomidou/mybatis-plus)

使用文档：https://baomidou.com/guides/mybatis-x/

> 不允许非法项目使用，后果自负

# 特别用户

<p>
  <a href="https://aizuda.com/product?from=mybaitsx" target="_blank">
   <img alt="aizuda-Logo" src="https://foruda.gitee.com/images/1715955628416785121/954c16ef_12260.png" width="160px" height="50px">
  </a>
</p>


MybatisX 辅助 idea 快速开发 mybatis 插件，为效率而生。

官方安装： File -> Settings -> Plugins -> Browse Repositories.. 输入 mybatisx 安装下载

Jar 安装： File -> Settings -> Plugins -> Install plugin from disk.. 选中 mybatisx.zip(重要,是zip包) 安装

### 本地开发：构建并自动安装到当前 IDEA

在 IDE 内执行 Gradle 任务（推荐，会自动识别 `plugins` 目录与启动器）：

```text
installPluginAndRestartIde
```

或使用脚本（Windows）：

```powershell
.\scripts\install-plugin-and-restart.ps1
```

也可用运行配置 **Install Plugin and Restart IDE**（`.run/installPluginAndRestartIde.run.xml`）。

在终端单独执行时，请在 `gradle.properties` 或 `gradle.properties.local` 中配置：

```properties
installIdePluginsDir=C:\\Users\\你\\AppData\\Roaming\\JetBrains\\IntelliJIdea2025.1\\plugins
installIdeLauncher=C:\\Program Files\\JetBrains\\IntelliJ IDEA 2025.1\\bin\\idea64.exe
```

说明：这是 IntelliJ 平台插件，安装目标是 **JetBrains IDE**（IDEA 等），不是 Cursor/VS Code。

亲！好用 五分好评 哦！！

# 扫码加入微信交流群, 备注 mybatisX

<img src="https://images.gitee.com/uploads/images/2021/1129/224455_6f75c7a9_12260.png" width="50%" height="50%">

