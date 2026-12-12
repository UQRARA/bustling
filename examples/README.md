# 自定义皮肤包 · Skin packs

[返回使用指南](../docs/guide.md) · [完整皮肤示例](canal_market/pack.json) · [分层示例](../resources/assets/bustling/skin_packs/medieval_townsfolk/pack.json)

## 导入示例

1. 将整个 [canal_market](canal_market) 文件夹放到 `config/bustling/skin-packs/` 下。检查路径应为 `config/bustling/skin-packs/canal_market/pack.json`。
2. 对人流使用对象编辑器，切换至「实体模式」→「皮肤包」→「重载本地」，选择「运河市集」。
3. 在对象列表中调整这个包占整组人流的比例。包内三张皮肤的权重为 5、3、2，长期平均约为 50%、30%、20%。人数很少时会有随机差异。

服务端使用相同目录。放入后重启服务器，安装模组的客户端会在加入时接收服务端包。同 ID 的服务端包优先。本地独有的包只在安装它的客户端可见，缺少对应包时使用默认外观。

## 创建皮肤包

复制示例并更换目录名。目录名就是包 ID，使用小写英文字母、数字、下划线和连字符，以字母或数字开头，最多 48 个字符。用 UTF-8 保存 `pack.json`，填写 `name` 和 `description`，再选一种索引格式。

| 格式 | 文件位置 | 索引规则 |
| --- | --- | --- |
| 完整皮肤 | `textures/` | 在 `skins` 中填写 `texture`、`model` 和 `weight`。宽臂用 `wide`，窄臂用 `slim`。 |
| A/B 分层 | `a/` 存底皮，`b/` 存服装 | 在 `steve` 或 `alex` 下分别列出 `a` 和 `b`。每项填写 `texture` 与 `weight`。只在同一模型内组合，服装未覆盖处保留透明。 |

贴图使用 64×64 PNG，支持帽子和外套等外层。文件名请用小写英文、数字、点、下划线或连字符，以字母或数字开头。权重为 1 至 10000 的整数。分层组合的相对权重由两层权重相乘得到。每包最多 32 种最终外观，例如宽臂 3 张底皮配 5 套服装、窄臂同样配置，共 30 种。

## English

Copy the entire `canal_market` folder to `config/bustling/skin-packs/`. In the Object Editor, open **Entity Models → Skin Packs**, reload local packs and select **Canal Market**. A server loads the same directory on startup and sends packs to modded clients when they join. Server packs take priority over local packs with the same ID.

Use 64×64 PNGs. Choose either complete skins in `textures/` with `wide` or `slim` arms, or separate bases in `a/` and outfits in `b/`. Layered packs pair bases and outfits within each arm type. The limit is 32 resulting appearances per pack. Weights control relative frequency within the pack. The Object Editor controls the pack's share of the crowd.
