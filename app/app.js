// Keep ToDo — タスクはリポジトリの Actions 変数 KEEP_TODO_DATA に保存し、
// GitHub Actions (keep-sync.yml) が Google Keep のメモに反映する。

const VARIABLE = 'KEEP_TODO_DATA';
const WORKFLOW = 'keep-sync.yml';
const SETTINGS_KEY = 'keepTodo.settings';
const CACHE_KEY = 'keepTodo.cache';
const WEEK = '日月火水木金土';

const $ = (id) => document.getElementById(id);

// ------------------------------------------------------------ 日付
function isoDate(d = new Date()) {
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}
function parseDate(s) {
  if (!s) return null;
  const [y, m, d] = s.slice(0, 10).split('-').map(Number);
  return new Date(y, m - 1, d);
}
function fmtDate(s) {
  const d = parseDate(s);
  return `${d.getMonth() + 1}/${d.getDate()}(${WEEK[d.getDay()]})`;
}
function daysLeft(s) {
  return Math.round((parseDate(s) - parseDate(isoDate())) / 86400000);
}
function dueBadge(task) {
  if (!task.due) return '<span class="badge">期限なし</span>';
  const n = daysLeft(task.due);
  let cls = 'left', label = `あと${n}日`;
  if (n < 0) { cls = 'over'; label = `${-n}日超過`; }
  else if (n === 0) { cls = 'today'; label = '今日まで'; }
  else if (n === 1) { cls = 'soon'; label = '明日まで'; }
  else if (n <= 3) { cls = 'soon'; }
  return `<span class="badge ${cls}">〆${fmtDate(task.due)}・${label}</span>`;
}
const byDue = (a, b) =>
  (a.due ? 0 : 1) - (b.due ? 0 : 1) || (a.due || '').localeCompare(b.due || '') ||
  (a.createdAt || '').localeCompare(b.createdAt || '');

