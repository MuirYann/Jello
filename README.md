# Sigma CN — 官网

Sigma 5 / Jello 界面 · Minecraft 1.16.5 的官方站点，纯静态页面（无构建步骤，无依赖包）。

```
index.html          页面
style.css           全部样式（直角 UI，深色主题）
images/             截图与图标
scripts/particles.min.js  背景粒子
```

## 改下载地址

所有按钮统一从页面底部脚本读取，只改这一处：

```js
const SITE = {
  links: {
    download: "https://github.com/Tenyze/Sigma-CN/releases/latest",
    source:   "https://github.com/Tenyze/Sigma-CN",
    releases: "https://github.com/Tenyze/Sigma-CN/releases",
    issues:   "https://github.com/Tenyze/Sigma-CN/issues"
  }
};
```

换成自己的网盘直链或 CDN 也可以，只要保留 `data-download` / `data-source` / `data-releases` / `data-issues` 属性，脚本会自动套用。

## 本地预览

直接双击 `index.html`。或起一个静态服务：

```
python -m http.server 8080
```

## 部署

本目录是 `Sigma-CN` 仓库的 `gh-pages` 分支。在仓库 Settings → Pages 里把 Source 选为 `Deploy from a branch`，分支选 `gh-pages`、目录选 `/ (root)`，保存后站点地址为：

```
https://tenyze.github.io/Sigma-CN/
```

绑定自定义域名：在仓库根目录加 `CNAME` 文件，内容写域名（如 `sigma-cn.example.com`），再到域名 DNS 添加一条指向 `tenyze.github.io` 的 `CNAME` 记录。
