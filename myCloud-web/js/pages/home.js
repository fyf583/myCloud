/**
 * pages/home.js —— 首页
 * Bento 卡片墙：资料卡 / 最新照片相框 / 留言板（留言缓缓飘过） / 近三天日记
 * 接口：GET /user/me、GET /album、GET /message、POST /message、GET /diary
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('home', { hideNav: true });
  Auth.initSideDock('home');

  const $ = function (id) { return document.getElementById(id); };

  /** 相册/文件返回的是相对网关路径，这里补全；data: 与完整 URL 原样返回 */
  function absoluteUrl(url) {
    if (!url) return '';
    if (/^(https?:)?\/\//i.test(url) || url.indexOf('data:') === 0) return url;
    return CONFIG.BASE_URL + (url.charAt(0) === '/' ? url : '/' + url);
  }

  /* ================= 资料卡 / 头像 ================= */
  const avatarBox = $('avatarBox');
  const avatarFallback = $('avatarFallback');
  const avatarHint = $('avatarHint');
  const fileInput = $('avatarFile');

  function renderProfile(u) {
    const user = u || {};
    const username = user.username || '朋友';
    $('welcome').textContent = (user.bio || '').trim() || ('你好，' + username);
    $('profileName').textContent = username;
    $('profileEmail').textContent = user.email || '—';
    avatarFallback.textContent = String(username.charAt(0) || '?');

    // 先清掉旧图片再按需插入：img 必须紧挨着 fallback，
    // 否则 .avatar-img + .avatar-fallback 的隐藏规则不生效
    const old = avatarBox.querySelector('img.avatar-img');
    if (old) old.remove();
    if (user.avatar) {
      const img = document.createElement('img');
      img.className = 'avatar-img';
      img.alt = '头像';
      img.src = Auth.avatarSrc(user.avatar);
      img.addEventListener('error', function () { img.remove(); });
      avatarBox.insertBefore(img, avatarFallback);
    }
  }

  // 资料卡固定显示「站长」的资料：游客和其他账号登录后看到的都是同一个人
  // 先渲染缓存避免闪烁，再异步拉公开接口 /user/owner（不需要登录）
  const OWNER_CACHE_KEY = 'mycloud_owner_profile';
  function readOwnerCache() {
    try { return JSON.parse(localStorage.getItem(OWNER_CACHE_KEY) || 'null'); } catch (e) { return null; }
  }
  function fetchOwnerProfile() {
    return Http.get(CONFIG.API.user + '/owner', { auth: false, silent: true }).then(function (u) {
      try { localStorage.setItem(OWNER_CACHE_KEY, JSON.stringify(u || {})); } catch (e) { /* 隐私模式忽略 */ }
      renderProfile(u);
    });
  }

  renderProfile(readOwnerCache() || Auth.getUser());
  fetchOwnerProfile().catch(function () { /* 拿不到就保持缓存，不打断页面 */ });

  // 站长改完个人信息后刷新资料卡
  window.addEventListener('mycloud:user-updated', function () {
    fetchOwnerProfile().catch(function () {});
  });

  avatarBox.addEventListener('click', function () {
    if (avatarBox.classList.contains('uploading')) return;
    // 资料卡固定显示站长，头像也只有站长能改
    if (!Auth.isOwner()) {
      UI.toast('仅站长可修改头像', 'warning');
      return;
    }
    fileInput.click();
  });

  fileInput.addEventListener('change', async function () {
    const file = fileInput.files && fileInput.files[0];
    fileInput.value = '';
    if (!file) return;
    if (!/^image\//i.test(file.type)) {
      UI.toast('请选择图片文件', 'warning');
      return;
    }

    avatarBox.classList.add('uploading');
    avatarHint.textContent = '上传中…';
    try {
      // 压到 256px / JPEG 0.85（约 20KB），避免把几 MB 原图塞进 Redis 和 localStorage
      const blob = await compressImage(file, 256, 0.85);
      const form = new FormData();
      form.append('file', blob, 'avatar.jpg');

      const dataUrl = await Http.postForm(CONFIG.API.user + '/me/avatar', form);
      Auth.setAvatar(dataUrl);
      renderProfile(Auth.getUser());
      Auth.initTopbar('home', { hideNav: true });   // 顶栏小头像同步刷新
      UI.toast('头像已更新', 'success');
    } catch (e) {
      // 接口错误已由 Http 层 toast，这里只兜底图片处理失败
      if (e && e.message === 'IMAGE_PROCESS_FAILED') {
        UI.toast('图片处理失败，换一张试试', 'error');
      }
    } finally {
      avatarBox.classList.remove('uploading');
      avatarHint.textContent = '更换';
    }
  });

  /**
   * canvas 压缩图片
   * 注意：先铺白底，否则透明 PNG 转 JPEG 后透明区域会变黑
   */
  function compressImage(file, maxSize, quality) {
    return new Promise(function (resolve, reject) {
      const url = URL.createObjectURL(file);
      const img = new Image();
      img.onload = function () {
        try {
          const scale = Math.min(1, maxSize / Math.max(img.width, img.height));
          const width = Math.max(1, Math.round(img.width * scale));
          const height = Math.max(1, Math.round(img.height * scale));
          const canvas = document.createElement('canvas');
          canvas.width = width;
          canvas.height = height;
          const ctx = canvas.getContext('2d');
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, width, height);
          ctx.drawImage(img, 0, 0, width, height);
          canvas.toBlob(function (blob) {
            URL.revokeObjectURL(url);
            if (blob) resolve(blob);
            else reject(new Error('IMAGE_PROCESS_FAILED'));
          }, 'image/jpeg', quality);
        } catch (err) {
          URL.revokeObjectURL(url);
          reject(new Error('IMAGE_PROCESS_FAILED'));
        }
      };
      img.onerror = function () {
        URL.revokeObjectURL(url);
        reject(new Error('IMAGE_PROCESS_FAILED'));
      };
      img.src = url;
    });
  }

  /* ================= 近三天日记 ================= */
  /** 兼容 "2026-11-28T14:23:05" / "2026-11-28 14:23:05" */
  function toDate(value) {
    if (!value) return null;
    const d = new Date(String(value).replace(' ', 'T'));
    return isNaN(d.getTime()) ? null : d;
  }

  function startOfDay(d) {
    return new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
  }

  /** 取今天 / 昨天 / 前天三天内的日记，每天只保留最新一条，最多 3 条 */
  function pickRecentDiaries(list) {
    const today = startOfDay(new Date());
    const picked = [];
    const seen = {};
    (list || []).forEach(function (d) {
      const time = toDate(d.createTime);
      if (!time) return;
      const days = Math.round((today - startOfDay(time)) / 86400000);
      if (days < 0 || days > 2) return;     // 只要近三天
      if (seen[days]) return;               // 同一天只留最新一条
      seen[days] = true;
      picked.push(d);
    });
    return picked.slice(0, 3);
  }

  function dayLabel(value) {
    const d = toDate(value);
    if (!d) return '';
    const week = ['日', '一', '二', '三', '四', '五', '六'];
    const today = startOfDay(new Date());
    const days = Math.round((today - startOfDay(d)) / 86400000);
    const prefix = days === 0 ? '今天' : (days === 1 ? '昨天' : (days === 2 ? '前天' : ''));
    return (prefix ? prefix + ' · ' : '') + (d.getMonth() + 1) + '/' + d.getDate() + ' 周' + week[d.getDay()];
  }

  async function loadDiary() {
    const box = $('homeDiary');
    try {
      const data = await Http.get(CONFIG.API.diary, { query: { pageSize: 20 }, silent: true });
      const list = pickRecentDiaries(Http.normalizePage(data).list);
      if (!list.length) {
        box.innerHTML = UI.emptyHTML('近三天还没有写日记', '📔');
        return;
      }
      box.innerHTML = list.map(function (d) {
        return '' +
          '<div class="mini-item">' +
            '<div class="mini-date">' + UI.escapeHtml(dayLabel(d.createTime)) + '</div>' +
            '<div class="mini-text">' + UI.escapeHtml(d.diary) + '</div>' +
          '</div>';
      }).join('');
    } catch (e) {
      box.innerHTML = UI.emptyHTML('日记加载失败', '⚠️');
    }
  }

  /* ================= 最新照片相框 ================= */
  async function loadFrame() {
    const box = $('homeFrame');
    try {
      const data = await Http.get(CONFIG.API.album, { query: { pageSize: 1 }, silent: true });
      const photo = (Http.normalizePage(data).list || [])[0];
      if (!photo || !photo.url) {
        box.innerHTML =
          '<div class="photo-frame photo-frame-empty">' +
            '<span class="icon">🖼️</span><span>还没有照片</span>' +
          '</div>' +
          '<div class="frame-caption"><span class="name">去相册上传第一张</span>' +
            '<a class="btn-text btn-sm" href="album.html">上传</a></div>';
        return;
      }
      box.innerHTML =
        '<div class="photo-frame">' +
          '<img src="' + UI.escapeHtml(absoluteUrl(photo.url)) + '" alt="' + UI.escapeHtml(photo.photoName || '') + '">' +
        '</div>' +
        '<div class="frame-caption">' +
          '<span class="name">' + UI.escapeHtml(photo.photoName || '未命名') + '</span>' +
          '<a class="btn-text btn-sm" href="album.html">相册</a>' +
        '</div>';
    } catch (e) {
      box.innerHTML = '<div class="photo-frame photo-frame-empty"><span class="icon">⚠️</span><span>照片加载失败</span></div>';
    }
  }

  /* ================= 留言板：留言从右往左慢慢飘 ================= */
  const BOARD_MAX = 12;

  /**
   * 计算每条的漂移距离（容器宽 + 自身宽 + 余量），并分配泳道与速度。
   * 用 CSS 变量 --dist 交给 @keyframes boardDrift，避免用 left 动画造成频繁重排。
   */
  function layoutBoard() {
    const stream = $('boardStream');
    if (!stream) return;
    const items = Array.prototype.slice.call(stream.querySelectorAll('.board-item'));
    if (!items.length) return;

    const w = stream.clientWidth || 480;
    const h = stream.clientHeight || 180;
    const lanes = Math.max(2, Math.min(4, Math.floor(h / 46)));
    const step = lanes > 1 ? (h - 36) / (lanes - 1) : 0;
    // 同一泳道用固定速度：速度一致就永远不会追尾，只靠负延迟错开间距
    const speeds = [24, 30, 36, 42];

    items.forEach(function (el, i) {
      const lane = i % lanes;
      el.style.top = Math.round(Math.min(6 + lane * step, h - 34)) + 'px';
      el.style.setProperty('--dist', Math.round(w + el.offsetWidth + 40) + 'px');
      el.style.animationDuration = speeds[lane % speeds.length] + 's';  // 24~42 秒，慢慢飘
      el.style.animationDelay = (-(i * 4.3)).toFixed(1) + 's';          // 负延迟：一进页面已有留言在半路
    });
  }

  function renderBoard(list) {
    const stream = $('boardStream');
    if (!list.length) {
      stream.innerHTML = '<div class="board-empty">还没有留言，说一句让它飘过去～</div>';
      return;
    }
    stream.innerHTML = list.map(function (m) {
      return '<div class="board-item">💬 ' + UI.escapeHtml(m.message) + '</div>';
    }).join('');
    layoutBoard();
  }

  async function loadBoard() {
    try {
      const data = await Http.get(CONFIG.API.message, { query: { pageSize: BOARD_MAX }, silent: true });
      renderBoard(Http.normalizePage(data).list);
    } catch (e) {
      renderBoard([]);
    }
  }

  $('boardForm').addEventListener('submit', async function (event) {
    event.preventDefault();
    const input = $('boardInput');
    const text = input.value.trim();
    if (!text) {
      UI.toast('先写点什么吧', 'warning');
      return;
    }
    const restore = UI.btnLoading($('boardSend'), '发送中');
    try {
      await Http.post(CONFIG.API.message, { message: text });
      input.value = '';
      UI.toast('留言已发送', 'success');
      await loadBoard();
    } catch (e) {
      // 失败提示已由 Http 层 toast
    } finally {
      restore();
    }
  });

  // 窗口尺寸变化后重新计算漂移距离
  let resizeTimer = null;
  window.addEventListener('resize', function () {
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(layoutBoard, 200);
  });

  /* ================= 初始化 ================= */
  loadBoard();
  loadDiary();
  loadFrame();
})();
