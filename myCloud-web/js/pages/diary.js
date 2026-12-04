/**
 * pages/diary.js —— 日记本
 * 接口：GET/POST /diary、GET/POST /diary/{diaryId}、POST /diary/rm/{diaryId}
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('diary', { hideNav: true });
  Auth.initSideDock('diary');

  const $ = function (id) { return document.getElementById(id); };
  const listEl = $('diaryList');
  const moreWrap = $('loadMoreWrap');

  const state = { items: [], cursorId: null, cursorTime: null, hasMore: true, loading: false };

  /* ---------------- 卡片渲染（保留时间线圆点） ---------------- */
  const WEEK_LABELS = ['周日', '周一', '周二', '周三', '周四', '周五', '周六'];
  /** 浅色系配色数量，与 layout.css 里的 .diary-card.c1..c8 对应 */
  const CARD_COLOR_COUNT = 8;
  /** 已展开的日记 id：加载更多重绘后仍保持展开 */
  const expandedIds = {};

  /** 用 id 做稳定散列：同一篇日记每次渲染颜色都一样，不会刷新变色；乘 5 让相邻 id 颜色跳得更开 */
  function colorClass(id) {
    const n = Number(id);
    const seed = isNaN(n) ? String(id || '').length : n;
    return 'c' + (((seed * 5) % CARD_COLOR_COUNT) + 1);
  }

  /** 后端时间是 "2026-11-28T14:23:05"（无时区），按本地时间解析即可 */
  function toDate(value) {
    if (!value) return null;
    const d = new Date(String(value).replace(' ', 'T'));
    return isNaN(d.getTime()) ? null : d;
  }

  function weekLabel(value) {
    const d = toDate(value);
    return d ? WEEK_LABELS[d.getDay()] : '';
  }

  function renderList() {
    if (!state.items.length) {
      listEl.classList.add('is-empty');
      listEl.innerHTML = UI.emptyHTML('还没有日记，写下第一篇吧', '📔');
      return;
    }
    listEl.classList.remove('is-empty');
    listEl.innerHTML = state.items.map(function (d) {
      const isExpanded = !!expandedIds[d.id];
      return '' +
        '<div class="timeline-item">' +
          '<div class="diary-card ' + colorClass(d.id) + (isExpanded ? ' is-expanded' : '') + '" ' +
               'data-card="' + d.id + '">' +
            '<div class="diary-card-head">' +
              '<span class="diary-card-no">#' + d.id + '</span>' +
              '<span class="diary-card-date">' + UI.escapeHtml(UI.formatTime(d.createTime)) + '</span>' +
              '<span class="diary-card-week">' + weekLabel(d.createTime) + '</span>' +
            '</div>' +
            '<div class="diary-card-text">' + UI.escapeHtml(d.diary) + '</div>' +
            '<div class="diary-card-foot">' +
              '<span class="diary-card-toggle">' + (isExpanded ? '收起' : '展开全文') + '</span>' +
              '<span class="diary-card-actions">' +
                '<button class="btn-text btn-sm" data-edit="' + d.id + '" type="button">编辑</button>' +
                '<button class="btn-text danger btn-sm" data-del="' + d.id + '" type="button">删除</button>' +
              '</span>' +
            '</div>' +
          '</div>' +
        '</div>';
    }).join('');
    markExpandable();
  }

  /**
   * 内容超过 4 行才显示「展开全文」提示。
   * 必须在插入 DOM 之后量：折叠状态下 scrollHeight 是全文高度、clientHeight 是 4 行高度。
   */
  function markExpandable() {
    listEl.querySelectorAll('.diary-card').forEach(function (card) {
      if (card.classList.contains('is-expanded')) return;
      const text = card.querySelector('.diary-card-text');
      if (text && text.scrollHeight - text.clientHeight > 2) {
        card.classList.add('has-more');
      } else {
        card.classList.remove('has-more');
      }
    });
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
      const data = await Http.get(CONFIG.API.diary, { query: payload });
      const page = Http.normalizePage(data);
      state.items = reset ? page.list : state.items.concat(page.list);
      state.hasMore = page.hasMore;
      state.cursorId = page.cursorId;
      state.cursorTime = page.cursorTime;
      renderList();
      renderMore(state.hasMore ? 'more' : 'end');
    } catch (e) {
      renderMore('error');
      if (!state.items.length) listEl.innerHTML = UI.emptyHTML('加载失败：' + (e.message || ''), '⚠️');
    } finally {
      state.loading = false;
    }
  }

  /* ---------------- 写 / 改 ---------------- */
  function openEditor(diary) {
    const isEdit = !!diary;
    UI.modal({
      title: isEdit ? '编辑日记' : '写日记',
      body: '<div class="form-item"><label class="form-label">今天发生了什么？<span class="required">*</span></label>' +
            '<textarea class="textarea" id="diaryText" rows="8" maxlength="3000" placeholder="记录一下…">' +
            (diary ? UI.escapeHtml(diary.diary) : '') + '</textarea></div>',
      okText: '保存',
      onOk: async function (bodyEl) {
        const text = bodyEl.querySelector('#diaryText').value.trim();
        if (!text) { UI.toast('日记内容不能为空', 'warning'); return false; }
        if (isEdit) {
          await Http.post(CONFIG.API.diary + '/' + diary.id, { id: diary.id, diary: text });
          delete expandedIds[diary.id];
        } else {
          await Http.post(CONFIG.API.diary, { diary: text });
        }
        UI.toast('保存成功', 'success');
        await load(true);
      }
    });
  }

  $('btnNewDiary').addEventListener('click', function () { openEditor(null); });

  listEl.addEventListener('click', async function (event) {
    const editBtn = event.target.closest('[data-edit]');
    const delBtn = event.target.closest('[data-del]');

    if (editBtn) {
      const diary = state.items.find(function (d) { return String(d.id) === editBtn.getAttribute('data-edit'); });
      if (diary) openEditor(diary);
      return;
    }
    if (delBtn) {
      const id = delBtn.getAttribute('data-del');
      const ok = await UI.confirm('确定删除这篇日记吗？');
      if (!ok) return;
      await Http.post(CONFIG.API.diary + '/rm/' + id);
      UI.toast('删除成功', 'success');
      delete expandedIds[id];
      state.items = state.items.filter(function (d) { return String(d.id) !== String(id); });
      renderList();
      return;
    }

    // 没点到按钮：点击卡片切换「展开全文 / 收起」
    const card = event.target.closest('.diary-card');
    if (card) toggleCard(card);
  });

  function toggleCard(card) {
    const id = card.getAttribute('data-card');
    const wasExpanded = card.classList.contains('is-expanded');
    // 内容不到 4 行：点了也看不出变化，直接忽略（避免卡片被无意义地"点开"）
    if (!wasExpanded && !card.classList.contains('has-more')) return;

    const expanded = card.classList.toggle('is-expanded');
    if (expanded) {
      expandedIds[id] = true;
      card.classList.remove('has-more');
    } else {
      delete expandedIds[id];
      // 收起后重新判断是否需要「展开全文」提示
      const text = card.querySelector('.diary-card-text');
      if (text && text.scrollHeight - text.clientHeight > 2) card.classList.add('has-more');
    }
    const toggle = card.querySelector('.diary-card-toggle');
    if (toggle) toggle.textContent = expanded ? '收起' : '展开全文';
  }

  $('btnRefresh').addEventListener('click', function () { load(true); });

  load(true);
})();
