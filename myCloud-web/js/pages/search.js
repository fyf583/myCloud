/**
 * pages/search.js —— 全局搜索
 * 接口：GET /search?q=&type=&page=&size=
 *
 * 说明：
 *  1. snippet 由后端转义并加 <em> 标记，可直接 innerHTML；
 *  2. title 是纯文本，必须 escapeHtml；
 *  3. 点击结果：note / diary / album / file 有单条查询接口，直接在弹窗里展示详情；
 *     message / todo / song 没有单条接口，跳到对应模块页。
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('search', { hideNav: true });
  Auth.initSideDock('search');

  const $ = function (id) { return document.getElementById(id); };
  const inputEl = $('searchInput');
  const resultEl = $('searchResult');
  const moreWrap = $('loadMoreWrap');
  const filtersEl = $('searchFilters');

  const TYPES = [
    { key: '', name: '全部', icon: '🔍' },
    { key: 'note', name: '笔记', icon: '📒', page: 'note.html' },
    { key: 'diary', name: '日记', icon: '📔', page: 'diary.html' },
    { key: 'message', name: '留言', icon: '💬', page: 'message.html' },
    { key: 'album', name: '相册', icon: '🖼️', page: 'album.html' },
    { key: 'todo', name: '日程', icon: '✅', page: 'todo.html' },
    { key: 'file', name: '文件', icon: '📁', page: 'file.html' },
    { key: 'song', name: '歌单', icon: '🎵', page: 'song.html' }
  ];
  const META = {};
  TYPES.forEach(function (t) { if (t.key) META[t.key] = t; });

  /** 支持 GET /{type}/{id} 单条查询的模块（能弹窗看详情） */
  const DETAIL_API = {
    note: '/note/',
    diary: '/diary/',
    album: '/album/',
    file: '/file/'
  };

  /** 与后端 SearchQuery.MAX_OFFSET 保持一致：ES max_result_window = 10000 */
  const MAX_OFFSET = 10000;

  const state = {
    q: '',
    type: '',
    page: 1,
    size: 10,
    total: 0,
    list: [],
    loading: false,
    hasMore: true
  };

  const fromUrl = new URLSearchParams(location.search).get('q') || '';
  inputEl.value = fromUrl;
  state.q = fromUrl;

  /* ---------------- 渲染 ---------------- */

  function renderFilters() {
    filtersEl.innerHTML = TYPES.map(function (t) {
      return '<button class="search-filter' + (state.type === t.key ? ' active' : '') +
        '" type="button" data-type="' + t.key + '">' + t.icon + ' ' + t.name + '</button>';
    }).join('');
  }

  function hitHTML(hit) {
    const meta = META[hit.type] || { icon: '📄', name: hit.type || '内容' };
    const clickable = !!DETAIL_API[hit.type];
    return '<div class="search-hit" role="button" tabindex="0" data-type="' + hit.type +
        '" data-id="' + hit.bizId + '"' + (clickable ? '' : ' data-jump="1"') + '>' +
      '<div class="search-hit-head">' +
        '<span class="meta-tag">' + meta.icon + ' ' + UI.escapeHtml(meta.name) + '</span>' +
        '<span>#' + hit.bizId + '</span>' +
        (clickable ? '<span class="search-hit-more">查看详情 →</span>'
                   : '<span class="search-hit-more">前往模块 →</span>') +
      '</div>' +
      (hit.title ? '<div class="search-hit-title">' + UI.escapeHtml(hit.title) + '</div>' : '') +
      '<div class="search-hit-snippet">' + (hit.snippet || '') + '</div>' +
      '</div>';
  }

  function renderResults() {
    if (!state.list.length) {
      resultEl.innerHTML = UI.emptyHTML(
        state.q ? '没有找到与「' + state.q + '」相关的内容' : '输入关键词开始搜索', '🔍');
      moreWrap.innerHTML = '';
      return;
    }
    resultEl.innerHTML =
      '<div class="search-summary">共找到 ' + state.total + ' 条结果' +
        (state.type ? '（仅 ' + UI.escapeHtml((META[state.type] || {}).name || state.type) + '）' : '') +
      '</div>' + state.list.map(hitHTML).join('');

    if (state.hasMore) {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnMore" type="button">加载更多</button>';
      $('btnMore').addEventListener('click', function () { search(false); });
    } else {
      moreWrap.innerHTML = '';
    }
  }

  /* ---------------- 详情弹窗 ---------------- */

  function formatSize(bytes) {
    const n0 = Number(bytes || 0);
    if (!n0) return '0 B';
    const units = ['B', 'KB', 'MB', 'GB'];
    let n = n0;
    let i = 0;
    while (n >= 1024 && i < units.length - 1) {
      n /= 1024;
      i++;
    }
    return (Math.round(n * 10) / 10) + ' ' + units[i];
  }

  function absoluteUrl(url) {
    if (!url) return '';
    return /^https?:\/\//i.test(url) ? url : CONFIG.BASE_URL + url;
  }

  function renderDetail(type, data) {
    const time = UI.formatTime(data.createTime);
    const jump = '<p class="detail-actions"><a class="btn btn-ghost btn-sm" href="' +
      ((META[type] || {}).page || 'home.html') + '">在模块页打开</a></p>';

    if (type === 'note') {
      return '<div class="detail-meta">' + time + '</div>' +
        '<div class="detail-text">' + UI.escapeHtml(data.note || '') + '</div>' + jump;
    }
    if (type === 'diary') {
      return '<div class="detail-meta">' + time + '</div>' +
        '<div class="detail-text">' + UI.escapeHtml(data.diary || '') + '</div>' + jump;
    }
    if (type === 'album') {
      const src = absoluteUrl(data.url);
      return '<div class="detail-meta">' + UI.escapeHtml(data.photoName || '') +
          (time ? ' · ' + time : '') + '</div>' +
        (src ? '<img class="detail-image" src="' + UI.escapeHtml(src) + '" alt="">' : '') +
        (data.description ? '<div class="detail-text">' + UI.escapeHtml(data.description) + '</div>' : '') +
        jump;
    }
    if (type === 'file') {
      const href = absoluteUrl(data.url);
      return '<div class="detail-meta">' + time + '</div>' +
        '<div class="detail-text">' + UI.escapeHtml(data.fileName || '') +
          '（' + formatSize(data.size) + '）</div>' +
        (data.description ? '<div class="detail-text">' + UI.escapeHtml(data.description) + '</div>' : '') +
        (href ? '<p class="detail-actions"><a class="btn btn-primary btn-sm" href="' +
          UI.escapeHtml(href) + '">下载文件</a></p>' : '') + jump;
    }
    return '<pre class="detail-text">' + UI.escapeHtml(JSON.stringify(data, null, 2)) + '</pre>';
  }

  async function openDetail(type, id) {
    const body = document.createElement('div');
    body.innerHTML = '<div class="empty"><span class="spinner"></span>加载中…</div>';
    UI.modal({
      title: ((META[type] || {}).name || type) + ' #' + id,
      body: body,
      okText: '关闭',
      showCancel: false
    });
    try {
      const data = await Http.get(DETAIL_API[type] + id);
      body.innerHTML = renderDetail(type, data || {});
    } catch (e) {
      body.innerHTML = '<div class="empty">加载失败：' + UI.escapeHtml(String(e.message || e)) + '</div>';
    }
  }

  /* ---------------- 交互 ---------------- */

  function onHitActivate(el) {
    const type = el.getAttribute('data-type');
    const id = el.getAttribute('data-id');
    if (el.getAttribute('data-jump') === '1' || !DETAIL_API[type]) {
      location.href = ((META[type] || {}).page || 'home.html');
      return;
    }
    openDetail(type, id);
  }

  resultEl.addEventListener('click', function (event) {
    const el = event.target.closest('.search-hit');
    if (el) onHitActivate(el);
  });

  resultEl.addEventListener('keydown', function (event) {
    if (event.key !== 'Enter' && event.key !== ' ') return;
    const el = event.target.closest('.search-hit');
    if (!el) return;
    event.preventDefault();
    onHitActivate(el);
  });

  async function search(reset) {
    const keyword = (inputEl.value || '').trim();
    if (!keyword) {
      UI.toast('请输入搜索关键词', 'warning');
      inputEl.focus();
      return;
    }
    if (reset) {
      state.q = keyword;
      state.page = 1;
      state.list = [];
      state.hasMore = true;
      state.total = 0;
      history.replaceState(null, '', 'search.html?q=' + encodeURIComponent(keyword));
    }
    if (state.loading || !state.hasMore) return;

    state.loading = true;
    moreWrap.innerHTML = '<span class="spinner"></span>搜索中…';
    try {
      const data = await Http.get(CONFIG.API.search, {
        query: { q: state.q, type: state.type || undefined, page: state.page, size: state.size }
      });
      state.total = data.total || 0;
      state.list = state.list.concat(data.list || []);
      // 下一批的 from = page * size：超过 10000 后端会拒绝，所以这里直接停止翻页
      state.hasMore = state.list.length < state.total
        && (state.page + 1) * state.size <= MAX_OFFSET;
      state.page += 1;
      renderResults();
    } catch (e) {
      moreWrap.innerHTML = '';
    } finally {
      state.loading = false;
    }
  }

  filtersEl.addEventListener('click', function (event) {
    const btn = event.target.closest('[data-type]');
    if (!btn) return;
    state.type = btn.getAttribute('data-type') || '';
    renderFilters();
    if (state.q) search(true);
  });

  $('btnSearch').addEventListener('click', function () { search(true); });

  inputEl.addEventListener('keydown', function (event) {
    if (event.key === 'Enter') {
      event.preventDefault();
      search(true);
    }
  });

  renderFilters();
  if (state.q) {
    search(true);
  } else {
    renderResults();
  }
})();
