# 日迹安卓版

安卓版开发：蒲公英（[PhoenixDream](https://github.com/PhoenixDream)）　应用原作：Caddie

系统 WebView 外壳，页面由仓库根目录的 `index.html` 生成。支持 Android 8.0 及以上，记录保存在手机本地。

授权遵循仓库根目录的 [LICENSE.txt](../LICENSE.txt)，第三方组件和素材见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 打包

需要 Node.js、JDK 17 以上和 Android SDK 37（用 Android Studio 打开一次，或自行创建 `local.properties`）。在本目录运行：

```sh
node tools/build-web.mjs
./gradlew assembleDebug
```

安装包在 `app/build/outputs/apk/debug/`。`index.html` 更新后重跑这两条即可。

- `app/src/main/assets/web` 是生成的，不入库；安卓专用的页面调整都写在 `tools/build-web.mjs`。
- 发新版前调高 `app/build.gradle` 里的 `versionCode`。
- 正式版用 `./gradlew assembleRelease`，签名信息写在 `keystore.properties`（字段见 `app/build.gradle`）。签名文件和密码不要提交。换签名后不能覆盖安装，需先导出备份再重装。
