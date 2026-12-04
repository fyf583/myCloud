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
  /** 折叠显示的行数，必须与 layout.css 里 -webkit-line-clamp 的值一致 */
  const CLAMP_LINES = 4;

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

  /** 2026-11 -> { key: '2026-11', label: '2026 年 11 月' } */
  function yearMonth(value) {
    const d = toDate(value);
    if (!d) return { key: 'unknown', label: '未知时间' };
    const year = d.getFullYear();
    const month = d.getMonth() + 1;
    return { key: year + '-' + month, label: year + ' 年 ' + month + ' 月' };
  }

  /** 日期显示成「11月28日 14:23」（年份单独用浅色小字，窄屏隐藏） */
  function dateText(value) {
    const d = toDate(value);
    if (!d) return '';
    const pad = function (n) { return n < 10 ? '0' + n : '' + n; };
    return (d.getMonth() + 1) + '月' + d.getDate() + '日 ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
  }

  function yearText(value) {
    const d = toDate(value);
    return d ? d.getFullYear() + '年' : '';
  }

  /** 每个月内按时间正序编号：越早的「本月第 N 篇」越小 */
  function monthOrdinalMap(items) {
    const groups = {};
    items.forEach(function (d) {
      const key = yearMonth(d.createTime).key;
      (groups[key] = groups[key] || []).push(d);
    });
    const map = {};
    Object.keys(groups).forEach(function (key) {
      groups[key]
        .slice()
        .sort(function (a, b) { return (toDate(a.createTime) || 0) - (toDate(b.createTime) || 0); })
        .forEach(function (d, i) { map[d.id] = i + 1; });
    });
    return map;
  }

  function renderList() {
    if (!state.items.length) {
      listEl.classList.add('is-empty');
      listEl.innerHTML = UI.emptyHTML('还没有日记，写下第一篇吧', '📔');
      renderIndex();
      return;
    }
    listEl.classList.remove('is-empty');
    const ordinals = monthOrdinalMap(state.items);
    const html = [];
    let lastYmKey = null;
    state.items.forEach(function (d) {
      const isExpanded = !!expandedIds[d.id];
      const ym = yearMonth(d.createTime);
      const ordinal = ordinals[d.id];

      // 月份变化时插入分隔条（跨页加载后同一月仍是连续的，不会重复出现）
      if (ym.key !== lastYmKey) {
        lastYmKey = ym.key;
        html.push(
          '<div class="diary-month-sep" data-ym="' + ym.key + '">' +
            '<span class="diary-month-label">' + ym.label + '</span>' +
          '</div>'
        );
      }

      html.push('' +
        '<div class="timeline-item" data-ym="' + ym.key + '">' +
          '<div class="diary-card ' + colorClass(d.id) + (isExpanded ? ' is-expanded' : '') + '" ' +
               'data-card="' + d.id + '">' +
            '<div class="diary-card-head">' +
              '<span class="diary-card-no">#' + d.id + '</span>' +
              '<span class="diary-card-date">' +
                '<span class="diary-card-year">' + yearText(d.createTime) + '</span>' +
                UI.escapeHtml(dateText(d.createTime)) + '</span>' +
              '<span class="diary-card-week">' + weekLabel(d.createTime) +
                (ordinal ? '<span class="diary-card-stat"> · 本月第 ' + ordinal + ' 篇</span>' : '') +
              '</span>' +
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
        '</div>');
    });
    listEl.innerHTML = html.join('');
    markExpandable();
    renderIndex();
  }

  /* ---------------- 年月索引（点击定位到该月第一篇） ---------------- */
  function renderIndex() {
    const indexEl = $('diaryIndex');
    if (!indexEl) return;
    if (!state.items.length) {
      indexEl.innerHTML = '';
      return;
    }

    // 按列表顺序（时间倒序）去重，于是「最新月」的胶囊排在最前面
    const groups = [];
    const seen = {};
    state.items.forEach(function (d) {
      const ym = yearMonth(d.createTime);
      if (seen[ym.key]) {
        seen[ym.key].count++;
        return;
      }
      seen[ym.key] = { key: ym.key, label: ym.label, count: 1 };
      groups.push(seen[ym.key]);
    });

    indexEl.innerHTML = groups.map(function (g) {
      return '<button class="diary-index-item" type="button" data-target="' + g.key + '">' +
        g.label + '<span class="n">' + g.count + '</span></button>';
    }).join('');
  }

  (function bindIndexClick() {
    const indexEl = $('diaryIndex');
    if (!indexEl) return;
    indexEl.addEventListener('click', function (event) {
      const chip = event.target.closest('[data-target]');
      if (!chip) return;
      const target = listEl.querySelector('[data-ym="' + chip.getAttribute('data-target') + '"]');
      if (!target) return;
      indexEl.querySelectorAll('.diary-index-item').forEach(function (btn) {
        btn.classList.toggle('active', btn === chip);
      });
      target.scrollIntoView({ behavior: 'smooth', block: 'start' });
    });
  })();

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
      // 首页填不满一屏时主动补一页（IO 只在交叉状态变化时回调）
      if (state.hasMore) setTimeout(autoLoadIfNearBottom, 80);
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

  /** 4 行折叠高度（像素），收起动画的终点 */
  function clampHeight(text) {
    const lineHeight = parseFloat(getComputedStyle(text).lineHeight);
    return Math.round((isNaN(lineHeight) ? 23 : lineHeight) * CLAMP_LINES);
  }

  /** 展开：先把高度钉在 4 行，取消截断后量出全文高度，再过渡过去 */
  function expandCard(card) {
    const text = card.querySelector('.diary-card-text');
    if (!text) return;
    const start = text.offsetHeight;
    text.style.height = start + 'px';
    text.style.overflow = 'hidden';
    card.classList.add('is-expanded');
    const end = text.scrollHeight;
    text.style.transition = 'height .26s ease';
    void text.offsetHeight; // 强制 reflow，保证过渡从 start 开始
    text.style.height = end + 'px';
    card.setAttribute('data-animating', '1');
    setTimeout(function () {
      text.style.cssText = '';
      card.removeAttribute('data-animating');
    }, 320);
  }

  /** 收起：高度过渡到 4 行，动画结束再恢复 CSS 截断（这样省略号才出现） */
  function collapseCard(card) {
    const text = card.querySelector('.diary-card-text');
    if (!text) return;
    const start = text.offsetHeight;
    const end = clampHeight(text);
    text.style.height = start + 'px';
    text.style.overflow = 'hidden';
    text.style.transition = 'height .24s ease';
    void text.offsetHeight;
    text.style.height = end + 'px';
    card.setAttribute('data-animating', '1');
    setTimeout(function () {
      card.classList.remove('is-expanded');
      text.style.cssText = '';
      card.removeAttribute('data-animating');
    }, 280);
  }

  function toggleCard(card) {
    if (card.getAttribute('data-animating') === '1') return; // 动画进行中忽略重复点击

    const id = card.getAttribute('data-card');
    const wasExpanded = card.classList.contains('is-expanded');
    // 内容不到 4 行：点了也看不出变化，直接忽略（避免卡片被无意义地"点开"）
    if (!wasExpanded && !card.classList.contains('has-more')) return;

    const toggle = card.querySelector('.diary-card-toggle');
    if (wasExpanded) {
      delete expandedIds[id];
      collapseCard(card);
      // 收起后若仍然超过 4 行，继续保留「展开全文」提示
      const text = card.querySelector('.diary-card-text');
      if (text && text.scrollHeight - clampHeight(text) > 2) card.classList.add('has-more');
      if (toggle) toggle.textContent = '展开全文';
    } else {
      expandedIds[id] = true;
      card.classList.remove('has-more');
      expandCard(card);
      if (toggle) toggle.textContent = '收起';
    }
  }

  /* ---------------- 分页：滚动到底自动加载（后端游标分页） ---------------- */
  /**
   * 后端 GET /diary?cursorId=&cursorTime=&pageSize= 是游标分页：
   * 返回 hasMore + nextCursorId/nextCursorTime，前端把游标原样回传即可取下一页。
   * 下面让「加载更多」区域进入视口时自动翻页；不支持 IntersectionObserver 的浏览器继续用按钮。
   */
  /** 加载区已经接近视口底部时继续翻页（用于首屏内容不足、或 IO 未再次触发的情况） */
  function autoLoadIfNearBottom() {
    if (!state.hasMore || state.loading) return;
    const rect = moreWrap.getBoundingClientRect();
    if (rect.top <= window.innerHeight + 240) load(false);
  }

  function setupAutoLoad() {
    if (!('IntersectionObserver' in window)) return;
    const observer = new IntersectionObserver(function (entries) {
      if (entries[0].isIntersecting && state.hasMore && !state.loading) load(false);
    }, { rootMargin: '240px 0px' });
    observer.observe(moreWrap);
  }

  $('btnRefresh').addEventListener('click', function () { load(true); });

  setupAutoLoad();
  load(true);
})();
