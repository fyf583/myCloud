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

  /** 拉取当前用户资料（username / email / avatar），失败静默，不阻塞页面渲染 */
  async function loadMe() {
    const cached = getUser() || {};
    try {
      const data = await Http.get(C.API.user + '/me', { silent: true });
      if (!data) return cached;
      return updateUser({
        userId: data.id !== undefined && data.id !== null ? data.id : cached.userId,
        username: data.username || cached.username,
        email: data.email || '',
        avatar: data.avatar || ''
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
    location.href = pageUrl('index.html');
  }

  /** 页面守卫：未登录跳回登录页 */
  function requireLogin() {
    if (!isLogin()) {
      location.replace(pageUrl('index.html'));
      return false;
    }
    return true;
  }

  /* ---------------- 模块清单 ---------------- */
  const MODULES = [
    { key: 'message', name: '留言板', icon: '💬', desc: '公告与留言互动', page: 'message.html', done: true },
    { key: 'note', name: '笔记本', icon: '📒', desc: '笔记内容与分组管理', page: 'note.html', done: true },
    { key: 'diary', name: '日记本', icon: '📔', desc: '记录每天的心情', page: 'diary.html', done: true },
    { key: 'album', name: '相册', icon: '🖼️', desc: '照片上传与浏览', page: 'album.html', done: true },
    { key: 'todo', name: '待做日程', icon: '✅', desc: '待办清单与截止时间', page: 'todo.html', done: true },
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
   * 鼠标悬浮或键盘聚焦时由 layout.css 的 .side-dock:hover 展开成完整名称 + 说明。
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
    const nav = opts.hideNav ? '' : '<nav class="topbar-nav">' + MODULES.map(function (m) {
      return '<a href="' + pageUrl(m.page) + '"' + (m.key === activeKey ? ' class="active"' : '') + '>' + m.name + '</a>';
    }).join('') + '</nav>';

    bar.innerHTML =
      '<div class="topbar-left">' +
        '<a class="brand" href="' + pageUrl('home.html') + '"><span class="logo">云</span>myCloud</a>' +
      '</div>' +
      nav +
      '<div class="topbar-right">' +
        '<span class="user-chip"><span class="avatar">' + avatarInner(avatarSrc(user.avatar), name) + '</span>' +
          UI.escapeHtml(name) + '</span>' +
        '<button class="btn btn-ghost btn-sm" id="btnLogout" type="button">退出</button>' +
      '</div>';

    const btn = document.getElementById('btnLogout');
    if (btn) btn.addEventListener('click', function () { logout(); });
  }

  window.Auth = {
    getToken: getToken,
    isLogin: isLogin,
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
    renderSideDock: renderSideDock,
    initSideDock: initSideDock,
    pageUrl: pageUrl,
    MODULES: MODULES
  };
})();
