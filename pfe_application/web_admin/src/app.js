import { initializeApp }                              from "firebase/app";
import {
    getAuth, signInWithEmailAndPassword,
    signOut, onAuthStateChanged
}                                                       from "firebase/auth";
import {
    getDatabase, ref, get, query,
    orderByChild, equalTo, update, remove, onValue
}                                                       from "firebase/database";

// ── Firebase Configuration ────────────────────────────────────────────
const firebaseConfig = {
    apiKey:            "AIzaSyAsCtmQiTvpciFuydLqC-XONVN-UgCqr8o",
    authDomain:        "fir-pfe-a7c01.firebaseapp.com",
    databaseURL:       "https://fir-pfe-a7c01-default-rtdb.europe-west1.firebasedatabase.app",
    projectId:         "fir-pfe-a7c01",
    storageBucket:     "fir-pfe-a7c01.firebasestorage.app",
    messagingSenderId: "487386498477"
};

const app  = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db   = getDatabase(app);

// ── State ─────────────────────────────────────────────────────────────
let currentAdminCompany = null;
let currentAdminEmail   = null;
let deleteTargetUid     = null;
let deleteTargetEmail   = null;
let allUsersUnsubscribe = null;   // cleanup handle for onValue

// ── DOM References ─────────────────────────────────────────────────────
const loginScreen           = document.getElementById('loginScreen');
const appShell              = document.getElementById('appShell');
const loginForm             = document.getElementById('loginForm');
const btnLogin              = document.getElementById('btnLogin');
const btnLoginText          = document.getElementById('btnLoginText');
const btnLoginSpinner       = document.getElementById('btnLoginSpinner');
const loginError            = document.getElementById('loginError');
const btnLogout             = document.getElementById('btnLogout');

// Sidebar
const sidebarCompanyName    = document.getElementById('sidebarCompanyName');
const sidebarAdminEmail     = document.getElementById('sidebarAdminEmail');
const sidebarAdminAvatar    = document.getElementById('sidebarAdminAvatar');
const navPending            = document.getElementById('navPending');
const navEmployees          = document.getElementById('navEmployees');
const navPendingCount       = document.getElementById('navPendingCount');
const navEmployeesCount     = document.getElementById('navEmployeesCount');

// Header
const headerTime            = document.getElementById('headerTime');

// Stats
const statTotal             = document.getElementById('statTotal');
const statApproved          = document.getElementById('statApproved');
const statPending           = document.getElementById('statPending');
const statCompany           = document.getElementById('statCompany');

// Panels
const tabPending            = document.getElementById('tabPending');
const tabEmployees          = document.getElementById('tabEmployees');
const pendingCount          = document.getElementById('pendingCount');
const employeeCount         = document.getElementById('employeeCount');
const pendingTableBody      = document.getElementById('pendingTableBody');
const pendingEmptyState     = document.getElementById('pendingEmptyState');
const employeeTableBody     = document.getElementById('employeeTableBody');
const employeeEmptyState    = document.getElementById('employeeEmptyState');

// Modal
const deleteModal           = document.getElementById('deleteModal');
const modalTargetEmail      = document.getElementById('modalTargetEmail');
const modalCancelBtn        = document.getElementById('modalCancelBtn');
const modalConfirmBtn       = document.getElementById('modalConfirmBtn');

// Toast
const toast                 = document.getElementById('toast');

// ── Live Clock ─────────────────────────────────────────────────────────
function startClock() {
    function tick() {
        const now = new Date();
        headerTime.textContent = now.toLocaleString('en-GB', {
            day:    '2-digit',
            month:  'short',
            year:   'numeric',
            hour:   '2-digit',
            minute: '2-digit',
            second: '2-digit'
        });
    }
    tick();
    setInterval(tick, 1000);
}

// ── Tab Navigation ──────────────────────────────────────────────────────
function switchTab(tab) {
    if (tab === 'pending') {
        tabPending.style.display   = 'block';
        tabEmployees.style.display = 'none';
        navPending.classList.add('active');
        navEmployees.classList.remove('active');
    } else {
        tabPending.style.display   = 'none';
        tabEmployees.style.display = 'block';
        navPending.classList.remove('active');
        navEmployees.classList.add('active');
    }
}

