# myCloud-web

myCloud 个人云笔记系统的前端页面：原生 HTML + CSS + JS，**无需构建、无 npm 依赖**，
直接由静态服务器托管后调用网关（`http://localhost:8080`）的接口。

## 目录结构

```
myCloud-web/
├─ index.html        登录 / 注册
├─ home.html         首页：Bento 卡片墙（资料卡 / 相框 / 留言板 / 近三天日记）
├─ message.html      留言板
├─ note.html         笔记本（左侧分组 + 长条卡片）
├─ diary.html        日记本
├─ album.html        相册
├─ todo.html         待做日程
├─ file.html         文件分享
├─ song.html         我的歌单（按年月时间线）
├─ css/
│  ├─ base.css       变量 / 重置 / 排版
│  └─ layout.css     顶栏 / 卡片 / 表单 / 表格 / 弹窗 / 分页
└─ js/
   ├─ config.js      全局配置（网关地址、mock 开关、接口前缀）
   ├─ request.js     统一 fetch 封装（token 头、响应解析、字段兼容、401 跳转）
   ├─ auth.js        登录态 + 顶栏渲染 + 模块清单
   ├─ ui.js          toast / confirm / modal / 时间格式化
   ├─ mock.js        假数据（仅当 CONFIG.MOCK_PATHS 命中时才生效）
   └─ pages/         各页面业务逻辑
```

## 启动

后端（Redis + 前端 5500 + 8081~8088 + 网关 8080）用一键脚本，**已在运行的会跳过**：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File "D:\myProject\myCloud\start-all.ps1"
```

关闭全部：

```powershell
$ports = 5500,6379,8080,8081,8082,8083,8084,8085,8086,8087,8088
Get-NetTCPConnection -State Listen | ? { $_.LocalPort -in $ports } |
  Select-ExpandProperty OwningProcess -Unique | % { Stop-Process -Id $_ -Force }
```

- 前端地址：<http://127.0.0.1:5500/>（`serve_nocache.py` 托管，响应头带 no-cache）
- 日志：`D:\myProject\myCloud\logs\*.log`
- **不需要 Nacos**：所有服务 `spring.cloud.nacos.discovery.enabled: false`，网关路由写死 `http://localhost:8xxx`

> 不要用 `file://` 直接双击打开：浏览器同源策略会让所有请求失败（Origin 为 null）。

## 配置项（js/config.js）

| 配置 | 说明 |
|---|---|
| `BASE_URL` | 网关地址，默认 `http://localhost:8080` |
| `USE_MOCK` | mock 总开关，当前为 `true` |
| `MOCK_PATHS` | **只对这些前缀走 mock；当前为空数组 `[]`，所以 8 个模块全部走真实接口** |
| `PAGE_SIZE` | 游标分页每页条数，默认 10（后端上限 20） |
| `ANNOUNCEMENTS` | 顶栏公告的**默认值**（Redis 里从未设置过时使用），固定 3 条、每条 200 字 |
| `ANNOUNCEMENT_KEY` | 旧版本本机公告的 `localStorage` key（仅用于首次迁移到 Redis） |

> 换句话说：`USE_MOCK: true` 不等于「用假数据」，真正的开关是 `MOCK_PATHS`。
> 后端功能已全部实现，后续可把 `USE_MOCK` 置为 `false` 并删除 `js/mock.js` 的引入。

## 鉴权与接口口径

| 项 | 约定 |
|---|---|
| 鉴权头 | `token`（**不是** `Authorization`），由 `request.js` 统一注入 |
| 网关校验 | JWT 签名/有效期 + Redis 会话 `login:token:{userId}`；登出或换设备登录后旧 token 立即失效 |
| 响应结构 | `{ code, msg, data }`（兼容 `message` 字段） |
| 分页结构 | `{ nextCursorId, nextCursorTime, hasMore, list }`（`Http.normalizePage()` 统一） |
| 401 | 清空本地登录态并跳回 `index.html` |
| 注册 | 需先调 `GET /auth/captcha` 拿 `captchaKey` + 图片 |
| 免鉴权路径 | `/auth/login`、`/auth/register`、`/auth/captcha`、`/album/file/`、`/file/download/` |

## 左侧悬浮导航（所有业务页）

