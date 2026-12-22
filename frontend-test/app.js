/**
 * 测试台交互逻辑。职责划分：
 *   api.js 负责所有网络细节，本文件只负责状态与 DOM 渲染。
 * 不做任何构建，浏览器直接加载 ES module。
 */

import * as api from './api.js';

const USER_KEY = 'myagent_user';

const $ = (id) => document.getElementById(id);

const state = {
    conversationId: null,
    sending: false,
    controller: null,
    /** 当前正在累积文本的助手气泡，遇到工具调用或新轮次时置空 */
    assistantBubble: null,
    /** callId -> 工具卡片元素 */
    toolCards: new Map(),
    startedAt: 0,
    rawCount: 0
};

/* ------------------------------------------------------------------ 初始化 */

function init() {
    bindEvents();
    restoreSession();
}

function bindEvents() {
    $('login-form').addEventListener('submit', doLogin);
    $('logout-btn').addEventListener('click', doLogout);

    $('chat-send').addEventListener('click', sendMessage);
    $('chat-stop').addEventListener('click', stopStream);
    $('chat-input').addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            sendMessage();
        }
    });

    $('conv-refresh').addEventListener('click', loadConversations);
    $('conv-new').addEventListener('click', newConversation);

    $('usage-load').addEventListener('click', loadUsage);
    $('tools-refresh').addEventListener('click', loadTools);

    $('raw-clear').addEventListener('click', () => {
        $('raw-events').textContent = '';
        state.rawCount = 0;
        updateRawCount();
    });

    document.querySelectorAll('.tab').forEach((tab) => {
        tab.addEventListener('click', () => switchTab(tab.dataset.tab));
    });
}

/** 刷新页面后若仍有令牌，尝试复用；失效则自动清理 */
function restoreSession() {
    const token = api.getToken();
    const cached = sessionStorage.getItem(USER_KEY);
    if (!token || !cached) {
        return;
    }
    let user;
    try {
        user = JSON.parse(cached);
    } catch {
        api.clearToken();
        return;
    }
    showAuthed(user);
    loadConversations().catch(() => {
        // 令牌已过期：回到未登录状态
        doLogout();
    });
}

/* ------------------------------------------------------------------ 登录 */

async function doLogin(event) {
    event.preventDefault();
    const username = $('login-username').value.trim();
    const password = $('login-password').value;
    $('login-error').textContent = '';
    if (!username || !password) {
        $('login-error').textContent = '用户名和密码都要填';
        return;
    }

    const btn = $('login-btn');
    btn.disabled = true;
    try {
        const result = await api.login(username, password);
        api.setToken(result.token);
        const user = {
            userId: result.userId,
            nickname: result.nickname,
            admin: result.admin,
            expiresAt: result.expiresAt
        };
        sessionStorage.setItem(USER_KEY, JSON.stringify(user));
        showAuthed(user);
        await loadConversations();
        if (result.admin) {
            await loadTools();
        }
    } catch (err) {
        $('login-error').textContent = err.message;
    } finally {
        btn.disabled = false;
    }
}

function showAuthed(user) {
    $('login-form').classList.add('hidden');
    $('auth-info').classList.remove('hidden');
    $('auth-user').textContent =
        `${user.nickname || '未命名'}${user.admin ? '（管理员）' : ''}`;
    $('auth-token').textContent = api.getToken().slice(0, 12) + '…';
}

function doLogout() {
    api.clearToken();
    sessionStorage.removeItem(USER_KEY);
    state.conversationId = null;
    $('login-form').classList.remove('hidden');
    $('auth-info').classList.add('hidden');
    $('conv-list').innerHTML = '<div class="placeholder">登录后加载</div>';
    $('current-conv').textContent = '未选择';
    $('login-password').value = '';
    clearMessages('已登出');
}

/* ------------------------------------------------------------------ 对话 */