navPending.addEventListener('click',   (e) => { e.preventDefault(); switchTab('pending'); });
navEmployees.addEventListener('click', (e) => { e.preventDefault(); switchTab('employees'); });

// ── Auth State Observer ────────────────────────────────────────────────
onAuthStateChanged(auth, async (user) => {
    if (user) {
        try {
            const snapshot = await get(ref(db, `users/${user.uid}`));

            if (!snapshot.exists()) {
                showLoginError("Access Denied: Admin profile not found.");
                await signOut(auth);
                return;
            }

            const profile = snapshot.val();
            if (profile.role !== 'admin') {
                showLoginError("Access Denied: You do not have administrative privileges.");
                await signOut(auth);
                return;
            }

            currentAdminCompany = profile.company;
            currentAdminEmail   = profile.email || user.email;

            // Auto-migrate / auto-upgrade logic
            runMigrations();

            showDashboard();
            startClock();
            startListeningForCompanyUsers();

        } catch (err) {
            console.error("Auth verification failed:", err);
            showLoginError("Verification failed. Please try again.");
            await signOut(auth);
        }
    } else {
        if (allUsersUnsubscribe) { allUsersUnsubscribe(); allUsersUnsubscribe = null; }
        showLoginScreen();
    }
});

// ── Login ──────────────────────────────────────────────────────────────
loginForm.addEventListener('submit', async (e) => {
    e.preventDefault();
    loginError.style.display = 'none';
    setLoginLoading(true);

    const email    = document.getElementById('email').value.trim();
    const password = document.getElementById('password').value;

    try {
        await signInWithEmailAndPassword(auth, email, password);
    } catch (err) {
        setLoginLoading(false);
        showLoginError(friendlyAuthError(err.code));
    }
});

function setLoginLoading(loading) {
    btnLogin.disabled           = loading;
    btnLoginText.style.display  = loading ? 'none'  : 'inline';
    btnLoginSpinner.style.display = loading ? 'flex' : 'none';
}

function friendlyAuthError(code) {
    switch (code) {
        case 'auth/user-not-found':
        case 'auth/wrong-password':
        case 'auth/invalid-credential':
            return "Invalid email or password. Please check your credentials.";
        case 'auth/too-many-requests':
            return "Too many failed attempts. Please try again later.";
        case 'auth/network-request-failed':
            return "Network error. Check your internet connection.";
        default:
            return "Authentication failed. Please try again.";
    }
}

// ── Logout ─────────────────────────────────────────────────────────────
btnLogout.addEventListener('click', async () => {
    await signOut(auth);
});

// ── Migration helper ───────────────────────────────────────────────────
function runMigrations() {
    get(ref(db, 'users')).then((snap) => {
        if (!snap.exists()) return;
        const updates = {};
        snap.forEach((uSnap) => {
            const u = uSnap.val();
            if (!u.company) updates[`users/${uSnap.key}/company`] = 'Sagemcom';
            if (u.email) {
                const e = u.email.toLowerCase();
                const adminEmails = {
                    'admin.nestle@hydrodata.com':   'Nestle',
                    'admin.sagemcom@hydrodata.com': 'Sagemcom',
                    'admin.said@hydrodata.com':     'Said',
                };
                if (adminEmails[e] && u.role !== 'admin') {
                    updates[`users/${uSnap.key}/role`]    = 'admin';
                    updates[`users/${uSnap.key}/status`]  = 'approved';
                    updates[`users/${uSnap.key}/company`] = adminEmails[e];
                }
            }
        });
        if (Object.keys(updates).length > 0) update(ref(db), updates).catch(console.error);
    }).catch(console.error);
}

