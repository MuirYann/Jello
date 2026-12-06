# SigmaCN

> Minecraft 1.16.5 客户端 · 基于 Sigma 5（Jello）重基座 · 中文分支
>
> A Minecraft 1.16.5 client rebased on Sigma 5 (Jello), maintained as the CN branch.

当前版本：`5.1.0b25pre6`

SigmaCN 不是又一个从零写的客户端。它把 Sigma 5 的 Jello 界面与模块体系整体重基座到一份可编译的 1.16.5 源码树上，然后在这套基础上重写战斗、移动、背包与渲染管线。目标是三件事：**能编译、能跑、行为可预测**。

---

## 功能概览

模块按 Jello 的分类组织：

| 分类 | 内容 |
|---|---|
| Combat | KillAura（盒体攻击距离、独立扫描/穿墙距离、协议感知自动格挡）、AntiKnockBack（JumpReset / AttackReduce / Prediction）、AutoClicker、各类 Aimbot、Crystal / Anchor 相关 |
| Movement | Fly、Speed（按 Rise 6.9.5 的模式注册表重构）、BlockFly（Normal / Expand 统一脚手架）、ToGo（有界寻路，走路/搭桥/飞行分段搜索）、InvMove、Strafe、TargetStrafe、ClickTP |
| Render | TargetHUD（Normal / Simple Jello，最多六目标）、InventoryHUD、Tab 列表、HandOutline、Rain Effects、区域 HUD 模糊 |
| Player | InvManager、ChestStealer、AutoTotem、AutoArmor、Blip / Blink 等 |
| World | 地图、路径点、Disabler 系列 |
| GUI | ClickGUI、Keybind Manager、Maps、ToGo、Alt Manager、主菜单、HUD 编辑器 |

界面统一走 Jello 的动画 / 裁剪 / 不透明度继承；DPI 支持 100% / 150% / 175% / 200%，布局、鼠标命中与帧缓冲坐标共用同一缩放。

---

## 环境要求

- **JDK 17**（`maven.compiler.release=17`；用更高版本 JDK 编译也可以，但构建脚本按 17 校验）
- **Maven 3.9+**
- **IntelliJ IDEA**（推荐，仓库自带运行配置）
- **Minecraft 1.16.4 / 1.16.5 的资源文件**（材质、声音、语言）

---

## 构建

```bash
mvn -Dmaven.test.skip=true package
```

产物是 `target/sigma-jello-<version>.jar`。这是**薄 jar**，只含本项目编译结果，不含依赖。

日常改代码只需要：

```bash
mvn -Dmaven.test.skip=true compile
```

用 `-Dmaven.test.skip=true` 而不是 `-DskipTests`：后者只跳过测试执行，Surefire 插件仍会被解析，在离线环境或本地库缺件时会直接失败。

---

## 在 IDEA 里运行

1. 以 Maven 项目打开仓库，等待依赖解析与索引完成。
2. 选择仓库自带的 **Sigma Rebase** 运行配置。
3. 直接启动。

启动类 `Start` 位于 **test 源码**（`src/test/java/Start.java`），工作目录是 `run/`。所以编译时必须包含 test sources，否则运行配置会找不到主类。

如果 IDEA 报 `java: cannot find symbol` 但 Maven 能编过，通常是增量编译的输出目录与 `target/classes` 不一致：先 `Build → Rebuild Project`，仍不行就 `Maven` 面板点一次 **Reload All Maven Projects**。

---

## 打包发行版

```powershell
pwsh tools/package-release.ps1
```

脚本会：

1. `mvn -B -Dmaven.test.skip=true package` 出薄 jar（自动套用 `target/mirror-settings.xml` 镜像，没有就直连）；
2. 解析运行时 classpath，把薄 jar 与全部依赖合并成一个 fat jar，跳过签名文件、`module-info.class`、重复条目与点开头的垃圾条目；
3. 写 `Main-Class: com.mentalfrostbyte.launcher.SigmaVerifier`；
4. 生成 sha256，并把 `Sigma 5.jar` + `Sigma 5.json` 打成一个启动器可用的 zip。

