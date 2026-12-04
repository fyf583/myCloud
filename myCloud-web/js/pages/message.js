/**
 * pages/message.js —— 留言板
 * 对应接口（myCloud.md 第 2 章）：
 *   GET  /message                 显示留言（游标分页）
 *   POST /message                 发布留言
 *   POST /message/{messageId}     删除留言（软删除）
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('message', { hideNav: true });
  Auth.initSideDock('message');

  const $ = function (id) { return document.getElementById(id); };
  const listEl = $('messageList');
  const moreWrap = $('loadMoreWrap');
  const input = $('messageInput');
  const composeCard = $('composeCard');
  const btnWrite = $('btnWrite');

  const state = {
    items: [],
    cursorId: null,
    cursorTime: null,
    hasMore: true,
    loading: false
  };

  /* ---------------- 渲染 ---------------- */
  function renderList() {
    if (!state.items.length) {
      listEl.innerHTML = UI.emptyHTML('还没有留言，说点什么吧～', '💬');
      return;
    }
    listEl.innerHTML = state.items.map(function (item) {
      return '' +
        '<div class="list-item" data-id="' + item.id + '">' +
          '<div class="list-item-main">' +
            '<div class="list-item-title">' + UI.escapeHtml(item.message) + '</div>' +
            '<button class="btn-text danger btn-sm" data-del="' + item.id + '" type="button">删除</button>' +
          '</div>' +
          '<div class="list-item-meta">#' + item.id + ' · ' + UI.escapeHtml(UI.formatTime(item.createTime)) + '</div>' +
        '</div>';
    }).join('');
  }

  function renderMore(mode) {
    if (mode === 'loading') {
      moreWrap.innerHTML = '<div class="loading">加载中</div>';
    } else if (mode === 'more') {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnMore" type="button">加载更多</button>';
      $('btnMore').addEventListener('click', function () { loadPage(false); });
    } else if (mode === 'end') {
      moreWrap.innerHTML = state.items.length ? '<div class="no-more">— 没有更多了 —</div>' : '';
    } else if (mode === 'error') {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnRetry" type="button">加载失败，点击重试</button>';
      $('btnRetry').addEventListener('click', function () { loadPage(true); });
    }
  }

  /* ---------------- 数据 ---------------- */
  async function loadPage(reset) {
    if (state.loading) return;
    state.loading = true;
    if (reset) {
      state.cursorId = null;
      state.cursorTime = null;
      state.hasMore = true;
    }
    renderMore('loading');

    const payload = { pageSize: CONFIG.PAGE_SIZE };
    if (!reset && state.cursorId) {
      payload.cursorId = state.cursorId;
      payload.cursorTime = state.cursorTime;
    }

    try {
      // 注意：后端 MessageController 用 @RequestBody 接收分页参数，所以这里用 data（GET 带 body）。
      // 若后端后续改成 Query 参数，把 { query: payload } 换成 { query: payload } 即可。
      const data = await Http.get(CONFIG.API.message, { query: payload });
      const page = Http.normalizePage(data);

      state.items = reset ? page.list : state.items.concat(page.list);
      state.hasMore = page.hasMore;
      state.cursorId = page.cursorId;
      state.cursorTime = page.cursorTime;

      renderList();
      renderMore(state.hasMore ? 'more' : 'end');
    } catch (e) {
      renderMore('error');
      if (!state.items.length) listEl.innerHTML = UI.emptyHTML('加载失败：' + (e.message || '未知错误'), '⚠️');
    } finally {
      state.loading = false;
    }
  }

  /* ---------------- 写留言（默认收起，点按钮才展开） ---------------- */
  function openCompose() {
    composeCard.classList.remove('hidden');
    btnWrite.classList.add('hidden');
    input.focus();
    // 页面比较长时，展开后把输入区带进视野
    if (composeCard.scrollIntoView) {
      composeCard.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }
  }

  /** 收起只是隐藏，已输入的内容保留；发送成功时才清空 */
  function closeCompose() {
    composeCard.classList.add('hidden');
    btnWrite.classList.remove('hidden');
  }

  // 游客也能看到「写留言」，点了强制去登录（留言是唯一对登录用户开放的功能）
  btnWrite.addEventListener('click', function () {
    if (!Auth.isLogin()) {
      UI.toast('登录后才能留言', 'warning');
      setTimeout(function () { location.href = 'index.html'; }, 700);
      return;
    }
    openCompose();
  });
  $('btnCancelWrite').addEventListener('click', closeCompose);
  input.addEventListener('keydown', function (event) {
    if (event.key === 'Escape') closeCompose();
  });

  /* ---------------- 发布 ---------------- */
  $('btnSend').addEventListener('click', async function () {
    const message = input.value.trim();
    if (!message) return UI.toast('留言内容不能为空', 'warning');
    if (message.length > 500) return UI.toast('留言最多 500 字', 'warning');

    const btn = $('btnSend');
    const restore = UI.btnLoading(btn, '发送中');
    try {
      // 后端只接收 message：status/createTime 由服务端填充
      await Http.post(CONFIG.API.message, { message: message });
      UI.toast('留言已发送', 'success');
      input.value = '';
      updateCount();
      closeCompose();
      state.items = [];
      await loadPage(true);
    } catch (e) {
      /* 错误提示已在 request.js 中统一 toast */
    } finally {
      restore();
    }
  });

  /* ---------------- 删除 ---------------- */
  listEl.addEventListener('click', async function (event) {
    const btn = event.target.closest('[data-del]');
    if (!btn) return;
    const id = btn.getAttribute('data-del');

    const ok = await UI.confirm('确定删除这条留言吗？（软删除，管理员可恢复）');
    if (!ok) return;

    try {
      await Http.post(CONFIG.API.message + '/' + id);
      UI.toast('删除成功', 'success');
      state.items = state.items.filter(function (item) { return String(item.id) !== String(id); });
      renderList();
      if (!state.items.length) renderMore('loading'), loadPage(true);
    } catch (e) { /* 已 toast */ }
  });

  /* ---------------- 刷新 ---------------- */
  $('btnRefresh').addEventListener('click', function () {
    state.items = [];
    loadPage(true);
  });

  /* ---------------- 字数统计 ---------------- */
  function updateCount() {
    $('charCount').textContent = input.value.length;
  }
  input.addEventListener('input', updateCount);

  /* ---------------- 初始化 ---------------- */
  loadPage(true);
})();
