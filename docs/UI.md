# 界面与语言定制

[配置指南](CONFIGURATION.md) · [命令](COMMANDS.md) · [内置页面](../yiyundomain-paper/src/main/resources/ui) · [附属接入](api/integration.md)

## 改一个页面

首次启动即生成两套页面，不需要先导出。想把箱子里的「调整范围」改成「修改边界」，打开 `plugins/YiyunDomain/ui/chest/edit.yml`，在已有的 `texts` 中修改相应的键：

```yaml
texts:
  ui.edit.title: "修改边界"
  ui.edit.title_of: "修改边界 · <domain>"
  ui.edit.save: "保存新范围"
  ui.edit.cancel: "放弃修改"
```

执行 `/yd ui check`，检查通过后执行 `/yd ui reload`，再用 `/yd ui preview edit chest` 查看。`check` 不切换运行中的配置；重载失败沿用旧界面。已打开的箱子会重新绘制，对话框请重新打开。若改的是已选地区的覆盖文件，预览时也要选用该地区。

只改箱子不会改变对话框。对话框改 `ui/dialog/edit.yml`，区域列表改 `regions.yml`，主菜单改 `main.yml`。`ui/common.yml` 存放两套界面共用的返回、翻页、操作提示、金额和尺寸格式等。页面可以在自己的 `texts` 里用同名键覆盖公共值，例如 `ui.back: "返回领地"`。确认页的标题、摘要和操作名来自发起操作的页面，也可在 `confirm.yml` 覆盖相应的文本键或按钮模板。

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
    extends: region_card
    lore:
      - when: has_name
        text: "<white><name>"
      - "<gray><minimum> → <maximum>"
      - "<green>占地 <area>"
      - when: "!is_flat"
        lines: ["<aqua>高度 <height>", "<aqua>体积 <volume>"]
      - when: blocked
        text: "<red><reason>"
  back:
    material: ARROW
    name: "<yellow><label>"
```

箱子 `layout` 为 1～6 行，每行 9 格，`rows` 可省略；填写时要与实际行数一致。`#` 边框，`+` 角落，`.` 空格，`i` 页首信息，`l` 列表，`a` 自动分配，`b` 返回，`<` 和 `>` 翻页。自定义符号在 `symbols` 中绑定元素 ID，多个 ID 依次取首个可用项。列表页请预留 `l` 和翻页键，并给普通操作留够位置。`hidden` 按 ID 隐藏元素，不修改业务权限。

### 对话框：同一列表的另一套外观

修改 `ui/dialog/regions.yml`。对话框的 `components` 定义在 `ui/dialog/theme.yml`，与箱子分开。`_default.yml` 提供对话框的默认值，页面可以只改一部分。

```yaml
columns: 1
page-size: 8
body:
  - info
  - text: "<gray>共 <entry_count> 个区域"
buttons:
  entry:
    label: "<gold>#<id> <name>"
    width: 220
    tooltip:
      - "<minimum> → <maximum>"
      - "<lines>"
    states:
      blocked: { label: "<red><label>" }
```

`first` 指定列表前显示的按钮。表单页可用 `inputs` 调整输入框，例如在 `ui/dialog/create.yml` 添加 `inputs: { name: { label: "领地名", width: 240 } }`。数值范围、实际提交和权限检查仍由插件执行。费用或确认页会保留原摘要，箱子必须保留 `i`，确认页不能在 `hidden` 中隐藏 `confirm`。

## 变量和扩展按钮

