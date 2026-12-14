# 结构与人流布局

[使用手册](../README.md) · [布局编辑](layouts.md) · [存档与备份](guide.md#联机与备份)

## 用结构方块搬运布局

在装有 Bustling 的服务端用结构方块保存建筑。选择框包含的完整路径、区域、信息点和扩散装置会一起导出。经过选择框边缘的路径或区域，只有所有控制节点都在框内才会被收录。

保存后，原版模板和布局分别位于存档的同一目录 `generated/<命名空间>/structures/`。例如保存 `town:square` 会得到 `square.nbt` 和 `square.bustling.json`。移到另一个存档时，把两份文件放进相同的命名空间目录，再用结构方块加载。`/place template` 也能放置这套模板。

布局的坐标相对选择框原点保存。原版模板的旋转和镜像也会应用到布局。相同模板在相同位置和朝向重复加载时，已有布局会保留。扩散装置需要模板在对应位置实际放下刷怪笼。导出的配套文件记录了原版模板的校验值，两份文件须配对使用。

## 用数据包登记自然生成的人流

将 `square.bustling.json` 复制为数据包里的 `data/town/bustling/structures/square.json`，就为原版模板 ID `town:square` 登记了布局。这个模板每次在野外生成时，布局会跟随模板的位置、旋转和镜像。适用于村庄房屋等由模板组成的结构。

整座结构也可按结构注册 ID 登记。比如 `data/minecraft/bustling/structure_starts/desert_pyramid.json` 对应 `minecraft:desert_pyramid`。这种布局以第一个结构部件包围盒的最小坐标为原点，沿世界坐标轴布置。需要精确跟随建筑朝向时，请用上面的模板登记方式。

下面是一份版本为 `1` 的布局文件。坐标依次为 X、Y、Z，都相对原点。

```json
{
  "version": 1,
  "layouts": [
    {
      "type": "path",
      "path": [[1.5, 1, 2.5], [9.5, 1, 2.5]],
      "width": 3,
      "count": 12
    },
    {
      "type": "point",
      "a": [6.5, 1, 2.5],
      "pointType": "interest",
      "pointWeight": 0.65,
      "pointRadius": 8
    }
  ]
}
```

数据包放在服务端，`/reload` 后对后续放置和生成生效。结构产生的布局保存在当前世界的 `data/bustling.json` 和编辑日志中。行人的实时位置由当前计算模式决定。
