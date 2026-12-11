# VIA 移动与发包修复

本轮修复应用于当前 `sigmarebase`（原生 Minecraft 1.16.4/协议 754）。主要参照 Sigma 改版的移动分支，并借用 Boop Via 整理包的连接级原生输入与真实 tick 边界设计。两个参考目录保持只读；保留当前工作区已有的 UI、战斗等改动。

## 来源与适配边界

- Sigma：`E:/OntherFiles/Developer Client/SigmaClient-main`，重点是 `ClientPlayerEntity`、`ModernMovementPhysics`、现代输入与移动标记。
- Boop：`E:/OntherFiles/Developer Client/Boop-Via-2026-11-29`，重点是 `ViaNativePlayerState`、平台 tick 和移动包回归。
- 当前项目继续使用原有 ViaVersion/ViaBackwards 5.9.1-SNAPSHOT，不直接替换成 Boop 的 5.12.3。
- Boop 的原生 1.8 包 ID、native-version 判断和仅针对 26.3 的单 tick 位置包限制不适用于当前依赖，未硬编码进 754 链路。

## 本轮修复

1. **连接隔离。** 创建连接时固定目标协议，Via 握手与本地移动预测使用同一快照；现代输入与碰撞状态保存在该连接自己的 UserConnection 上，不借用全局连接列表中的其他连接。
2. **真实输入。** 补齐输入类的前后左右布尔字段；现代 PLAYER_INPUT 保留相反方向同时按下、跳跃、空中潜行与冲刺键。只在输入变化或必要重同步时发送，不再让代理根据位移猜测步行按键。
3. **真实 tick。** ViaBackwards 的 PlayerPacketsTickTask 随 Minecraft 真正的 tick 末尾运行，通过同一 Netty 事件循环排在 input 和 movement 之后；停止独立的 50 ms 定时器对原生 tick 的穿插。骑乘仍使用原有车辆输入转换。
4. **水平碰撞。** 每个原生移动包携带创建时的本地碰撞快照；Via 完成转换后只修改现代移动 flags 的 bit 1。原生 754 仍编码 onGround 布尔值，传送确认和其他包不被当作移动标记处理。转换取消或异常也会清理快照。
5. **位置和转头。** 不再在首 tick 仅写本地历史后直接返回。重复转头保留移动边界和 onGround；legacy 心跳补位置时保留同包新 yaw/pitch，并使用最后实际发出的坐标。历史在 Netty 写入顺序内维护，传送、换玩家与重连重置，下坐骑后重建步行位置基线。
6. **本地移动预测。** 按 Sigma 的版本分支补齐输入归一化、速度残量阈值、步进碰撞和现代冲刺判断；补上 Sigma 只有字段、缺少实际赋值的轻微水平碰撞判定。
7. **配置阶段。** 双方未处于 PLAY 时暂停原生移动/input/tick end，回到 PLAY 后重新同步输入与位置；正常移动保持 EventMotion pre → 发包 → post。
8. **换玩家的空输入。** 新玩家对象接管连接时强制同步一次输入，包括 EMPTY；修复旧玩家按键非零、新玩家为空时漏发释放，导致服务器继续保留旧按键的情况。
9. **碰撞移植补齐。** ≤1.13.2 的普通水平碰撞同样固定按 X → Z 顺序解析；现代步进读取完整的体素 Y 坐标平面，避免合并碰撞箱丢失内部候选高度。旧版游泳物理、入服和传送计时也使用当前连接的目标协议快照。

## 验证入口

使用 JDK 17。测试是独立 `main`，需要明确运行，Maven Surefire 不会自动执行：

```powershell
$env:JAVA_HOME = 'E:\Development Environment\Java SE Development Kit\jdk-17.0.12'
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$maven = 'C:\Users\Tenyze\.sigma-tools\apache-maven-3.9.9\bin\mvn.cmd'
& $maven -o -DskipTests test-compile
& $maven -o org.apache.maven.plugins:maven-dependency-plugin:3.6.1:build-classpath '-Dmdep.outputFile=target/via-classpath.txt' '-Dmdep.includeScope=test'
$deps = [System.IO.File]::ReadAllText((Join-Path $PWD 'target/via-classpath.txt')).Trim()
$cp = "target/test-classes;target/classes;$deps"
java -cp $cp net.minecraft.network.MovementPacketStreamCheck
java -cp $cp de.florianmichael.viamcp.fixes.ViaMovementBridgeCheck
java -cp $cp net.minecraft.entity.ModernMovementPhysicsMathTest
java -cp $cp com.mentalfrostbyte.jello.module.impl.combat.killaura.AutoBlockOrderGateTest
```

- `MovementPacketStreamCheck`：真实序列化验证重复转头与落地状态、补位置保留转头、连接隔离/重置、骑乘 sentinel、原生布尔编码。
- `ViaMovementBridgeCheck`：使用真实 754 → 现代 Via 协议路径、生产 codec 和平台 tick，检查输入/移动/END 顺序、四种移动包、碰撞位、取消清理、配置恢复、骑乘切换和换玩家后的空输入释放；禁止测试进程建立网络连接。
- `ModernMovementPhysicsMathTest`：验证速度阈值、输入归一化、轻微碰撞角度、完整体素步进平面，以及 1.8、1.12.2、1.13.2、1.14、原生 1.16.4、1.21.5 的墙角碰撞轴顺序。
- `AutoBlockOrderGateTest`：验证格挡/释放/攻击动作等待各自的移动边界，并检查边界重置。

## 最终验证结果

2026-12-04（America/New_York），使用本机 Oracle JDK 17.0.12 与 Maven 3.9.9：

- `mvn -o -DskipTests test-compile`：**BUILD SUCCESS**，全量编译 4963 个生产源文件、7 个测试源文件，耗时 2 分 24 秒。构建日志：[via-final-build.log](target/via-final-build.log)。
- 实际协议回放覆盖原生 754 → 1.21.2/1.21.3、1.21.4、1.21.5，以及当前依赖支持的最新目标 26.1–26.1.2。
- 新增的换玩家 EMPTY 释放用例和体素内部平面用例，均先在原逻辑下复现断言失败，再在修复后通过。
- `git diff --check`：通过。

| 验证程序 | 最终结果 |
| --- | --- |
| `MovementPacketStreamCheck` | 248 项检查通过 |
| `ViaMovementBridgeCheck` | 343 项断言通过 |
| `ModernMovementPhysicsMathTest` | PASS |
| `AutoBlockOrderGateTest` | PASS |
| `CombatTimingCheck` | 352030 项断言通过 |
| `DpiScaleTest` | 6357 项断言通过 |

构建中的弃用/未检查类型警告未阻断编译；Via 回放使用的 SecurityManager 会在 JDK 17 上发出弃用提示。测试过程未建立服务器连接或启动 Minecraft/OpenGL。

离线包回归不等于实际服务器联机验证；服务器插件、纠正包时序和实战模块组合仍需在对应协议下实测。
