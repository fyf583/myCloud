/**
 * pages/search.js —— 全局搜索
 * 接口：GET /search?q=&type=&page=&size=
 *
 * 说明：
 *  1. snippet 由后端转义并加 <em> 标记，可直接 innerHTML；
 *  2. title 是纯文本，必须 escapeHtml；
 *  3. 结果按模块筛选 + 分页「加载更多」。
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

  function renderFilters() {
    filtersEl.innerHTML = TYPES.map(function (t) {
      return '<button class="search-filter' + (state.type === t.key ? ' active' : '') +
        '" type="button" data-type="' + t.key + '">' + t.icon + ' ' + t.name + '</button>';
    }).join('');
  }

  function hitHTML(hit) {
    const meta = META[hit.type] || { icon: '📄', name: hit.type || '内容', page: 'home.html' };
    return '<a class="search-hit" href="' + meta.page + '">' +
      '<div class="search-hit-head">' +
        '<span class="meta-tag">' + meta.icon + ' ' + UI.escapeHtml(meta.name) + '</span>' +
        '<span>#' + hit.bizId + '</span>' +
      '</div>' +
      (hit.title ? '<div class="search-hit-title">' + UI.escapeHtml(hit.title) + '</div>' : '') +
      '<div class="search-hit-snippet">' + (hit.snippet || '') + '</div>' +
      '</a>';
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
      state.hasMore = state.list.length < state.total;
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
