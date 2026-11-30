/**
 * pages/todo.js —— 待做日程
 * 接口：GET/POST /todo、POST /todo/{todoId}、POST /todo/done/{todoId}、POST /todo/undo/{todoId}、POST /todo/rm/{todoId}
 * status：0 未完成、1 已完成、删除态由后端标记
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('todo', { hideNav: true });
  Auth.initSideDock('todo');

  const $ = function (id) { return document.getElementById(id); };

  /** 两列各自独立分页：status 0 未完成 / 1 已完成 */
  const cols = {
    0: { items: [], cursorId: null, cursorTime: null, hasMore: true, loading: false },
    1: { items: [], cursorId: null, cursorTime: null, hasMore: true, loading: false }
  };

  function statusText(status) {
    return Number(status) === 1 ? '已完成' : '未完成';
  }

  function todoItemHTML(t) {
    const done = Number(t.status) === 1;
    return '' +
      '<div class="list-item">' +
        '<div class="list-item-main">' +
          '<div class="list-item-title' + (done ? ' todo-done' : '') + '">' + UI.escapeHtml(t.content) + '</div>' +
          '<div style="display:flex;gap:2px;flex-shrink:0">' +
            (done
              ? '<button class="btn-text btn-sm" data-undo="' + t.id + '" type="button">撤销</button>'
              : '<button class="btn-text btn-sm" data-done="' + t.id + '" type="button">完成</button>') +
            '<button class="btn-text btn-sm" data-edit="' + t.id + '" type="button">编辑</button>' +
            '<button class="btn-text danger btn-sm" data-del="' + t.id + '" type="button">删除</button>' +
          '</div>' +
        '</div>' +
        '<div class="list-item-meta">' +
          '<span class="meta-tag">' + statusText(t.status) + '</span>' +
          '#' + t.id + ' · ' + UI.escapeHtml(UI.formatTime(t.createTime)) +
        '</div>' +
      '</div>';
  }

  /** 每列最多完整显示 5 条，超出的在列内上下滑动（滑动分页） */
  const TODO_VISIBLE = 5;

  /**
   * 超过 5 条时把列体高度限制成「5 条的高度」：
   * 用第 5 条底边减第 1 条顶边实测，条目换行变高也能正好卡在 5 条；
   * ≤5 条不限制高度，不会出现滚动条。
   */
  function applyColumnHeight(box) {
    const items = box.querySelectorAll('.list-item');
    if (items.length <= TODO_VISIBLE) {
      box.style.removeProperty('max-height');
      box.classList.remove('is-scrollable');
      return;
    }
    const top = items[0].getBoundingClientRect().top;
    const bottom = items[TODO_VISIBLE - 1].getBoundingClientRect().bottom;
    box.style.maxHeight = Math.ceil(bottom - top) + 'px';
    box.classList.add('is-scrollable');
  }

  /**
   * @param {number} status 0 未完成 / 1 已完成
   * @param {boolean} [keepScroll] 加载更多时保持原来的滑动位置（整列重载时回到顶部）
   */
  function renderColumn(status, keepScroll) {
    const col = cols[status];
    const box = $('todoCol' + status);
    const scrollTop = keepScroll ? box.scrollTop : 0;
    // 还有下一页时显示「10+」，让用户知道下面还能滑
    $('todoCount' + status).textContent = col.items.length + (col.hasMore ? '+' : '');
    if (!col.items.length) {
      box.innerHTML = UI.emptyHTML(status === 1 ? '还没有完成的日程' : '没有未完成的日程', status === 1 ? '✅' : '🗒️');
      box.style.removeProperty('max-height');
      box.classList.remove('is-scrollable');
      return;
    }
    box.innerHTML = col.items.map(todoItemHTML).join('');
    applyColumnHeight(box);
    box.scrollTop = scrollTop;
  }

  function renderMore(status, mode) {
    const wrap = $('todoMore' + status);
    const col = cols[status];
    if (mode === 'loading') {
      wrap.innerHTML = '<div class="loading">加载中</div>';
    } else if (mode === 'more') {
      wrap.innerHTML = '<button class="btn btn-ghost btn-sm" type="button" data-more="' + status + '">加载更多</button>';
      wrap.querySelector('[data-more]').addEventListener('click', function () { load(status, false); });
    } else if (mode === 'end') {
      wrap.innerHTML = col.items.length ? '<div class="no-more">— 没有更多了 —</div>' : '';
    } else if (mode === 'error') {
      wrap.innerHTML = '<button class="btn btn-ghost btn-sm" type="button" data-retry="' + status + '">加载失败，点击重试</button>';
      wrap.querySelector('[data-retry]').addEventListener('click', function () { load(status, true); });
    }
  }

  /** 拉取某一列（status 0/1），reset=true 时从第一页开始 */
  async function load(status, reset) {
    const col = cols[status];
    if (col.loading) return;
    col.loading = true;
    if (reset) {
      col.cursorId = null;
      col.cursorTime = null;
      col.hasMore = true;
    }
    renderMore(status, 'loading');

    const payload = { pageSize: CONFIG.PAGE_SIZE, status: status };
    if (!reset && col.cursorId) {
      payload.cursorId = col.cursorId;
      payload.cursorTime = col.cursorTime;
    }

    try {
      const data = await Http.get(CONFIG.API.todo, { query: payload });
      const page = Http.normalizePage(data);
      col.items = reset ? page.list : col.items.concat(page.list);
      col.hasMore = page.hasMore;
      col.cursorId = page.cursorId;
      col.cursorTime = page.cursorTime;
      renderColumn(status, !reset);          // 加载更多时保持滑动位置
      renderMore(status, col.hasMore ? 'more' : 'end');
    } catch (e) {
      renderMore(status, 'error');
      if (!col.items.length) {
        $('todoCol' + status).innerHTML = UI.emptyHTML('加载失败：' + (e.message || ''), '⚠️');
      }
    } finally {
      col.loading = false;
    }
  }

  /** 两列一起刷新（新建 / 完成 / 编辑 / 删除后调用） */
  function reloadAll() {
    return Promise.all([load(0, true), load(1, true)]);
  }

  /* ---------------- 新建 / 编辑 ---------------- */
  function openEditor(todo) {
    const isEdit = !!todo;
    UI.modal({
      title: isEdit ? '编辑日程' : '新建日程',
      body:
        '<div class="form-item"><label class="form-label">待做内容<span class="required">*</span></label>' +
        '<input class="input" id="todoContent" maxlength="100" placeholder="例如：补全笔记模块接口" value="' +
        (todo ? UI.escapeHtml(todo.content) : '') + '"></div>',
      okText: '保存',
      onOk: async function (bodyEl) {
        const content = bodyEl.querySelector('#todoContent').value.trim();
        if (!content) { UI.toast('待做内容不能为空', 'warning'); return false; }

        const payload = { content: content };
        if (isEdit) {
          payload.id = todo.id;
          payload.status = todo.status;
          await Http.post(CONFIG.API.todo + '/' + todo.id, payload);
        } else {
          await Http.post(CONFIG.API.todo, payload);
        }
        UI.toast('保存成功', 'success');
        await reloadAll();
      }
    });
  }

  $('btnNewTodo').addEventListener('click', function () { openEditor(null); });

  /* ---------------- 两列共用的操作：完成 / 撤销 / 编辑 / 删除 ---------------- */
  async function onTodoAction(event) {
    const doneBtn = event.target.closest('[data-done]');
    const undoBtn = event.target.closest('[data-undo]');
    const editBtn = event.target.closest('[data-edit]');
    const delBtn = event.target.closest('[data-del]');

    if (doneBtn) {
      const id = doneBtn.getAttribute('data-done');
      await Http.post(CONFIG.API.todo + '/done/' + id, { id: Number(id), status: 1 });
      UI.toast('已标记完成', 'success');
      await reloadAll();
      return;
    }

    if (undoBtn) {
      const id = undoBtn.getAttribute('data-undo');
      await Http.post(CONFIG.API.todo + '/undo/' + id, { id: Number(id), status: 0 });
      UI.toast('已撤销完成', 'success');
      await reloadAll();
      return;
    }

    if (editBtn) {
      const id = editBtn.getAttribute('data-edit');
      const todo = cols[0].items.concat(cols[1].items).find(function (t) {
        return String(t.id) === id;
      });
      if (todo) openEditor(todo);
      return;
    }

    if (delBtn) {
      const id = delBtn.getAttribute('data-del');
      const ok = await UI.confirm('确定删除这条日程吗？');
      if (!ok) return;
      await Http.post(CONFIG.API.todo + '/rm/' + id, { id: Number(id) });
      UI.toast('删除成功', 'success');
      await reloadAll();
    }
  }

  $('todoCol0').addEventListener('click', onTodoAction);
  $('todoCol1').addEventListener('click', onTodoAction);

  /* ---------------- 列内滑动分页 ---------------- */
  /** 滑到距底部 40px 内：自动拉下一页；底部「加载更多」按钮保留作兜底 */
  function bindScrollLoad(status) {
    const box = $('todoCol' + status);
    box.addEventListener('scroll', function () {
      const col = cols[status];
      if (col.loading || !col.hasMore) return;
      if (box.scrollTop + box.clientHeight >= box.scrollHeight - 40) {
        load(status, false);
      }
    });
  }
  bindScrollLoad(0);
  bindScrollLoad(1);

  /** 窗口宽度变化会改变换行，5 条的高度要重新量一遍 */
  let resizeTimer = null;
  window.addEventListener('resize', function () {
    if (resizeTimer) clearTimeout(resizeTimer);
    resizeTimer = setTimeout(function () {
      applyColumnHeight($('todoCol0'));
      applyColumnHeight($('todoCol1'));
    }, 200);
  });

  /* ---------------- 刷新 / 初始化 ---------------- */
  $('btnRefresh').addEventListener('click', reloadAll);

  reloadAll();
})();
