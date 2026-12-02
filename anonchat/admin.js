const API_BASE = 'https://pizzabolchat.ru';

let currentUser = null;
let adminToken = null;
let cachedUsers = [];

const authScreen = document.getElementById('auth-screen');
const adminScreen = document.getElementById('admin-screen');
const authError = document.getElementById('auth-error');
const usersList = document.getElementById('users-list');
const searchInput = document.getElementById('search-user');
const msgList = document.getElementById('messages-list');
const emptyState = document.getElementById('empty-state');
const userDetails = document.getElementById('user-details');
const currentEmailEl = document.getElementById('current-email');

document.getElementById('btn-login').addEventListener('click', login);
document.getElementById('admin-password').addEventListener('keydown', (e) => {
    if (e.key === 'Enter') login();
});

async function login() {
    const email = document.getElementById('admin-email').value.trim();
    const password = document.getElementById('admin-password').value;

    if (!email || !password) {
        authError.textContent = 'Заполните все поля';
        return;
    }

    const btn = document.getElementById('btn-login');
    btn.disabled = true;
    authError.textContent = '';

    try {
        const res = await fetch(`${API_BASE}/api/admin/login`, {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ email, password })
        });

        if (!res.ok) {
            const data = await res.json().catch(() => ({}));
            throw new Error(data.error || 'Неверный логин или пароль, либо нет прав');
        }

        const data = await res.json();
        adminToken = data.token;
        authScreen.classList.add('hidden');
        adminScreen.classList.remove('hidden');
        await loadUsers();
    } catch (e) {
        authError.textContent = e.message;
    } finally {
        btn.disabled = false;
    }
}

document.getElementById('btn-logout').addEventListener('click', logout);

function logout() {
    adminScreen.classList.add('hidden');
    authScreen.classList.remove('hidden');
    document.getElementById('admin-email').value = '';
    document.getElementById('admin-password').value = '';
    adminToken = null;
    authError.textContent = '';
    cachedUsers = [];
    currentUser = null;
    usersList.innerHTML = '';
    msgList.innerHTML = '';
    emptyState.classList.remove('hidden');
    userDetails.classList.add('hidden');
    searchInput.value = '';
}

async function api(path, options = {}) {
    const res = await fetch(`${API_BASE}${path}`, {
        ...options,
        headers: {
            ...(options.headers || {}),
            'Authorization': `Bearer ${adminToken}`
        }
    });

    if (res.status === 401 || res.status === 403) {
        alert('Сессия истекла, войдите заново.');
        logout();
        throw new Error('unauthorized');
    }

    return res;
}

async function loadUsers() {
    usersList.innerHTML = '<li class="empty">Загрузка...</li>';
    try {
        const res = await api('/api/admin/users');
        if (!res.ok) throw new Error('Не удалось загрузить пользователей');

        cachedUsers = await res.json();
        renderUsers(searchInput.value);
    } catch (e) {
        if (e.message === 'unauthorized') return;
        usersList.innerHTML = '<li class="empty">Ошибка загрузки</li>';
    }
}

function renderUsers(filter = '') {
    usersList.innerHTML = '';
    const query = filter.trim().toLowerCase();
    const filtered = cachedUsers.filter((u) => (u.email || '').toLowerCase().includes(query));

    if (filtered.length === 0) {
        const li = document.createElement('li');
        li.className = 'empty';
        li.textContent = 'Ничего не найдено';
        usersList.appendChild(li);
        return;
    }

    filtered.forEach((u) => {
        const li = document.createElement('li');
        if (u.isBanned) li.classList.add('banned');
        if (currentUser && currentUser.id === u.id) li.classList.add('active');

        const email = document.createElement('span');
        email.textContent = u.email;
        li.appendChild(email);

        if (u.role && u.role !== 'user') {
            const badge = document.createElement('span');
            badge.className = `role-badge ${u.role}`;
            badge.textContent = u.role;
            li.appendChild(badge);
        }

        if (u.isBanned) {
            const badge = document.createElement('span');
            badge.className = 'role-badge';
            badge.textContent = 'ban';
            li.appendChild(badge);
        }

        li.addEventListener('click', () => selectUser(u));
        usersList.appendChild(li);
    });
}

