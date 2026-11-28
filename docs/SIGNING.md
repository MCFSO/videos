# 提交签名

本仓库的 **Git 提交和标签**用 GPG 签名，证明“这个改动是谁推的”。
（jar 本身不做签名：Fabric / NeoForge 都不校验 jar 签名，玩家真正需要的是提交可追溯。）

| 项 | 值 |
| --- | --- |
| 算法 | ed25519 |
| 指纹 | `FE2E ACB4 AC60 D93E 255E  E1E8 84AC C785 5B7F 5D1D` |
| UID | `YG <1400619125@qq.com>` |
| 公钥文件 | [`docs/keys/signing-key.asc`](keys/signing-key.asc) |
| 有效期 | 不过期（无口令，仅用于本机 CI/开发机签名） |

---

## 校验提交

```bash
git clone https://github.com/MCFSO/videos.git
cd videos

# 导入公钥
gpg --import docs/keys/signing-key.asc

# 逐个提交看签名
git log --show-signature -5

# 只看结论：G = Good，N = 没签名，B = 签名损坏
git log --format="%h %G? %s" -10

# 标签
git verify-tag v1.0.0
```

---

## 在别的机器上继续签名

```bash
# 1. 生成一把自己的 ed25519 签名密钥（无口令，适合无人值守）
gpg --batch --passphrase "" --quick-generate-key "YG <1400619125@qq.com>" ed25519 sign 0

# 2. 取指纹
gpg --list-secret-keys --keyid-format LONG

# 3. 让 git 用它
git config user.signingkey <指纹>
git config user.name "YG"
git config user.email "1400619125@qq.com"
git config commit.gpgsign true
git config tag.gpgsign true

# 4. 导出公钥，替换 docs/keys/signing-key.asc 后提交
gpg --armor --export <指纹> > docs/keys/signing-key.asc
```

> 带口令的密钥在无 TTY 的环境（CI、脚本、远程 shell）里会直接失败：
> `gpg: signing failed: Timeout?`。要么用无口令密钥，要么
> `gpg --batch --pinentry-mode loopback --passphrase-file ... `。

---

## GitHub 上的 Verified 徽章

签名只有在“公钥挂在 GitHub 账号上”时才显示 **Verified**：

1. 打开 <https://github.com/settings/gpg/new>
2. Title 随便填，Key 里粘贴 `docs/keys/signing-key.asc` 全文
3. 保存后，用这把密钥签的提交就会出现绿色 `Verified`

（`gh` 的 token 要有 `admin:gpg_key` 才能用 API 自动上传，当前没用这个 scope，所以是手动粘一次。）

---

## 现在的状态

```
a79ce09 G CI 多平台矩阵：五个平台各编一份精简 FFmpeg，全塞进同一个 jar
6d4265a G 签名：提交/标签改用 ed25519 GPG 公钥
782371e N ci: setup-java v5、收敛 msys2 弃用告警      ← 配好密钥前的最后一个提交
deff20a G / videosrv 对所有玩家开放；删掉 tools/dist
```

`v1.0.0` 是签名标签（`git tag -s`）。
