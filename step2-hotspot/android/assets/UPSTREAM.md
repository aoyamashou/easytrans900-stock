# 上游

`www/` 来自 [Enceka/infoscreen](https://github.com/Enceka/infoscreen)（MIT，© 2026 Enceka），
commit `7e031de0c7bb952e490c81bb038733f06e8bf8f6`（版本 2.0.0）的 `root/usr/share/e5-infoscreen/www/`，
未做修改（`plugins/` 依赖 OpenWrt 后端，未带入）。

安卓适配全部在本仓库：`www/android.css`、`www/android.js`（由 App 在返回 index.html 时注入），
接口由 `src/cn/corndog/easytrans/Api.java` 按上游 `docs/API.md` 实现。
用 `scripts/fetch-upstream.sh <commit>` 更新。