导航共 **8 项**：第一项固定是 🏠 首页，后面跟 7 个模块，首页 + 7 个模块页都有。
每一项都是**独立的圆形小胶囊**（各自有白底、描边和阴影，中间留 8px 空隙），不再是一整条底板：

| 状态 | 表现 |
|---|---|
| 默认 | 每个入口是一枚 42px 圆形 emoji 徽章，整列 `left: -8px` 有一半藏在屏幕外，每枚各自 `opacity: .55` |
| 悬浮任意一枚 | **整列一起**展开成 172px 胶囊（`translateX(8px)` 从屏幕边缘滑出）并恢复不透明，文字同时淡入 |
| 单项 | 当前页对应项 `active` 高亮（淡蓝底 + 蓝色描边）；被悬浮的项再加一圈淡蓝光晕 |
| 触屏（`hover: none`） | 圆形常驻在屏幕内（`opacity: .8`），点了也不展开，点图标直接进模块 |

> 展开状态是 `js/auth.js` 给容器加的 `is-open` 类（`bindDockExpand`）：任意一枚 `mouseenter` / `focus`
> 都会打开整列，移开或失焦后延迟 **160ms** 再收起，鼠标从两枚之间的 8px 缝隙穿过时不会闪一下。
> 容器仍然是 `pointer-events: none`，只有胶囊本身可点，不会挡住左侧页面内容。

实现位置：

- 样式：`css/layout.css` 的「左侧悬浮功能导航」段落（`.side-dock.is-open .side-dock-item`）
- 渲染：`js/auth.js` 的 `Auth.initSideDock(activeKey)`（自动往 `<body>` 注入 `<aside class="side-dock">`，
  复用 `Auth.MODULES` 清单，`activeKey` 用于高亮；页面里不需要写 aside 标签）
- 调用：每个页面在 `requireLogin()` 之后两行搞定

```js
Auth.initTopbar('note', { hideNav: true });  // 顶栏不再渲染水平导航
Auth.initSideDock('note');                   // 左侧抽屉，当前模块高亮
```

宽度是量出来的：最长一条说明「笔记内容与分组管理」约 108px，加上图标 18 + 间隔 10 + 内边距 = 约 160px，
所以展开宽度取 172px；万一以后说明更长，`.side-dock-name/.side-dock-desc` 会走 `text-overflow: ellipsis`，不会把面板撑宽。

## 顶栏公告（左侧滚动轮播）

公告胶囊在顶栏**左侧**、品牌右边，与「头像 / 退出」各占一头，内容存在 **Redis**：

| 项 | 说明 |
|---|---|
| 存储 | Redis `notice:list` = JSON 数组（最多 3 条、每条 ≤200 字），不设 TTL；连接配置在 `myCloud-message-service/application.yaml` |
| 读取 | `GET /message/notice`：`data` 是数组；`data: null` 表示从未设置过，前端用 `js/config.js` 的 `ANNOUNCEMENTS` 并**自动写回 Redis**；`[]` 表示用户已清空 |
| 保存 | `POST /message/notice`，body `{ "items": ["…", "…"] }`，整体覆盖（服务端再校验条数/长度） |
| 旧数据 | 旧版本存在 `localStorage[ANNOUNCEMENT_KEY]` 的内容会在首次加载时自动迁移到 Redis |

每条公告的展示流程：

1. 文字比胶囊宽 → 横向滚动（约 **40px/s**，最少 3 秒）把整段完整展示出来；放得下就静态展示
2. 展示完停 **5 秒**
3. 淡出上移（`is-switching`）→ 切下一条并淡入
4. 只有 1 条时停 5 秒后重新展示这一条；鼠标悬浮**暂停**滚动和计时，移开重新展示当前条
5. 淡入淡出只改 `opacity`，横向滚动用 `translate3d`，两者不再共用一个 `transform`（切换不卡顿）
6. 进度存在 `sessionStorage['mycloud_notice_state']`（第几条 / 滚动还是停留 / 已滚时长），
   切到其它模块再回来**接着播**，不会从第一条重播；占位阶段只静态显示上次那条，避免闪一下

编辑（点胶囊右侧 **✎**）：

- 弹窗是**卡片列表**：已有公告一条一张卡片（序号徽标 + 正文，正文超 3 行省略），
  卡片右侧「编辑 / 删除」；**点正文也能直接进入编辑**