| 位置 | 可用数据示例 |
|---|---|
| 页面 | `<player>`、`<page>`、`<pages>`、`<info_1>` 起的页首内容，列表额外提供 `<entry_count>`；条件 `has_next`、`has_previous` |
| 元素 | `<id>`、`<state>`、`<about_1>`、`<fact_1>`、`<hint_1>`、表单 `<value>`、不可用原因 `<reason>`；条件 `is_entry`、`blocked`、`is_状态名` |
| 领地卡片 | `<domain>`、`<owner>`、`<world>`、`<server>`、`<size>`、`<area>`、`<volume>`、`<member_count>`、`<region_count>`、`<description>`；条件 `is_owner`、`is_member`、`can_manage`、`has_description` |
| 区域列表行 | `<id>`、`<name>`、`<minimum>`、`<maximum>`、`<length>`、`<height>`、`<width>`、`<size>`、`<area>`、`<volume>`；条件 `is_flat`、`has_name` |
| 调整范围 | `<size>`、`<area>`、`<volume>`、`<price>`，编辑已有区域时有 `<region_id>`；条件 `has_cost`、`has_refund`、`is_region` |

变量按上下文提供，不要把列表行变量用到窗口标题。行数据优先于同名页面数据。布局模板还可使用 `<addon:magic_level>` 或 `<papi:player_name>`；需注册对应附属变量或安装 PlaceholderAPI。动态字符串作为文本插入，不会再次按 MiniMessage 解析。

例如在箱子主菜单添加一个跳转按钮：

```yaml
extras:
  extra_settings: "open:preferences"
items:
  extra_settings:
    material: COMPARATOR
    name: "<aqua><player> 的设置"
```

按钮 ID 以 `extra_` 开头，每页最多 36 个；对话框用 `buttons.extra_settings.label`。可用动作是 `none`、`refresh` 和 `open:main`、`open:domains`、`open:preferences`、`open:nearby`、`open:inbox`、`open:roles`。不接受任意命令。自定义业务按钮或新页面请用[附属 API](api/integration.md)。

## 多语言与非界面消息

基础界面是中文，内置英语覆盖在 `ui/locales/en_US/`。选用英语时，同名英文键优先于基础页面。其他地区可按相同结构只提供需覆盖的值，例如 `ui/locales/ja_JP/chest/main.yml`：

```yaml
schema-version: 1
texts:
  ui.main.title: "領地メニュー"
  ui.main.domains: "自分の領地"
```

同地区的 `common.yml` 覆盖公共文字；地区页面也能覆盖布局。未覆盖部分沿用基础页面。新增地区后执行 `/yd admin reload`，再用 `/yd language ja_JP` 选择，用 `/yd language auto` 恢复跟随客户端。只改已有界面用 `/yd ui reload`。

聊天、命令、通知等放在 `lang/<地区>/` 的同名模块里，例如 `lang/zh_CN/common.yml` 的 `messages.prefix`。`feedback.yml` 中部分 `ui.*` 是发送到界面之外的反馈，不控制菜单。代理端使用其数据目录下的 `lang/zh_CN.yml`、`lang/en_US.yml`，修改后重启代理。

`presentation.yml` 以 `defaults` → `groups`（键的第一段）→ `messages`（完整键）覆盖规则。例：

```yaml
groups:
  wand: { channel: actionbar, cooldown-ms: 500 }
messages:
  wand.given:
    channels: [chat, title]
    prefix: false
    cooldown-ms: 0
    sound: minecraft:entity.player.levelup
    volume: 0.6
    pitch: 1.2
```

`channel` 与 `channels` 二选一，可用 `native`（原位置）、`chat`、`actionbar`、`title`、`subtitle`、`bossbar`。还可设 `enabled`、`stay-ticks`、`fade-in-ticks` 和 `fade-out-ticks`。规则作用于发给玩家的插件消息，按最外层消息键匹配；统一包装的错误使用 `failure.line`。涉及确认、交易或交互的关键聊天消息保留聊天投递。

用 `/yd admin lang check` 检查，再用 `/yd admin lang reload` 应用语言和投递设置。`lang search`、`info`、`preview` 查询已加载的消息，预览不会模拟真实业务参数；`lang diff` 对比语言条目和内置内容，`lang export zh_CN` 将原始语言包写到 `exports/` 下的新目录，不覆盖正在使用的文件。
