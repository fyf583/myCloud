# myCloud-web

myCloud 个人云笔记系统的前端页面：原生 HTML + CSS + JS，**无需构建、无 npm 依赖**，
直接由静态服务器托管后调用网关（`http://localhost:8080`）的接口。

## 目录结构

```
myCloud-web/
├─ index.html        登录 / 注册
├─ home.html         首页：Bento 卡片墙（资料卡 / 相框 / 留言板 / 近三天日记）
├─ message.html      留言板
├─ note.html         笔记本（含分组）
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

导航共 **8 项**：第一项固定是 🏠 首页，后面跟 7 个模块，首页 + 7 个模块页都有：

| 状态 | 表现 |
|---|---|
| 默认 | 抽屉缩到屏幕左侧外（`translate(-6px)`），只露 emoji 小图标（16px），整体 `opacity: .55` |
| 鼠标悬浮 / 键盘聚焦 | 滑回屏幕内、宽度 `38px → 176px`（按内容收窄，避免右侧留白），显示模块名 + 说明，透明度 1 |
| 单项 | 行高 48px、间距 3px（图标之间拉开）；当前页对应项 `active` 高亮 |
| 触屏（`hover: none`） | 常驻露出图标（44px 宽，`opacity: .8`），不做展开，点图标直接进模块 |

实现位置：

- 样式：`css/layout.css` 的「左侧悬浮功能导航」段落
- 渲染：`js/auth.js` 的 `Auth.initSideDock(activeKey)`（自动往 `<body>` 注入 `<aside class="side-dock">`，
  复用 `Auth.MODULES` 清单，`activeKey` 用于高亮；页面里不需要写 aside 标签）
- 调用：每个页面在 `requireLogin()` 之后两行搞定

```js
Auth.initTopbar('note', { hideNav: true });  // 顶栏不再渲染水平导航
Auth.initSideDock('note');                   // 左侧抽屉，当前模块高亮
```

宽度是量出来的：最长一条说明「笔记内容与分组管理」约 108px，加上图标 18 + 间隔 10 + 内边距 = 约 160px，
所以展开宽度取 176px；万一以后说明更长，`.side-dock-name/.side-dock-desc` 会走 `text-overflow: ellipsis`，不会把面板撑宽。

## 列表页统一布局

日记 / 相册 / 文件 / 笔记四个页面共用 `css/layout.css` 的「时间线」一套结构：

```
<div class="timeline">
  <div class="timeline-item">          ← 竖向时间线 + 圆点
    <div class="list-item-main">       ← 内容在左、操作按钮在右
      …（相册是 .timeline-thumb 缩略图，文件是 .timeline-icon 扩展名图标，笔记是 .timeline-text 正文）
      <div class="timeline-actions">编辑 / 删除…</div>
    </div>
    <div class="list-item-meta">#id · 时间</div>
  </div>
</div>
```

- 列表为空时给容器加 `is-empty`，`.timeline::before` 的竖线会自动隐藏
- 笔记页的分组筛选从左侧卡片改为顶部 `.chip-bar` + `.chip`，避免和左侧悬浮导航形成两套侧栏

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

当前统一版本：`?v=20261129h`

批量修改（PowerShell，避免写 BOM）：

```powershell
cd D:\myProject\myCloud\myCloud\myCloud-web
Get-ChildItem *.html | ForEach-Object {
  $p = $_.FullName
  $t = [IO.File]::ReadAllText($p)
  $n = [Text.RegularExpressions.Regex]::Replace($t, '\?v=[0-9A-Za-z]+', '?v=20261130a')
  [IO.File]::WriteAllText($p, $n, (New-Object Text.UTF8Encoding($false)))
}
```

## 已知问题

1. `js/mock.js` 仍被 9 个页面引入，但 `MOCK_PATHS` 为空 ⇒ 永不命中；确认不再需要 mock 后可整体删除。
2. 头像存在 Redis（`user:avatar:{userId}`，无 TTL），Redis 未开 AOF 时重启会丢失，重新上传即可。
3. `?v=` 版本号目前靠手工维护，页面多了之后建议改成服务端模板变量或构建步骤。
