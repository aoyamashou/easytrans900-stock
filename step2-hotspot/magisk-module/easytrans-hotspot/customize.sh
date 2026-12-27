# 安装时清掉系统对旧 WebView 的解析缓存，否则 8.1 会继续按旧版本加载
rm -f /data/system/package_cache/*/webview-*
