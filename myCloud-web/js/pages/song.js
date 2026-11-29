/**
 * pages/song.js —— 我的歌单
 * 接口：GET /song（按年月分组的歌单）、POST /song（添加）、
 *       POST /song/batch（批量导入）、POST /song/rm/{songId}（删除）
 * 说明：歌单只记录 序号 / 歌名 / 歌手 / 导入时间，不保存音频文件，也不提供播放。
 */
(function () {
  if (!Auth.requireLogin()) return;
  Auth.initTopbar('song');

  const $ = function (id) { return document.getElementById(id); };
  const groupsEl = $('songGroups');
  const totalEl = $('songTotal');

  const state = { groups: [], loading: false };

  /* ---------------- 列表渲染（按年月分组） ---------------- */
  function renderGroups() {
    if (!state.groups.length) {
      totalEl.textContent = '全部歌曲';
      groupsEl.innerHTML = UI.emptyHTML('歌单还是空的，点右上角「添加歌曲」或「图片导入」吧', '🎵');
      return;
    }

    let total = 0;
    const html = state.groups.map(function (group) {
      const songs = group.songs || [];
      total += songs.length;
      const rows = songs.map(function (song) {
        return '' +
          '<div class="song-row">' +
            '<span class="song-cover">' +
              (song.cover ? '<img src="' + UI.escapeHtml(song.cover) + '" alt="封面">' : '') +
            '</span>' +
            '<span class="song-no">' + (song.sortNo || '—') + '</span>' +
            '<span class="song-name" title="' + UI.escapeHtml(song.songName || '') + '">' +
              UI.escapeHtml(song.songName || '未命名') + '</span>' +
            '<span class="song-singer" title="' + UI.escapeHtml(song.singer || '') + '">' +
              UI.escapeHtml(song.singer || '—') + '</span>' +
            '<span class="song-time">' + UI.escapeHtml(UI.formatTime(song.createTime)) + '</span>' +
            '<button class="btn-text danger btn-sm" data-del="' + song.id + '" type="button">删除</button>' +
          '</div>';
      }).join('');

      return '' +
        '<div class="song-group">' +
          '<div class="song-group-head">' +
            '<span class="song-group-label">' + UI.escapeHtml(group.label || group.yearMonth || '') + '</span>' +
            '<span class="song-group-count">共 ' + songs.length + ' 首</span>' +
          '</div>' +
          '<div class="song-group-body">' +
            '<div class="song-row song-row-head">' +
              '<span>封面</span><span>序号</span><span>歌曲</span><span>歌手</span>' +
              '<span>导入时间</span><span></span>' +
            '</div>' +
            rows +
          '</div>' +
        '</div>';
    }).join('');

    totalEl.textContent = '全部歌曲 · ' + total + ' 首';
    groupsEl.innerHTML = html;
  }

  async function load() {
    if (state.loading) return;
    state.loading = true;
    try {
      const data = await Http.get(CONFIG.API.song);
      state.groups = Array.isArray(data) ? data : [];
      renderGroups();
    } catch (e) {
      groupsEl.innerHTML = UI.emptyHTML('加载失败：' + (e.message || ''), '⚠️');
    } finally {
      state.loading = false;
    }
  }

  /* ---------------- 手动添加 ---------------- */
  $('btnNewSong').addEventListener('click', function () {
    let coverData = '';   // 本地选图后压缩得到的 data URL

    const modal = UI.modal({
      title: '添加歌曲',
      body:
        '<div class="form-item"><label class="form-label">歌曲名称<span class="required">*</span></label>' +
        '<input class="input" id="inSongName" maxlength="100" placeholder="例如：晴天"></div>' +
        '<div class="form-item"><label class="form-label">歌手</label>' +
        '<input class="input" id="inSinger" maxlength="50" placeholder="选填，例如：周杰伦"></div>' +
        '<div class="form-item"><label class="form-label">封面</label>' +
          '<div class="cover-picker">' +
            '<div class="cover-preview" id="coverPreview"></div>' +
            '<div class="cover-actions">' +
              '<button class="btn btn-ghost btn-sm" type="button" id="btnPickCover">选择图片</button>' +
              '<button class="btn btn-ghost btn-sm" type="button" id="btnClearCover">清除</button>' +
            '</div>' +
            '<input type="file" id="coverFile" class="hidden" accept="image/*">' +
          '</div>' +
          '<input class="input mt-8" id="coverUrl" maxlength="500" placeholder="或粘贴图片链接 https://...">' +
          '<p class="form-tip">本地图片会压缩到 96×96 再保存；不选封面则列表里显示空白</p>' +
        '</div>' +
        '<p class="form-tip">序号由系统自动统计，导入时间自动记录，无需填写</p>',
      okText: '添加',
      onOk: async function (bodyEl) {
        const songName = bodyEl.querySelector('#inSongName').value.trim();
        const singer = bodyEl.querySelector('#inSinger').value.trim();
        const coverUrl = bodyEl.querySelector('#coverUrl').value.trim();

        if (!songName) { UI.toast('请填写歌曲名称', 'warning'); return false; }
        const payload = { songName: songName, singer: singer };
        const cover = coverUrl || coverData;
        if (cover) payload.cover = cover;

        await Http.post(CONFIG.API.song, payload);
        UI.toast('已添加', 'success');
        await load();
      }
    });

    // 封面：本地选图 -> 压缩成 96px 小图
    const fileInput = modal.body.querySelector('#coverFile');
    const preview = modal.body.querySelector('#coverPreview');
    modal.body.querySelector('#btnPickCover').addEventListener('click', function () {
      fileInput.click();
    });
    modal.body.querySelector('#btnClearCover').addEventListener('click', function () {
      coverData = '';
      preview.innerHTML = '';
      modal.body.querySelector('#coverUrl').value = '';
    });
    fileInput.addEventListener('change', async function () {
      const file = fileInput.files && fileInput.files[0];
      fileInput.value = '';
      if (!file) return;
      if (!/^image\//i.test(file.type)) {
        UI.toast('请选择图片文件', 'warning');
        return;
      }
      try {
        coverData = await compressCover(file, 96, 0.8);
        preview.innerHTML = '<img src="' + coverData + '" alt="封面预览">';
        modal.body.querySelector('#coverUrl').value = '';
      } catch (e) {
        UI.toast('图片处理失败，换一张试试', 'error');
      }
    });
  });

  /** 封面压缩：等比缩到 96px 以内，转 JPEG（先铺白底，透明 PNG 不会变黑） */
  function compressCover(file, size, quality) {
    return new Promise(function (resolve, reject) {
      const url = URL.createObjectURL(file);
      const img = new Image();
      img.onload = function () {
        try {
          const scale = Math.min(1, size / Math.max(img.width, img.height));
          const width = Math.max(1, Math.round(img.width * scale));
          const height = Math.max(1, Math.round(img.height * scale));
          const canvas = document.createElement('canvas');
          canvas.width = width;
          canvas.height = height;
          const ctx = canvas.getContext('2d');
          ctx.fillStyle = '#ffffff';
          ctx.fillRect(0, 0, width, height);
          ctx.drawImage(img, 0, 0, width, height);
          URL.revokeObjectURL(url);
          resolve(canvas.toDataURL('image/jpeg', quality));
        } catch (e) {
          URL.revokeObjectURL(url);
          reject(e);
        }
      };
      img.onerror = function () {
        URL.revokeObjectURL(url);
        reject(new Error('IMAGE_PROCESS_FAILED'));
      };
      img.src = url;
    });
  }

  /* ---------------- 删除 ---------------- */
  groupsEl.addEventListener('click', async function (event) {
    const btn = event.target.closest('[data-del]');
    if (!btn) return;
    const ok = await UI.confirm('确定从歌单移除这首歌吗？');
    if (!ok) return;

    await Http.post(CONFIG.API.song + '/rm/' + btn.getAttribute('data-del'));
    UI.toast('已删除', 'success');
    await load();
  });

  $('btnRefresh').addEventListener('click', function () { load(); });

  /* ---------------- 批量导入（图片识别 / 粘贴文本） ---------------- */
  $('btnImport').addEventListener('click', openImportModal);

  function openImportModal() {
    const modal = UI.modal({
      title: '批量导入歌单',
      body: importBodyHtml(),
      okText: '导入',
      onOk: async function (bodyEl) {
        const rows = collectRows(bodyEl);
        if (!rows.length) {
          UI.toast('还没有可导入的歌曲，请先识别或粘贴', 'warning');
          return false;
        }
        const count = await Http.post(CONFIG.API.song + '/batch', rows);
        UI.toast('成功导入 ' + (count || rows.length) + ' 首', 'success');
        await load();
      }
    });
    bindImport(modal.body);
  }

  function importBodyHtml() {
    return '' +
      '<div class="import-tabs">' +
        '<button type="button" class="active" data-tab="img">图片识别</button>' +
        '<button type="button" data-tab="text">粘贴文本</button>' +
      '</div>' +
      '<div data-pane="img">' +
        '<p class="form-tip">支持 QQ 音乐 / 网易云音乐的歌单列表截图，可一次选多张；' +
          '识别在浏览器本地完成，图片不会上传到服务器。</p>' +
        '<input type="file" class="input" id="ocrFiles" accept="image/*" multiple>' +
        '<div class="import-actions">' +
          '<button class="btn btn-primary btn-sm" type="button" id="btnOcr">开始识别</button>' +
          '<span class="text-sub" style="font-size:12px" id="ocrStatus">未开始</span>' +
        '</div>' +
      '</div>' +
      '<div data-pane="text" class="hidden">' +
        '<p class="form-tip">把歌单文字粘贴进来，每行一首，支持「1 晴天 周杰伦」「晴天 - 周杰伦」等写法。</p>' +
        '<textarea class="textarea" id="ocrText" rows="6" ' +
          'placeholder="1 晴天 周杰伦&#10;2 稻香 周杰伦"></textarea>' +
        '<div class="import-actions">' +
          '<button class="btn btn-ghost btn-sm" type="button" id="btnParseText">解析文本</button>' +
        '</div>' +
      '</div>' +
      '<div class="import-preview" id="ocrPreview"></div>';
  }

  function bindImport(bodyEl) {
    // Tab 切换
    bodyEl.querySelectorAll('.import-tabs button').forEach(function (tab) {
      tab.addEventListener('click', function () {
        const key = tab.getAttribute('data-tab');
        bodyEl.querySelectorAll('.import-tabs button').forEach(function (t) {
          t.classList.toggle('active', t === tab);
        });
        bodyEl.querySelectorAll('[data-pane]').forEach(function (pane) {
          pane.classList.toggle('hidden', pane.getAttribute('data-pane') !== key);
        });
      });
    });

    // 图片识别
    bodyEl.querySelector('#btnOcr').addEventListener('click', function () { runOcr(bodyEl); });

    // 粘贴文本解析
    bodyEl.querySelector('#btnParseText').addEventListener('click', function () {
      const text = bodyEl.querySelector('#ocrText').value;
      const rows = parsePlaylistText(text);
      if (!rows.length) {
        UI.toast('没有解析到歌曲，请检查内容格式', 'warning');
        return;
      }
      renderPreview(bodyEl, rows);
    });

    // 预览中的「移除」
    bodyEl.querySelector('#ocrPreview').addEventListener('click', function (event) {
      const btn = event.target.closest('[data-remove]');
      if (!btn) return;
      const row = btn.closest('.import-preview-row');
      if (row) row.remove();
      updatePreviewHead(bodyEl);
    });
  }

  function renderPreview(bodyEl, rows) {
    const box = bodyEl.querySelector('#ocrPreview');
    if (!rows || !rows.length) {
      box.innerHTML = '';
      return;
    }
    box.innerHTML =
      '<div class="import-preview-head">识别结果（可直接修改，共 ' + rows.length + ' 首，序号由系统自动统计）</div>' +
      '<div class="import-preview-list">' +
        rows.map(function (r, i) {
          return '' +
            '<div class="import-preview-row">' +
              '<span class="import-index">' + (i + 1) + '</span>' +
              '<input class="input import-name" maxlength="100" placeholder="歌曲名称" value="' +
                UI.escapeHtml(r.songName || '') + '">' +
              '<input class="input import-singer" maxlength="50" placeholder="歌手" value="' +
                UI.escapeHtml(r.singer || '') + '">' +
              '<button class="btn-text danger btn-sm" type="button" data-remove>移除</button>' +
            '</div>';
        }).join('') +
      '</div>';
  }

  function updatePreviewHead(bodyEl) {
    const box = bodyEl.querySelector('#ocrPreview');
    const left = box.querySelectorAll('.import-preview-row').length;
    if (!left) {
      box.innerHTML = '';
      return;
    }
    const head = box.querySelector('.import-preview-head');
    if (head) head.textContent = '识别结果（可直接修改，共 ' + left + ' 首，序号由系统自动统计）';
  }

  /** 从预览区读取用户最终确认的行（空歌名直接丢掉） */
  function collectRows(bodyEl) {
    const rows = [];
    bodyEl.querySelectorAll('.import-preview-row').forEach(function (row) {
      const songName = row.querySelector('.import-name').value.trim();
      if (!songName) return;
      rows.push({ songName: songName, singer: row.querySelector('.import-singer').value.trim() });
    });
    return rows;
  }

  /**
   * 解析歌单文本（OCR 结果 / 粘贴的文字），支持的每行格式：
   *   1 晴天 周杰伦      1. 晴天 - 周杰伦      晴天 周杰伦      晴天 - 周杰伦
   * 先剥掉行首序号，再按「- — | · / 两个以上空格」拆成 歌名 + 歌手；
   * 拆不开时把最后一个词当歌手。
   */
  const HEADER_WORDS = ['序号', '歌曲', '歌名', '歌手', '音乐', '播放', '全部', '歌单',
    '我的歌单', '排序', '名称', '时长', '专辑', '最近播放'];

  function parsePlaylistText(text) {
    const rows = [];
    const seen = {};

    String(text || '').split(/\r?\n/).forEach(function (raw) {
      let line = String(raw).replace(/\u00a0/g, ' ').replace(/\s+/g, ' ').trim();
      if (!line) return;
      if (line.length > 100) line = line.slice(0, 100);

      // 行首序号（1 / 1. / 1、/ 1:）只用来分隔，不参与入库：序号由服务端统计
      const noMatch = line.match(/^\d{1,4}\s*[.、,:：)）]?\s+(.+)$/);
      if (noMatch) line = noMatch[1].trim();
      if (!line || /^\d+$/.test(line)) return;
      if (HEADER_WORDS.some(function (w) { return line.indexOf(w) === 0; })) return;

      let name = line;
      let singer = '';

      const parts = line.split(/\s*[-–—|·]\s+|\s+\|\s+| {2,}|\t/).filter(Boolean);
      if (parts.length >= 2) {
        name = parts[0].trim();
        singer = parts.slice(1).join(' ').trim();
      } else {
        const tokens = line.split(' ');
        if (tokens.length >= 2) {
          const last = tokens[tokens.length - 1];
          if (last.length <= 20) {
            singer = last;
            name = tokens.slice(0, -1).join(' ');
          }
        }
      }

      // 去掉歌名残留的「(1)」「【2】」这类序号
      name = name.replace(/^[（(\[【]?\d{1,4}[)）\]】]?[.、]?\s*/, '').trim();
      if (!name) return;

      const key = name + '|' + singer;
      if (seen[key]) return;
      seen[key] = 1;

      rows.push({ songName: name, singer: singer });
    });

    return rows;
  }

  /** 多张图片的结果合并去重（序号由服务端统一下发） */
  function mergeRows(base, more) {
    const out = base.slice();
    const seen = {};
    out.forEach(function (r) { seen[(r.songName || '') + '|' + (r.singer || '')] = 1; });
    more.forEach(function (r) {
      const key = (r.songName || '') + '|' + (r.singer || '');
      if (!r.songName || seen[key]) return;
      seen[key] = 1;
      out.push(r);
    });
    return out;
  }

  /* ---------------- OCR：tesseract.js（浏览器本地识别） ---------------- */
  // jsdelivr 在本机不可用，这里用 staticfile + unpkg + projectnaptha
  const OCR_LIBS = [
    'https://cdn.staticfile.org/tesseract.js/5.1.1/tesseract.min.js',
    'https://unpkg.com/tesseract.js@5.1.1/dist/tesseract.min.js'
  ];
  const OCR_OPTIONS = {
    workerPath: 'https://cdn.staticfile.org/tesseract.js/5.1.1/worker.min.js',
    corePath: 'https://unpkg.com/tesseract.js-core@5.1.0',
    langPath: 'https://tessdata.projectnaptha.com/4.0.0_fast'
  };
  let ocrWorkerPromise = null;
  let ocrProgressHandler = null;

  function loadScriptOnce(src) {
    return new Promise(function (resolve, reject) {
      const script = document.createElement('script');
      script.src = src;
      script.async = true;
      script.onload = function () { resolve(); };
      script.onerror = function () { script.remove(); reject(new Error('OCR_LIB_FAIL')); };
      document.head.appendChild(script);
    });
  }

  async function ensureOcrLib() {
    if (window.Tesseract) return window.Tesseract;
    for (let i = 0; i < OCR_LIBS.length; i++) {
      try {
        await loadScriptOnce(OCR_LIBS[i]);
        if (window.Tesseract) return window.Tesseract;
      } catch (e) { /* 换下一个 CDN 再试 */ }
    }
    throw new Error('OCR_LIB_FAIL');
  }

  async function getOcrWorker() {
    const Tesseract = await ensureOcrLib();
    if (!ocrWorkerPromise) {
      ocrWorkerPromise = Tesseract.createWorker('chi_sim', 1,
        Object.assign({}, OCR_OPTIONS, {
          logger: function (m) { if (ocrProgressHandler) ocrProgressHandler(m); }
        })
      ).catch(function (e) {
        ocrWorkerPromise = null;
        throw e;
      });
    }
    return ocrWorkerPromise;
  }

  async function runOcr(bodyEl) {
    const input = bodyEl.querySelector('#ocrFiles');
    const statusEl = bodyEl.querySelector('#ocrStatus');
    const files = Array.prototype.slice.call(input.files || []);
    if (!files.length) {
      UI.toast('请先选择歌单截图', 'warning');
      return;
    }

    const restore = UI.btnLoading(bodyEl.querySelector('#btnOcr'), '识别中');
    statusEl.textContent = '正在加载识别引擎（首次需要下载约 2MB 中文模型）…';
    ocrProgressHandler = function (m) {
      if (m && typeof m.progress === 'number' && m.progress > 0 && m.progress < 1) {
        statusEl.textContent = '识别中… ' + Math.round(m.progress * 100) + '%';
      }
    };

    let rows = [];
    try {
      const worker = await getOcrWorker();
      for (let i = 0; i < files.length; i++) {
        statusEl.textContent = '识别第 ' + (i + 1) + '/' + files.length + ' 张…';
        const result = await worker.recognize(files[i]);
        const text = (result && result.data && result.data.text) || '';
        rows = mergeRows(rows, parsePlaylistText(text));
      }

      if (!rows.length) {
        statusEl.textContent = '没有识别到歌曲：换更清晰、去掉头像/封面的截图，或用「粘贴文本」导入';
        return;
      }
      statusEl.textContent = '识别完成，共 ' + rows.length + ' 首，请核对后点「导入」';
      renderPreview(bodyEl, rows);
    } catch (e) {
      statusEl.textContent = (e && e.message === 'OCR_LIB_FAIL')
        ? '识别引擎加载失败（需要联网），可改用「粘贴文本」导入'
        : '识别失败：' + ((e && e.message) || '未知错误');
    } finally {
      ocrProgressHandler = null;
      restore();
    }
  }





  load();
})();