// ── Real-time listener: ALL users of this company ─────────────────────
function startListeningForCompanyUsers() {
    if (!currentAdminCompany) return;

    const q = query(ref(db, 'users'), orderByChild('company'), equalTo(currentAdminCompany));

    allUsersUnsubscribe = onValue(q, (snapshot) => {
        // Reset
        pendingTableBody.innerHTML  = '';
        employeeTableBody.innerHTML = '';

        let nPending = 0, nApproved = 0, nTotal = 0;

        if (snapshot.exists()) {
            snapshot.forEach((child) => {
                const user = child.val();
                const uid  = child.key;

                // Skip other admins from the employee list
                const isThisAdminAccount = user.email && user.email.toLowerCase() === currentAdminEmail.toLowerCase();

                nTotal++;

                if (user.status === 'pending') {
                    nPending++;
                    renderPendingRow(uid, user);
                } else if (user.status === 'approved') {
                    nApproved++;
                    if (!isThisAdminAccount) {
                        renderEmployeeRow(uid, user);
                    }
                }
            });
        }

        // Stats
        statTotal.textContent    = nTotal;
        statApproved.textContent = nApproved;
        statPending.textContent  = nPending;
        statCompany.textContent  = currentAdminCompany;

        // Nav badges
        navPendingCount.textContent   = nPending;
        navEmployeesCount.textContent = nApproved;

        // Panel tags
        pendingCount.textContent  = `${nPending} pending`;
        employeeCount.textContent = `${nApproved} employee${nApproved !== 1 ? 's' : ''}`;

        // Empty states
        pendingEmptyState.style.display  = pendingTableBody.childElementCount  === 0 ? 'flex' : 'none';
        employeeEmptyState.style.display = employeeTableBody.childElementCount === 0 ? 'flex' : 'none';
    });
}

// ── Render: Pending Request Row ────────────────────────────────────────
function renderPendingRow(uid, user) {
    const initials = getInitials(user.email);
    const dateStr  = user.createdAt ? formatDate(user.createdAt) : '—';

    const tr = document.createElement('tr');
    tr.innerHTML = `
        <td>
            <div class="cell-user">
                <div class="user-avatar">${initials}</div>
                <div>
                    <div class="user-name">${initials} User</div>
                    <div class="user-sub">Pending verification</div>
                </div>
            </div>
        </td>
        <td class="cell-email">${escHtml(user.email)}</td>
        <td class="cell-date">${dateStr}</td>
        <td>
            <div class="cell-actions">
                <button class="btn-accept" data-uid="${uid}" title="Approve this user">
                    ✓ Approve
                </button>
                <button class="btn-deny" data-uid="${uid}" title="Deny this request">
                    ✕ Deny
                </button>
            </div>
        </td>
    `;

    tr.querySelector('.btn-accept').addEventListener('click', () => handleApprove(uid));
    tr.querySelector('.btn-deny').addEventListener('click',   () => handleDeny(uid, user.email));

    pendingTableBody.appendChild(tr);
}

// ── Render: Approved Employee Row ──────────────────────────────────────
function renderEmployeeRow(uid, user) {
    const initials  = getInitials(user.email);
    const dateStr   = user.createdAt ? formatDate(user.createdAt) : '—';
    const roleClass = user.role === 'admin' ? 'role-admin' : 'role-user';
    const roleLabel = user.role === 'admin' ? 'Administrator' : 'User';

    const tr = document.createElement('tr');
    tr.innerHTML = `
        <td>
            <div class="cell-user">
                <div class="user-avatar">${initials}</div>
                <div>
                    <div class="user-name">${initials} Account</div>
                    <div class="user-sub">${escHtml(currentAdminCompany)}</div>
                </div>
            </div>
        </td>
        <td class="cell-email">${escHtml(user.email)}</td>
        <td>
            <span class="role-badge ${roleClass}">${roleLabel}</span>
        </td>
        <td class="cell-date">${dateStr}</td>
        <td>
            <div class="cell-actions">
                <button class="btn-delete" data-uid="${uid}" data-email="${escHtml(user.email)}" title="Delete this account">
                    <svg width="13" height="13" viewBox="0 0 13 13" fill="none">
                        <path d="M1.5 3.5h10M4 3.5V2.5h5V3.5M5 5.5v4M8 5.5v4M2.5 3.5l.75 7.5h7.5l.75-7.5" stroke="currentColor" stroke-width="1.4" stroke-linecap="round" stroke-linejoin="round"/>
                    </svg>
                    Delete
                </button>
            </div>
        </td>
    `;

    tr.querySelector('.btn-delete').addEventListener('click', () => {
        openDeleteModal(uid, user.email);
    });

    employeeTableBody.appendChild(tr);
}

