import { useState, useEffect } from 'react';
import { api, getStoredUser, setAuth, clearAuth } from './api';
import type { User, Equipment, Reservation, ReservationArchive, ClearanceLevel, ItemCondition, BookedPeriod, Category, HistoryEntry } from './types';
import { AvailabilityCalendar, findConflicts, toDateStr } from './AvailabilityCalendar';
import { AdminEquipmentPanel } from './AdminEquipmentPanel';
import { OverdueReportPanel } from './OverdueReportPanel';
import { CONDITION_LABELS, STATUS_LABELS, parseConditionDetails } from './labels';
import './App.css';

// Reservation length limits (the same values are checked in ReservationService)
const MAX_STANDARD_DAYS = 14;
const MAX_LONG_TERM_DAYS = 180;
const CLEARANCE_ORDER: ClearanceLevel[] = ['BASIC', 'ADVANCED', 'SPECIALIST'];
/** Pracownik = user with clearance ADVANCED or higher (F9, F10) */
const EMPLOYEE_LEVEL: ClearanceLevel = 'ADVANCED';

function hasClearance(userLevel: ClearanceLevel | undefined, required: ClearanceLevel | null | undefined): boolean {
  if (!required) return true;
  if (!userLevel) return false;
  return CLEARANCE_ORDER.indexOf(userLevel) >= CLEARANCE_ORDER.indexOf(required);
}

/** Number of days in [start, end], both included; 0 for an empty or reversed range */
function countDays(start: string, end: string): number {
  if (!start || !end || start > end) return 0;
  const ms = Date.parse(`${end}T00:00:00Z`) - Date.parse(`${start}T00:00:00Z`);
  return Math.round(ms / 86400000) + 1;
}