async function sendMessage() {
    if (state.sending) {
        return;
    }
    const input = $('chat-input');
    const content = input.value.trim();
    if (!content) {
        return;
    }
    if (!api.getToken()) {
        appendError('请先登录');
        return;
    }
    if (content.length > 4000) {
        appendError(`输入超过 4000 字符（当前 ${content.length}）`);
        return;
    }

    input.value = '';
    state.sending = true;
    state.controller = new AbortController();
    state.assistantBubble = null;
    state.toolCards.clear();
    state.startedAt = Date.now();
    $('chat-send').disabled = true;
    $('chat-stop').disabled = false;
    $('turn-stats').textContent = '请求中…';
    removePlaceholder();

    appendBubble('user', content);

    try {
        await api.streamChat(content, state.conversationId, {
            text: (payload) => appendAssistantDelta(payload.delta || ''),
            tool_start: (payload) => {
                state.assistantBubble = null;
                appendToolCard(payload.callId, payload.tool);
            },
            tool_end: (payload) => updateToolCard(payload),
            done: (payload) => onDone(payload),
            error: (payload) => appendError(`[${payload.code}] ${payload.message}`),
            raw: (event, data) => pushRaw(event, data)
        }, state.controller.signal);
    } catch (err) {
        if (err.name === 'AbortError') {
            appendSystem('已手动停止');
        } else {
            appendError(err.message);
        }
        $('turn-stats').textContent = '本轮中断';
    } finally {
        state.sending = false;
        state.controller = null;
        state.assistantBubble = null;
        $('chat-send').disabled = false;
        $('chat-stop').disabled = true;
    }
}

function stopStream() {
    if (state.controller) {
        state.controller.abort();
    }
}

function onDone(payload) {
    const elapsed = Date.now() - state.startedAt;
    $('turn-stats').textContent =
        `本轮 ${elapsed}ms ｜ prompt ${payload.promptTokens} ｜ completion ${payload.completionTokens} ｜ 合计 ${payload.promptTokens + payload.completionTokens} tokens`;

    // 不传 conversationId 时后端会自动建会话，这里把新会话 ID 接住
    if (payload.conversationId && payload.conversationId !== state.conversationId) {
        state.conversationId = payload.conversationId;
        $('current-conv').textContent = payload.conversationId;
        loadConversations();
    }
}

function appendBubble(role, text) {
    removePlaceholder();
    const el = document.createElement('div');
    el.className = `msg msg-${role}`;
    el.textContent = text;
    $('messages').appendChild(el);
    scrollMessages();
    return el;
}

function appendAssistantDelta(delta) {
    if (!delta) {
        return;
    }
    if (!state.assistantBubble) {
        state.assistantBubble = appendBubble('assistant', '');
    }
    state.assistantBubble.textContent += delta;
    scrollMessages();
}

function appendSystem(text) {
    appendBubble('system', text);
}

function appendError(text) {
    appendBubble('error', text);
}

function appendToolCard(callId, toolName) {
    removePlaceholder();
    const card = document.createElement('div');
    card.className = 'tool-card running';
    card.innerHTML = `
        <div class="tool-card-head">
            <span class="tool-name"></span>
            <span class="tool-state">执行中…</span>
        </div>`;
    card.querySelector('.tool-name').textContent = toolName || 'unknown';
    $('messages').appendChild(card);
    state.toolCards.set(callId, card);
    scrollMessages();
}

function updateToolCard(payload) {
    const card = state.toolCards.get(payload.callId);
    if (!card) {
        return;
    }
    card.classList.remove('running');
    card.classList.add(payload.success ? 'success' : 'failed');
    const stateText = payload.success
        ? `成功 ${payload.latencyMs}ms`
        : `失败 ${payload.latencyMs}ms ｜ ${payload.errorCode || 'UNKNOWN'}`;
    card.querySelector('.tool-state').textContent = stateText;
    scrollMessages();
}

function clearMessages(hint) {
    const box = $('messages');
    box.textContent = '';
    const ph = document.createElement('div');
    ph.className = 'placeholder';
    ph.textContent = hint || '暂无消息';
    box.appendChild(ph);
    state.assistantBubble = null;
    state.toolCards.clear();
    $('turn-stats').textContent = '';
}

function removePlaceholder() {
    const ph = $('messages').querySelector('.placeholder');
    if (ph) {
        ph.remove();
    }
}

function scrollMessages() {
    const box = $('messages');
    box.scrollTop = box.scrollHeight;
}

/* ------------------------------------------------------------------ 会话 */

async function loadConversations() {
    try {
        const page = await api.listConversations(1, 20);
        renderConversations(page);
    } catch (err) {
        $('conv-list').innerHTML = `<div class="placeholder">加载失败：${escapeHtml(err.message)}</div>`;
    }
}

