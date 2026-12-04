/**
 * pages/file.js —— 文件分享
 * 接口：GET /file（列表）、POST /file（上传，multipart/form-data）、
 *       GET /file/{fileId}（下载地址）、POST /file/rm/{fileId}（删除）
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('file', { hideNav: true });
  Auth.initSideDock('file');

  const $ = function (id) { return document.getElementById(id); };
  const listEl = $('fileList');
  const moreWrap = $('loadMoreWrap');

  const state = { items: [], cursorId: null, cursorTime: null, hasMore: true, loading: false };

  /** 后端返回的下载地址是相对网关的路径（/file/download/xxx），这里补上 BASE_URL */
  function absoluteUrl(url) {
    if (!url) return '';
    if (/^(https?:)?\/\//i.test(url) || url.indexOf('data:') === 0) return url;
    return CONFIG.BASE_URL + (url.charAt(0) === '/' ? url : '/' + url);
  }

  function formatSize(bytes) {
    const size = Number(bytes) || 0;
    if (size < 1024) return size + ' B';
    if (size < 1024 * 1024) return (size / 1024).toFixed(1) + ' KB';
    return (size / 1024 / 1024).toFixed(2) + ' MB';
  }

  /** 按扩展名给个 emoji，比统一的 📄 更好辨认 */
  function fileIcon(name) {
    const ext = String(name || '').split('.').pop().toLowerCase();
    if (['md', 'txt', 'log', 'doc', 'docx'].indexOf(ext) >= 0) return '📝';
    if (['jpg', 'jpeg', 'png', 'gif', 'webp', 'bmp', 'svg'].indexOf(ext) >= 0) return '🖼️';
    if (ext === 'pdf') return '📕';
    if (['zip', 'rar', '7z', 'gz', 'tar'].indexOf(ext) >= 0) return '🗜️';
    if (['mp3', 'wav', 'flac', 'm4a'].indexOf(ext) >= 0) return '🎵';
    if (['mp4', 'mov', 'avi', 'mkv'].indexOf(ext) >= 0) return '🎬';
    if (['java', 'js', 'ts', 'py', 'sql', 'json', 'xml', 'yml', 'yaml', 'html', 'css', 'sh'].indexOf(ext) >= 0) return '💻';
    return '📄';
  }

  /** 列表结构与日记保持一致：内容在左、操作在右、底部 #id · 时间 */
  function renderList() {
    if (!state.items.length) {
      listEl.classList.add('is-empty');
      listEl.innerHTML = UI.emptyHTML('暂无文件', '📁');
      return;
    }
    listEl.classList.remove('is-empty');
    listEl.innerHTML = state.items.map(function (f) {
      return '' +
        '<div class="timeline-item">' +
          '<div class="list-item-main" style="align-items:flex-start;gap:12px">' +
            '<div class="timeline-icon">' + fileIcon(f.fileName) + '</div>' +
            '<div class="timeline-body">' +
              '<div class="timeline-name">' + UI.escapeHtml(f.fileName || '未命名') + '</div>' +
              '<div class="timeline-sub">' + UI.escapeHtml(f.description || '—') + ' · ' + formatSize(f.size) + '</div>' +
            '</div>' +
            '<div class="timeline-actions">' +
              '<button class="btn-text btn-sm" data-download="' + f.id + '" type="button" data-login-only>下载</button>' +
              '<button class="btn-text danger btn-sm" data-del="' + f.id + '" type="button">删除</button>' +
            '</div>' +
          '</div>' +
          '<div class="list-item-meta">#' + f.id + ' · ' + UI.escapeHtml(UI.formatTime(f.createTime)) + '</div>' +
        '</div>';
    }).join('');
  }

  function renderMore(mode) {
    if (mode === 'loading') {
      moreWrap.innerHTML = '<div class="loading">加载中</div>';
    } else if (mode === 'more') {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnMore" type="button">加载更多</button>';
      $('btnMore').addEventListener('click', function () { load(false); });
    } else if (mode === 'end') {
      moreWrap.innerHTML = state.items.length ? '<div class="no-more">— 没有更多了 —</div>' : '';
    } else if (mode === 'error') {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnRetry" type="button">加载失败，点击重试</button>';
      $('btnRetry').addEventListener('click', function () { load(true); });
    }
  }

  async function load(reset) {
    if (state.loading) return;
    state.loading = true;
    if (reset) { state.cursorId = null; state.cursorTime = null; state.hasMore = true; }
    renderMore('loading');

    const payload = { pageSize: CONFIG.PAGE_SIZE };
    if (!reset && state.cursorId) {
      payload.cursorId = state.cursorId;
      payload.cursorTime = state.cursorTime;
    }

    try {
      const data = await Http.get(CONFIG.API.file, { query: payload });
      const page = Http.normalizePage(data);
      state.items = reset ? page.list : state.items.concat(page.list);
      state.hasMore = page.hasMore;
      state.cursorId = page.cursorId;
      state.cursorTime = page.cursorTime;
      renderList();
      renderMore(state.hasMore ? 'more' : 'end');
    } catch (e) {
      renderMore('error');
      if (!state.items.length) {
        listEl.innerHTML = UI.emptyHTML('加载失败：' + (e.message || ''), '⚠️');
      }
    } finally {
      state.loading = false;
    }
  }

  /* ---------------- 上传 ---------------- */
  $('btnUpload').addEventListener('click', function () {
    UI.modal({
      title: '上传文件',
      body:
        '<div class="form-item"><label class="form-label">文件<span class="required">*</span></label>' +
        '<input class="input" type="file" id="shareFile"></div>' +
        '<div class="form-item"><label class="form-label">文件名称</label>' +
        '<input class="input" id="shareName" maxlength="80" placeholder="留空则使用原文件名"></div>' +
        '<div class="form-item"><label class="form-label">描述</label>' +
        '<input class="input" id="shareDesc" maxlength="100" placeholder="选填"></div>' +
        '<p class="form-tip">内容类型为 multipart/form-data，字段：file / fileName / description</p>',
      okText: '上传',
      onOk: async function (bodyEl) {
        const file = bodyEl.querySelector('#shareFile').files[0];
        if (!file) { UI.toast('请选择文件', 'warning'); return false; }

        const form = new FormData();
        form.append('file', file);
        form.append('fileName', bodyEl.querySelector('#shareName').value.trim() || file.name);
        form.append('description', bodyEl.querySelector('#shareDesc').value.trim());

        await Http.postForm(CONFIG.API.file, form);
        UI.toast('上传成功', 'success');
        await load(true);
      }
    });
  });

  /* ---------------- 下载 / 删除 ---------------- */
  listEl.addEventListener('click', async function (event) {
    const downloadBtn = event.target.closest('[data-download]');
    const delBtn = event.target.closest('[data-del]');

    if (downloadBtn) {
      const id = downloadBtn.getAttribute('data-download');
      try {
        // 1) 先拿下载信息（相对网关的地址 + 文件名），这一步走 Http 会自动带 token
        const data = await Http.get(CONFIG.API.file + '/' + id);
        const url = absoluteUrl(data && data.url);
        if (!url) return UI.toast('下载地址为空', 'warning');

        // 2) 文件流本身也要带 token：<a href> 无法携带请求头，所以用 fetch 拿 blob 再触发保存
        const token = localStorage.getItem(CONFIG.TOKEN_KEY);
        const res = await fetch(url, { headers: token ? { token: token } : {} });
        if (res.status === 401) {
          UI.toast('请先登录后再下载', 'warning');
          setTimeout(function () { location.href = 'index.html'; }, 800);
          return;
        }
        if (res.status === 403) return UI.toast('没有下载权限', 'warning');
        if (!res.ok) return UI.toast('下载失败（HTTP ' + res.status + '）', 'error');

        const blob = await res.blob();
        const objectUrl = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = objectUrl;
        a.download = (data && data.fileName) || '';
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(function () { URL.revokeObjectURL(objectUrl); }, 1000);
      } catch (e) { /* 已 toast */ }
      return;
    }

    if (delBtn) {
      const id = delBtn.getAttribute('data-del');
      const ok = await UI.confirm('确定删除这个文件吗？');
      if (!ok) return;
      await Http.post(CONFIG.API.file + '/rm/' + id);
      UI.toast('删除成功', 'success');
      state.items = state.items.filter(function (f) { return String(f.id) !== String(id); });
      renderList();
    }
  });

  $('btnRefresh').addEventListener('click', function () { load(true); });

  load(true);
})();
