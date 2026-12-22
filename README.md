# HorizonClear

HorizonClear 是面向 Minecraft 1.7.10 / GTNH 服务端的独立服务端治理插件，整合实体清理、垃圾清理与回收、刷怪治理、高频红石检测及跨服通知，可替代旧版 NeverLag 与 clearItem 的常用运维功能。

## 功能

- **生物清理**：定时／手动清理敌对、友好、中立生物；支持 Boss、命名、精英、自动命名、驯养、NPC／MyPet、Thaumcraft 傀儡等保护；中文清理简报。
- **掉落物清理**：按周期或手动清扫已加载区块的地面物品，支持最短存活时间 MinAge、类型保护、只读预览与批次预算。
- **回收箱**：公共垃圾箱以原生物品 NBT 分页快照持久保存，只异步重写发生变化的页，支持分页取回；私人垃圾箱用于暂存，关闭或正常停服时结算到公共箱。
- **密集掉落物**：以区块为单位记录估算值，达到阈值后复核真实数量并提醒管理员；可选自动清理。
- **刷怪治理**：自然生成拦截、按生物类别／名称限流，以及可选的原版刷怪概率控制。
- **高频红石**：原版红石、ProjectRed 线缆、可选逻辑门检测、延迟没收与受控爆炸；支持本地公告与可选跨服通知。
- **防护与运维**：迁入的防崩／防复制模块、ProtocolLib 物品 NBT 检查、管理员 GC 指令等。

## 命令

主命令为 `/hclear`（别名 `/horizonclear`），管理命令需 OP 或 `horizonclear.admin` 权限。

| 命令 | 作用 |
| --- | --- |
| `/hclear status` | 查看清理、密集检测、垃圾箱与内存概况 |
| `/hclear mobs now|all|key [实体ID]` | 执行生物清理 |
| `/hclear items preview` | 只读预览符合条件的掉落物 |
| `/hclear items now` | 执行一次掉落物清理 |
| `/hclear bin public` | 打开公共垃圾箱 |
| `/hclear bin private` | 打开私人暂存箱 |
| `/hclear dense status|tp|purge` | 查看／处理密集掉落热点 |
| `/hclear gc` | 管理员手动请求 JVM 垃圾回收并报告已用堆估算 |
| `/hclear reload` | 重载可用配置 |

## 配置

插件首次启动会在自身的插件数据目录生成配置：

- `config.yml`：高频红石、上游防护模块开关。
- `mobclear.yml`：生物清理周期、类别、保护名单和消息。
- `spawnblock.yml`：生成原因过滤、禁止生成名单与数量限制。
- `items.yml`：垃圾清理、密集掉落与公共箱容量。
- `binstore.yml`：公共垃圾箱的持久化数据，由插件自动维护。

自动清理、红石没收和爆炸默认保守；请在了解规则后逐步启用。防丢弃和共享空间不包含在本插件中。

## 构建

需要 JDK 8、Maven 3，以及目标 GTNH 1.7.10 服务端的 Crucible API 与 ProtocolLib API。将依赖安装到本地 Maven 仓库后执行 `mvn package`，产物位于 `target/HorizonClear.jar`。ProtocolLib 为软依赖：缺少时仅物品 NBT 检查不可用。

## 许可

本项目沿用 GPL-3.0，详见 [LICENSE](LICENSE)。部分领域规则迁自已采用 GPL-3.0 的 NeverLag，并保留相应许可与署名。