function renderConversations(page) {
    const box = $('conv-list');
    box.textContent = '';
    const items = (page && page.items) || [];
    if (items.length === 0) {
        box.innerHTML = '<div class="placeholder">还没有会话，发一条消息会自动创建</div>';
        return;
    }
    for (const conv of items) {
        const item = document.createElement('div');
        item.className = 'conv-item' + (conv.id === state.conversationId ? ' active' : '');
        item.dataset.id = conv.id;

        const title = document.createElement('div');
        title.className = 'conv-title';
        title.textContent = conv.title || '（无标题）';

        const meta = document.createElement('div');
        meta.className = 'conv-meta';
        meta.textContent = `${conv.status || ''} ${shortId(conv.id)}`;

        item.appendChild(title);
        item.appendChild(meta);
        item.addEventListener('click', () => openConversation(conv.id));
        box.appendChild(item);
    }
}

async function openConversation(conversationId) {
    state.conversationId = conversationId;
    $('current-conv').textContent = conversationId;
    highlightActive();
    switchTab('chat');

    try {
        const page = await api.listMessages(conversationId, 1, 50);
        const items = (page && page.items) || [];
        const box = $('messages');
        box.textContent = '';
        if (items.length === 0) {
            const ph = document.createElement('div');
            ph.className = 'placeholder';
            ph.textContent = '该会话暂无消息';
            box.appendChild(ph);
            return;
        }
        // 历史消息只用于阅读，不重放 SSE；工具调用记录不在此接口返回
        for (const msg of items) {
            if (msg.role === 'USER') {
                appendBubble('user', msg.content);
            } else if (msg.role === 'ASSISTANT') {
                appendBubble('assistant', msg.content);
            }
        }
        $('turn-stats').textContent = `已加载 ${items.length} 条历史消息`;
    } catch (err) {
        appendError(`加载消息失败：${err.message}`);
    }
}

async function newConversation() {
    try {
        const conv = await api.createConversation('测试会话 ' + new Date().toLocaleString('zh-CN'));
        state.conversationId = conv.id;
        $('current-conv').textContent = conv.id;
        clearMessages('新会话已创建，可以开始提问');
        await loadConversations();
    } catch (err) {
        appendError(`新建会话失败：${err.message}`);
        // 退路：清空本地会话 ID，下条消息会自动建会话
        state.conversationId = null;
        $('current-conv').textContent = '未选择（下条消息自动创建）';
    }
}

function highlightActive() {
    document.querySelectorAll('.conv-item').forEach((el) => {
        el.classList.toggle('active', el.dataset.id === state.conversationId);
    });
}

/* ------------------------------------------------------------------ 用量 */

async function loadUsage() {
    const box = $('usage-result');
    box.innerHTML = '<div class="placeholder">查询中…</div>';
    try {
        const data = await api.usageSummary($('usage-from').value, $('usage-to').value);
        renderUsage(data);
    } catch (err) {
        box.innerHTML = `<div class="placeholder">查询失败：${escapeHtml(err.message)}</div>`;
    }
}

function renderUsage(data) {
    const box = $('usage-result');
    box.textContent = '';
    if (!data) {
        box.innerHTML = '<div class="placeholder">无数据</div>';
        return;
    }

    const grid = document.createElement('div');
    grid.className = 'stat-grid';
    const total = (data.promptTokens || 0) + (data.completionTokens || 0);
    for (const [label, value] of [
        ['调用次数', data.callCount || 0],
        ['prompt tokens', data.promptTokens || 0],
        ['completion tokens', data.completionTokens || 0],
        ['合计 tokens', total]
    ]) {
        const card = document.createElement('div');
        card.className = 'stat-card';
        const l = document.createElement('div');
        l.className = 'stat-label';
        l.textContent = label;
        const v = document.createElement('div');
        v.className = 'stat-value';
        v.textContent = value;
        card.appendChild(l);
        card.appendChild(v);
        grid.appendChild(card);
    }
    box.appendChild(grid);

    const daily = data.daily || [];
    if (daily.length === 0) {
        const ph = document.createElement('div');
        ph.className = 'placeholder';
        ph.textContent = '该区间没有按日明细';
        box.appendChild(ph);
        return;
    }

    // 字段名以服务端返回为准，动态取表头，避免与后端 record 字段耦合
    const columns = Object.keys(daily[0]);
    const table = document.createElement('table');
    table.className = 'data';
    const thead = document.createElement('thead');
    const headRow = document.createElement('tr');
    for (const col of columns) {
        const th = document.createElement('th');
        th.textContent = col;
        headRow.appendChild(th);
    }
    thead.appendChild(headRow);
    table.appendChild(thead);

    const tbody = document.createElement('tbody');
    for (const row of daily) {
        const tr = document.createElement('tr');
        for (const col of columns) {
            const td = document.createElement('td');
            td.textContent = row[col] == null ? '' : String(row[col]);
            tr.appendChild(td);
        }
        tbody.appendChild(tr);
    }
    table.appendChild(tbody);
    box.appendChild(table);
}

