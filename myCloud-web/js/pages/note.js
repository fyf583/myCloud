/**
 * pages/note.js —— 笔记本
 * 接口：GET/POST /note、GET/POST /note/{noteId}、GET/POST /note/group、
 *       POST /note/{noteId}/group?typeId=xxx、POST /note/rm/{noteId}
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('note', { hideNav: true });
  Auth.initSideDock('note');

  const $ = function (id) { return document.getElementById(id); };
  const listEl = $('noteList');
  const moreWrap = $('loadMoreWrap');

  const state = {
    notes: [],
    groups: [],
    cursorId: null,
    cursorTime: null,
    hasMore: true,
    loading: false,
    groupId: null
  };

  /* ---------------- 分组 ---------------- */
  async function loadGroups() {
    try {
      const data = await Http.get(CONFIG.API.note + '/group', { query: { pageSize: 100 }, silent: true });
      state.groups = Http.normalizePage(data).list || [];
    } catch (e) {
      state.groups = [];
    }
    renderGroups();
  }

  function groupName(typeId) {
    const group = state.groups.find(function (g) { return g.id === typeId; });
    return group ? group.groupName : '';
  }

  function renderGroups() {
    // 分组放在左侧竖排：全部笔记 + 各分组；窄屏时由 CSS 自动折成横向一排
    const items = ['<button class="note-group-item' + (state.groupId === null ? ' active' : '') +
      '" type="button" data-gid=""><span class="note-group-name">全部笔记</span></button>'];
    state.groups.forEach(function (g) {
      items.push('<button class="note-group-item' + (state.groupId === g.id ? ' active' : '') +
        '" type="button" data-gid="' + g.id + '"><span class="note-group-name">' +
        UI.escapeHtml(g.groupName) + '</span></button>');
    });
    if (!state.groups.length) {
      items.push('<div class="note-group-empty">还没有分组</div>');
    }
    $('groupList').innerHTML = items.join('');
  }

  $('groupList').addEventListener('click', function (event) {
    const item = event.target.closest('[data-gid]');
    if (!item) return;
    const raw = item.getAttribute('data-gid');
    state.groupId = raw ? Number(raw) : null;
    $('noteTitle').textContent = state.groupId === null ? '全部笔记' : ('分组：' + (groupName(state.groupId) || '未知'));
    renderGroups();
    renderNotes();
  });

  $('btnNewGroup').addEventListener('click', function () {
    UI.modal({
      title: '新建分组',
      body: '<div class="form-item"><label class="form-label">分组名称<span class="required">*</span></label>' +
            '<input class="input" id="newGroupName" maxlength="20" placeholder="例如：学习笔记"></div>',
      okText: '创建',
      onOk: async function (bodyEl) {
        const name = bodyEl.querySelector('#newGroupName').value.trim();
        if (!name) { UI.toast('请输入分组名称', 'warning'); return false; }
        await Http.post(CONFIG.API.note + '/group', { groupName: name });
        UI.toast('分组创建成功', 'success');
        await loadGroups();
      }
    });
  });

  /* ---------------- 笔记列表 ---------------- */
  function renderNotes() {
    const list = state.groupId === null
      ? state.notes
      : state.notes.filter(function (n) { return n.typeId === state.groupId; });

    if (!list.length) {
      listEl.innerHTML = UI.emptyHTML('这里还没有笔记', '📒');
      return;
    }

    // 每条笔记是一张独立的长条卡片；正文最多显示 4 行，点卡片看全文
    listEl.innerHTML = list.map(function (n) {
      return '' +
        '<div class="note-card" data-note-id="' + n.id + '" title="点击查看全文">' +
          '<div class="note-card-main">' +
            '<div class="note-card-text">' + UI.escapeHtml(n.note) + '</div>' +
            '<div class="note-card-actions">' +
              '<button class="btn-text btn-sm" data-edit="' + n.id + '" type="button">编辑</button>' +
              '<button class="btn-text btn-sm" data-move="' + n.id + '" type="button">分组</button>' +
              '<button class="btn-text danger btn-sm" data-del="' + n.id + '" type="button">删除</button>' +
            '</div>' +
          '</div>' +
          '<div class="note-card-meta">' +
            '<span class="meta-tag">' + UI.escapeHtml(groupName(n.typeId) || '未分组') + '</span>' +
            '#' + n.id + ' · ' + UI.escapeHtml(UI.formatTime(n.createTime)) +
          '</div>' +
        '</div>';
    }).join('');
  }

  /** 当前分组下正在展示的笔记列表（左右切换用） */
  function currentNoteList() {
    return state.groupId === null
      ? state.notes
      : state.notes.filter(function (n) { return n.typeId === state.groupId; });
  }

  function noteDetailHTML(note) {
    return '<div class="note-detail-text">' + UI.escapeHtml(note.note) + '</div>' +
      '<div class="note-card-meta">' +
        '<span class="meta-tag">' + UI.escapeHtml(groupName(note.typeId) || '未分组') + '</span>' +
        '#' + note.id + ' · ' + UI.escapeHtml(UI.formatTime(note.createTime)) +
      '</div>';
  }

  /** 点击卡片：弹窗查看全文，支持 ‹ › 按钮和键盘 ← → 左右切换 */
  function openNoteDetail(note) {
    const list = currentNoteList();
    if (!list.length) return;
    let index = list.findIndex(function (n) { return String(n.id) === String(note.id); });
    if (index < 0) index = 0;

    const modal = UI.modal({
      title: '笔记详情',
      body:
        '<div class="note-detail-nav">' +
          '<button class="btn-text btn-sm" data-note-prev type="button">‹ 上一条</button>' +
          '<span class="note-detail-pos" id="noteDetailPos"></span>' +
          '<button class="btn-text btn-sm" data-note-next type="button">下一条 ›</button>' +
        '</div>' +
        '<div id="noteDetailBody"></div>',
      okText: '关闭',
      showCancel: false
    });

    const navEl = modal.body.querySelector('.note-detail-nav');
    const posEl = modal.body.querySelector('#noteDetailPos');
    const bodyEl = modal.body.querySelector('#noteDetailBody');
    const prevBtn = navEl.querySelector('[data-note-prev]');
    const nextBtn = navEl.querySelector('[data-note-next]');

    function render() {
      bodyEl.innerHTML = noteDetailHTML(list[index]);
      posEl.textContent = (index + 1) + ' / ' + list.length;
      const single = list.length < 2;
      prevBtn.disabled = single;
      nextBtn.disabled = single;
    }

    function step(delta) {
      if (list.length < 2) return;
      index = (index + delta + list.length) % list.length;   // 首尾循环
      render();
    }

    navEl.addEventListener('click', function (event) {
      if (event.target.closest('[data-note-prev]')) step(-1);
      else if (event.target.closest('[data-note-next]')) step(1);
    });

    // 键盘 ← → 也能切；弹窗关闭后移除监听
    function onKeydown(event) {
      if (event.key === 'ArrowLeft') { event.preventDefault(); step(-1); }
      else if (event.key === 'ArrowRight') { event.preventDefault(); step(1); }
    }
    document.addEventListener('keydown', onKeydown);
    const mask = modal.body.closest('.mask');
    const observer = new MutationObserver(function () {
      if (!document.body.contains(mask)) {
        observer.disconnect();
        document.removeEventListener('keydown', onKeydown);
      }
    });
    observer.observe(document.body, { childList: true });

    render();
  }

  function renderMore(mode) {
    if (mode === 'loading') {
      moreWrap.innerHTML = '<div class="loading">加载中</div>';
    } else if (mode === 'more') {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnMore" type="button">加载更多</button>';
      $('btnMore').addEventListener('click', function () { loadNotes(false); });
    } else if (mode === 'end') {
      moreWrap.innerHTML = state.notes.length ? '<div class="no-more">— 没有更多了 —</div>' : '';
    } else if (mode === 'error') {
      moreWrap.innerHTML = '<button class="btn btn-ghost btn-sm" id="btnRetry" type="button">加载失败，点击重试</button>';
      $('btnRetry').addEventListener('click', function () { loadNotes(true); });
    }
  }

  async function loadNotes(reset) {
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
      const data = await Http.get(CONFIG.API.note, { query: payload });
      const page = Http.normalizePage(data);
      state.notes = reset ? page.list : state.notes.concat(page.list);
      state.hasMore = page.hasMore;
      state.cursorId = page.cursorId;
      state.cursorTime = page.cursorTime;
      renderNotes();
      renderMore(state.hasMore ? 'more' : 'end');
    } catch (e) {
      renderMore('error');
      if (!state.notes.length) listEl.innerHTML = UI.emptyHTML('加载失败：' + (e.message || ''), '⚠️');
    } finally {
      state.loading = false;
    }
  }

  async function reload() {
    await Promise.all([loadGroups(), loadNotes(true)]);
  }

  /* ---------------- 新建 / 编辑 ---------------- */
  function openEditor(note) {
    const isEdit = !!note;
    const options = ['<option value="">未分组</option>'].concat(
      state.groups.map(function (g) {
        const selected = note && note.typeId === g.id ? ' selected' : '';
        return '<option value="' + g.id + '"' + selected + '>' + UI.escapeHtml(g.groupName) + '</option>';
      })
    ).join('');

    UI.modal({
      title: isEdit ? '编辑笔记' : '新建笔记',
      body:
        '<div class="form-item"><label class="form-label">笔记内容<span class="required">*</span></label>' +
        '<textarea class="textarea" id="editorNote" rows="6" maxlength="2000" placeholder="写点什么…">' +
        (note ? UI.escapeHtml(note.note) : '') + '</textarea></div>' +
        (isEdit
          ? '<div class="form-item"><label class="form-label">所属分组</label>' +
            '<select class="select" id="editorGroup">' + options + '</select></div>'
          : '<p class="form-tip">新建后可用列表里的「分组」按钮归类</p>'),
      okText: '保存',
      onOk: async function (bodyEl) {
        const text = bodyEl.querySelector('#editorNote').value.trim();
        if (!text) { UI.toast('笔记内容不能为空', 'warning'); return false; }

        if (isEdit) {
          await Http.post(CONFIG.API.note + '/' + note.id, { id: note.id, note: text });
          const select = bodyEl.querySelector('#editorGroup');
          const typeId = select ? select.value : '';
          if (String(typeId || '') !== String(note.typeId || '')) {
            await Http.post(CONFIG.API.note + '/' + note.id + '/group', undefined, {
              query: { typeId: typeId }
            });
          }
        } else {
          await Http.post(CONFIG.API.note, { note: text });
        }
        UI.toast('保存成功', 'success');
        await reload();
      }
    });
  }

  $('btnNewNote').addEventListener('click', function () { openEditor(null); });

  /* ---------------- 列表操作 ---------------- */
  listEl.addEventListener('click', async function (event) {
    // 点卡片空白处 = 查看全文；卡片里的按钮（编辑/分组/删除）走下面的操作逻辑
    if (!event.target.closest('button')) {
      const selected = window.getSelection ? String(window.getSelection()) : '';
      if (selected) return;            // 正在选中文字时不要弹详情
      const card = event.target.closest('.note-card');
      if (card) {
        const id = card.getAttribute('data-note-id');
        const note = state.notes.find(function (n) { return String(n.id) === String(id); });
        if (note) openNoteDetail(note);
        return;
      }
    }

    const editBtn = event.target.closest('[data-edit]');
    const moveBtn = event.target.closest('[data-move]');
    const delBtn = event.target.closest('[data-del]');

    if (editBtn) {
      const note = state.notes.find(function (n) { return String(n.id) === editBtn.getAttribute('data-edit'); });
      if (note) openEditor(note);
      return;
    }

    if (moveBtn) {
      const note = state.notes.find(function (n) { return String(n.id) === moveBtn.getAttribute('data-move'); });
      if (!note) return;
      const options = ['<option value="">未分组</option>'].concat(
        state.groups.map(function (g) {
          const selected = note.typeId === g.id ? ' selected' : '';
          return '<option value="' + g.id + '"' + selected + '>' + UI.escapeHtml(g.groupName) + '</option>';
        })
      ).join('');
      UI.modal({
        title: '移动到分组',
        body: '<div class="form-item"><label class="form-label">目标分组</label>' +
              '<select class="select" id="moveGroup">' + options + '</select></div>',
        okText: '确定',
        onOk: async function (bodyEl) {
          const typeId = bodyEl.querySelector('#moveGroup').value;
          await Http.post(CONFIG.API.note + '/' + note.id + '/group', undefined, { query: { typeId: typeId } });
          UI.toast('已移动', 'success');
          await reload();
        }
      });
      return;
    }

    if (delBtn) {
      const id = delBtn.getAttribute('data-del');
      const ok = await UI.confirm('确定删除这条笔记吗？');
      if (!ok) return;
      await Http.post(CONFIG.API.note + '/rm/' + id);
      UI.toast('删除成功', 'success');
      state.notes = state.notes.filter(function (n) { return String(n.id) !== String(id); });
      renderNotes();
    }
  });

  $('btnRefresh').addEventListener('click', reload);

  /* ---------------- 初始化 ---------------- */
  reload();
})();
