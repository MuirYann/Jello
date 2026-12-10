# 线上 Config

Client → Config 从本仓库 `client-config` 分支的此目录读取线上参数。当前清单为空；将可用配置放入本目录并登记后，客户端刷新即可看见。客户端只下载用户选中的文件，保存后需手动加载。

本地目录是游戏工作目录中的 `sigma5/Config/`。每套参数是一份独立 UTF-8 JSON 文件；Client 的「Save as」或 `.config save <name>` 会生成可分享的文件。它只包含模块参数，不含账户、UI 布局或全局按键数据。

## 发布参数

1. 在客户端保存一套参数，把生成的 `<name>.json` 复制到此目录。
2. 在 `index.json` 的 `files` 中新增一项，`name` 为完整文件名，`path` 为 `Config/` 加文件名。可选的 `size` 为字节数，最大 2 MiB。
3. 把参数文件和清单一同推送到 `client-config` 分支。
4. 在 Client → Config 点击 Refresh；下载后在 Local 列表中选择 Load。

清单示例（文件需实际存在；当前仓库不提供示例参数）：

```json
{
  "version": 1,
  "files": [
    { "name": "Example.json", "path": "Config/Example.json", "size": 1234 }
  ]
}
```

配置结构如下，`mods` 中使用客户端实际导出的模块数据：

```json
{
  "name": "Example",
  "modConfig": {
    "mods": []
  }
}
```

`index.json` 仅是目录清单，不能作为配置导入。下载支持 `.json` 和旧 `.profile` 文件，导入后统一保存为 `.json`；同名配置会拒绝覆盖，先在本地重命名或使用另一个文件名。文件名应避免路径字符和 Windows 设备名。

客户端优先读取 raw 清单；若旧仓库未提供清单，则回退 GitHub Contents API。网络失败和 GitHub 限流会显示为错误，可手动重试。未来切换发布分支时，需要同步修改代码中的 `OnlineConfigRepository.REFERENCE`。

旧 `sigma5/profiles/*.profile` 会在首次迁移时复制到新 Config 目录，原文件保留。`sigma5/config.json` 仍用于客户端自身的全局状态，无需上传。
