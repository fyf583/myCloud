/**
 * auth.js —— 登录态管理 + 顶栏渲染 + 模块清单
 * 依赖：config.js → ui.js → request.js → 本文件
 */
(function () {
  const C = window.CONFIG;

  /* ---------------- token / user ---------------- */
  function getToken() { return localStorage.getItem(C.TOKEN_KEY) || ''; }
  function setToken(token) { localStorage.setItem(C.TOKEN_KEY, token); }
  function isLogin() { return !!getToken(); }

  /**
   * 给页面地址加时间戳：浏览器缓存按完整 URL 区分，
   * 这样每次点导航都会重新拉取 HTML（以及其中引用的 CSS），不会再用到旧样式。
   */
  function pageUrl(page) {
    return page + (page.indexOf('?') >= 0 ? '&' : '?') + 't=' + Date.now();
  }

  function getUser() {
    try { return JSON.parse(localStorage.getItem(C.USER_KEY) || 'null'); } catch (e) { return null; }
  }
  function setUser(user) { localStorage.setItem(C.USER_KEY, JSON.stringify(user || {})); }

  /** 合并更新本地用户信息（不会丢掉已有字段） */
  function updateUser(patch) {
    const user = Object.assign({}, getUser() || {}, patch || {});
    setUser(user);
    return user;
  }

  /** 头像地址：后端可能返回 data URL，也可能是相对网关的路径，这里统一处理 */
  function avatarSrc(avatar) {
    if (!avatar) return '';
    return /^(data:|https?:)/i.test(avatar) ? avatar : C.BASE_URL + avatar;
  }

  /**
   * 头像内容 HTML：有图片时渲染 <img>，图片加载失败由 onerror 移除自身，
   * 自动露出后面的首字母兜底（Redis 被清空 / 图片坏了都不会出现破图）
   */
  function avatarInner(url, text) {
    const initial = UI.escapeHtml(String(text || '?').charAt(0));
    const fallback = '<span class="avatar-fallback">' + initial + '</span>';
    if (!url) return fallback;
    return '<img class="avatar-img" src="' + UI.escapeHtml(url) + '" alt="" onerror="this.remove()">' + fallback;
  }

  /** 拉取当前用户资料（username / email / avatar / owner），游客直接跳过不请求 */
  async function loadMe() {
    const cached = getUser() || {};
    if (!isLogin()) return cached;
    try {
      const data = await Http.get(C.API.user + '/me', { silent: true, skipAuthRedirect: true });
      if (!data) return cached;
      return updateUser({
        userId: data.id !== undefined && data.id !== null ? data.id : cached.userId,
        username: data.username || cached.username,
        email: data.email || '',
        bio: data.bio || '',
        avatar: data.avatar || '',
        owner: !!data.owner
      });
    } catch (e) {
      return cached;
    }
  }

  /** 上传/删除头像后同步本地缓存，供顶栏与首页立即刷新 */
  function setAvatar(avatar) { return updateUser({ avatar: avatar || '' }); }

  /** 只解码不校验签名，仅用于前端展示 */
  function parseJwtPayload(token) {
    try {
      const base64 = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
      const binary = decodeURIComponent(
        atob(base64).split('').map(function (c) {
          return '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2);
        }).join('')
      );
      return JSON.parse(binary);
    } catch (e) { return null; }
  }

  function currentUserId() {
    const payload = parseJwtPayload(getToken());
    return payload && payload.sub ? Number(payload.sub) : null;
  }

  /* ---------------- 接口 ---------------- */
  /** 登录：后端返回的 data 直接是 token 字符串（兼容 { token: 'xxx' } 写法） */
  async function login(username, password) {
    const data = await Http.post(C.API.auth + '/login', { username: username, password: password }, { auth: false });
    const token = typeof data === 'string' ? data : (data && (data.token || data.accessToken));
    if (!token) throw new Error('登录响应中缺少 token');
    setToken(token);
    setUser({ username: username, userId: currentUserId(), email: '', avatar: '' });
    return token;
  }

  /** 验证码：后端返回 { captcha, captchaKey }，captcha 是文本验证码 */
  function getCaptcha() {
    return Http.get(C.API.auth + '/captcha', { auth: false });
  }

  /** 注册：注意后端 RegisterDTO 里 captchaKey 是必填项 */
  function register(payload) {
    return Http.post(C.API.auth + '/register', payload, { auth: false });
  }

  async function logout() {
    try {
      await Http.post(C.API.auth + '/logout', undefined, { silent: true });
    } catch (e) { /* 网关已失效也照样退出 */ }
    Http.clearLogin();
    // 现在游客也能浏览：退出后回首页以游客身份继续看，而不是硬跳登录页
    location.href = pageUrl('home.html');
  }

  /**
   * 页面守卫：现在任何人都能浏览（只读），写操作由网关按角色拒绝。
   * 保留方法名是为了兼容各页面已有的 `if (!Auth.requireLogin()) return;` 写法。
   */
  function requireLogin() {
    return true;
  }

  /** 是否站长（/user/me 返回的 owner 字段，仅用于前端隐藏按钮，最终以后端 403 为准） */
  function isOwner() {
    const user = getUser() || {};
    return !!user.owner;
  }

  /** 给 body 打标记，CSS 用它隐藏游客/非站长的写操作按钮 */
  function applyRoleClass() {
    document.body.classList.toggle('is-guest', !isLogin());
    document.body.classList.toggle('is-owner', isLogin() && isOwner());
  }

  /* ---------------- 模块清单 ---------------- */
  const MODULES = [
    { key: 'message', name: '留言板', icon: '💬', desc: '公告与留言互动', page: 'message.html', done: true },
    { key: 'note', name: '笔记本', icon: '📒', desc: '笔记内容与分组管理', page: 'note.html', done: true },
    { key: 'diary', name: '日记本', icon: '📔', desc: '记录每天的心情', page: 'diary.html', done: true },
    { key: 'album', name: '相册', icon: '🖼️', desc: '照片上传与浏览', page: 'album.html', done: true },
    { key: 'todo', name: '待做日程', icon: '✅', desc: '待办清单与完成状态', page: 'todo.html', done: true },
    { key: 'file', name: '文件分享', icon: '📁', desc: '文件上传与下载', page: 'file.html', done: true },
    { key: 'song', name: '我的歌单', icon: '🎵', desc: '收藏与播放歌曲', page: 'song.html', done: true }
  ];

  /* ---------------- 左侧悬浮功能导航 ---------------- */
  /** 导航固定第一项是首页，后面跟各业务模块 */
  const HOME_ITEM = { key: 'home', name: '首页', icon: '🏠', desc: '回到主页', page: 'home.html' };

  function dockItems() {
    return [HOME_ITEM].concat(MODULES);
  }

  /**
   * 渲染左侧悬浮导航：默认只露 emoji 小图标、透明度降低并缩在屏幕外侧；
   * 鼠标悬浮任意一枚（或键盘聚焦）时整列一起展开成完整名称 + 说明。
   * 用法：页面里放 <aside class="side-dock" id="sideDock"></aside>，再调用本方法。
   * @param {string} [activeKey] 当前页面对应的模块 key（首页传 'home'），用于高亮
   */
  function renderSideDock(activeKey) {
    const dock = document.getElementById('sideDock');
    if (!dock) return;
    dock.innerHTML = dockItems().map(function (m) {
      return '' +
        '<a class="side-dock-item' + (m.key === activeKey ? ' active' : '') + '"' +
          ' href="' + pageUrl(m.page) + '"' +
          ' title="' + UI.escapeHtml(m.name) + '">' +
          '<span class="side-dock-icon">' + m.icon + '</span>' +
          '<span class="side-dock-text">' +
            '<span class="side-dock-name">' + UI.escapeHtml(m.name) + '</span>' +
            '<span class="side-dock-desc">' + UI.escapeHtml(m.desc) + '</span>' +
          '</span>' +
        '</a>';
    }).join('');
    bindDockExpand(dock);
  }

  /**
   * 悬浮任意一枚就让整列展开（容器加 is-open，样式在 layout.css）。
   * 移开时延迟 160ms 再收起：鼠标从一枚移到另一枚会经过 8px 的缝隙，
   * 留一点缓冲就不会“闪一下又展开”。
   */
  function bindDockExpand(dock) {
    let closeTimer = null;

    function open() {
      if (closeTimer) { clearTimeout(closeTimer); closeTimer = null; }
      dock.classList.add('is-open');
    }
    function scheduleClose() {
      if (closeTimer) clearTimeout(closeTimer);
      closeTimer = setTimeout(function () {
        closeTimer = null;
        dock.classList.remove('is-open');
      }, 160);
    }

    dock.querySelectorAll('.side-dock-item').forEach(function (item) {
      item.addEventListener('mouseenter', open);
      item.addEventListener('mouseleave', scheduleClose);
      item.addEventListener('focus', open);
      item.addEventListener('blur', scheduleClose);
    });
  }

  /**
   * 在页面左侧注入悬浮导航并渲染模块入口（页面里不用再写 <aside> 标签）。
   * 每个业务页在 requireLogin() 之后调用一次即可，例如：
   *   Auth.initTopbar('note', { hideNav: true });
   *   Auth.initSideDock('note');
   * @param {string} [activeKey] 当前页面对应的模块 key，用于高亮
   */
  function initSideDock(activeKey) {
    let dock = document.getElementById('sideDock');
    if (!dock) {
      dock = document.createElement('aside');
      dock.id = 'sideDock';
      dock.className = 'side-dock';
      dock.setAttribute('aria-label', '功能导航');
      document.body.insertBefore(dock, document.body.firstChild);
    }
    renderSideDock(activeKey);
    return dock;
  }

  /* ---------------- 顶栏公告（左侧滚动轮播 + 3 格编辑） ---------------- */
  const NOTICE_HOLD_MS = 5000;      // 一条展示完停 5 秒再切下一条
  const NOTICE_MAX = 3;             // 编辑处固定 3 个序号
  const NOTICE_MAX_LEN = 200;       // 每条最多 200 字
  const NOTICE_SPEED = 40;          // 滚动速度：约 40px/秒
  const NOTICE_STATE_KEY = 'mycloud_notice_state';   // 轮播进度（sessionStorage，切模块回来接着播）

  /** 公告列表的签名：内容变了就重新从第一条开始 */
  function noticeSignature(items) { return items.join('\u0001'); }

  function readNoticeState() {
    try { return JSON.parse(sessionStorage.getItem(NOTICE_STATE_KEY) || 'null'); } catch (e) { return null; }
  }

  function saveNoticeState(state) {
    try { sessionStorage.setItem(NOTICE_STATE_KEY, JSON.stringify(state)); } catch (e) { /* 隐私模式忽略 */ }
  }

  const NOTICE_API = '/notice';

  /** 去空、截断到 200 字、最多留 3 条 */
  function normalizeAnnouncements(list) {
    if (!Array.isArray(list)) return [];
    return list
      .map(function (s) { return String(s || '').trim().slice(0, NOTICE_MAX_LEN); })
      .filter(Boolean)
      .slice(0, NOTICE_MAX);
  }

  /** config.js 里的默认公告（服务端从未设置过时使用） */
  function defaultAnnouncements() {
    return normalizeAnnouncements(C.ANNOUNCEMENTS);
  }

  /** 旧版本存在 localStorage 里的公告（只在首次迁移到 Redis 时读一次） */
  function legacyAnnouncements() {
    try {
      return normalizeAnnouncements(JSON.parse(localStorage.getItem(C.ANNOUNCEMENT_KEY) || 'null'));
    } catch (e) {
      return [];
    }
  }

  /**
   * 读取服务端（Redis）公告
   * @returns {Promise<string[]|null>} null = 从未设置过（用 config 默认值）；数组 = 服务端内容（[] 表示用户清空）
   */
  async function fetchAnnouncements() {
    const data = await Http.get(C.API.message + NOTICE_API, { silent: true });
    if (data === null || data === undefined) return null;
    return normalizeAnnouncements(data);
  }

  /** 保存到服务端（Redis），整体覆盖 3 条 */
  function saveAnnouncements(lines) {
    return Http.post(C.API.message + NOTICE_API, { items: lines }, { silent: true });
  }

  /** 公告 HTML：📢 + 轮转文字 + ✎ 编辑；没有公告时显示占位，编辑入口不丢 */
  function noticeHTML(items) {
    const first = items.length ? items[0] : '暂无公告，点右侧 ✎ 添加';
    return '<div class="topbar-notice' + (items.length ? '' : ' is-empty') + '" id="topbarNotice">' +
      '<span class="topbar-notice-icon">📢</span>' +
      '<span class="topbar-notice-viewport">' +
        '<span class="topbar-notice-text" id="topbarNoticeText" title="' + UI.escapeHtml(first) + '">' +
          UI.escapeHtml(first) + '</span>' +
      '</span>' +
      '<button class="topbar-notice-edit" id="btnNoticeEdit" type="button" data-owner title="编辑公告" aria-label="编辑公告">✎</button>' +
    '</div>';
  }

  /**
   * 挂载滚动轮播 + 编辑，返回 stop()（用于替换公告时清定时器）。
   * 流程：文字超出就横向滚完 → 停 5 秒 → 淡出切下一条（不超出就停 5 秒直接切）。
   * opts.provisional=true：只做静态占位，不读/写轮播进度（等 Redis 数据回来再正式启动）。
   * 轮播进度存 sessionStorage，切到别的模块再回来会接着播，而不是从第一条重播。
   */
  function mountNotice(items, onChange, opts) {
    const el = document.getElementById('topbarNotice');
    if (!el) return function () {};
    const viewport = el.querySelector('.topbar-notice-viewport');
    const textEl = el.querySelector('.topbar-notice-text');
    const provisional = !!(opts && opts.provisional);
    const sig = noticeSignature(items);
    let index = 0;
    let timer = null;
    let paused = false;
    let resume = null;

    function clearTimer() {
      if (timer) { clearTimeout(timer); timer = null; }
    }

    function bindEdit() {
      const editBtn = document.getElementById('btnNoticeEdit');
      if (editBtn) {
        editBtn.addEventListener('click', function () { openNoticeEditor(items, onChange); });
      }
    }

    if (!items.length) {
      bindEdit();
      return clearTimer;
    }

    // 占位阶段：只静态显示上次看到的那一条（不启动动画/计时），等 Redis 数据回来再正式续播
    if (provisional) {
      const saved = readNoticeState();
      if (saved && saved.sig === sig && saved.index >= 0 && saved.index < items.length) {
        index = saved.index;
      }
      const text = items[index] || '';
      textEl.textContent = text;
      textEl.title = text;
      bindEdit();
      return clearTimer;
    }

    /** 记录进度：stage = marquee（滚动中）/ hold（停留中） */
    function persist(stage, durMs, atMs, holdMs) {
      if (provisional) return;
      saveNoticeState({
        sig: sig,
        index: index,
        stage: stage,
        at: atMs || Date.now(),
        dur: durMs || 0,
        hold: holdMs || 0
      });
    }

    // 只有“正式”的公告才恢复上次进度；占位数据不碰状态
    if (!provisional) {
      const saved = readNoticeState();
      if (saved && saved.sig === sig && saved.index >= 0 && saved.index < items.length) {
        index = saved.index;
        resume = {
          stage: saved.stage,
          elapsed: Math.max(0, Date.now() - (saved.at || 0)),
          dur: saved.dur || 0,
          hold: saved.hold || 0
        };
      }
    }

    /** 停 ms 毫秒后切下一条（只有一条就重新展示这一条） */
    function waitThenAdvance(ms) {
      clearTimer();
      const left = Math.max(0, typeof ms === 'number' ? ms : NOTICE_HOLD_MS);
      persist('hold', 0, Date.now() - (NOTICE_HOLD_MS - left), left);
      timer = setTimeout(function () {
        timer = null;
        if (items.length > 1) {
          index = (index + 1) % items.length;
          startItem(true, 0);
        } else {
          startItem(false, 0);
        }
      }, left);
    }

    /** 文本宽度 / 溢出距离 */
    function overflowOf() {
      return Math.max(0, Math.ceil(textEl.getBoundingClientRect().width) - viewport.clientWidth);
    }

    /**
     * 直接展示当前条（用于“停留阶段”恢复：不回滚到开头，长文本停在末尾）
     */
    function showHoldItem(leftMs) {
      const text = items[index] || '';
      clearTimer();
      el.classList.remove('is-marquee', 'is-switching');
      el.classList.add('is-marquee-end');
      textEl.textContent = text;
      textEl.title = text;
      textEl.style.removeProperty('--notice-delay');
      textEl.style.removeProperty('--notice-dur');
      const overflow = overflowOf();
      if (overflow > 0) {
        textEl.style.setProperty('--notice-dist', (-overflow) + 'px');
      } else {
        el.classList.remove('is-marquee-end');
      }
      waitThenAdvance(leftMs);
    }

    /**
     * 展示第 index 条；elapsedMs>0 表示从上次的进度继续（用负 animation-delay 跳过已滚部分）。
     */
    function startItem(fade, elapsedMs) {
      clearTimer();
      el.classList.remove('is-paused');

      function apply() {
        const text = items[index] || '';
        el.classList.remove('is-marquee', 'is-marquee-end');
        textEl.classList.remove('is-switching');
        textEl.textContent = text;
        textEl.title = text;
        textEl.style.removeProperty('--notice-dist');
        textEl.style.removeProperty('--notice-dur');
        textEl.style.removeProperty('--notice-delay');

        const overflow = overflowOf();
        if (overflow > 0) {
          const durMs = Math.max(3000, Math.round(overflow / NOTICE_SPEED) * 1000);
          const passed = Math.max(0, elapsedMs || 0);
          if (passed >= durMs) {
            // 离开期间已经滚完：直接进入停留（扣掉多出来的时间）
            waitThenAdvance(Math.max(0, NOTICE_HOLD_MS - (passed - durMs)));
            return;
          }
          textEl.style.setProperty('--notice-dist', (-overflow) + 'px');
          textEl.style.setProperty('--notice-dur', (durMs / 1000) + 's');
          if (passed > 0) textEl.style.setProperty('--notice-delay', (-passed / 1000) + 's');
          el.classList.add('is-marquee');
          persist('marquee', durMs, Date.now() - passed, 0);
        } else {
          waitThenAdvance(NOTICE_HOLD_MS);
        }
      }

      if (fade) {
        textEl.classList.add('is-switching');
        setTimeout(apply, 180);
      } else {
        apply();
      }
    }

    // 滚动结束 → 停 5 秒再切下一条
    textEl.addEventListener('animationend', function (e) {
      if (e.target !== textEl || paused) return;
      waitThenAdvance(NOTICE_HOLD_MS);
    });

    // 悬浮暂停（滚动 + 计时）；移开后当前条重新展示
    el.addEventListener('mouseenter', function () {
      paused = true;
      clearTimer();
      el.classList.add('is-paused');
    });
    el.addEventListener('mouseleave', function () {
      paused = false;
      startItem(false, 0);
    });

    // 第一条：停留阶段就停在原地等，滚动阶段就从中途接着滚
    if (resume && resume.stage === 'hold') {
      showHoldItem(Math.max(0, (resume.hold || NOTICE_HOLD_MS) - resume.elapsed));
    } else {
      startItem(false, resume ? resume.elapsed : 0);
    }

    bindEdit();
    return clearTimer;
  }

  /**
   * 编辑公告：卡片列表（最多 3 条）+「添加公告」，不再一上来摆三个空框。
   * 卡片默认只读展示正文（超过 3 行省略），点「编辑」或正文才展开成 textarea，
   * 点「完成」收起；点弹窗「保存」时整体覆盖 Redis（空卡片自动忽略）。
   */
  function openNoticeEditor(items, onChange) {
    const drafts = items.slice(0, NOTICE_MAX);
    let editing = -1;      // 正在编辑的卡片下标；-1 = 全部只读

    /** 把正在编辑的 textarea 内容写回 drafts（切换卡片 / 删除 / 点保存前调用） */
    function syncEditing(bodyEl) {
      if (editing < 0) return;
      const area = bodyEl.querySelector('#noticeDraft' + editing);
      if (area) drafts[editing] = area.value;
    }

    const modal = UI.modal({
      title: '编辑公告',
      body:
        '<div class="notice-editor-list" id="noticeEditorList"></div>' +
        '<div class="notice-editor-foot">' +
          '<button class="btn btn-ghost btn-sm" id="btnNoticeAdd" type="button">+ 添加公告</button>' +
          '<span class="form-tip">最多 ' + NOTICE_MAX + ' 条 · 每条 ' + NOTICE_MAX_LEN +
            ' 字 · 保存在服务器（Redis）</span>' +
        '</div>',
      okText: '保存',
      onOk: async function (bodyEl) {
        syncEditing(bodyEl);
        const lines = drafts
          .map(function (text) { return String(text || '').trim().slice(0, NOTICE_MAX_LEN); })
          .filter(Boolean)
          .slice(0, NOTICE_MAX);
        try {
          await saveAnnouncements(lines);
        } catch (e) {
          UI.toast('公告保存失败：' + (e.message || '请稍后再试'), 'error');
          return false;      // 保存失败时不关闭弹窗，避免内容丢失
        }
        UI.toast(lines.length ? '公告已更新' : '公告已清空', 'success');
        if (typeof onChange === 'function') onChange(lines);
      }
    });

    const bodyEl = modal.body;
    const listEl = bodyEl.querySelector('#noticeEditorList');
    const addBtn = bodyEl.querySelector('#btnNoticeAdd');

    /** 单张卡片：只读态是正文，编辑态是 textarea + 字数 */
    function cardHTML(text, index) {
      const value = text || '';
      const isEditing = index === editing;
      return '' +
        '<div class="notice-item' + (isEditing ? ' is-editing' : '') + '">' +
          '<div class="notice-item-head">' +
            '<span class="notice-item-title"><span class="notice-item-no">' + (index + 1) + '</span>' +
              '公告 ' + (index + 1) + '</span>' +
            (isEditing
              ? '<button class="btn-text btn-sm" data-notice-done="' + index + '" type="button">完成</button>'
              : '<span class="notice-item-actions">' +
                  '<button class="btn-text btn-sm" data-notice-edit="' + index + '" type="button">编辑</button>' +
                  '<button class="btn-text danger btn-sm" data-notice-del="' + index + '" type="button">删除</button>' +
                '</span>') +
          '</div>' +
          (isEditing
            ? '<textarea class="textarea notice-item-area" id="noticeDraft' + index + '" rows="3" maxlength="' +
                NOTICE_MAX_LEN + '" placeholder="写点什么…（不超过 ' + NOTICE_MAX_LEN + ' 字）">' +
                UI.escapeHtml(value) + '</textarea>' +
              '<div class="notice-item-foot"><span class="notice-item-count" id="noticeCount' + index + '">' +
                value.length + ' / ' + NOTICE_MAX_LEN + '</span></div>'
            : '<div class="notice-item-text" data-notice-edit="' + index + '" title="点击编辑">' +
                UI.escapeHtml(value) + '</div>') +
        '</div>';
    }

    function render(focusEditing) {
      if (!drafts.length) {
        listEl.innerHTML = '<div class="notice-editor-empty">还没有公告，点下面「+ 添加公告」写一条吧</div>';
      } else {
        listEl.innerHTML = drafts.map(cardHTML).join('');
      }
      const full = drafts.length >= NOTICE_MAX;
      addBtn.disabled = full;
      addBtn.textContent = full ? '最多 ' + NOTICE_MAX + ' 条' : '+ 添加公告';
      addBtn.title = full ? '公告最多 ' + NOTICE_MAX + ' 条' : '添加一条公告';

      if (focusEditing && editing >= 0) {
        const area = listEl.querySelector('#noticeDraft' + editing);
        if (area) {
          area.focus();
          // 光标放到末尾，接着往下写更顺手
          const end = area.value.length;
          try { area.setSelectionRange(end, end); } catch (e) { /* 忽略 */ }
        }
      }
    }

    /* 卡片上的编辑 / 完成 / 删除（事件委托，重渲染后不用重复绑定） */
    listEl.addEventListener('click', function (event) {
      const editEl = event.target.closest('[data-notice-edit]');
      const doneBtn = event.target.closest('[data-notice-done]');
      const delBtn = event.target.closest('[data-notice-del]');

      if (delBtn) {
        syncEditing(bodyEl);
        const index = Number(delBtn.getAttribute('data-notice-del'));
        drafts.splice(index, 1);
        if (editing === index) editing = -1;
        else if (editing > index) editing -= 1;
        render(false);
        return;
      }

      if (doneBtn) {
        syncEditing(bodyEl);
        editing = -1;
        render(false);
        return;
      }

      if (editEl) {
        // 点正文进入编辑；正在拖选文字时不打断
        if (editEl.classList.contains('notice-item-text')) {
          const selected = window.getSelection ? String(window.getSelection()) : '';
          if (selected) return;
        }
        syncEditing(bodyEl);
        editing = Number(editEl.getAttribute('data-notice-edit'));
        render(true);
      }
    });

    /* 编辑态实时字数 */
    listEl.addEventListener('input', function (event) {
      const area = event.target.closest('.notice-item-area');
      if (!area) return;
      const index = String(area.id || '').replace('noticeDraft', '');
      const count = bodyEl.querySelector('#noticeCount' + index);
      if (count) count.textContent = area.value.length + ' / ' + NOTICE_MAX_LEN;
    });

    addBtn.addEventListener('click', function () {
      if (drafts.length >= NOTICE_MAX) {
        UI.toast('公告最多 ' + NOTICE_MAX + ' 条', 'warning');
        return;
      }
      syncEditing(bodyEl);
      drafts.push('');
      editing = drafts.length - 1;
      render(true);
    });

    render(false);
    return modal;
  }

  /**
   * 修改个人信息（目前只有“个人介绍”，即首页资料卡邮箱下面那行）。
   * 打开前先拉一次 /user/me，避免用旧缓存把已有介绍覆盖成空。
   */
  async function openProfileEditor() {
    let user = getUser() || {};
    try {
      const me = await Http.get(C.API.user + '/me', { silent: true });
      if (me) {
        user = updateUser({
          userId: me.id !== undefined && me.id !== null ? me.id : user.userId,
          username: me.username || user.username,
          email: me.email || '',
          bio: me.bio || '',
          avatar: me.avatar || ''
        });
      }
    } catch (e) { /* 接口不可用时用缓存兜底 */ }

    UI.modal({
      title: '修改个人信息',
      body:
        '<div class="form-item"><label class="form-label">账号</label>' +
          '<input class="input" value="' + UI.escapeHtml(user.username || '') + '" disabled></div>' +
        '<div class="form-item"><label class="form-label">邮箱</label>' +
          '<input class="input" value="' + UI.escapeHtml(user.email || '—') + '" disabled></div>' +
        '<div class="form-item"><label class="form-label">个人介绍</label>' +
          '<textarea class="textarea" id="profileBio" rows="4" maxlength="200" ' +
            'placeholder="介绍一下自己，会显示在首页资料卡邮箱下面">' +
          UI.escapeHtml(user.bio || '') + '</textarea></div>',
      okText: '保存',
      onOk: async function (bodyEl) {
        const bio = bodyEl.querySelector('#profileBio').value.trim();
        try {
          await Http.post(C.API.user + '/me/profile', { bio: bio });
        } catch (e) {
          return false;   // 失败提示已由 Http 层 toast，保持弹窗不关闭
        }
        const updated = updateUser({ bio: bio });
        UI.toast('个人信息已保存', 'success');
        window.dispatchEvent(new CustomEvent('mycloud:user-updated', { detail: updated }));
      }
    });
  }

  /* ---------------- 顶栏 ---------------- */
  /**
   * 用法：页面里放 <header class="topbar" id="topbar"></header>，然后 Auth.initTopbar('message')
   * @param {string} activeKey 当前页面对应的模块 key，用于高亮
   * @param {{hideNav?: boolean}} [options] hideNav=true 时不渲染顶栏水平导航（首页改用左侧悬浮导航）
   */
  function initTopbar(activeKey, options) {
    const bar = document.getElementById('topbar');
    if (!bar) return;
    const opts = options || {};

    const user = getUser() || {};
    const name = user.username || '用户';
    const announcements = defaultAnnouncements();
    const nav = opts.hideNav ? '' : '<nav class="topbar-nav">' + MODULES.map(function (m) {
      return '<a href="' + pageUrl(m.page) + '"' + (m.key === activeKey ? ' class="active"' : '') + '>' + m.name + '</a>';
    }).join('') + '</nav>';

    bar.innerHTML =
      '<div class="topbar-left">' +
        '<a class="brand" href="' + pageUrl('home.html') + '"><span class="logo">云</span>myCloud</a>' +
        '<div class="topbar-notice-slot" id="noticeSlot">' + noticeHTML(announcements) + '</div>' +
      '</div>' +
      nav +
      '<form class="topbar-search" id="topbarSearch" role="search">' +
        '<input class="topbar-search-input" id="topbarSearchInput" type="search" ' +
          'placeholder="搜索全部内容" autocomplete="off" aria-label="搜索全部内容">' +
      '</form>' +
      '<div class="topbar-right">' +
        (isLogin()
          ? '<div class="user-menu" id="userMenu">' +
              '<button class="user-chip" id="userMenuToggle" type="button" aria-haspopup="true" aria-expanded="false">' +
                '<span class="avatar">' + avatarInner(avatarSrc(user.avatar), name) + '</span>' +
                '<span class="user-name">' + UI.escapeHtml(name) + '</span>' +
                '<span class="user-caret">▾</span>' +
              '</button>' +
              '<div class="user-menu-panel" role="menu">' +
                '<button class="user-menu-item" id="btnEditProfile" type="button">修改个人信息</button>' +
                '<button class="user-menu-item danger" id="btnLogout" type="button">退出</button>' +
              '</div>' +
            '</div>'
          : '<a class="btn btn-primary btn-sm" id="btnGoLogin" href="' + pageUrl('index.html') + '">登录</a>') +
      '</div>';

    // 游客 / 非站长：隐藏写操作按钮（CSS 依赖 body 上的 is-guest / is-owner）
    applyRoleClass();
    // 登录用户：异步拉一次 /user/me 拿 owner 标记，再应用一次角色样式。
    // 登录接口只返回 token，localStorage 里一开始没有 owner 字段，
    // 不补这一步站长自己的按钮也会被藏起来。
    if (isLogin()) {
      loadMe().then(function () { applyRoleClass(); }).catch(function () {});
    }

    const btn = document.getElementById('btnLogout');
    if (btn) btn.addEventListener('click', function () { logout(); });

    // 顶栏搜索：回车跳到 search.html?q=xxx（搜索页由 pages/search.js 负责）
    const searchForm = document.getElementById('topbarSearch');
    if (searchForm) {
      searchForm.addEventListener('submit', function (event) {
        event.preventDefault();
        const input = document.getElementById('topbarSearchInput');
        const q = ((input && input.value) || '').trim();
        if (!q) {
          if (input) input.focus();
          return;
        }
        // 注意：pageUrl 会给地址追加 ?t=时间戳，所以 q 必须一起交给它，
        // 否则会拼成 search.html?t=xxx?q=yyy（两个问号），搜索结果页读不到 q
        location.href = pageUrl('search.html?q=' + encodeURIComponent(q));
      });
    }

    // 账号菜单：悬浮/键盘聚焦展开，触屏点一下也能开
    const menu = document.getElementById('userMenu');
    const menuToggle = document.getElementById('userMenuToggle');
    if (menu && menuToggle) {
      function setMenuOpen(open) {
        menu.classList.toggle('is-open', open);
        menuToggle.setAttribute('aria-expanded', open ? 'true' : 'false');
      }
      menuToggle.addEventListener('click', function (event) {
        event.stopPropagation();
        setMenuOpen(!menu.classList.contains('is-open'));
      });
      document.addEventListener('click', function (event) {
        if (!menu.contains(event.target)) setMenuOpen(false);
      });
    }

    const editProfileBtn = document.getElementById('btnEditProfile');
    if (editProfileBtn) {
      editProfileBtn.addEventListener('click', function () {
        if (menu) menu.classList.remove('is-open');
        openProfileEditor();
      });
    }

    // 公告：先用 config 默认值做静态占位，再用 Redis 内容正式启动轮播（进度接着上次）
    let stopNotice = function () {};
    let currentItems = announcements;
    let noticeTouched = false;   // 用户已经手动保存过，忽略这次异步返回
    let noticeReal = false;      // 是否已经用真实数据启动过（决定是否恢复进度）

    function sameList(a, b) {
      if (a.length !== b.length) return false;
      for (let i = 0; i < a.length; i++) {
        if (a[i] !== b[i]) return false;
      }
      return true;
    }

    function onNoticeEdited(lines) {
      noticeTouched = true;
      refreshNotice(lines, true);
    }

    function refreshNotice(lines, real) {
      const force = !!real && !noticeReal;   // 占位 → 正式：即使内容一样也要重启一次
      if (!force && sameList(lines, currentItems)) return;
      currentItems = lines;
      if (real) noticeReal = true;
      stopNotice();
      const slot = document.getElementById('noticeSlot');
      if (slot) slot.innerHTML = noticeHTML(lines);
      stopNotice = mountNotice(lines, onNoticeEdited, { provisional: !noticeReal });
    }

    stopNotice = mountNotice(announcements, onNoticeEdited, { provisional: true });

    // Redis 为准：null = 从未设置过 → 迁移旧 localStorage 或把默认值写进去；[] = 用户清空
    fetchAnnouncements().then(function (remote) {
      if (noticeTouched || !bar.isConnected) return;
      if (remote !== null) {
        refreshNotice(remote, true);
        return;
      }
      const legacy = legacyAnnouncements();
      const seed = legacy.length ? legacy : announcements;
      saveAnnouncements(seed).catch(function () { /* 首次写入失败就下次再试 */ });
      refreshNotice(seed, true);
    }).catch(function () {
      // 接口不可用：用默认值正式启动（否则会一直停在占位、不轮播）
      if (!noticeTouched && !noticeReal) refreshNotice(announcements, true);
    });
  }

  window.Auth = {
    getToken: getToken,
    isLogin: isLogin,
    isOwner: isOwner,
    applyRoleClass: applyRoleClass,
    getUser: getUser,
    setUser: setUser,
    updateUser: updateUser,
    loadMe: loadMe,
    setAvatar: setAvatar,
    avatarSrc: avatarSrc,
    avatarInner: avatarInner,
    currentUserId: currentUserId,
    login: login,
    register: register,
    getCaptcha: getCaptcha,
    logout: logout,
    requireLogin: requireLogin,
    initTopbar: initTopbar,
    openProfileEditor: openProfileEditor,
    renderSideDock: renderSideDock,
    initSideDock: initSideDock,
    pageUrl: pageUrl,
    MODULES: MODULES
  };
})();
