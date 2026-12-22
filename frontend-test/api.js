/**
 * 后端接口封装。所有请求都走相对路径 /api/...，由 nginx 同源反代到应用，
 * 因此不存在跨域问题，也不需要配置 CORS 白名单。
 */

const TOKEN_KEY = 'myagent_token';

export function getToken() {
    return sessionStorage.getItem(TOKEN_KEY) || '';
}

export function setToken(token) {
    sessionStorage.setItem(TOKEN_KEY, token);
}

export function clearToken() {
    sessionStorage.removeItem(TOKEN_KEY);
}

/**
 * 统一请求封装：注入令牌、拆解 ApiResponse{code,message,data}、把业务错误转成异常。
 * 后端在业务失败时仍返回 HTTP 200 之外的状态码，所以状态码与 code 都要判断。
 */
async function request(path, { method = 'GET', body, signal } = {}) {
    const headers = {};
    if (body !== undefined) {
        headers['Content-Type'] = 'application/json';
    }
    const token = getToken();
    if (token) {
        headers['Authorization'] = `Bearer ${token}`;
    }

    const resp = await fetch(path, {
        method,
        headers,
        body: body === undefined ? undefined : JSON.stringify(body),
        signal
    });

    const text = await resp.text();
    let payload = null;
    if (text) {
        try {
            payload = JSON.parse(text);
        } catch {
            // 非 JSON 响应通常意味着请求被 nginx 拦截（如 413、502 错误页）
            throw new Error(`响应不是 JSON（HTTP ${resp.status}）：${text.slice(0, 300)}`);
        }
    }

    const bizCode = payload && payload.code;
    if (!resp.ok || (bizCode && bizCode !== 'OK')) {
        const err = new Error((payload && payload.message) || `HTTP ${resp.status}`);
        err.code = bizCode || `HTTP_${resp.status}`;
        err.status = resp.status;
        throw err;
    }

    return payload ? payload.data : null;
}

/** 登录，返回 {token, expiresAt, userId, nickname, admin} */
export function login(username, password) {
    return request('/api/auth/login', { method: 'POST', body: { username, password } });
}

export function listConversations(page = 1, size = 20) {
    return request(`/api/conversations?page=${page}&size=${size}`);
}

export function createConversation(title) {
    return request('/api/conversations', { method: 'POST', body: { title } });
}

export function listMessages(conversationId, page = 1, size = 50) {
    return request(`/api/conversations/${encodeURIComponent(conversationId)}/messages?page=${page}&size=${size}`);
}

export function archiveConversation(conversationId) {
    return request(`/api/conversations/${encodeURIComponent(conversationId)}/archive`, { method: 'POST' });
}

export function usageSummary(from, to) {
    const params = new URLSearchParams();
    if (from) params.set('from', from);
    if (to) params.set('to', to);
    const query = params.toString();
    return request(`/api/usage/summary${query ? '?' + query : ''}`);
}

export function listTools() {
    return request('/api/admin/tools');
}

export function toggleTool(toolName, enabled) {
    return request(`/api/admin/tools/${encodeURIComponent(toolName)}`, {
        method: 'PUT',
        body: { enabled }
    });
}

/**
 * 解析 SSE 流。
 *
 * 不能用浏览器原生 EventSource：它只支持 GET 且无法携带 Authorization 头，
 * 而本接口是 POST + Bearer 令牌，因此必须用 fetch + ReadableStream 手工解析。
 *
 * handlers 按事件名注册，另有 raw(event, data) 用于原始事件台。
 * 返回 Promise，在流正常结束或收到 done 事件后 resolve。
 */
export async function streamChat(content, conversationId, handlers = {}, signal) {
    const token = getToken();
    const resp = await fetch('/api/chat/stream', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/json',
            'Authorization': `Bearer ${token}`
        },
        body: JSON.stringify(conversationId ? { content, conversationId } : { content }),
        signal
    });

    // 鉴权失败、限流、配额不足等场景返回的是普通 JSON，不是事件流
    if (!resp.ok) {
        const text = await resp.text();
        let message = text;
        try {
            const payload = JSON.parse(text);
            message = payload.message || payload.code || text;
        } catch {
            // 保持原始文本
        }
        throw new Error(`请求失败（HTTP ${resp.status}）：${message}`);
    }

    const reader = resp.body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';
    let finished = false;

    try {
        while (!finished) {
            const { done, value } = await reader.read();
            if (done) {
                break;
            }
            // stream: true 必不可少，否则中文字符可能被 chunk 边界截断成乱码
            buffer += decoder.decode(value, { stream: true });

            // SSE 以空行分隔事件。最后一段可能是半截数据，留到下一次循环
            const blocks = buffer.split('\n\n');
            buffer = blocks.pop();

            for (const block of blocks) {
                const parsed = parseBlock(block);
                if (!parsed) {
                    continue;
                }
                if (handlers.raw) {
                    handlers.raw(parsed.event, parsed.data, block);
                }
                const handler = handlers[parsed.event];
                if (!handler) {
                    continue;
                }
                let payload = null;
                try {
                    payload = parsed.data ? JSON.parse(parsed.data) : null;
                } catch {
                    payload = { raw: parsed.data };
                }
                handler(payload);
                if (parsed.event === 'done' || parsed.event === 'error') {
                    finished = true;
                    break;
                }
            }
        }
    } finally {
        // 服务端在 done 后关闭连接；主动 cancel 兜底，避免用户关闭页面时连接悬挂
        try {
            await reader.cancel();
        } catch {
            // 忽略重复取消
        }
    }
}

function parseBlock(block) {
    let event = 'message';
    const dataLines = [];
    for (const line of block.split('\n')) {
        if (line.startsWith('event:')) {
            event = line.slice(6).trim();
        } else if (line.startsWith('data:')) {
            dataLines.push(line.slice(5).trim());
        }
    }
    if (dataLines.length === 0) {
        return null;
    }
    return { event, data: dataLines.join('\n') };
}