- 底部「+ 添加公告」，**最多 3 条**；满 3 条时按钮置灰显示「最多 3 条」，不会再摆出空输入框
- 编辑态卡片内是 `textarea`（`rows=3`、`maxlength=200`，右下角实时字数），点「完成」收起为只读卡片；
  没写内容的空卡片保存时自动忽略
- 保存走 `POST /message/notice` 整体覆盖；失败会提示并**保持弹窗不关闭**，成功后立即重新渲染
- 一条都不剩 → 显示「暂无公告，点右侧 ✎ 添加」，✎ 仍在
- 宽度固定 `min(34vw, 360px)`，轮播时顶栏不会忽长忽短；≤900px 收窄、≤640px 隐藏

## 顶栏账号菜单 / 个人介绍

右上角是「头像 + 用户名 + ▾」的账号胶囊（原来独立的「退出」按钮已收进菜单）：
悬浮 / 键盘聚焦 / 点击都能展开，菜单里是「修改个人信息」「退出」。

- 「修改个人信息」：弹窗里账号、邮箱只读，**个人介绍**可编辑（`maxlength=200`）；
  打开前先 `GET /user/me` 拉最新值，避免拿旧缓存把已有介绍覆盖成空
- 保存走 `POST /user/me/profile`，body `{ "bio": "…" }`；成功后写回本地缓存并派发
  `mycloud:user-updated` 事件，首页资料卡即时刷新
- 首页资料卡邮箱下面那行展示 `bio`，为空时显示「你好，用户名」
- 数据库：`user.bio varchar(200)`，迁移脚本 `sql/migrate_user_add_bio.sql`

## 留言板（写留言）

- 页面默认只显示留言列表，右上角「+ 写留言」点开才出现输入框（`message.html#composeCard`），
  不会一进页面就顶着一个大输入框；展开后入口按钮隐藏，卡片右上角「收起」或按 `Esc` 可收回
- 收起只隐藏、**草稿保留**；发送成功后自动清空并收起，列表回到第一页
- 输入框实时字数 `n/500`；发送走 `POST /message`，body `{ "message": "…" }`（≤500 字）

## 列表页统一布局

日记 / 相册 / 文件三个页面共用 `css/layout.css` 的「时间线」一套结构：

```
<div class="timeline">
  <div class="timeline-item">          ← 竖向时间线 + 圆点
    <div class="list-item-main">       ← 内容在左、操作按钮在右
      …（相册是 .timeline-thumb 缩略图，文件是 .timeline-icon 扩展名图标，日记是 .timeline-text 正文）
      <div class="timeline-actions">编辑 / 删除…</div>
    </div>
    <div class="list-item-meta">#id · 时间</div>
  </div>
</div>
```

- 列表为空时给容器加 `is-empty`，`.timeline::before` 的竖线会自动隐藏
- 笔记页不用时间线，改成「左侧分组 + 右侧长条卡片」（见下）

### 笔记本：左侧分组 + 长条卡片

- 页面外层保持不变：`container container-narrow`（760）+ 一张 `.card`，只在 `.card-body` 内部做两栏。
- `.note-layout` 是 `148px + 1fr` 的 grid：左列 `.note-side` 竖排分组（`.note-group-item`，当前项 `active`
  淡蓝底 + 蓝描边、名称超长省略号），右列 `.note-main` 放笔记；两列之间是一条竖分割线。
- 「+ 新建分组」「刷新」仍留在卡片头部，卡片外框与 760 窄栏不变。
- 笔记列表 `.note-list` 用 `flex` + `gap: 12px`，每条是一个独立的 `.note-card` 白色长条卡片
  （左边缘 3px 淡蓝竖条），内容在左、`编辑 / 分组 / 删除` 在右，底部 meta 行显示分组标签 + `#id · 时间`。
- 正文 `.note-card-text` 用 `-webkit-line-clamp: 4` **最多显示 4 行**（超出省略号）；
  **点卡片**弹出「笔记详情」看全文（`.note-detail-text`，超长在弹窗内滚动），卡片里的按钮不会触发详情。
- 详情弹窗顶部有 `‹ 上一条 / 下一条 ›`，也支持键盘 `←` / `→`，首尾循环，并显示当前位置 `n / total`。
- ≤720px 时 `.note-layout` 变成单列：分组折到笔记上方，`.note-group-list` 改为横向换行。

## 日程看板（待做日程）