searchInput.addEventListener('input', (e) => renderUsers(e.target.value));

async function selectUser(user) {
    currentUser = user;
    renderUsers(searchInput.value);

    emptyState.classList.add('hidden');
    userDetails.classList.remove('hidden');
    currentEmailEl.textContent = user.email;
    updateStatusUI(user.isBanned);

    msgList.innerHTML = '<p class="empty-state">Загрузка истории...</p>';

    try {
        const res = await api(`/api/admin/users/${user.id}/history`);
        if (!res.ok) throw new Error('Не удалось загрузить историю');

        const history = await res.json();
        renderHistory(history);
    } catch (e) {
        if (e.message === 'unauthorized') return;
        msgList.innerHTML = '<p class="empty-state" style="color:#f87171">Ошибка загрузки истории</p>';
    }
}

function renderHistory(history) {
    msgList.innerHTML = '';

    if (!Array.isArray(history) || history.length === 0) {
        msgList.innerHTML = '<p class="empty-state">Сообщений нет.</p>';
        return;
    }

    history.forEach((m) => {
        const row = document.createElement('div');
        row.className = 'msg';

        const meta = document.createElement('div');
        meta.className = 'meta';
        meta.textContent = `${m.sender} → ${m.receiver} | ${formatDate(m.createdAt)}`;
        row.appendChild(meta);

        if (m.text) {
            const text = document.createElement('div');
            text.className = 'text';
            text.textContent = m.text;
            row.appendChild(text);
        }

        if (m.imageUrl) {
            const img = document.createElement('img');
            img.src = resolveUrl(m.imageUrl);
            img.alt = 'вложение';
            row.appendChild(img);
        }

        msgList.appendChild(row);
    });
}

function formatDate(value) {
    if (!value) return '—';
    const date = new Date(value);
    return Number.isNaN(date.getTime()) ? '—' : date.toLocaleString();
}

function resolveUrl(url) {
    if (/^https?:\/\//i.test(url)) return url;
    return `${API_BASE}${url.startsWith('/') ? '' : '/'}${url}`;
}

function updateStatusUI(isBanned) {
    const statusEl = document.getElementById('user-status');
    const btnBan = document.getElementById('btn-ban');
    const btnUnban = document.getElementById('btn-unban');

    if (isBanned) {
        statusEl.textContent = 'статус: Забанен';
        statusEl.style.color = '#f87171';
        btnBan.classList.add('hidden');
        btnUnban.classList.remove('hidden');
    } else {
        statusEl.textContent = 'статус: Активен';
        statusEl.style.color = '#4ade80';
        btnBan.classList.remove('hidden');
        btnUnban.classList.add('hidden');
    }
}

document.getElementById('btn-ban').addEventListener('click', () => setBan(true));
document.getElementById('btn-unban').addEventListener('click', () => setBan(false));

async function setBan(banned) {
    if (!currentUser) return;

    const action = banned ? 'забанить' : 'разбанить';
    if (!confirm(`${action} ${currentUser.email}?`)) return;

    try {
        const res = await api(`/api/admin/users/${currentUser.id}/${banned ? 'ban' : 'unban'}`, {
            method: 'POST'
        });

        if (!res.ok) {
            const data = await res.json().catch(() => ({}));
            throw new Error(data.error || 'Не удалось выполнить действие');
        }

        currentUser.isBanned = banned;
        updateStatusUI(banned);
        await loadUsers();
    } catch (e) {
        if (e.message === 'unauthorized') return;
        alert(e.message || 'Ошибка');
    }
}

document.getElementById('btn-refresh').addEventListener('click', () => {
    if (adminToken) loadUsers();
});