/* ------------------------------------------------------------------ 工具治理 */

async function loadTools() {
    const box = $('tools-list');
    box.innerHTML = '<div class="placeholder">加载中…</div>';
    try {
        const tools = await api.listTools();
        renderTools(tools || []);
    } catch (err) {
        box.innerHTML = `<div class="placeholder">加载失败：${escapeHtml(err.message)}（需要管理员账号）</div>`;
    }
}

function renderTools(tools) {
    const box = $('tools-list');
    box.textContent = '';
    if (tools.length === 0) {
        box.innerHTML = '<div class="placeholder">没有注册任何工具</div>';
        return;
    }

    for (const tool of tools) {
        const row = document.createElement('div');
        row.className = 'tool-row';

        const head = document.createElement('div');
        head.className = 'tool-row-head';

        const name = document.createElement('span');
        name.className = 'tool-row-name';
        name.textContent = tool.name;

        const risk = document.createElement('span');
        const riskLevel = tool.riskLevel || 'L0';
        risk.className = 'tool-risk' + (riskLevel === 'L2' || riskLevel === 'L3' ? ' risk-write' : '');
        risk.textContent = riskLevel;

        const toggle = document.createElement('label');
        toggle.className = 'switch';
        const checkbox = document.createElement('input');
        checkbox.type = 'checkbox';
        checkbox.checked = !!tool.enabled;
        checkbox.addEventListener('change', async () => {
            checkbox.disabled = true;
            try {
                await api.toggleTool(tool.name, checkbox.checked);
                tool.enabled = checkbox.checked;
            } catch (err) {
                checkbox.checked = !checkbox.checked;
                alert(`切换失败：${err.message}`);
            } finally {
                checkbox.disabled = false;
            }
        });
        const toggleText = document.createElement('span');
        toggleText.textContent = '启用';
        toggle.appendChild(checkbox);
        toggle.appendChild(toggleText);

        head.appendChild(name);
        head.appendChild(risk);
        head.appendChild(toggle);

        const desc = document.createElement('div');
        desc.className = 'tool-row-desc';
        desc.textContent = tool.description || '';

        const meta = document.createElement('div');
        meta.className = 'tool-row-meta';
        meta.textContent = `timeout=${tool.timeoutMs}ms ｜ idempotent=${tool.idempotent} ｜ version=${tool.version}`;

        row.appendChild(head);
        row.appendChild(desc);
        row.appendChild(meta);
        box.appendChild(row);
    }
}

/* ------------------------------------------------------------------ 原始事件台 */

function pushRaw(event, data) {
    state.rawCount += 1;
    updateRawCount();

    const line = document.createElement('div');
    line.className = 'raw-line';

    const time = document.createElement('span');
    time.className = 'raw-time';
    time.textContent = state.startedAt
        ? `+${String(Date.now() - state.startedAt).padStart(5, ' ')}ms `
        : '         ';

    const name = document.createElement('span');
    name.className = 'raw-event evt-' + event;
    name.textContent = event;

    const body = document.createElement('span');
    body.textContent = ' ' + data;

    line.appendChild(time);
    line.appendChild(name);
    line.appendChild(body);
    $('raw-events').appendChild(line);

    if ($('raw-autoscroll').checked) {
        const box = $('raw-events');
        box.scrollTop = box.scrollHeight;
    }
}

function updateRawCount() {
    $('raw-count').textContent = state.rawCount;
}

/* ------------------------------------------------------------------ 杂项 */

function switchTab(name) {
    document.querySelectorAll('.tab').forEach((t) => {
        t.classList.toggle('active', t.dataset.tab === name);
    });
    document.querySelectorAll('.panel').forEach((p) => {
        p.classList.toggle('active', p.id === 'panel-' + name);
    });
    if (name === 'raw' && $('raw-autoscroll').checked) {
        const box = $('raw-events');
        box.scrollTop = box.scrollHeight;
    }
}

function shortId(id) {
    return id ? id.slice(0, 8) : '';
}

/** 仅用于错误提示文本转义，避免把服务端消息当 HTML 解析 */
function escapeHtml(text) {
    return String(text)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;');
}

init();