export default function App() {
  const [currentUser, setCurrentUser] = useState<User | null>(getStoredUser());
  const [activeTab, setActiveTab] = useState<'catalog' | 'my-reservations' | 'all-reservations' | 'users' | 'equipment-admin' | 'overdue-report'>('catalog');

  // Auth Form State
  const [isRegister, setIsRegister] = useState(false);
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [firstName, setFirstName] = useState('');
  const [lastName, setLastName] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);

  // Equipment List State
  const [equipmentList, setEquipmentList] = useState<Equipment[]>([]);
  const [searchQuery, setSearchQuery] = useState('');
  const [categories, setCategories] = useState<Category[]>([]);
  const [categoryFilter, setCategoryFilter] = useState<number | null>(null);

  // History dialog (admin): unit or user
  const [historyView, setHistoryView] = useState<{
    mode: 'item' | 'user';
    title: string;
    entries: HistoryEntry[];
    loading: boolean;
    error: string | null;
  } | null>(null);
  const [loadingEquipment, setLoadingEquipment] = useState(false);

  // Reservation Dialog / Booking State
  const [selectedItem, setSelectedItem] = useState<Equipment | null>(null);
  const [startDate, setStartDate] = useState('');
  const [endDate, setEndDate] = useState('');
  const [bookedPeriods, setBookedPeriods] = useState<BookedPeriod[]>([]);
  const [bookedLoading, setBookedLoading] = useState(false);
  const [bookingError, setBookingError] = useState<string | null>(null);
  const [bookingSuccess, setBookingSuccess] = useState<string | null>(null);
  const [longTerm, setLongTerm] = useState(false);
  const [purpose, setPurpose] = useState('');

  // Reservations State
  const [myReservations, setMyReservations] = useState<Reservation[]>([]);
  const [myArchive, setMyArchive] = useState<ReservationArchive[]>([]);
  // Decisions (approved / rejected) the user has already acknowledged, kept per user in localStorage
  const [seenDecisions, setSeenDecisions] = useState<string[]>([]);
  const [allReservations, setAllReservations] = useState<Reservation[]>([]);
  const [loadingReservations, setLoadingReservations] = useState(false);

  // Users State (Admin)
  const [usersList, setUsersList] = useState<User[]>([]);
  const [loadingUsers, setLoadingUsers] = useState(false);

  // Global notice
  const [message, setMessage] = useState<{ text: string; type: 'success' | 'error' } | null>(null);
  const todayStr = new Date().toISOString().split('T')[0];

  // Issue form (admin): optional note about the condition when issued
  const [rejectTarget, setRejectTarget] = useState<Reservation | null>(null);
  const [rejectReason, setRejectReason] = useState('');
  const [issueTarget, setIssueTarget] = useState<Reservation | null>(null);
  const [issueNote, setIssueNote] = useState('');

  // Return form (admin): note + current condition of the unit
  const [returnTarget, setReturnTarget] = useState<Reservation | null>(null);
  const [returnNote, setReturnNote] = useState('');
  const [returnCondition, setReturnCondition] = useState<ItemCondition>('GOOD');
  const [returnDetails, setReturnDetails] = useState('');

  const showNotification = (text: string, type: 'success' | 'error' = 'success') => {
    setMessage({ text, type });
    setTimeout(() => setMessage(null), 4000);
  };

  const loadEquipment = async () => {
    setLoadingEquipment(true);
    try {
      const res = await api.listEquipment({ q: searchQuery, categoryId: categoryFilter ?? undefined, size: 50 });
      setEquipmentList(res.content || []);
    } catch (err: any) {
      console.error(err);
    } finally {
      setLoadingEquipment(false);
    }
  };

  const loadMyReservations = async (silent = false) => {
    if (!silent) setLoadingReservations(true);
    try {
      const [res, archive] = await Promise.all([api.listMyReservations(), api.listMyArchive()]);
      setMyReservations(res.content || []);
      setMyArchive(archive || []);
    } catch (err: any) {
      if (!silent) showNotification(err.message, 'error');
    } finally {
      if (!silent) setLoadingReservations(false);
    }
  };

  const seenKey = currentUser ? `uniequip_seen_decisions_${currentUser.id}` : '';

  // Admin decisions the user has not acknowledged yet (F6 -> feedback for the user).
  // Keys include a timestamp, not only the id: after a database reset ids start from 1 again and
  // an id-only key would match a decision acknowledged before the reset, hiding the new one.
  type DecisionKind = 'APPROVED' | 'REJECTED' | 'CANCELLED';
  const newDecisions = [
    // ISSUED too: if the admin approves and issues right away, the user would otherwise never see the approval
    ...myReservations
      .filter((r) => r.status === 'APPROVED' || r.status === 'ISSUED')
      .map((r) => ({ key: `A${r.id}@${r.createdAt}`, kind: 'APPROVED' as DecisionKind, issued: r.status === 'ISSUED', requestId: r.id, name: r.modelName, startDate: r.startDate, endDate: r.endDate, reason: null as string | null | undefined })),
    ...myArchive.map((a) => ({
      key: `${a.finalStatus === 'REJECTED' ? 'R' : 'C'}${a.id}@${a.archivedAt}`,
      kind: a.finalStatus as DecisionKind,
      issued: false,
      requestId: a.originalId,
      name: a.modelName,
      startDate: a.startDate,
      endDate: a.endDate,
      reason: a.reason,
    })),
  ].filter((d) => !seenDecisions.includes(d.key));

  const dismissDecisions = () => {
    const all = [...seenDecisions, ...newDecisions.map((d) => d.key)];
    setSeenDecisions(all);
    try {
      localStorage.setItem(seenKey, JSON.stringify(all));
    } catch {
      // storage unavailable - decisions will show again after reload
    }
  };

  const loadAllReservations = async () => {
    setLoadingReservations(true);
    try {
      const res = await api.listAllReservations();
      setAllReservations(res.content || []);
    } catch (err: any) {
      showNotification(err.message, 'error');
    } finally {
      setLoadingReservations(false);
    }
  };

  const loadUsers = async () => {
    setLoadingUsers(true);
    try {
      const res = await api.listUsers();
      setUsersList(res.content || []);
    } catch (err: any) {
      showNotification(err.message, 'error');
    } finally {
      setLoadingUsers(false);
    }
  };

  // Load equipment on mount or query change
  useEffect(() => {
    if (currentUser) {
      loadEquipment();
      loadMyReservations();
    }
  }, [currentUser, searchQuery, categoryFilter]);

  // Categories for the catalog filter
  const loadCategories = () => {
    api.listCategories()
      .then((list) => setCategories([...list].sort((a, b) => a.name.localeCompare(b.name))))
      .catch(() => setCategories([]));
  };

  useEffect(() => {
    if (!currentUser) return;
    loadCategories();
  }, [currentUser]);

  // Read acknowledged decisions for the logged-in user
  useEffect(() => {
    if (!currentUser) return;
    try {
      setSeenDecisions(JSON.parse(localStorage.getItem(`uniequip_seen_decisions_${currentUser.id}`) || '[]'));
    } catch {
      setSeenDecisions([]);
    }
  }, [currentUser]);

  // Check for new decisions every 30 s while logged in
  useEffect(() => {
    if (!currentUser) return;
    const timer = setInterval(() => loadMyReservations(true), 30000);
    return () => clearInterval(timer);
  }, [currentUser]);

  // Keep the admin list current (requests can be cancelled by users at any time)
  useEffect(() => {
    if (!currentUser || currentUser.role !== 'ADMIN' || activeTab !== 'all-reservations') return;
    const timer = setInterval(async () => {
      try {
        const res = await api.listAllReservations();
        setAllReservations(res.content || []);
      } catch {
        // ignore background refresh errors
      }
    }, 30000);
    return () => clearInterval(timer);
  }, [currentUser, activeTab]);

  // Load reservations / users when switching tabs
  useEffect(() => {
    if (!currentUser) return;
    if (activeTab === 'my-reservations') {
      loadMyReservations();
    } else if (activeTab === 'all-reservations' && currentUser.role === 'ADMIN') {
      loadAllReservations();
    } else if (activeTab === 'users' && currentUser.role === 'ADMIN') {
      loadUsers();
    }
  }, [activeTab, currentUser]);

  const handleLogin = async (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    setAuthError(null);
    try {
      const res = await api.login({ email, password });
      setAuth(res);
      setCurrentUser(res.user);
      showNotification(`Witaj, ${res.user.firstName}! Zalogowano pomyslnie.`);
    } catch (err: any) {
      setAuthError(err.message);
    }
  };

  const handleQuickLogin = async (loginEmail: string) => {
    setEmail(loginEmail);
    setPassword('password123');
    setAuthError(null);
    try {
      const res = await api.login({ email: loginEmail, password: 'password123' });
      setAuth(res);
      setCurrentUser(res.user);
      showNotification(`Zalogowano jako ${res.user.firstName} (${res.user.role})`);
    } catch (err: any) {
      setAuthError(err.message);
    }
  };

  const handleRegister = async (e: React.FormEvent) => {
    e.preventDefault();
    setAuthError(null);
    try {
      await api.register({
        firstName,
        lastName,
        email,
        password,
      });
      // Auto login after registration
      const loginRes = await api.login({ email, password });
      setAuth(loginRes);
      setCurrentUser(loginRes.user);
      showNotification('Konto utworzone pomyslnie! Domyslny poziom uprawnien: BASIC.');
    } catch (err: any) {
      setAuthError(err.message);
    }
  };

  // Clear everything the previous account left in memory (filters, lists, open dialogs, form fields),
  // so the next person logging in on the same browser starts from a clean state.
  // Add every new piece of per-account state here.
  const resetSessionState = () => {
    // login / register form
    setIsRegister(false);
    setEmail('');
    setPassword('');
    setFirstName('');
    setLastName('');
    setAuthError(null);
    // catalog
    setEquipmentList([]);
    setSearchQuery('');
    setCategories([]);
    setCategoryFilter(null);
    setHistoryView(null);
    // booking dialog
    setSelectedItem(null);
    setStartDate('');
    setEndDate('');
    setBookedPeriods([]);
    setBookingError(null);
    setBookingSuccess(null);
    setLongTerm(false);
    setPurpose('');
    // reservations and decisions
    setMyReservations([]);
    setMyArchive([]);
    setSeenDecisions([]);
    setAllReservations([]);
    // admin
    setUsersList([]);
    setRejectTarget(null);
    setRejectReason('');
    setIssueTarget(null);
    setIssueNote('');
    setReturnTarget(null);
    setReturnNote('');
    setReturnCondition('GOOD');
    setReturnDetails('');
  };

  const handleLogout = () => {
    clearAuth();
    resetSessionState();
    setCurrentUser(null);
    setActiveTab('catalog');
    showNotification('Wylogowano pomyslnie.');
  };

  // Booked periods of the selected unit for the calendar (next 12 months)
  const loadBookedPeriods = async (itemId: number) => {
    setBookedLoading(true);
    try {
      const from = toDateStr(new Date());
      const toDate = new Date();
      toDate.setFullYear(toDate.getFullYear() + 1);
      setBookedPeriods(await api.listBookedPeriods(itemId, from, toDateStr(toDate)));
    } catch {
      setBookedPeriods([]);
    } finally {
      setBookedLoading(false);
    }
  };

  useEffect(() => {
    if (selectedItem) {
      loadBookedPeriods(selectedItem.id);
    } else {
      setBookedPeriods([]);
    }
  }, [selectedItem]);

  const bookingConflicts = findConflicts(bookedPeriods, startDate, endDate);
  const isEmployee = hasClearance(currentUser?.clearanceLevel, EMPLOYEE_LEVEL);
  const bookingDays = countDays(startDate, endDate);
  const maxBookingDays = longTerm ? MAX_LONG_TERM_DAYS : MAX_STANDARD_DAYS;
  const bookingTooLong = bookingDays > maxBookingDays;
  const purposeMissing = longTerm && !purpose.trim();

  const openHistory = async (mode: 'item' | 'user', id: number, title: string) => {
    setHistoryView({ mode, title, entries: [], loading: true, error: null });
    try {
      const entries = mode === 'item' ? await api.getEquipmentHistory(id) : await api.getUserHistory(id);
      setHistoryView({ mode, title, entries, loading: false, error: null });
    } catch (err: any) {
      setHistoryView({ mode, title, entries: [], loading: false, error: err.message });
    }
  };

  const formatDateTime = (value?: string | null) => (value ? value.slice(0, 16).replace('T', ' ') : '-');

  const handleCreateReservation = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedItem || !startDate || !endDate) return;
    setBookingError(null);
    setBookingSuccess(null);
    try {
      await api.createReservation({
        itemId: selectedItem.id,
        startDate,
        endDate,
        longTerm,
        purpose: longTerm ? purpose.trim() : undefined,
      });
      setBookingSuccess('Rezerwacja zostala pomyslnie utworzona.');
      showNotification('Rezerwacja utworzona.');
      loadMyReservations();
      loadEquipment();
      setTimeout(() => {
        setSelectedItem(null);
        setBookingSuccess(null);
        setStartDate('');
        setEndDate('');
        setLongTerm(false);
        setPurpose('');
      }, 1200);
    } catch (err: any) {
      setBookingError(err.message);
      loadBookedPeriods(selectedItem.id);
    }
  };

  const handleCancelReservation = async (id: number) => {
    if (!confirm('Czy na pewno chcesz anulowac te rezerwacje?')) return;
    try {
      await api.cancelReservation(id);
      showNotification('Rezerwacja zostala anulowana.');
      loadMyReservations();
      if (currentUser?.role === 'ADMIN') loadAllReservations();
    } catch (err: any) {
      showNotification(err.message, 'error');
      // the request may have changed meanwhile (e.g. already issued) - show the current state
      loadMyReservations(true);
    }
  };

  const handleApprove = async (id: number) => {
    try {
      await api.approveReservation(id);
      showNotification('Rezerwacja zatwierdzona.');
      loadAllReservations();
    } catch (err: any) {
      showNotification(err.message, 'error');
      // the request may have been cancelled or changed meanwhile - show the current state
      loadAllReservations();
    }
  };

  const openRejectForm = (res: Reservation) => {
    setRejectTarget(res);
    setRejectReason('');
  };

  const handleReject = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!rejectTarget) return;
    try {
      await api.rejectReservation(rejectTarget.id, rejectReason.trim() || undefined);
      showNotification('Wniosek odrzucony, uzytkownik zobaczy decyzje i powod.');
      setRejectTarget(null);
      loadAllReservations();
    } catch (err: any) {
      showNotification(err.message, 'error');
      setRejectTarget(null);
      // the request may have been cancelled or changed meanwhile - show the current state
      loadAllReservations();
    }
  };

  const openIssueForm = (res: Reservation) => {
    setIssueTarget(res);
    setIssueNote('');
  };

  const handleIssue = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!issueTarget) return;
    try {
      await api.issueEquipment(issueTarget.id, issueNote.trim() || undefined);
      showNotification('Sprzet zostal wydany.');
      setIssueTarget(null);
      loadAllReservations();
    } catch (err: any) {
      showNotification(err.message, 'error');
      // the request may have been cancelled or changed meanwhile - show the current state
      loadAllReservations();
    }
  };

  const openReturnForm = (res: Reservation) => {
    const item = equipmentList.find((e) => e.id === res.itemId);
    setReturnTarget(res);
    setReturnNote('');
    setReturnCondition(item?.condition ?? 'GOOD');
    setReturnDetails(
      item?.conditionDetails
        ? Object.entries(item.conditionDetails).map(([k, v]) => `${k}: ${v}`).join('\n')
        : ''
    );
  };

  const handleReturn = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!returnTarget) return;
    try {
      await api.returnEquipment(returnTarget.id, {
        returnNote: returnNote.trim() || undefined,
        condition: returnCondition,
        conditionDetails: parseConditionDetails(returnDetails),
      });
      showNotification('Sprzet zostal zwrocony, stan egzemplarza zaktualizowany.');
      setReturnTarget(null);
      loadAllReservations();
      loadEquipment();
    } catch (err: any) {
      showNotification(err.message, 'error');
      // the request may have been cancelled or changed meanwhile - show the current state
      loadAllReservations();
    }
  };

  const handleChangeClearance = async (userId: number, newLevel: ClearanceLevel) => {
    try {
      await api.changeUserClearance(userId, newLevel);
      showNotification(`Zmieniono poziom uprawnien uzytkownika #${userId} na ${newLevel}.`);
      loadUsers();
      if (currentUser?.id === userId) {
        setCurrentUser({ ...currentUser, clearanceLevel: newLevel });
      }
    } catch (err: any) {
      showNotification(err.message, 'error');
    }
  };

  // If not logged in, show Auth Screen
  if (!currentUser) {
    return (
      <div className="auth-wrapper">
        <div className="auth-card">
          <div className="brand">
            <h2>UniEquip System</h2>
            <p className="subtitle">Uczelniany system rezerwacji sprzetu laboratoryjnego</p>
          </div>

          {authError && <div className="alert alert-error">{authError}</div>}

          {!isRegister ? (
            <form onSubmit={handleLogin} className="auth-form">
              <h3>Logowanie</h3>
              <div className="form-group">
                <label>Adres e-mail</label>
                <input
                  type="email"
                  required
                  placeholder="np. admin@example.com"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                />
              </div>

              <div className="form-group">
                <label>Haslo</label>
                <input
                  type="password"
                  required
                  placeholder="Twoje haslo"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </div>

              <button type="submit" className="btn btn-primary">
                Zaloguj sie
              </button>

              <div className="quick-logins">
                <p className="hint">Szybkie logowanie testowe (haslo: password123):</p>
                <div className="btn-group">
                  <button
                    type="button"
                    className="btn btn-outline"
                    onClick={() => handleQuickLogin('admin@example.com')}
                  >
                    Admin (Administrator)
                  </button>
                  <button
                    type="button"
                    className="btn btn-outline"
                    onClick={() => handleQuickLogin('user@example.com')}
                  >
                    Jan Kowalski (Pracownik)
                  </button>
                  <button
                    type="button"
                    className="btn btn-outline"
                    onClick={() => handleQuickLogin('student@example.com')}
                  >
                    Anna Nowak (Student)
                  </button>
                </div>
              </div>

              <div className="auth-toggle">
                Nie masz jeszcze konta?{' '}
                <button type="button" className="link-btn" onClick={() => setIsRegister(true)}>
                  Zarejestruj sie
                </button>
              </div>
            </form>
          ) : (
            <form onSubmit={handleRegister} className="auth-form">
              <h3>Rejestracja konta</h3>
              <div className="form-row">
                <div className="form-group">
                  <label>Imie</label>
                  <input
                    type="text"
                    required
                    placeholder="Jan"
                    value={firstName}
                    onChange={(e) => setFirstName(e.target.value)}
                  />
                </div>
                <div className="form-group">
                  <label>Nazwisko</label>
                  <input
                    type="text"
                    required
                    placeholder="Nowak"
                    value={lastName}
                    onChange={(e) => setLastName(e.target.value)}
                  />
                </div>
              </div>

              <div className="form-group">
                <label>E-mail</label>
                <input
                  type="email"
                  required
                  placeholder="jan.nowak@uczelnia.edu.pl"
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                />
              </div>

              <div className="form-group">
                <label>Haslo (min. 8 znakow)</label>
                <input
                  type="password"
                  required
                  minLength={8}
                  placeholder="Minimum 8 znakow"
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </div>

              <div className="info-box">
                Nowo zarejestrowane konto otrzymuje podstawowy poziom uprawnien (BASIC). Wyzsze uprawnienia nadawane sa wylacznie przez administratora.
              </div>

              <button type="submit" className="btn btn-primary">
                Zarejestruj i zaloguj
              </button>

              <div className="auth-toggle">
                Masz juz konto?{' '}
                <button type="button" className="link-btn" onClick={() => setIsRegister(false)}>
                  Wroc do logowania
                </button>
              </div>
            </form>
          )}
        </div>
      </div>
    );
  }

  // Logged-in Dashboard
  return (
    <div className="app-container">
      {/* Top Navbar */}
      <header className="navbar">
        <div className="nav-brand">
          <span className="brand-title">UniEquip</span>
        </div>

        <nav className="nav-links">
          <button
            className={`nav-btn ${activeTab === 'catalog' ? 'active' : ''}`}
            onClick={() => setActiveTab('catalog')}
          >
            Katalog sprzetu
          </button>
          <button
            className={`nav-btn ${activeTab === 'my-reservations' ? 'active' : ''}`}
            onClick={() => setActiveTab('my-reservations')}
          >
            Moje rezerwacje
            {newDecisions.length > 0 && <span className="nav-badge">{newDecisions.length}</span>}
          </button>
          {currentUser.role === 'ADMIN' && (
            <>
              <button
                className={`nav-btn ${activeTab === 'all-reservations' ? 'active' : ''}`}
                onClick={() => setActiveTab('all-reservations')}
              >
                Rezerwacje (Admin)
              </button>
              <button
                className={`nav-btn ${activeTab === 'equipment-admin' ? 'active' : ''}`}
                onClick={() => setActiveTab('equipment-admin')}
              >
                Sprzet (Admin)
              </button>
              <button
                className={`nav-btn ${activeTab === 'overdue-report' ? 'active' : ''}`}
                onClick={() => setActiveTab('overdue-report')}
              >
                Przeterminowane
              </button>
              <button
                className={`nav-btn ${activeTab === 'users' ? 'active' : ''}`}
                onClick={() => setActiveTab('users')}
              >
                Uzytkownicy i Uprawnienia
              </button>
            </>
          )}
        </nav>

        <div className="user-profile">
          <div className="user-info">
            <span className="user-name">
              {currentUser.firstName} {currentUser.lastName}
            </span>
            <span className="user-badge role-badge">{currentUser.role}</span>
            <span className="user-badge clearance-badge">{currentUser.clearanceLevel}</span>
          </div>
          <button onClick={handleLogout} className="btn btn-logout" title="Wyloguj">
            Wyloguj
          </button>
        </div>
      </header>

      {/* Global Alerts */}
      {message && (
        <div className={`notification toast-${message.type}`}>
          {message.text}
        </div>
      )}

      {/* Feedback about admin decisions on the user's requests */}
      {newDecisions.length > 0 && (
        <div className="decisions-panel">
          <div className="decisions-header">
            <strong>Decyzje w sprawie Twoich wnioskow</strong>
            <button className="btn btn-outline btn-sm" onClick={dismissDecisions}>
              OK, rozumiem
            </button>
          </div>
          <ul>
            {newDecisions.map((d) => (
              <li key={d.key} className={`decision decision-${d.kind.toLowerCase()}`}>
                Wniosek #{d.requestId} na <strong>{d.name}</strong> ({d.startDate} do {d.endDate}){' '}
                {d.kind === 'APPROVED' && (
                  d.issued
                    ? <>zostal <strong>zatwierdzony</strong>, a sprzet zostal Ci juz wydany.</>
                    : <>zostal <strong>zatwierdzony</strong>. Sprzet odbierzesz u administratora.</>
                )}
                {d.kind === 'REJECTED' && (
                  <>zostal <strong>odrzucony</strong>. Powod: {d.reason || 'nie podano'}.</>
                )}
                {d.kind === 'CANCELLED' && (
                  <>zostal <strong>anulowany</strong>{d.reason ? ` (${d.reason})` : ''}. Rezerwacja terminu zostala zwolniona.</>
                )}
              </li>
            ))}
          </ul>
        </div>
      )}

      {/* Main Content Area */}
      <main className="content">
        {/* Tab 1: Equipment Catalog */}
        {activeTab === 'catalog' && (
          <div className="tab-pane">
            <div className="section-header">
              <div>
                <h2>Dostepny sprzet i aparatura</h2>
                <p>Wybierz sprzet, aby sprawdzic dostepnosc i zarezerwowac termin.</p>
              </div>

              <div className="search-bar">
                <select
                  aria-label="Filtruj po kategorii"
                  value={categoryFilter ?? ''}
                  onChange={(e) => setCategoryFilter(e.target.value ? Number(e.target.value) : null)}
                >
                  <option value="">Wszystkie kategorie</option>
                  {categories.map((c) => (
                    <option key={c.id} value={c.id}>{c.name}</option>
                  ))}
                </select>
                <input
                  type="text"
                  placeholder="Szukaj po nazwie lub nr inwentarzowym..."
                  value={searchQuery}
                  onChange={(e) => setSearchQuery(e.target.value)}
                />
              </div>
            </div>

            {loadingEquipment ? (
              <div className="loader">Wczytywanie listy sprzetu...</div>
            ) : equipmentList.length === 0 ? (
              <div className="empty-state">Brak sprzetu spelniajacego kryteria wyszukiwania.</div>
            ) : (
              <div className="equipment-grid">
                {equipmentList.map((item) => {
                  const activeRes = myReservations.find(
                    (r) => r.itemId === item.id && (r.status === 'PENDING' || r.status === 'APPROVED' || r.status === 'ISSUED')
                  );
                  return (
                  <div key={item.id} className="equipment-card">
                    <div className="card-top">
                      <span className="badge category-badge">{item.categoryName || 'Brak kategorii'}</span>
                      <span className={`badge status-badge status-${item.status.toLowerCase()}`}>
                        {STATUS_LABELS[item.status]}
                      </span>
                    </div>

                    <h3 className="card-title">{item.name}</h3>
                    <p className="inventory-no">
                      Nr inw: <code>{item.inventoryNumber}</code>
                      {item.serialNumber && item.serialNumber !== item.inventoryNumber && (
                        <> | Nr ser: <code>{item.serialNumber}</code></>
                      )}
                    </p>

                    {activeRes && (
                      <div className="reservation-notice">
                        Twoja rezerwacja: <strong>{activeRes.status}</strong> ({activeRes.startDate} do {activeRes.endDate})
                      </div>
                    )}

                    <p className="card-desc">{item.description || 'Brak opisu urzadzenia.'}</p>

                    <div className="card-meta">
                      <div><strong>Wydzial:</strong> {item.departmentName || 'Ogolny'}</div>
                      {item.hazardClassName && (
                        <div className="hazard-info">
                          <strong>Sprzet specjalistyczny:</strong> {item.hazardClassName}
                          {item.hazardRequiredLevel && (
                            <>
                              {' '}(wymagany poziom: <strong>{item.hazardRequiredLevel}</strong>)
                              {!hasClearance(currentUser.clearanceLevel, item.hazardRequiredLevel) && (
                                <div className="hazard-denied">
                                  Twoj poziom ({currentUser.clearanceLevel}) jest za niski - popros administratora o nadanie uprawnien.
                                </div>
                              )}
                            </>
                          )}
                        </div>
                      )}
                    </div>

                    {item.specs && Object.keys(item.specs).length > 0 && (
                      <div className="specs-box">
                        <strong>Parametry techniczne:</strong>
                        <ul>
                          {Object.entries(item.specs).map(([k, v]) => (
                            <li key={k}>
                              <span className="spec-key">{k}:</span> {String(v)}
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}

                    {item.condition && (
                      <div className="specs-box condition-box">
                        <strong>
                          Stan egzemplarza:{' '}
                          <span className={`badge condition-badge condition-${item.condition.toLowerCase()}`}>
                            {CONDITION_LABELS[item.condition]}
                          </span>
                        </strong>
                        {item.conditionDetails && Object.keys(item.conditionDetails).length > 0 && (
                          <ul>
                            {Object.entries(item.conditionDetails).map(([k, v]) => (
                              <li key={k}>
                                <span className="spec-key">{k}:</span> {String(v)}
                              </li>
                            ))}
                          </ul>
                        )}
                      </div>
                    )}

                    <div className="card-actions">
                      <button
                        className="btn btn-primary btn-block"
                        disabled={item.status !== 'AVAILABLE' || !hasClearance(currentUser.clearanceLevel, item.hazardRequiredLevel)}
                        onClick={() => {
                          setSelectedItem(item);
                          setBookingError(null);
                          setBookingSuccess(null);
                          setLongTerm(false);
                          setPurpose('');
                        }}
                      >
                        {item.status !== 'AVAILABLE'
                          ? 'Sprzet niedostepny'
                          : !hasClearance(currentUser.clearanceLevel, item.hazardRequiredLevel)
                            ? 'Brak wymaganych uprawnien'
                            : 'Zarezerwuj ten sprzet'}
                      </button>
                      {currentUser.role === 'ADMIN' && (
                        <button
                          className="btn btn-outline btn-block"
                          onClick={() => openHistory('item', item.id, `${item.name} (${item.inventoryNumber})`)}
                        >
                          Historia egzemplarza
                        </button>
                      )}
                    </div>
                  </div>
                  );
                })}
              </div>
            )}
          </div>
        )}

        {/* Tab 2: My Reservations */}
        {activeTab === 'my-reservations' && (
          <div className="tab-pane">
            <div className="section-header">
              <div>
                <h2>Moje rezerwacje</h2>
                <p>Lista Twoich aktywnych i zrealizowanych wypozyczen.</p>
              </div>
            </div>

            {loadingReservations ? (
              <div className="loader">Wczytywanie rezerwacji...</div>
            ) : myReservations.length === 0 ? (
              <div className="empty-state">
                Nie masz jeszcze zadnych rezerwacji. Przejdz do katalogu, aby dokonac rezerwacji.
              </div>
            ) : (
              <div className="table-responsive">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>ID</th>
                      <th>Sprzet</th>
                      <th>Nr inwentarzowy</th>
                      <th>Okres od</th>
                      <th>Okres do</th>
                      <th>Status</th>
                      <th>Akcje</th>
                    </tr>
                  </thead>
                  <tbody>
                    {myReservations.map((res) => (
                      <tr key={res.id}>
                        <td>#{res.id}</td>
                        <td>
                          <strong>{res.modelName || 'Sprzet #' + res.itemId}</strong>
                          {res.longTerm && <span className="badge long-term-badge">DLUGOTERMINOWA</span>}
                        </td>
                        <td><code>{res.inventoryNumber || '-'}</code></td>
                        <td>{res.startDate}</td>
                        <td>{res.endDate}</td>
                        <td>
                          <span className={`badge status-badge status-${res.status.toLowerCase()}`}>
                            {res.status}
                          </span>
                        </td>
                        <td>
                          {(res.status === 'PENDING' || res.status === 'APPROVED') && (
                            <button
                              className="btn btn-danger btn-sm"
                              onClick={() => handleCancelReservation(res.id)}
                            >
                              Anuluj
                            </button>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}

            {myArchive.length > 0 && (
              <>
                <div className="section-header archive-header">
                  <div>
                    <h2>Odrzucone i anulowane wnioski</h2>
                    <p>Wnioski, ktore nie zostaly zrealizowane, wraz z powodem.</p>
                  </div>
                </div>
                <div className="table-responsive">
                  <table className="data-table">
                    <thead>
                      <tr>
                        <th>Wniosek</th>
                        <th>Sprzet</th>
                        <th>Nr inwentarzowy</th>
                        <th>Okres od</th>
                        <th>Okres do</th>
                        <th>Status</th>
                        <th>Powod</th>
                        <th>Data decyzji</th>
                      </tr>
                    </thead>
                    <tbody>
                      {myArchive.map((a) => (
                        <tr key={a.id}>
                          <td>#{a.originalId}</td>
                          <td><strong>{a.modelName || 'Sprzet #' + a.itemId}</strong></td>
                          <td><code>{a.inventoryNumber || '-'}</code></td>
                          <td>{a.startDate}</td>
                          <td>{a.endDate}</td>
                          <td>
                            <span className={`badge status-badge status-${a.finalStatus.toLowerCase()}`}>
                              {a.finalStatus === 'REJECTED' ? 'ODRZUCONY' : 'ANULOWANY'}
                            </span>
                          </td>
                          <td>{a.reason || '-'}</td>
                          <td>{a.archivedAt ? a.archivedAt.replace('T', ' ').slice(0, 16) : '-'}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </>
            )}
          </div>
        )}

        {/* Tab 3: Admin All Reservations */}
        {activeTab === 'all-reservations' && currentUser.role === 'ADMIN' && (
          <div className="tab-pane">
            <div className="section-header">
              <div>
                <h2>Panel Zarzadzania Rezerwacjami</h2>
                <p>Zatwierdzanie, odrzucanie, wydawanie oraz przyjmowanie zwrotow sprzetu.</p>
              </div>
            </div>

            {loadingReservations ? (
              <div className="loader">Wczytywanie rezerwacji...</div>
            ) : allReservations.length === 0 ? (
              <div className="empty-state">Brak zarejestrowanych rezerwacji w systemie.</div>
            ) : (
              <div className="table-responsive">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>ID</th>
                      <th>Uzytkownik</th>
                      <th>Sprzet</th>
                      <th>Od</th>
                      <th>Do</th>
                      <th>Status</th>
                      <th>Akcje Administratora</th>
                    </tr>
                  </thead>
                  <tbody>
                    {allReservations.map((res) => (
                      <tr key={res.id}>
                        <td>#{res.id}</td>
                        <td>{res.userName || 'Uzytkownik #' + res.userId}</td>
                        <td>
                          <strong>{res.modelName || 'Sprzet #' + res.itemId}</strong>
                          {res.longTerm && <span className="badge long-term-badge">DLUGOTERMINOWA</span>}
                          <br />
                          <small className="text-muted"><code>{res.inventoryNumber}</code></small>
                          {res.longTerm && res.purpose && (
                            <div className="purpose-note">Cel: {res.purpose}</div>
                          )}
                        </td>
                        <td>{res.startDate}</td>
                        <td>{res.endDate}</td>
                        <td>
                          <span className={`badge status-badge status-${res.status.toLowerCase()}`}>
                            {res.status}
                          </span>
                        </td>
                        <td className="actions-cell">
                          {res.status === 'PENDING' && (
                            <>
                              <button
                                className="btn btn-success btn-sm"
                                onClick={() => handleApprove(res.id)}
                              >
                                Zatwierdz
                              </button>
                              <button
                                className="btn btn-danger btn-sm"
                                onClick={() => openRejectForm(res)}
                              >
                                Odrzuc
                              </button>
                            </>
                          )}
                          {res.status === 'APPROVED' && (
                            <button
                              className="btn btn-primary btn-sm"
                              onClick={() => openIssueForm(res)}
                            >
                              Wydaj sprzet
                            </button>
                          )}
                          {res.status === 'ISSUED' && (
                            <button
                              className="btn btn-warning btn-sm"
                              onClick={() => openReturnForm(res)}
                            >
                              Przyjmij zwrot
                            </button>
                          )}
                          {res.status === 'RETURNED' && (
                            <span className="text-muted">Zakonczono</span>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        )}

        {/* Tab: Admin equipment & categories (F8) */}
        {activeTab === 'equipment-admin' && currentUser.role === 'ADMIN' && (
          <AdminEquipmentPanel
            showNotification={showNotification}
            openHistory={(itemId, title) => openHistory('item', itemId, title)}
            onDataChanged={() => {
              loadEquipment();
              loadCategories();
            }}
          />
        )}

        {/* Tab: overdue returns report (F11) */}
        {activeTab === 'overdue-report' && currentUser.role === 'ADMIN' && (
          <OverdueReportPanel
            showNotification={showNotification}
            openHistory={(itemId, title) => openHistory('item', itemId, title)}
          />
        )}

        {/* Tab 4: Admin Users & Clearance Management */}
        {activeTab === 'users' && currentUser.role === 'ADMIN' && (
          <div className="tab-pane">
            <div className="section-header">
              <div>
                <h2>Uzytkownicy i Poziomy Uprawnien (Clearance)</h2>
                <p>Przydzielanie poziomow dostepu do aparatury specjalistycznej.</p>
              </div>
            </div>

            {loadingUsers ? (
              <div className="loader">Wczytywanie uzytkownikow...</div>
            ) : usersList.length === 0 ? (
              <div className="empty-state">Brak uzytkownikow w systemie.</div>
            ) : (
              <div className="table-responsive">
                <table className="data-table">
                  <thead>
                    <tr>
                      <th>ID</th>
                      <th>Imie i nazwisko</th>
                      <th>E-mail</th>
                      <th>Rola</th>
                      <th>Aktualny Clearance</th>
                      <th>Zmien Clearance</th>
                      <th>Historia</th>
                    </tr>
                  </thead>
                  <tbody>
                    {usersList.map((u) => (
                      <tr key={u.id}>
                        <td>#{u.id}</td>
                        <td><strong>{u.firstName} {u.lastName}</strong></td>
                        <td><code>{u.email}</code></td>
                        <td>
                          <span className="user-badge role-badge">{u.role}</span>
                        </td>
                        <td>
                          <span className="user-badge clearance-badge">{u.clearanceLevel}</span>
                        </td>
                        <td>
                          <select
                            value={u.clearanceLevel}
                            onChange={(e) => handleChangeClearance(u.id, e.target.value as ClearanceLevel)}
                            className="select-sm"
                          >
                            <option value="BASIC">BASIC</option>
                            <option value="ADVANCED">ADVANCED</option>
                            <option value="SPECIALIST">SPECIALIST</option>
                          </select>
                        </td>
                        <td>
                          <button
                            className="btn btn-outline btn-sm"
                            onClick={() => openHistory('user', u.id, `${u.firstName} ${u.lastName}`)}
                          >
                            Historia
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        )}
      </main>

      {/* History Modal (admin): reservation + reservation_archive */}
      {historyView && (
        <div className="modal-backdrop" onClick={() => setHistoryView(null)}>
          <div className="modal-content modal-history" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>
                {historyView.mode === 'item' ? 'Historia egzemplarza' : 'Historia uzytkownika'}: {historyView.title}
              </h3>
              <button className="btn-close" onClick={() => setHistoryView(null)}>Zamknij</button>
            </div>

            {historyView.loading ? (
              <div className="loader">Wczytywanie historii...</div>
            ) : historyView.error ? (
              <div className="alert alert-error">{historyView.error}</div>
            ) : historyView.entries.length === 0 ? (
              <div className="empty-state">Brak wnioskow w historii.</div>
            ) : (
              <>
                <p className="history-summary">
                  Wnioskow: <strong>{historyView.entries.length}</strong>
                  {' | '}zrealizowanych: <strong>{historyView.entries.filter((h) => h.status === 'RETURNED').length}</strong>
                  {' | '}w toku: <strong>{historyView.entries.filter((h) => !h.archived && h.status !== 'RETURNED').length}</strong>
                  {' | '}odrzuconych/anulowanych: <strong>{historyView.entries.filter((h) => h.archived).length}</strong>
                </p>
                <div className="table-responsive">
                  <table className="data-table history-table">
                    <thead>
                      <tr>
                        <th>Wniosek</th>
                        <th>{historyView.mode === 'item' ? 'Uzytkownik' : 'Sprzet'}</th>
                        <th>Termin</th>
                        <th>Status</th>
                        <th>Wydano</th>
                        <th>Zwrocono / decyzja</th>
                        <th>Notatki / powod</th>
                      </tr>
                    </thead>
                    <tbody>
                      {historyView.entries.map((h) => {
                        const overdue = h.status === 'ISSUED' && h.endDate < todayStr;
                        return (
                          <tr key={`${h.archived ? 'A' : 'R'}${h.requestId}`}>
                            <td>#{h.requestId}</td>
                            <td>
                              {historyView.mode === 'item' ? (
                                <strong>{h.userName}</strong>
                              ) : (
                                <>
                                  <strong>{h.modelName}</strong>
                                  <br />
                                  <code>{h.inventoryNumber}</code>
                                </>
                              )}
                            </td>
                            <td>{h.startDate} do {h.endDate}</td>
                            <td>
                              <span className={`badge status-badge status-${h.status.toLowerCase()}`}>{h.status}</span>
                              {h.longTerm && <span className="badge long-term-badge">DLUGOTERMINOWA</span>}
                              {overdue && <span className="badge status-badge status-rejected">PO TERMINIE</span>}
                            </td>
                            <td>{formatDateTime(h.issuedAt)}</td>
                            <td>{formatDateTime(h.archived ? h.archivedAt : h.returnedAt)}</td>
                            <td className="history-notes">
                              {h.issueNote && <div><strong>Wydanie:</strong> {h.issueNote}</div>}
                              {h.returnNote && <div><strong>Zwrot:</strong> {h.returnNote}</div>}
                              {h.purpose && <div><strong>Cel:</strong> {h.purpose}</div>}
                              {h.reason && <div><strong>Powod:</strong> {h.reason}</div>}
                              {!h.issueNote && !h.returnNote && !h.reason && !h.purpose && '-'}
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </>
            )}
          </div>
        </div>
      )}

      {/* Reject Modal (admin) */}
      {rejectTarget && (
        <div className="modal-backdrop" onClick={() => setRejectTarget(null)}>
          <div className="modal-content" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>Odrzucenie wniosku #{rejectTarget.id}</h3>
              <button className="btn-close" onClick={() => setRejectTarget(null)}>Zamknij</button>
            </div>

            <form onSubmit={handleReject} className="booking-form">
              <p className="item-summary">
                Sprzet: <strong>{rejectTarget.modelName}</strong>
                <br />
                Wnioskujacy: <strong>{rejectTarget.userName}</strong>
                <br />
                Termin: {rejectTarget.startDate} do {rejectTarget.endDate}
              </p>

              <div className="form-group">
                <label>Powod odrzucenia (zobaczy go uzytkownik)</label>
                <input
                  type="text"
                  maxLength={500}
                  value={rejectReason}
                  placeholder="np. sprzet potrzebny w tym terminie na zajecia"
                  onChange={(e) => setRejectReason(e.target.value)}
                />
              </div>

              <div className="modal-actions">
                <button type="button" className="btn btn-outline" onClick={() => setRejectTarget(null)}>
                  Anuluj
                </button>
                <button type="submit" className="btn btn-danger">
                  Odrzuc wniosek
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Issue Modal (admin) */}
      {issueTarget && (
        <div className="modal-backdrop" onClick={() => setIssueTarget(null)}>
          <div className="modal-content" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>Wydanie sprzetu: {issueTarget.modelName}</h3>
              <button className="btn-close" onClick={() => setIssueTarget(null)}>Zamknij</button>
            </div>

            <form onSubmit={handleIssue} className="booking-form">
              <p className="item-summary">
                Nr inwentarzowy: <code>{issueTarget.inventoryNumber}</code>
                <br />
                Wypozyczajacy: <strong>{issueTarget.userName}</strong>
                <br />
                Termin: {issueTarget.startDate} do {issueTarget.endDate}
              </p>

              <div className="form-group">
                <label>Notatka o stanie przy wydaniu (opcjonalnie)</label>
                <input
                  type="text"
                  value={issueNote}
                  placeholder="np. wydano z ladowarka, bez uwag"
                  onChange={(e) => setIssueNote(e.target.value)}
                />
              </div>

              <div className="modal-actions">
                <button type="button" className="btn btn-outline" onClick={() => setIssueTarget(null)}>
                  Anuluj
                </button>
                <button type="submit" className="btn btn-primary">
                  Wydaj sprzet
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Return Modal (admin) */}
      {returnTarget && (
        <div className="modal-backdrop" onClick={() => setReturnTarget(null)}>
          <div className="modal-content" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>Przyjecie zwrotu: {returnTarget.modelName}</h3>
              <button className="btn-close" onClick={() => setReturnTarget(null)}>Zamknij</button>
            </div>

            <form onSubmit={handleReturn} className="booking-form">
              <p className="item-summary">
                Nr inwentarzowy: <code>{returnTarget.inventoryNumber}</code>
                <br />
                Wypozyczajacy: <strong>{returnTarget.userName}</strong>
              </p>

              <div className="form-group">
                <label>Notatka do tego zwrotu (opcjonalnie)</label>
                <input
                  type="text"
                  value={returnNote}
                  placeholder="np. zwrocono z ladowarka, bez uwag"
                  onChange={(e) => setReturnNote(e.target.value)}
                />
              </div>

              <div className="form-group">
                <label>Aktualny stan egzemplarza</label>
                <select
                  value={returnCondition}
                  onChange={(e) => setReturnCondition(e.target.value as ItemCondition)}
                >
                  {(Object.keys(CONDITION_LABELS) as ItemCondition[]).map((c) => (
                    <option key={c} value={c}>{CONDITION_LABELS[c]}</option>
                  ))}
                </select>
              </div>

              <div className="form-group">
                <label>Szczegoly stanu (jedna pozycja w linii: "klucz: wartosc")</label>
                <textarea
                  rows={4}
                  value={returnDetails}
                  placeholder={'obudowa: lekkie rysy\nbateria: 85% pojemnosci'}
                  onChange={(e) => setReturnDetails(e.target.value)}
                />
              </div>

              <div className="modal-actions">
                <button type="button" className="btn btn-outline" onClick={() => setReturnTarget(null)}>
                  Anuluj
                </button>
                <button type="submit" className="btn btn-warning">
                  Przyjmij zwrot
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Booking Modal */}
      {selectedItem && (
        <div className="modal-backdrop" onClick={() => setSelectedItem(null)}>
          <div className="modal-content modal-wide" onClick={(e) => e.stopPropagation()}>
            <div className="modal-header">
              <h3>Rezerwacja: {selectedItem.name}</h3>
              <button className="btn-close" onClick={() => setSelectedItem(null)}>Zamknij</button>
            </div>

            <form onSubmit={handleCreateReservation} className="booking-form">
              <p className="item-summary">
                Nr inwentarzowy: <code>{selectedItem.inventoryNumber}</code>
                <br />
                Wydzial: <strong>{selectedItem.departmentName}</strong>
              </p>

              {bookingError && <div className="alert alert-error">{bookingError}</div>}
              {bookingSuccess && <div className="alert alert-success">{bookingSuccess}</div>}

              {isEmployee ? (
                <div className="booking-option">
                  <label className="checkbox-label">
                    <input
                      type="checkbox"
                      checked={longTerm}
                      onChange={(e) => setLongTerm(e.target.checked)}
                    />
                    Rezerwacja dlugoterminowa (semestralna / grantowa, do {MAX_LONG_TERM_DAYS} dni)
                  </label>
                  {longTerm && (
                    <div className="form-group">
                      <label>Cel / uzasadnienie (wymagane)</label>
                      <input
                        type="text"
                        maxLength={500}
                        value={purpose}
                        placeholder="np. zajecia w semestrze zimowym, grant NCN 2026/01/X/ST1/00001"
                        onChange={(e) => setPurpose(e.target.value)}
                      />
                    </div>
                  )}
                  {!longTerm && (
                    <p className="hint">Zwykla rezerwacja trwa najwyzej {MAX_STANDARD_DAYS} dni.</p>
                  )}
                </div>
              ) : (
                <p className="hint">
                  Rezerwacja trwa najwyzej {MAX_STANDARD_DAYS} dni. Rezerwacje dlugoterminowe sa dostepne dla pracownikow.
                </p>
              )}

              <AvailabilityCalendar
                periods={bookedPeriods}
                selectedStart={startDate}
                selectedEnd={endDate}
                loading={bookedLoading}
                monthsShown={longTerm ? 3 : 2}
              />

              <div className="form-row">
                <div className="form-group">
                  <label>Data rozpoczecia</label>
                  <input
                    type="date"
                    required
                    value={startDate}
                    min={todayStr}
                    onChange={(e) => {
                      setStartDate(e.target.value);
                    }}
                  />
                </div>
                <div className="form-group">
                  <label>Data zakonczenia</label>
                  <input
                    type="date"
                    required
                    value={endDate}
                    min={startDate || todayStr}
                    onChange={(e) => {
                      setEndDate(e.target.value);
                    }}
                  />
                </div>
              </div>

              {bookingTooLong && (
                <div className="alert alert-error">
                  Wybrany okres ma {bookingDays} dni - maksymalnie {maxBookingDays} dni
                  {!longTerm && isEmployee && ' (zaznacz rezerwacje dlugoterminowa, aby wypozyczyc na dluzej)'}.
                </div>
              )}

              {startDate && endDate && startDate <= endDate && !bookingTooLong && (
                bookingConflicts.length > 0 ? (
                  <div className="alert alert-error">
                    Wybrany termin koliduje z rezerwacja:{' '}
                    {bookingConflicts.map((c) => `${c.startDate} do ${c.endDate}`).join(', ')}
                  </div>
                ) : (
                  <div className="alert alert-success">
                    Termin wolny ({bookingDays} {bookingDays === 1 ? 'dzien' : 'dni'}) - mozesz zlozyc wniosek.
                  </div>
                )
              )}

              <div className="modal-actions">
                <button
                  type="submit"
                  className="btn btn-primary"
                  disabled={
                    !startDate || !endDate || startDate > endDate || bookingConflicts.length > 0
                    || bookingTooLong || purposeMissing
                  }
                >
                  Potwierdz rezerwacje
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  );
}
