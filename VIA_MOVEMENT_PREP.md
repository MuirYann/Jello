# VIA 与移动系统修复准备

> 历史准备记录。后续实际修复、移植边界与验证入口见 [VIA_MOVEMENT_FIX.md](VIA_MOVEMENT_FIX.md)。

> 本文只记录现状、边界和后续修复切入点；本轮不改变 VIA 协议或移动行为。

## 1. 协议与初始化链

- 客户端原生版本是 Minecraft 1.16.4，协议号 754。
- `Minecraft` 构造完成后调用 `ViaMCP.create()`；`ViaMCP` 创建 `ViaLoadingBase`，原生协议设置为 754。
- `ViaLoadingBase` 默认装载 ViaVersion、ViaBackwards、ViaRewind、ViaLegacy，并通过 `VLBPipeline` 将 Via 编解码器插入 Netty 的 `decoder`/`encoder` 前。
- 收到压缩事件后，`VLBPipeline` 会把 Via 编解码器移动到压缩处理器之后，避免压缩前后顺序错误。
- `MCPVLBPipeline` 使用 Minecraft Netty 的固定处理器名：`decoder`、`encoder`、`decompress`、`compress`。

## 2. 当前自定义协议修复

`ViaMCP` 当前包含三类定制逻辑：

1. 1.8 `USE_ITEM_ON` 的服务端包重写：根据 face=255 区分 `USE_ITEM` 与 `USE_ITEM_ON`。
2. 1.17 ↔ 1.16.4 的容器确认/乒乓包映射。
3. 目标版本为 1.21.4+ 时，向配置阶段发送 vanilla brand 与 client information，用于登录兼容。

`VLBWindowClickProvider` 当前明确关闭点击延迟/预点击物品栈替换；后续修复容器同步时不能直接恢复队列，否则会改变窗口点击与移动/快捷栏包的顺序。

## 3. 移动事件链

- `ClientPlayerEntity.onUpdateWalkingPlayer()` 创建并发送 `EventMotion`（pre），随后根据事件值选择位置、旋转、位置+旋转或仅 on-ground 包。
- 目标版本 ≤ 1.8 时始终保留地面状态包路径；目标版本 ≥ 1.18.2 时位置变化阈值更小。
- 服务器位置纠正通过 `SPlayerPositionLookPacket` 进入 `EventReceivePacket`；`Speed` 等模块会用它作为 lag-back 触发条件。
- `ClientPlayerEntity.move()` 先发 `EventMove`，事件可改写向量或取消移动。
- `livingTick()` 中对游泳、减速、冲刺、跳跃、飞行及 1.8 legacy movement 做了目标版本分支。
- `EventMotion` 的 post 回调会更新旋转历史；任何未来的包重排或事件修改都必须保持 pre → 发包 → post 的顺序。

## 4. 后续修复优先级

1. 在不同目标协议（1.8、1.12、1.16.4、1.20+）下记录移动包序列和服务器纠正包，建立可复现用例。
2. 检查 Via 编解码器在压缩启用/禁用、登录/配置/游戏状态切换时的 pipeline 顺序和 UserConnection 状态。
3. 将 lag-back 处理从各模块的重复逻辑抽为统一的服务器纠正状态，避免 Speed/Fly/BlockFly 等模块相互覆盖。
4. 检查 1.8 兼容分支的 sprint、sneak、attack order、use-item、窗口点击和 on-ground 包是否满足对应服务端期望。
5. 对目标版本热切换增加状态清理：目标协议、UserConnection、移动历史值和待处理包不能跨连接复用。

## 5. 本轮结论

本轮只完成阅读与准备，不修改上述 VIA 或移动包行为。真正修复前需要先补充按目标协议分类的日志/回归场景，避免把 UI 修复与协议行为改动混在一起。