// ── Approve User ───────────────────────────────────────────────────────
async function handleApprove(uid) {
    try {
        const snap = await get(ref(db, `users/${uid}`));
        let role = 'user';

        if (snap.exists()) {
            const e = (snap.val().email || '').toLowerCase();
            const adminSet = new Set(['admin.nestle@hydrodata.com', 'admin.sagemcom@hydrodata.com', 'admin.said@hydrodata.com']);
            if (adminSet.has(e)) role = 'admin';
        }

        await update(ref(db, `users/${uid}`), { status: 'approved', role });
        showToast('✓ User approved successfully.', 'success');
    } catch (err) {
        console.error("Approve failed:", err);
        showToast('Failed to approve user. Check console.', 'error');
    }
}

// ── Deny / Remove Pending Request ──────────────────────────────────────
async function handleDeny(uid, email) {
    openDeleteModal(uid, email, true);
}

// ── Delete Modal ───────────────────────────────────────────────────────
function openDeleteModal(uid, email, isDeny = false) {
    deleteTargetUid   = uid;
    deleteTargetEmail = email;
    modalTargetEmail.textContent = email;
    deleteModal.style.display    = 'flex';

    // Adjust modal text for deny vs delete
    document.querySelector('.modal-title').textContent =
        isDeny ? 'Deny Access Request' : 'Revoke Employee Access';
    document.querySelector('.modal-desc').textContent =
        isDeny
            ? 'You are about to deny and remove the request for:'
            : 'You are about to permanently delete the account for:';
    document.querySelector('.modal-warning').textContent =
        isDeny
            ? 'This will remove the pending registration. The user will need to register again.'
            : 'This action cannot be undone. The employee will lose all access immediately.';
}

modalCancelBtn.addEventListener('click', () => {
    deleteModal.style.display = 'none';
    deleteTargetUid   = null;
    deleteTargetEmail = null;
});

// Close modal on backdrop click
deleteModal.addEventListener('click', (e) => {
    if (e.target === deleteModal) {
        deleteModal.style.display = 'none';
        deleteTargetUid = null;
        deleteTargetEmail = null;
    }
});

modalConfirmBtn.addEventListener('click', async () => {
    if (!deleteTargetUid) return;

    const uid   = deleteTargetUid;
    const email = deleteTargetEmail;

    deleteModal.style.display = 'none';
    deleteTargetUid   = null;
    deleteTargetEmail = null;

    try {
        await remove(ref(db, `users/${uid}`));
        showToast(`✓ Account for ${email} has been removed.`, 'success');
    } catch (err) {
        console.error("Delete failed:", err);
        showToast('Failed to delete account. Check console.', 'error');
    }
});

// ── UI State Transitions ───────────────────────────────────────────────
function showDashboard() {
    loginScreen.style.display = 'none';
    appShell.style.display    = 'flex';
    setLoginLoading(false);

    // Populate sidebar
    sidebarCompanyName.textContent = currentAdminCompany || '—';
    sidebarAdminEmail.textContent  = currentAdminEmail   || '—';
    sidebarAdminAvatar.textContent = getInitials(currentAdminEmail);
    statCompany.textContent        = currentAdminCompany || '—';

    switchTab('pending');
}

function showLoginScreen() {
    loginScreen.style.display = 'flex';
    appShell.style.display    = 'none';
    setLoginLoading(false);
    loginError.style.display  = 'none';
    document.getElementById('password').value = '';
}

function showLoginError(msg) {
    loginError.textContent     = msg;
    loginError.style.display   = 'flex';
}

// ── Toast ──────────────────────────────────────────────────────────────
let toastTimer = null;
function showToast(msg, type = 'success') {
    toast.textContent  = msg;
    toast.className    = `toast toast-${type}`;
    toast.style.display = 'block';

    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { toast.style.display = 'none'; }, 4000);
}

// ── Helpers ────────────────────────────────────────────────────────────
function getInitials(email) {
    if (!email) return '?';
    const local = email.split('@')[0];
    const parts = local.split(/[._-]/);
    if (parts.length >= 2) return (parts[0][0] + parts[1][0]).toUpperCase();
    return local.slice(0, 2).toUpperCase();
}

function formatDate(timestamp) {
    return new Date(timestamp).toLocaleDateString('en-GB', {
        day:   '2-digit',
        month: 'short',
        year:  'numeric'
    });
}

function escHtml(str) {
    return String(str)
        .replace(/&/g,  '&amp;')
        .replace(/</g,  '&lt;')
        .replace(/>/g,  '&gt;')
        .replace(/"/g,  '&quot;')
        .replace(/'/g,  '&#39;');
}