合并时会把 `release/bootstrap-classes/` 下的 JelloPrelauncher 启动画面类（`info.sigmaclient.jelloprelauncher.**`）和 `logo.png` 一并注入 fat jar——`Main-Class` 里的 `SigmaVerifier` 依赖这组类显示 Bootstrap 进度窗口，缺了会报 `ClassNotFoundException` 并跳过启动画面。

参数：

| 参数 | 作用 |
|---|---|
| `-SkipBuild` | 跳过 Maven，直接用现成的薄 jar 合并 |
| `-Version 5.1.0b25pre6` | 覆盖从 `pom.xml` 读到的版本号 |
| `-OutputDir <dir>` | 改输出目录，默认 `dist/` |
| `-Settings <file>` | 指定 Maven settings，默认 `target/mirror-settings.xml` |

输出到 `dist/`：

```
dist/Sigma 5-<version>.jar       fat jar
dist/Sigma 5-<version>.sha256    校验值
dist/Sigma 5-<version>.zip       启动器包（jar + json）
```

`release/Sigma 5.json` 是版本清单模板，打包时原样塞进 zip。改启动参数、libraries 或资源索引就改这个文件。

---

## 资源目录

启动时按顺序解析资源：

1. 配置里显式指定的 `assetDirectory`；
2. 当前工作目录下的 `assets/`（正常就是 `run/assets/`）；
3. 用户目录下的 `.minecraft/assets`（Windows 先查 `%APPDATA%/.minecraft/assets`）。

选中的目录里必须有 `indexes/1.16.json`。最省事的做法是用官方启动器装一次 1.16.4 并启动一次，让它把资源下完，再把该目录指过来或复制到 `run/assets/`。

索引缺失时客户端仍能启动，但没有材质、声音和语言文件。

---

## 协议兼容

客户端固定 1.16.5，通过 Via 系列连接更高版本的服务器：

| 组件 | 版本 |
|---|---|
| ViaVersion | 5.12.3 |
| ViaBackwards | 5.12.3 |
| ViaRewind | 4.2.0 |
| ViaAprilFools | 4.2.4 |
| ViaLegacy | 3.1.0 |

每条连接单独锁定目标协议，真实输入、水平碰撞标记与 tick 结束包都和原版 tick 对齐。1.18+ 目标启用了扩展高度世界处理，保留额外区块段与光照，世界与渲染边界扩展到 Y −64 ~ 319。

---

## 目录结构

```
src/main/java/
  com/mentalfrostbyte/     客户端本体（module / gui / managers / util）
  net/minecraft/           1.16.5 源码树（含少量兼容补丁）
  team/sdhq/eventBus/      事件总线
  de/florianmichael/       ViaMCP 桥接
src/main/resources/        资源与配置
src/test/java/             启动类与独立回归检查
tools/                     打包脚本
dist/                      发行产物（不进版本库）
release/                   版本清单模板
```

---

## 回归检查

`src/test/java` 下有一批独立检查（`main` 方法 + 断言，不走 JUnit），覆盖战斗时序、背包策略、BlockFly 包序、DPI 缩放、HUD 模糊、Via 桥接等。用法与覆盖范围见 [`src/test/README.md`](src/test/README.md)。它们不会在 `mvn test` 里自动跑，需要手动执行。

---

## 贡献者

- [DataModel](https://github.com/DataM0del/)
- [Mark](https://github.com/MarkGG8181)
- [Away](https://github.com/AwayXD)
- [Gato](https://github.com/gatov2)
- [lamzvam](https://github.com/lamzvam)
- [Graph](https://github.com/ccfeeX)
- [StormingMoon](https://github.com/StormingMoon)
- [Richy](https://github.com/richylotl)

---

## 许可与声明

代码按 [LICENSE](LICENSE) 授权：仅限个人、非商业用途的使用、运行与修改。

本项目与 Mojang Studios、Microsoft 无关联，也未获其认可或赞助。Minecraft 是其各自权利人的商标。请使用你本人合法持有的游戏副本。
