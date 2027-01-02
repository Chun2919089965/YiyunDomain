# 界面与语言定制

[配置指南](CONFIGURATION.md) · [命令](COMMANDS.md) · [内置页面](../yiyundomain-paper/src/main/resources/ui) · [附属接入](api/integration.md)

| 想调整的内容 | 对应章节 |
| --- | --- |
| 授权、管理和左右键操作 | [成员与授权](#成员与授权) · [管理面板](#管理面板) · [快捷操作](#默认快捷操作) |
| 从旧菜单升级 | [文件清单](#更新旧版菜单) · [完整升级流程](UPGRADE.md#升级窗口) |
| 布局、按钮、Lore 与变量 | [箱子菜单](#箱子菜单-v1) · [原生对话框](#原生对话框-v1) · [变量与扩展](#变量和扩展按钮) |
| 更换文字或翻译 | [模板示例](#文案与模板) · [多语言](#多语言与非界面消息) |

## 成员与授权

没有领地、成员关系或个人角色册的普通玩家会先看到圈地引导，点击“更多功能”展开团队、分组和授权入口。旧布局没有 `expand` 时继续显示全部入口。主菜单和创建页面的工具图标跟随圈地工具设置。添加成员和快速授权展示破坏、容器等明确授予的能力；管理能力提示只针对直接成员。最终判定请用权限模拟核对。

主菜单第二排可直接进入“领地分组”“成员与授权”“玩家团队”。成员与授权页也能进入分组和团队。名称规则、剩余额度和授权影响在操作处展示，不再单设帮助页；聊天命令指南使用 `/yd help`。箱子与对话框共用以下操作：

| 页面 ID | 用途 |
|---|---|
| `access` | 授权中心。直接成员和管理权限独立于快速授权。 |
| `teams` | 维护玩家名单。点击创建后命名，可选初始成员和时长。 |
| `groups` | 整理领地。可先建空分组；在单块领地的“所属分组”中可多选、确认并一并保存。 |
| `grant` | 选对象 → 选范围 → 选角色或单项 → 选时限 → 确认。选“全部”不包含未来领地。 |
| `grants` | 已有授权、按领地查询、撤销前选择受影响的地和玩家。 |
| `simulation` | 领主查自己的非出租领地；管理员按辖区查询。可按名称或权限键搜索；结果不含管理员绕过。 |
| `templates` | 内置模板和我的模板；复制不会建立持续关系。 |

## 管理面板

`admin` 是六行管理面板。`admin_health`、`admin_finance`、`admin_backups` 分别显示健康检查、待核对流水和本地备份，`admin_details` 展示单项详情。`bypass` 显示 `rules/access.yml` 配置的快捷方案，`bypass_custom` 用染料多选类别。修改快捷方案时可用 `icon`、`order`、`description` 调整外观与顺序。操作和权限见[管理与诊断](COMMANDS.md#管理与诊断)。

### 更新旧版菜单

> [!WARNING]
> **仅适用于仍在使用早期候选版菜单的服务器。** 三种旧对话框在中英文各有一份。直接换包会提示 6 个文件有错误，相关页面临时使用内置布局。领地保护仍然生效，不需要重建数据库。已使用正式版菜单的服务器无需重置页面。

按下面的顺序核对。**无需重置整个 `ui/`**，也不要只检查当前显示的语言。

1. 停服并完整备份。检查 `ui/chest/`、`ui/dialog/` 和 `ui/locales/en_US/` 下对应的 `chest/`、`dialog/`。只处理已经存在的文件。
2. **没有定制**：将下表的八个变更页面移到插件目录外，保留原目录层次，启动时由插件补齐。**有定制**：对照新版[箱子布局](../yiyundomain-paper/src/main/resources/ui/chest)、[对话框布局](../yiyundomain-paper/src/main/resources/ui/dialog)和[英文布局](../yiyundomain-paper/src/main/resources/ui/locales/en_US)合并控件、变量与动作，保留自己的槽位和风格。
3. 启动后执行 `/yd ui check`，确认没有错误，再分别打开两套界面，检查管理入口、区域改名和个人设置。若在线修正了文件，先用 `/yd ui reload` 重新加载再检查。

| 页面 | 文件 | 核对内容 |
| --- | --- | --- |
| 管理入口 | `admin.yml`、`bypass.yml`、`confirm.yml` | 入口、预设和确认按钮。旧首页的 `newer`、`older` 已移到对账页 |
| 区域与显示 | `create.yml`、`regions.yml`、`preferences.yml` | 世界选区入口、操作提示、悬浮文字偏好 |
| 操作记录 | `history.yml`、`invoices.yml` | 区域改名与费用记录的显示 |
| 新页面 | `admin_health.yml`、`admin_finance.yml`、`admin_backups.yml`、`admin_details.yml`、`bypass_custom.yml` | 确认新页面可打开，检查返回和翻页操作 |

自定义对话框报错时，按提示中的字段定位。下列改动同时适用于 `ui/dialog/` 与 `ui/locales/en_US/dialog/`：

| 文件 | 常见报错 | 核对方法 |
| --- | --- | --- |
| `admin.yml` | `buttons.newer` 未知 | 对照新版移除旧首页的 `newer`、`older`，分页在 `admin_finance.yml` 中处理 |
| `preferences.yml` | 缺少 `inputs.labels` | 合并新版的悬浮文字选择项，类型为 `CHOICE` |
| `regions.yml` | `inputs.name` 未知 | 移除旧的区域名输入项，保留 `inputs.source`。改名现在打开独立输入框 |

如有自定义绕过方案，另按需合并 `rules/access.yml` 中的图标和排序。不要删除 `data/`。

## 箱子菜单 V1

### 默认快捷操作

| 按钮 | 左键 | 右键 |
|---|---|---|
| 我的领地、附近领地 | 查看列表 | 已加入的领地、脚下的领地 |
| 玩家团队、领地分组 | 管理名单或分组 | 创建团队或分组 |
| 成员与授权、消息中心 | 打开授权中心或收件箱 | 快速授权、仅看待办（不标记其他消息为已读） |
| 领地市场 | 出售市场；只启用出租时打开租赁市场 | 同时启用两种交易时打开租赁市场 |
| 我的领地列表、附近列表 | 领地详情 | 传送、显示边界；收费或跨服传送先确认 |
| 成员管理、成员头像 | 成员列表、成员详情 | 添加成员、个人权限 |
| 权限管理 | 访客权限 | 环境权限 |
| 搜索框 | 输入或修改关键词 | 清除搜索，保留其他筛选和已勾选项 |
| 已有授权 | 查看详情 | 进入撤销预览，涉及多块领地时先选范围；不会立即撤销 |
| 团队成员头像 | 按顶部选择的有效期修改时限 | 移出团队；两项都要确认 |
| 团队信息 | 查看单块领地角色 | 重命名团队 |
| 团队快速授权 / 授权记录 | 快速授权 / 生效中的记录 | 单块领地角色 / 全部记录 |
| 多选页的玩家或领地 | 选中或取消 | 只看详情，不改变选择 |
| 成员有效期 / 自定义授权时长 | 下一档 | 上一档；`Shift + 左键` 输入时长 |
| 调整范围、子领地 | 编辑范围、查看子领地 | 区域管理、创建子领地 |
| 区域详情的羽毛 | 输入并保存区域名 | 清除区域名，恢复编号显示 |
| 更多设置、租约 | 设置或租约详情 | 变更历史、合约账单 |
| 市场挂牌 | 查看报价或管理自己的挂牌 | 领地详情 |
| 返回、上一页、下一页 | 常规导航 | 主菜单、当前列表首页或末页 |

操作随身份、额度和功能开关变化，以物品提示为准。编辑或确认流程保留原返回逻辑。翻页只处理当前列表，合约账单的较早、较新批次仍单独读取。原生对话框沿用原有按钮。

权限分类逐项列出 ✔ 允许、✘ 拒绝，末尾汇总数量。领地内显示最终生效结果，包含角色和继承规则；编辑独立角色时，没有具体领地的项目标为灰色继承。`rules/flags/settings.yml` 的 `flag-display: STATE` 让单项权限使用黄绿、红、灰染料，锁定项用黑色染料。单项说明分开展示设置值和生效结果，左、右键按提示切换，`Shift+左键` 恢复默认。

「移动」下的「飞行」只占一格，分类预览和自定义计数也只算一项。编辑页的染料表示本级选择，实际效果另列；自查页只显示最终结果。红色 `deny` 禁止飞行，黄色 `existing` 仅放行已有能力，黄绿色 `allow` 在领地内临时授予飞行，灰色 `inherit` 继承上级。角色不能额外授飞。自定义菜单请使用 `flag_movement.fly`，不再单独生成 `flag_movement.grant_flight`。底层两项权限的默认值、锁定和管理范围见[配置说明](CONFIGURATION.md)。

快速授权和权限申请按分类浏览，单项图标来自 `rules/flags/`。在权限选择页输入中文、英文、分类名或标识（如 `container.chest`）可跨分类搜索。申请只提交点选的单项，同一领地有待处理的权限申请时不可重复提交。已有授权可以筛选永久、限时、24 小时内到期或已过期。分组编辑支持选中状态筛选和本页批选，切换搜索和翻页不丢失选择。对话框用搜索和清除按钮，团队成员操作可在下拉框中切换。

金锄查看他人的领地时，访客和普通成员可打开“我在此处的权限”，只显示自己的生效结果，不能切换玩家或查看判定来源。交易、退出和租约入口按身份与实际状态出现。`ui/chest/domain.yml` 的 `center-rows` 列表指定从 1 开始的行号，默认第 2～5 行；每行内部七格仅包含 1～4 个可见按钮时，按原顺序居中，边框、信息和导航不参与移动。删除该项可使用固定槽位。

### 六行创建与批量选择

创建团队、分组、角色、重命名团队和保存模板的默认箱子均为六行。顶部说明用途，中间编辑，`40` 号格预览，`46` 返回，`49` 提交。灰色染料会说明不能提交的原因。团队和分组只需名称；空团队不授予任何领地权限。角色图标默认随基础角色，选图标后可恢复默认。

初始成员和领地在独立的六行列表中选择。搜索、筛选和翻页都保留勾选，绿色 ✔ 和附魔光效表示已选。`47` 选中本页、`51` 取消本页，`49` 确认后才会更新创建草稿，`46` 放弃本次操作。已有团队批量添加玩家时还有一次授权影响确认；已有分组编辑后仍需保存。搜索玩家名可找到服务器认识的离线玩家。

成员有效期默认提供永久、30 分钟、1 小时、6 小时、1 天、7 天和 30 天，按服务器与档案限制过滤。允许自定义时可输入分钟数或 `30m`、`2h`、`7d`，不接受非整分钟。原生对话框直接填写，`0` 表示永久（须允许）。关闭自定义时只使用服主配置的可用选项。

### 自定义布局

箱子也可按阶段设 `variants`，如 `teams.yml` 中的 `variants.create.items` 和 `variants.picker.items`。阶段未写 `items` 时沿用根布局，写出时整块替换；`size` 和 `layout` 都未写时继承根布局的尺寸，`frame`、`title`、`hidden`、`center-rows` 可单独覆盖。所有阶段共用根节点 `texts`。用 `/yd ui preview teams chest create`、`/yd ui preview groups chest picker` 检查布局，`/yd ui inspect teams chest` 查看阶段列表。

插件不会自动覆盖已有布局。每页一个文件，`items` 中每个节点控制自己的位置、物品、名称、完整 Lore、状态和点击动作。下面是可独立保存为 `ui/chest/help.yml` 的自定义页。主菜单添加 `open:help` 即可进入，使用 `/yd ui preview help chest` 无副作用预览，再执行 `/yd ui check` 校验。

```yaml
schema-version: 1
size: 27
title: "<dark_aqua>领地帮助"
items:
  edges:
    type: DECORATION
    slots:
      - "0-8"
      - "18-26"
    material: CYAN_STAINED_GLASS_PANE
    name: " "
    lore: []
    hide-tooltip: true
  settings:
    type: CUSTOM
    slot: 13
    material: COMPASS
    name: "<gold><player> 的设置"
    lore:
      - "<gray>左键调整显示"
      - "<aqua>右键打开团队"
    actions:
      left:
        - "sound:minecraft:ui.button.click"
        - "open:preferences"
      right: "open:teams"
      shift-left: "player:yd help"
      shift-right: "message:<yellow>输入 /yd team 管理团队"
  return:
    type: BACK
    slot: 10
    material: ARROW
    name: "<yellow>返回"
    lore: []
    actions:
      any: back
```

- `size` 为 9～54 的 9 的倍数。`slot` 从 0 开始；`slots` 接受数字和闭区间，按书写顺序填充列表。可以改用 `layout` 字符行，每行 9 格，物品用 `symbol: "#"` 选中同字符的所有位置。没有保留字符，空格可以留空。三种定位方式互斥。
- `BUTTON` 使用同名业务元素，也可用 `source` 指定。多按钮共用一格时须设置不同 `priority`，数字大的优先；不可见的按钮不会挤动其他位置。`visible-when` 使用页面条件。只有显式的 `AUTO` 区域会收纳未定位的扩展元素。移除按钮时若仍保留 AUTO，可用 `hidden` 阻止补位。
- `LIST` 使用当前页面 ID（如 `members`）或 `entries`，一个页面只允许一组列表。`INFO` 是摘要，`BACK`、`PREVIOUS`、`NEXT` 分别返回、向前、向后。`DECORATION` 是装饰，`CUSTOM` 是自定义按钮。`material: "@icon"` 跟随业务图标，也可直接填原版物品或 `craftengine:命名空间:物品`。
- 普通 Lore 可以直接写静态文字，或按需组合 `<about>`、`<options>`、`<facts>`、`<hints>`。`lore: []` 清空说明，不会从默认菜单补回。关键确认与费用页必须保留无条件显示的 `INFO`，系统保留真实摘要。配置只能调用当前页面已有的业务动作，不能越权或省略业务确认。
- `actions` 支持 `any`、`left`、`right`、`shift-left`、`shift-right`。允许 `sound:`、`message:` 以及最后一个终止动作：`action:self`、`action:按钮ID`、`open:页面ID`、`back`、`close`、`refresh`、`previous`、`next`、`player:命令`。每次最多 8 步，玩家命令不加斜杠、不插值、不提权，预览不执行。`action:按钮ID` 只能转发到本页当前可见的 `BUTTON` 的 `source`（默认是物品 ID），被禁用的按钮仍然不可操作。需要领地、成员或实时查询上下文的页面（如 `groups`、`invoices`）请使用原业务按钮进入。

箱子导航还支持 `home`、`first`、`last`，分别返回主菜单、跳至当前列表第一页或最后一页。例如在 `actions` 下分别写 `any: "back"` 和 `right: "home"`。这些导航动作不用于对话框。

## 改一个页面

区域管理的 `rename` 和 `separate` 会分别询问区域名和新领地名，不再共用输入项。已定制 `regions.yml` 的服务器需移除箱子页的 `items.name` 和对话框页的 `inputs.name`，并在对话框页加入 `buttons.clear_name`，保留 `action:self`。使用英文布局时同步调整 `ui/locales/en_US/` 下的对应页面。未定制的页面可停服后将旧文件移出插件目录，再启动生成新版。

首次启动即生成两套页面，不需要先导出。以主菜单的“玩家团队”为例，修改箱子只需打开 `ui/chest/main.yml`，找到 `items.teams`，修改其中的名称和说明，保留原有槽位和动作：

```yaml
name: "<aqua>我的建筑队"
lore:
  - "邀请好友一起管理建筑项目"
  - "<facts>"
  - "<hints>"
```

对话框则打开 `ui/dialog/main.yml`，修改 `buttons.teams` 下的 `label` 和 `tooltip`。两种界面不共用句子，改主菜单也不会改到团队详情页。动态额度与校验提示在当前文件的 `texts` 中；比如主菜单的 `ui.teams.usage` 只用于主菜单。确认框的操作名和摘要由发起页提供，`confirm.yml` 负责确认框自己的布局、按钮样式和取消文字。`_default.yml` 不是公共词典。

执行 `/yd ui check`，检查通过后执行 `/yd ui reload`，再用 `/yd ui preview main chest` 查看。`check` 不切换运行中的配置；重载失败沿用旧界面。已打开的箱子会重新绘制，对话框请重新打开。若改的是某个地区的页面，预览时也要选用该地区。

在 `config.yml` 里选 `ui.default`。`ui.allow-player-switch: false` 固定使用服务器选择，但保留个人偏好。`ui.text-input` 为箱子菜单选择 `DIALOG`、`ANVIL` 或 `CHAT` 输入。

下面都是**合并到相应文件的片段**，已有 `texts`、`items` 等节点时直接修改其内容，不要再写第二个同名节点。使用 UTF-8、空格缩进，文本建议加引号。布局符号 `#` 和条件开头的 `!`、状态名 `on` 和 `off` 要加引号。

## 文案与模板

- `texts` 改业务提供的原始文案，使用该条目自带的参数。键中的点是键名的一部分，不要拆成多级 YAML。支持 MiniMessage 颜色、样式和多行字符串。
- `title`、箱子 `items.<ID>.name/lore`、对话框 `buttons.<ID>.label/tooltip`、`inputs.<ID>.label` 和正文 `text` 是布局模板，可以组合页面数据与原始文案。`<title>` 表示原标题，`<label>` 表示原名称。
- `lore`、`tooltip` 可用字符串或列表，单独一行 `<lines>` 插入默认说明；省略这行就用自己的内容。`when` 接收一个变量名，`!` 表示取反；成立时输出 `text` 或一组 `lines`。条件检查变量是否存在且不为空或布尔假，不执行脚本。
- `entry` 设置整类列表行，具体元素 ID 的样式优先。`states` 在当前样式上叠加，`blocked` 表示按钮不可用；其他状态由页面提供，例如 `selected`、`allow`、`deny`、`inherit`、`"on"`、`"off"`。不可用样式不会解除权限限制。

### 箱子：自定义区域列表

在 `ui/chest/theme.yml` 现有 `components` 下定义可复用样式。如果是 `components: {}`，用下面的映射替换它：

```yaml
components:
  region_card:
    material: MAP
    name: "<gold>区域 #<id>"
    states:
      blocked:
        material: BARRIER
        name: "<red><label>"
```

在 `ui/chest/regions.yml` 引用它。按钮上的设置覆盖组件值，组件可以继续 `extends`，不能循环或超过 16 层。若只在此页使用，可将组件内容直接写在 `entry` 下，省去 `extends`。

```yaml
title: "<gold><title> <gray><page>/<pages>"
items:
  entry:
    type: LIST
    source: regions
    slots:
      - "19-25"
      - "28-34"
    extends: region_card
    lore:
      - when: has_name
        text: "<white><name>"
      - "<gray><minimum> → <maximum>"
      - "<green>占地 <area>"
      - when: "!is_flat"
        lines:
          - "<aqua>高度 <height>"
          - "<aqua>体积 <volume>"
      - when: blocked
        text: "<red><reason>"
  back:
    type: BACK
    slot: 46
    material: ARROW
    name: "<yellow><label>"
```

示例中列表从第二个内容区开始，返回键固定在 46。修改已有节点时同步检查其他槽位是否存在冲突。

## 原生对话框 V1

从 `ui/dialog/<页面>.yml` 开始修改。54 个内置页面在中文和英文目录各有完整布局。与箱子共用业务、变量、条件、动作及服务端验证，**不共用排版**。旧的 `first`、`hidden`、`extras`、顶层宽度和仅含 `texts` 的基础页面不兼容。

原生客户端按正文、表单、操作按钮、退出按钮分区，不支持像素定位或在按钮之间插入表单。区内按 YAML 顺序呈现，不适用的业务元素自动略过。移除普通按钮节点即移除入口；删除整个内置页文件再重载则恢复该页。配置升级不会把单个控件补回。

### 自建教程页

在 `ui/dialog/tutorial.yml` 写入以下完整示例。也可以先执行 `/yd ui export tutorial dialog` 创建骨架，再替换内容。导出不覆盖已有文件。相同 ID 的箱子页可以在另一目录单独设计。

```yaml
schema-version: 1
type: CUSTOM
title: "<gold>领地入门"
layout:
  columns: 2
  button-width: 145
  body-width: 320
  close-with-escape: true
body:
  - type: TEXT
    text: "<yellow><player>，先选择一块地，再邀请朋友。"
  - type: ITEM
    material: GOLDEN_SHOVEL
    width: 24
    height: 24
    name: "圈地工具"
    description: "先选两个角"
buttons:
  start:
    type: CUSTOM
    label: "<green>创建领地"
    icon: "@add"
    tooltip:
      - "<gray>选择范围并确认价格"
    actions:
      click: "open:create"
  access:
    type: CUSTOM
    label: "成员与授权"
    icon: "@members"
    tooltip: []
    actions:
      click: "open:access"
navigation:
  back:
    label: "返回"
    width: 160
  close:
    label: "关闭"
    width: 160
```

在 `ui/dialog/main.yml` 的 `buttons` 中加入以下入口。跳转目标必须存在且不需要额外业务上下文。自定义页面提供说明、插图和安全导航，不注册新的业务权限或任意表单处理器。

```yaml
tutorial:
  type: CUSTOM
  label: "新手教程"
  actions:
    click: "open:tutorial"
```

### 正文与按钮

- `layout` 必须存在，可用 `{}` 继承 `_default.yml` 的布局参数。`columns` 为 1～12，`button-width` 为 20～400，`body-width` 为 50～600。`icons-only` 将名称移到提示中，图标不可用时保留文字；`close-with-escape` 不影响底部退出键。
- `body` 支持 `TEXT`、`ITEM`、`INFO`。插图可设物品、名称、Lore、说明和尺寸。`INFO.lines` 中单独一行 `<info>` 展开业务摘要，`icon: false` 隐藏摘要图标。确认和费用页必须无条件保留真实摘要，确认按钮必须执行原操作。
- `BUTTON` 使用同名业务按钮，`CUSTOM` 自定名称和动作，`EXTENSIONS` 只收纳附属插件注入的按钮。`actions.click` 使用与箱子相同的动作白名单，不支持模拟右键或控制台命令。回调只接受本窗口实际展示的控件。
- `icon` 可填 `@icon`（业务图标）、`@members` 等主题键、`minecraft:items/item/arrow`、`craftengine:命名空间:物品` 或空字符串。按钮用平面贴图；展示立体物品请使用正文插图。
- `tooltip` 省略时继承，`[]` 清空普通提示。单独一行 `<lines>` 展开全部，`<about>`、`<options>`、`<facts>`、`<hints>` 按需分段。禁用原因用 `<reason>`；点击禁用按钮仍会反馈原因。
- `ui/dialog/theme.yml` 的 `components` 定义共享样式，使用 `extends` 引用，也可在本页写全。禁用状态优先于普通状态，页面显式值覆盖组件，再回退到主题和业务默认。`states` 只改外观，不更换动作。YAML 的 `"on"`、`"off"` 需要加引号。
- 两种菜单都支持 `visible-when: "!blocked"` 和 `conditions` 列表，例如把 `is_owner` 和 `permission: "myserver.feature"` 分别列为两项。条件须全部满足，只读变量和玩家权限，不执行脚本，也不能替代实际权限检查。

### 列表和表单

以下是 `ui/dialog/regions.yml` 的局部替换示例。列表只能使用本页 `entries`，每页 1～100 项，按需构造。`templates` 支持完整 ID 或尾随星号的前缀匹配，完整 ID 优先，其余按书写顺序。按钮用 `position: BEFORE_LIST` 或 `AFTER_LIST` 分区；搜索、排序和筛选使用页面已有的业务控件。

```yaml
list:
  source: entries
  page-size: 8
  empty:
    - "<gray><label>"
  entry:
    label: "<gold>#<id> <name>"
    width: 220
    tooltip:
      - "<minimum> → <maximum>"
      - when: "!is_flat"
        text: "体积：<volume>"
      - "<facts>"
    states:
      blocked:
        label: "<red><label>"
        tooltip:
          - "<reason>"
    actions:
      click: "action:self"
navigation:
  previous:
    label: "上一页"
  next:
    label: "下一页"
  back:
    label: "返回"
  close:
    label: "关闭"
```

`inputs` 的 ID 必须对应业务字段。支持 `AUTO`、`TEXT`、`MULTILINE`、`NUMBER`、`SLIDER`、`AMOUNT`、`CHOICE` 和 `TOGGLE`。可改 `label`、`description`、`width`、`read-only`，多行框可改 `rows` 和 `height`。原生开关无宽度设置。数值跨度或步长不合适时回退为文本框，金额按十进制校验。`options` 是选项值到显示名称的映射，不改变可提交的选项。单一选项和只读字段显示在正文，不接收客户端改值。

`initial` 仅用于搜索词、圈地半径、授权分钟、附近范围和申请留言。首次展示按业务约束校验，无效则保留业务默认值，重绘不覆盖已填写内容。例：在 `grant.yml` 的 `inputs` 中写：

```yaml
minutes:
  type: NUMBER
  label: "授权时长（分钟）"
  initial: 60
  width: 240
```

### 分步页面与验收

用 `variants` 定制阶段。`grant` 支持 `who / auto / where / what / flag / when`，`access` 支持 `domain`，`create` 支持 `start / pending / review`，`teams` 支持 `overview / create / picker / detail / members / rename / bindings`，`groups` 支持 `overview / create / picker / detail / edit / membership`，`grants` 支持 `grants / members / inspect / preview`，`templates` 支持 `builtin / mine`。对话框阶段的 `layout` 逐项继承，其余区块省略时继承、写出时整块替换。确认授权仍走独立的 `confirm.yml`。

1. `/yd ui validate` 或 `/yd ui check` 校验磁盘配置，按路径检查警告，不切换运行配置。
2. `/yd ui reload` 成功后切换整套配置，失败保留上一套。旧 Dialog 下次点击仅重绘，不执行旧动作。
3. `/yd ui inspect grant dialog` 查看控件、列表和阶段。`/yd ui preview grant dialog when` 使用示例数据预览时限步骤，不执行玩家命令或真实提交。

## 变量和扩展按钮

| 位置 | 可用数据示例 |
|---|---|
| 页面 | `<player>`、`<page>`、`<pages>`、`<info_1>` 起的页首内容，列表额外提供 `<entry_count>`；条件 `has_next`、`has_previous` |
| 主菜单和授权中心 | `<group_count>`、`<group_limit>`、`<ungrouped_count>`、`<team_count>`、`<team_limit>`、`<team_grants>`（有效团队授权数） |
| 元素 | `<id>`、`<state>`、`<about_1>`、`<fact_1>`、`<hint_1>`、表单 `<value>`、不可用原因 `<reason>`；条件 `is_entry`、`blocked`、`is_状态名` |
| 领地卡片 | `<domain>`、`<owner>`、`<world>`、`<server>`、`<size>`、`<area>`、`<volume>`、`<member_count>`、`<region_count>`、`<description>`；条件 `is_owner`、`is_member`、`can_manage`、`has_description` |
| 区域列表行 | `<id>`、`<name>`、`<minimum>`、`<maximum>`、`<length>`、`<height>`、`<width>`、`<size>`、`<area>`、`<volume>`；条件 `is_flat`、`has_name` |
| 调整范围 | `<size>`、`<area>`、`<volume>`、`<price>`，编辑已有区域时有 `<region_id>`；条件 `has_cost`、`has_refund`、`is_region` |

变量按上下文提供，不要把列表行变量用到窗口标题。行数据优先于同名页面数据。布局模板还可使用 `<addon:magic_level>` 或 `<papi:player_name>`；需注册对应附属变量或安装 PlaceholderAPI。动态字符串作为文本插入，不会再次按 MiniMessage 解析。

例如在默认主菜单 `items` 中增加一个跳转按钮：

```yaml
  help:
    type: CUSTOM
    slot: 40
    material: BOOK
    name: "<aqua>领地帮助"
    lore:
      - "<gray>查看团队和菜单设置"
    actions:
      any: "open:help"
```

Dialog 使用 `buttons` 下的 `CUSTOM` 节点添加入口，业务扩展参见[附属 API](api/integration.md)。

## 多语言与非界面消息

基础界面是中文，内置英文在 `ui/locales/en_US/`，箱子与对话框都提供完整的页面文件。其他地区可按相同结构只提供需覆盖的值，例如 `ui/locales/ja_JP/chest/main.yml`：

```yaml
schema-version: 1
title: "領地メニュー"
items:
  domains:
    name: "自分の領地"
```

地区页面不写 `layout`（箱子也不写 `size`）时按键继承基础页；写出完整布局时以地区页为准，不补回删除的入口。新增地区后执行 `/yd admin reload`，再用 `/yd language ja_JP` 选择，用 `/yd language auto` 恢复跟随客户端。只改已有界面用 `/yd ui reload`。

`config.yml` 的 `presentation` 只调整菜单之外的投递。可在 `styles` 中定义一套位置、声音和时长，再在同文件的 `groups` 或 `messages` 使用 `style`。消息自身设置优先。`1.5s`、`30t` 均为 1.5 秒；不带单位时按键名的毫秒或刻计算。页面 `texts` 直接写文字，不需要引用语言文件。

聊天、命令、通知等放在 `lang/<地区>/` 的同名模块里，例如 `lang/zh_CN/common.yml` 的 `messages.prefix`。`feedback.yml` 中部分 `ui.*` 是发送到界面之外的反馈，不控制菜单。代理端使用其数据目录下的 `lang/zh_CN.yml`、`lang/en_US.yml`，修改后重启代理。

`config.yml` 的 `presentation` 以 `defaults` → `groups`（键的第一段）→ `messages`（完整键）覆盖规则。例：

```yaml
presentation:
  groups:
    wand:
      channel: actionbar
      cooldown-ms: 500
  messages:
    wand.given:
      channels:
        - chat
        - title
      prefix: false
      cooldown-ms: 0
      sound: minecraft:entity.player.levelup
      volume: 0.6
      pitch: 1.2
```

`channel` 与 `channels` 二选一，可用 `native`（原位置）、`chat`、`actionbar`、`title`、`subtitle`、`bossbar`。还可设 `enabled`、`stay-ticks`、`fade-in-ticks` 和 `fade-out-ticks`。规则作用于发给玩家的插件消息，按最外层消息键匹配；统一包装的错误使用 `failure.line`。涉及确认、交易或交互的关键聊天消息保留聊天投递。

用 `/yd admin lang check` 检查，再用 `/yd admin lang reload` 应用语言和投递设置。`lang search`、`info`、`preview` 查询已加载的消息，预览不会模拟真实业务参数；`lang diff` 对比语言条目和内置内容，`lang export zh_CN` 将原始语言包写到 `data/exports/` 下的新目录，不覆盖正在使用的文件。
