# 词库通（Word & PDF 离线刷题助手）

基于原生 Android WebView 封装的离线刷题助手，支持 `.docx` / `.pdf` / `.txt` 离线题库解析、按轮次错题记录、液态玻璃悬浮导航栏与 GitHub Releases 自动更新。

## 自动编译与发版说明

本仓库已内置 GitHub Actions 工作流（`.github/workflows/build-and-release.yml`）：

1. 在仓库 **Settings → Secrets and variables → Actions** 中配置好 4 个私有加密机密（`KEYSTORE_BASE64`、`KEYSTORE_ALIAS`、`KEYSTORE_PASSWORD`、`KEY_PASSWORD`）。
2. 以后修改代码（例如更新 `assets/index.html`）后，进入 **Actions → 自动编译签名并发布词库通 APK → Run workflow**，填入新版本号（如 `3.15.0`）、递增的内部版本号（如 `37`）和更新公告内容。
3. 云端会自动完成编译、使用加密证书签名并发布到 **Releases**，已安装词库通的手机即可自动检测到新版本并一键覆盖安装。