function esc(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

// ------------------------------------------------------------ 設定
function guessRepo() {
  const host = location.hostname;
  if (host.endsWith('.github.io')) {
    const owner = host.split('.')[0];
    const repo = location.pathname.split('/').filter(Boolean)[0];
    if (repo) return `${owner}/${repo}`;
  }
  return '';
}
function loadSettings() {
  try { return { repo: guessRepo(), token: '', auto: true, ...JSON.parse(localStorage.getItem(SETTINGS_KEY) || '{}') }; }
  catch { return { repo: guessRepo(), token: '', auto: true }; }
}
let settings = loadSettings();
const configured = () => Boolean(settings.repo && settings.token);

// ------------------------------------------------------------ GitHub API
async function gh(method, path, body) {
  const res = await fetch(`https://api.github.com/repos/${settings.repo}${path}`, {
    method,
    headers: {
      Authorization: `Bearer ${settings.token}`,
      Accept: 'application/vnd.github+json',
      'X-GitHub-Api-Version': '2022-11-28',
      ...(body ? { 'Content-Type': 'application/json' } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!res.ok) {
    const err = new Error(`GitHub API ${res.status}: ${(await res.text()).slice(0, 200)}`);
    err.status = res.status;
    throw err;
  }
  return res.status === 204 ? null : res.json().catch(() => null);
}

const emptyState = () => ({ version: 1, tasks: [], keep: { noteId: null, itemMap: {} } });

async function fetchState() {
  try {
    const v = await gh('GET', `/actions/variables/${VARIABLE}`);
    return { state: { ...emptyState(), ...JSON.parse(v.value) }, exists: true };
  } catch (e) {
    if (e.status === 404) return { state: emptyState(), exists: false };
    throw e;
  }
}
async function pushState(state, exists) {
  state.updatedAt = new Date().toISOString();
  const body = { name: VARIABLE, value: JSON.stringify(state) };
  if (exists) await gh('PATCH', `/actions/variables/${VARIABLE}`, body);
  else await gh('POST', '/actions/variables', body);
}

// ------------------------------------------------------------ 状態
let state = (() => {
  try { return JSON.parse(localStorage.getItem(CACHE_KEY)) || emptyState(); } catch { return emptyState(); }
})();
function setState(s) {
  state = s;
  localStorage.setItem(CACHE_KEY, JSON.stringify(s));
  render();
}

async function reload() {
  if (!configured()) return;
  try {
    const { state: s } = await fetchState();
    setState(s);
  } catch (e) { toast(e.message); }
}

// 変更は「最新を取得 → 変更を適用 → 保存」で行い、Actions 側の更新を上書きしないようにする
let queue = Promise.resolve();
function mutate(fn) {
  if (!configured()) { toast('先に ⚙️ から設定してください'); openSettings(); return; }
  const local = structuredClone(state);
  fn(local);
  setState(local); // 楽観的に先に表示
  queue = queue.then(async () => {
    try {
      const { state: latest, exists } = await fetchState();
      fn(latest);
      await pushState(latest, exists);
      setState(latest);
      if (settings.auto) scheduleSync();
      else markDirty();
    } catch (e) {
      toast(`保存に失敗しました: ${e.message}`);
      await reload();
    }
  });
}
const findTask = (s, id) => s.tasks.find((t) => t.id === id);
const uid = () => (crypto.randomUUID ? crypto.randomUUID().replace(/-/g, '') : String(Math.random()).slice(2)).slice(0, 12);

const actions = {
  add(title, due, forToday) {
    const task = {
      id: uid(), title, due: due || null, today: forToday ? isoDate() : null,
      done: false, doneAt: null, createdAt: new Date().toISOString(),
    };
    mutate((s) => s.tasks.push(task));
  },
  toggleToday(id) {
    const today = isoDate();
    mutate((s) => { const t = findTask(s, id); if (t) t.today = t.today === today ? null : today; });
  },
  setDone(id, done) {
    mutate((s) => {
      const t = findTask(s, id);
      if (t) { t.done = done; t.doneAt = done ? new Date().toISOString() : null; }
    });
  },
  edit(id, title, due) {
    mutate((s) => { const t = findTask(s, id); if (t) { t.title = title; t.due = due || null; } });
  },
  remove(id) {
    mutate((s) => { s.tasks = s.tasks.filter((t) => t.id !== id); });
  },
};

// ------------------------------------------------------------ Keep 反映（ワークフロー起動）
let syncTimer = null;
let pollTimer = null;
let dirty = false;
function markDirty() { dirty = true; $('sync-status').textContent = '未反映の変更があります'; }
function scheduleSync() {
  markDirty();
  clearTimeout(syncTimer);
  syncTimer = setTimeout(runSync, 4000); // 連続操作をまとめる
}
async function runSync() {
  clearTimeout(syncTimer);
  if (!configured()) { openSettings(); return; }
  $('sync-btn').disabled = true;
  try {
    await queue;
    const repo = await gh('GET', '');
    await gh('POST', `/actions/workflows/${WORKFLOW}/dispatches`, { ref: repo.default_branch });
    dirty = false;
    $('sync-status').textContent = '⏳ Keep に反映を依頼しました…';
    setTimeout(pollStatus, 5000);
  } catch (e) {
    toast(e.status === 404 ? 'ワークフローが見つかりません（main ブランチにマージ済みか確認してください）' : e.message);
  } finally {
    $('sync-btn').disabled = false;
  }
}
async function pollStatus() {
  clearTimeout(pollTimer);
  if (!configured()) return;
  try {
    const res = await gh('GET', `/actions/workflows/${WORKFLOW}/runs?per_page=1`);
    const run = res.workflow_runs[0];
    if (!run) { $('sync-status').textContent = 'まだ同期していません'; return; }
    const time = new Date(run.updated_at).toLocaleString('ja-JP', { month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit' });
    if (run.status !== 'completed') {
      $('sync-status').textContent = '⏳ Keep と同期中…';
      pollTimer = setTimeout(pollStatus, 8000);
      return;
    }
    if (dirty) return;
    $('sync-status').innerHTML = run.conclusion === 'success'
      ? `✅ 最終同期 ${esc(time)}`
      : `❌ 同期失敗 ${esc(time)} <a href="${esc(run.html_url)}" target="_blank" rel="noopener">ログ</a>`;
    await reload(); // Keep 側でチェックされた分を取り込む
  } catch (e) {
    $('sync-status').textContent = `状態を取得できません (${e.status || ''})`;
  }
}

// ------------------------------------------------------------ 描画
function taskRow(t, { mode }) {
  const today = isoDate();
  const isToday = t.today === today;
  const stale = !t.done && t.today && t.today < today;
  const meta = [dueBadge(t)];
  if (stale) meta.push('<span class="badge soon">前回やり残し</span>');
  const check = `<input type="checkbox" data-act="done" ${t.done ? 'checked' : ''} aria-label="完了">`;
  const main = `<div class="task-main" data-act="edit">
      <div class="task-title">${esc(t.title)}</div>
      <div class="task-meta">${meta.join('')}</div>
    </div>`;
  let tail = '';
  if (mode === 'all') tail = `<button class="star ${isToday ? 'on' : ''}" data-act="today" aria-label="今日やる">${isToday ? '★' : '☆'}</button>`;
  if (mode === 'today') tail = '<button class="mini" data-act="today">外す</button>';
  if (mode === 'done') tail = '<button class="mini" data-act="delete">🗑</button>';
  return `<li data-id="${esc(t.id)}" class="${t.done ? 'done' : ''}">${check}${main}${tail}</li>`;
}
function renderList(el, tasks, mode, empty) {
  el.innerHTML = tasks.length ? tasks.map((t) => taskRow(t, { mode })).join('') : `<li class="empty">${empty}</li>`;
}
function render() {
  const today = isoDate();
  const d = new Date();
  $('today').textContent = `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日(${WEEK[d.getDay()]})`;
  $('setup-hint').hidden = configured();

  const active = state.tasks.filter((t) => !t.done).sort(byDue);
  const todays = active.filter((t) => t.today === today);
  const done = state.tasks.filter((t) => t.done).sort((a, b) => (b.doneAt || '').localeCompare(a.doneAt || ''));

  renderList($('today-list'), todays, 'today', '☆ を押して今日やるタスクを選びましょう');
  renderList($('task-list'), active, 'all', 'タスクはありません');
  renderList($('done-list'), done, 'done', 'まだありません');
  $('today-count').textContent = `${todays.length}件`;
  $('all-count').textContent = `${active.length}件`;
  $('done-count').textContent = `${done.length}件`;
}

// ------------------------------------------------------------ イベント
for (const id of ['today-list', 'task-list', 'done-list']) {
  $(id).addEventListener('click', (ev) => {
    const actEl = ev.target.closest('[data-act]');
    const li = ev.target.closest('li[data-id]');
    if (!actEl || !li) return;
    const taskId = li.dataset.id;
    switch (actEl.dataset.act) {
      case 'done': actions.setDone(taskId, actEl.checked); break;
      case 'today': actions.toggleToday(taskId); break;
      case 'edit': openEdit(taskId); break;
      case 'delete': if (confirm('このタスクを削除しますか？')) actions.remove(taskId); break;
    }
  });
}

$('add-form').addEventListener('submit', (ev) => {
  ev.preventDefault();
  const title = $('add-title').value.trim();
  if (!title) return;
  actions.add(title, $('add-due').value, $('add-today').checked);
  $('add-title').value = '';
  $('add-due').value = '';
  $('add-today').checked = false;
  $('add-title').focus();
});

let editingId = null;
function openEdit(id) {
  const t = findTask(state, id);
  if (!t) return;
  editingId = id;
  $('edit-title').value = t.title;
  $('edit-due').value = t.due || '';
  $('edit-dialog').showModal();
}
$('edit-dialog').addEventListener('close', () => {
  if ($('edit-dialog').returnValue === 'save' && editingId) {
    actions.edit(editingId, $('edit-title').value.trim(), $('edit-due').value);
  }
  editingId = null;
});
$('edit-delete').addEventListener('click', () => {
  if (editingId && confirm('このタスクを削除しますか？')) {
    actions.remove(editingId);
    $('edit-dialog').close('cancel');
  }
});

function openSettings() {
  $('set-repo').value = settings.repo;
  $('set-token').value = settings.token;
  $('set-auto').checked = settings.auto;
  $('settings-dialog').showModal();
}
$('open-settings').addEventListener('click', openSettings);
$('settings-dialog').addEventListener('close', () => {
  if ($('settings-dialog').returnValue !== 'save') return;
  settings = { repo: $('set-repo').value.trim(), token: $('set-token').value.trim(), auto: $('set-auto').checked };
  localStorage.setItem(SETTINGS_KEY, JSON.stringify(settings));
  render();
  reload().then(pollStatus);
});

$('sync-btn').addEventListener('click', runSync);

document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') { render(); reload(); pollStatus(); }
});

let toastTimer;
function toast(msg) {
  const el = $('toast');
  el.textContent = msg;
  el.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { el.hidden = true; }, 4000);
}

render();
if (configured()) { reload(); pollStatus(); }