- 两列各自独立游标分页：左「未完成」（`GET /todo?status=0`）、右「已完成」（`GET /todo?status=1`），
  列头显示当前已加载条数，还有下一页时显示 `10+`
- **每列最多完整显示 5 条**：超过 5 条时把列体高度限制成「前 5 条实测高度」（换行变高也能正好卡住），
  列内出现细滚动条上下滑动；≤5 条不限制高度、不出现滚动条
- **滑动分页**：列内滑到距底部 40px 内自动拉下一页（沿用游标分页），加载后保持原来的滑动位置；
  列底部「加载更多」按钮保留作兜底；窗口 resize 后 200ms 重算 5 条高度
- 完成 / 撤销 / 编辑 / 删除 / 新建后两列一起重载；已完成条目灰色 + 删除线，保留「撤销 / 编辑 / 删除」
- 撤销走 `POST /todo/undo/{todoId}`（`status` 1 → 0），已完成的日程可以退回「未完成」列
- 页头不再需要状态下拉框；≤720px 两列自动上下堆叠（每列内部同样只显示 5 条）

## 首页 Bento 卡片墙

`home.html` 用 12 列 grid 排布，**宽度和其它页一致**（`container container-narrow` = 760），
资料卡独占一行，三个新板块排在它下面（`js/pages/home.js` 负责取数）：

| 卡片 | 栅格 | 高度 | 数据来源 |
|---|---|---|---|
| 资料卡 `bento-profile` | 12 列（整行） | 自适应 ≈130 | `GET /user/me`（头像可点换，前端压到 256px 再传） |
| 相框 `bento-frame` | 5 列 | 210px | `GET /album?pageSize=1` 取最新一张，白边做成相框 |
| 近三天日记 `bento-diary` | 7 列 | 210px | `GET /diary`，按 createTime 只留今天/昨天/前天，每天 1 条 |
| 留言板 `bento-board` | 12 列（整行） | 自适应 ≈333 | `GET /message`，`POST /message` 可直接发 |

宽度 12 / 5 / 7 / 12、高度 130 / 210 / 210 / 333，所以看起来是「宽高不一」而不是等分网格。

**留言飘过效果**：每条留言是绝对定位的胶囊，`left:100%` 起，CSS 动画 `boardDrift` 把 `translateX` 推到
`calc(-1 * var(--dist))`；`--dist` 由 JS 按「容器宽 + 气泡宽 + 40」实测写入，所以无论气泡多长都能完整飘出屏幕。
进场时用**负 `animation-delay`**，一打开页面就已经有留言在半路飘，而不是空等一轮。
**同一泳道用固定速度**（24 / 30 / 36 / 42 秒），同一条道里前后两条速度一致，永远不会追尾重叠；
泳道数按容器高度算（2~4 条），窗口 resize 后 200ms 防抖重算。

飘动区 `.board-stream` 用固定高度 190px（不用 `flex:1`），这样卡片高度由内容撑开，输入框位置恒定、不会被卡片底边裁掉。

≤720px 时相框和日记都铺满整行。

## 资源版本号约定（重要）

每个 html 里的 `css/*.css`、`js/*.js` 都带 `?v=YYYYMMDDx` 查询串用于破缓存。
**改动任意 css/js 后，必须把 9 个 html 的版本号一起 bump**，否则只改了 `layout.css`
却只有部分页面换版本号，其余页面会继续读浏览器缓存里的旧样式。

当前统一版本：`?v=20261130y`

批量修改（PowerShell，避免写 BOM）：

```powershell
cd D:\myProject\myCloud\myCloud\myCloud-web
Get-ChildItem *.html | ForEach-Object {
  $p = $_.FullName
  $t = [IO.File]::ReadAllText($p)
  $n = [Text.RegularExpressions.Regex]::Replace($t, '\?v=[0-9A-Za-z]+', '?v=20261130y')
  [IO.File]::WriteAllText($p, $n, (New-Object Text.UTF8Encoding($false)))
}
```

## 已知问题

1. `js/mock.js` 仍被 9 个页面引入，但 `MOCK_PATHS` 为空 ⇒ 永不命中；确认不再需要 mock 后可整体删除。
2. 头像存在 Redis（`user:avatar:{userId}`，无 TTL），Redis 未开 AOF 时重启会丢失，重新上传即可。
3. `?v=` 版本号目前靠手工维护，页面多了之后建议改成服务端模板变量或构建步骤。
