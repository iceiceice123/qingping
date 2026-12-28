# Android 发布签名材料的保存与使用

## 先分清三样东西

| 东西 | 在哪里 | 是否保密 | 用途 |
| --- | --- | --- | --- |
| 私钥 | `qingping-release.p12` 内部，受密码保护 | **绝密** | 给 APK 签名；谁拿到它和密码，谁就能发布可覆盖升级的“官方包” |
| 公钥证书 | `.p12` 内的证书；已导出为 [qingping-release-cert.pem](qingping-release-cert.pem) | **公开** | 让用户/应用商店验证 APK 确实由你签名；可提交到 Git、发到 Release |
| 密码 | 解锁 `.p12` 的 store/key password | **绝密** | 构建时注入，不随 APK 发布 |

本项目使用 PKCS#12 密钥库（同时包含私钥与自签证书），别名 `qingping`，RSA 4096，证书 SHA-256 指纹：

```text
B2:97:BE:98:B4:34:D5:62:0F:30:E7:61:7C:01:1C:D8:B8:95:1A:55:59:19:E8:E1:E9:97:18:F6:3D:07:D3:B0
```

不需要单独备份“公钥文件”才能签名；公钥证书随时可以从 `.p12` 重新导出。真正不能丢的是 `.p12` 和密码。

## 推荐保存方案

目标：**至少两份独立备份；私钥文件与密码分开保存；所有副本都加密。**

### 1. 密码管理器（日常使用的主副本）

选一个你信任的密码管理器（KeePassXC、Bitwarden、1Password、Proton Pass 等），新建一条记录 `QingPing Android Release Signing`：

- `keyAlias`：`qingping`
- `storePassword` 与 `keyPassword`：保存在密码字段，不要放备注
- 证书 SHA-256 指纹：上面的指纹，方便恢复时核对
- 附件：加入 `qingping-release.p12` 和 `qingping-release-cert.pem`

如果密码管理器不能存附件，就把 `.p12` 放进加密容器（VeraCrypt、BitLocker 加密盘、7-Zip AES-256 压缩包），容器口令保存在密码管理器里，且与文件分开。

### 2. 离线备份（灾难恢复）

- 至少做两份，放在不同的物理位置（例如一个加密 U 盘 + 一台离线移动硬盘/另一处安全存放点）。
- 备份内容：`qingping-release.p12`、`qingping-release-cert.pem`、密码提示（不要写明文密码）；恢复步骤见下方。
- 可以使用 VeraCrypt/BitLocker 加密整个备份目录；也可以把 `.p12` 放入带强口令的 AES-256 加密归档。
- 不要把密码和 `.p12` 放在同一个未加密压缩包里。本目录下的 `qingping-signing-backup.zip` 只是当时为了传输方便生成的**明文口令+私钥合并包**：请把它整体放进加密保险库，或拆开后删除，不要作为唯一备份，也不要留在共享电脑/网盘/聊天记录里。
- 不要把 `.p12`、密码、`keystore.properties` 提交到 Git；仓库已经忽略 `*.p12`、`*.jks`、`*.keystore`、`keystore.properties`，但忽略规则不是保密手段。

### 3. GitHub Actions Secrets（只给 CI 用，不是备份）

仓库已配置：

- `ANDROID_KEYSTORE_BASE64`
- `ANDROID_KEYSTORE_PASSWORD`
- `ANDROID_KEY_ALIAS`
- `ANDROID_KEY_PASSWORD`

注意：

- GitHub Secrets 设置后无法再读回明文；它是 CI 的加密副本，不是你的主备份。
- 给 GitHub 账号开启 2FA，只给必要的仓库管理员权限；不要在 PR 的 workflow 里打印 secrets。
- 如果怀疑泄露，立即在仓库 Settings → Secrets 更新密码；私钥泄露则必须更换签名密钥（已安装用户只能卸载重装）。

### 4. 公钥证书

- 已随仓库保存为 [qingping-release-cert.pem](qingping-release-cert.pem)，可以公开。
- 发给用户核对 APK：

  ```bash
  keytool -printcert -file docs/qingping-release-cert.pem
  apksigner verify --print-certs qingping-android-v0.1.1.apk
  ```

  两者的 SHA-256 应完全一致。
- 如果以后上架 Google Play 并使用 Play App Signing，把公钥证书上传/交由 Play 托管；`.p12` 则作为 upload key 继续保密。

## 在本机使用环境变量构建（推荐）

不要再把密码写进长期保留的 `keystore.properties`。在需要构建的终端里从密码管理器取出密码临时注入，构建后清除：

```powershell
$env:QINGPING_KEYSTORE_FILE = "C:\Users\Administrator\Documents\deepseek-harness\default-workspace\qingping-signing\qingping-release.p12"
$env:QINGPING_KEYSTORE_PASSWORD = "<从密码管理器复制>"
$env:QINGPING_KEY_ALIAS = "qingping"
$env:QINGPING_KEY_PASSWORD = "<从密码管理器复制>"
Set-Location "C:\Users\Administrator\Documents\deepseek-harness\default-workspace\qingping\apps\android"
.\gradlew.bat testDebugUnitTest lintRelease assembleRelease
Remove-Item Env:QINGPING_KEYSTORE_PASSWORD, Env:QINGPING_KEY_PASSWORD
```

四个 `QINGPING_*` 环境变量优先于 `keystore.properties`；只设置其中一部分会直接报错，避免静默生成未签名包。GitHub Release 工作流也使用同一组环境变量，不再在 CI 里落盘密码文件。

仍兼容旧的 `keystore.properties`（通过 `QINGPING_KEYSTORE_PROPERTIES` 指定，或放在 `apps/android/keystore.properties`），仅建议临时使用。

## 恢复演练

每 3–6 个月，或更换电脑后，做一次恢复演练：

1. 从密码管理器/离线加密盘恢复 `.p12`，确认文件大小和文件名。
2. 运行以下命令，核对 SHA-256 指纹与本文一致：

   ```bash
   keytool -list -v -keystore qingping-release.p12 -alias qingping
   ```

3. 使用环境变量执行一次 `assembleRelease`，确认生成 `apps/android/app/build/outputs/apk/release/app-release.apk`。
4. 运行 `apksigner verify --verbose --print-certs`，确认 `Verifies` 且证书指纹正确。
5. 能完成以上步骤，才说明备份有效。

## 丢失或泄露怎么办

- **只丢密码**：签名密钥无法解密，等同于丢失私钥；已安装用户无法覆盖升级，只能换新包名或让用户卸载重装。
- **私钥泄露**：停止使用这把钥匙发布更新，生成新密钥并更换证书；通知用户卸载旧版后安装新版。
- **公钥泄露**：无影响，公钥本来就是公开的。
- **不要轮换**：仅侧载/GitHub 发布时，整个应用生命周期尽量一直用同一把私钥；只有确认泄露才更换。

## 当前机器上的材料位置

- 仓库外的 `qingping-signing/`：
  - `qingping-release.p12`（私钥库，保密）
  - `keystore.properties`（含明文密码，建议导入密码管理器后删除或移入加密容器）
  - `qingping-release-cert.pem`（公钥证书，公开）
  - `qingping-signing-backup.zip`（含私钥+明文密码的合并包，按上文处理）
- 仓库内：
  - [docs/qingping-release-cert.pem](qingping-release-cert.pem)（公开证书，可提交、可发布）
