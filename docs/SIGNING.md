# 签名与校验

本项目有两层签名：**Git 提交/标签**（证明是谁写的）和 **Release 产物**（证明 jar 是 CI 编的、没被改过）。

---

## 1. Git 提交与标签

提交和标签用 GPG 签名，公钥在 [`docs/keys/signing-key.asc`](keys/signing-key.asc)。

| 项 | 值 |
| --- | --- |
| 算法 | ed25519 |
| 指纹 | `FE2E ACB4 AC60 D93E 255E  E1E8 84AC C785 5B7F 5D1D` |
| UID | `YG <1400619125@qq.com>` |
| 有效期 | 不过期 |

本地校验：

```bash
git -C videos log --show-signature -3        # 每个提交都应显示 Good signature
git -C videos verify-tag v1.0.0              # 标签签名
```

想让 GitHub 上显示 **Verified** 徽章：把 `docs/keys/signing-key.asc` 的内容贴到
<https://github.com/settings/gpg/new>（Key 框里直接粘贴 `-----BEGIN PGP PUBLIC KEY BLOCK-----` 那一整段）。

---

## 2. Release 产物

每次 CI 会给 jar 打两样东西，随 Release 一起发布：

| 文件 | 是什么 | 怎么验 |
| --- | --- | --- |
| `videos-fabric-1.0.0.jar` | 唯一的产物（DLL 在里面） | — |
| `videos-fabric-1.0.0.jar.sha256` | SHA-256 | `sha256sum -c *.sha256` |
| `videos-fabric-1.0.0.jar.sig` | Sigstore **cosign keyless** 签名 | `cosign verify-blob …` |
| `videos-fabric-1.0.0.jar.pem` | 上面签名的短期证书（绑定 GitHub OIDC 身份） | 同上 |

```bash
# GitHub 构建证明（推荐，不用装 cosign）
gh attestation verify videos-fabric-1.0.0.jar --repo MCFSO/videos

# Sigstore 无密钥签名
cosign verify-blob videos-fabric-1.0.0.jar \
  --signature videos-fabric-1.0.0.jar.sig \
  --certificate videos-fabric-1.0.0.jar.pem \
  --certificate-identity-regexp "https://github.com/MCFSO/videos/.*" \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com
```

两者都通过 = 这个 jar 确实由 `MCFSO/videos` 的 GitHub Actions 从这份源码构建，且内容没被改过。

---

## 3. 为什么没有传统 JAR 签名（jarsigner）

Minecraft 的 Fabric / NeoForge 加载器**都不校验 jar 签名**，签了也不影响加载，
反而会让“改一行配置就要重签”变麻烦。对玩家真正有意义的是**产物来源可验证**，
所以用的是 Sigstore + GitHub 证明，而不是自签名的 `jarsigner`。

---

## 4. CI 里对应的步骤

`.github/workflows/build.yml` 的 `jar` job：

```yaml
permissions:
  contents: write
  id-token: write       # cosign keyless 的 OIDC 令牌
  attestations: write   # 构建证明

steps:
  - sigstore/cosign-installer@v3        # 装 cosign
  - cosign sign-blob --yes <jar> …      # 产出 .sig / .pem，并在 CI 里自验一遍
  - actions/attest-build-provenance@v2  # 产出 GitHub 构建证明
  - softprops/action-gh-release@v2      # jar + .sig + .pem + .sha256 一起挂到 Release
```
