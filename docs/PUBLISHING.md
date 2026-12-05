# 发布到 Maven Central

## 现在能用的

jar 已经挂在 [Releases](https://github.com/LeoHaoVIP/spring-mcp-compat/releases) 上，下载后装进本地仓库：

```bash
mvn install:install-file -Dfile=spring-mcp-compat-1.0.0.jar \
  -DgroupId=io.github.leohaovip -DartifactId=spring-mcp-compat \
  -Dversion=1.0.0 -Dpackaging=jar
```

内网、离线环境、私服分发都够用了。

发到 Maven Central 之后，使用方才不需要下载 jar，直接写依赖即可。

---

## 一次性准备

### 1. 注册 Central Portal

打开 <https://central.sonatype.com>，用 GitHub 账号登录。

### 2. 认领命名空间

进入 **Namespaces** → **Add Namespace** → 填 `io.github.leohaovip` → 选 GitHub 验证。

因为 groupId 是 `io.github.<你的GitHub用户名>` 形式，Portal 会直接通过 OAuth 确认仓库归属，不需要买域名、不需要 DNS TXT 记录。

如果 groupId 换成 `com.example` 这种自定义域名，就要在域名下加 TXT 记录验证。

### 3. 生成 GPG 密钥

Central 要求每个构件都有 GPG 签名。Windows 装 [Gpg4win](https://www.gpg4win.org/)，然后：

```bash
gpg --gen-key
# 选 RSA 4096，设置 passphrase

# 取密钥 ID（8 位十六进制）
gpg --list-keys --keyid-format short

# 上传公钥到公钥服务器（Central 会去校验）
gpg --keyserver keyserver.ubuntu.com --send-keys <KEY_ID>
```

### 4. 配置 `~/.m2/settings.xml`

```xml
<settings>
  <servers>
    <server>
      <id>central</id>
      <username>你的 Central Portal token 用户名</username>
      <password>你的 Central Portal token</password>
    </server>
  </servers>
</settings>
```

Token 在 Portal 的 **Account → Generate User Token** 里拿，不是登录密码。

---

## 发版

```bash
mvn -P release clean deploy
```

`release` profile 会依次做：

1. 打 `-sources.jar`
2. 打 `-javadoc.jar`（doclint 已关，中文注释不会报错）
3. 用 GPG 给所有构件签名
4. 上传到 Central Portal 并自动发布

成功后会返回一个 deployment id，Portal 界面里能看到状态从 `Publishing` 变成 `Published`。

### 发版前改版本号

```xml
<version>1.0.1</version>
```

同时改 `<scm><tag>`，打上对应的 git tag。

---

## 验证

发布后等 10~30 分钟索引同步，然后：

```bash
curl -s https://repo1.maven.org/maven2/io/github/leohaovip/spring-mcp-compat/maven-metadata.xml
```

能看到版本列表，就说明进中央仓库了。

---

## 常见失败

| 报错 | 原因 |
|---|---|
| `401 Unauthorized` | settings.xml 里用了登录密码，应该用 Portal token |
| `Invalid signature` | 公钥没上传到公钥服务器，或用的不是 Central 校验的那台 |
| `Missing: sources/javadoc` | 没带 `-P release`，profile 里才有这两个插件 |
| `Namespace not verified` | groupId 拼错，或者命名空间还没认领 |
| `Javadoc error` | 中文注释触发 doclint，`<doclint>none</doclint>` 已配 |
