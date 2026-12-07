import { useEffect, useState } from 'react';
import DiscoverPage from './DiscoverPage';
import ProfilePage from './ProfilePage';
import WorkspacePage from './WorkspacePage';
import type { WorkspaceTab } from './WorkspacePage';
import type { CandidateProfile } from './types';
import AuthPage from './AuthPage';
import type { AuthMode, AuthUser } from './AuthPage';
import { apiFetch as fetch, readJson, userErrorMessage } from './api';

type View = 'home' | 'profile' | 'discover' | 'workspace' | 'auth';

export default function App() {
  const [view, setView] = useState<View>('home');
  const [workspaceTab, setWorkspaceTab] = useState<WorkspaceTab>('matches');
  const [workspaceFounderId, setWorkspaceFounderId] = useState<string | null>(null);
  const [profile, setProfile] = useState<CandidateProfile | null>(null);
  const [profileLoading, setProfileLoading] = useState(false);
  const [profileError, setProfileError] = useState('');
  const [profileLoadAttempt, setProfileLoadAttempt] = useState(0);
  const [currentUser, setCurrentUser] = useState<AuthUser | null>(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [authBootstrapError, setAuthBootstrapError] = useState('');
  const [authMode, setAuthMode] = useState<AuthMode>(
    window.location.pathname === '/reset-password' ? 'reset' : 'login');

  useEffect(() => {
    if (window.location.pathname === '/reset-password') {
      setAuthLoading(false);
      setView('auth');
      return;
    }
    fetch('/api/auth/me', { credentials: 'include' })
      .then((response) => response.status === 401 ? null : readJson<AuthUser>(response))
      .then((user) => {
        setCurrentUser(user);
        setView(user ? 'home' : 'auth');
      })
      .catch((error: unknown) => {
        setCurrentUser(null);
        setAuthBootstrapError(userErrorMessage(error, 'Could not verify your session. Please try again.'));
        setView('auth');
      })
      .finally(() => setAuthLoading(false));
  }, []);

  async function logout() {
    try {
      await readJson<void>(await fetch('/api/auth/logout', { method: 'POST', credentials: 'include' }));
      setAuthBootstrapError('');
    } catch (logoutError) {
      setAuthBootstrapError(userErrorMessage(logoutError, 'Could not confirm logout with the server.'));
    }
    setCurrentUser(null);
    setAuthMode('login');
    setView('auth');
  }

  function openWorkspace(
    tab: WorkspaceTab = 'matches',
    founderId: string | null = null,
  ) {
    setWorkspaceTab(tab);
    setWorkspaceFounderId(founderId);
    setView('workspace');
  }

  useEffect(() => {
    if (view !== 'profile') return;
    let active = true;
    setProfileLoading(true);
    setProfileError('');
    fetch('/api/profile')
      .then((response) => response.status === 204 ? null : readJson<CandidateProfile>(response))
      .then((data) => { if (active) setProfile(data); })
      .catch((loadError: unknown) => {
        if (active) setProfileError(userErrorMessage(loadError, 'Could not load the saved profile.'));
      })
      .finally(() => { if (active) setProfileLoading(false); });
    return () => { active = false; };
  }, [profileLoadAttempt, view]);

  if (authLoading) return (
    <main className="flex min-h-screen items-center justify-center bg-[#f4f5ef] text-sm text-[#647168]">
      Loading FounderReach…
    </main>
  );

  if (!currentUser && view !== 'auth') return <AuthPage
    mode={authMode}
    onMode={(mode) => { setAuthBootstrapError(''); setAuthMode(mode); }}
    initialError={authBootstrapError}
    onAuthenticated={(user) => { setAuthBootstrapError(''); setCurrentUser(user); setView('home'); window.history.replaceState({}, '', '/'); }}
  />;

  if (view === 'auth') return <AuthPage
    mode={authMode}
    onMode={(mode) => { setAuthBootstrapError(''); setAuthMode(mode); }}
    initialError={authBootstrapError}
    onAuthenticated={(user) => { setAuthBootstrapError(''); setCurrentUser(user); setView('home'); window.history.replaceState({}, '', '/'); }}
  />;

  if (view === 'profile') return <><button onClick={logout} className="fixed right-5 top-5 z-50 rounded-lg border border-[#bdc9bf] bg-white px-3 py-2 text-sm font-semibold shadow-sm">Log out</button><ProfilePage
    initialProfile={profile}
    loading={profileLoading}
    loadError={profileError}
    onRetryLoad={() => setProfileLoadAttempt((attempt) => attempt + 1)}
    onBack={() => setView('home')}
    onDiscover={() => setView('discover')}
    onSaved={setProfile}
  /></>;

  if (view === 'discover') return <><button onClick={logout} className="fixed right-5 top-5 z-50 rounded-lg border border-[#bdc9bf] bg-white px-3 py-2 text-sm font-semibold shadow-sm">Log out</button><DiscoverPage onBack={() => setView('home')} onProfile={() => setView('profile')} onWorkspace={openWorkspace} /></>;
  if (view === 'workspace') return <><button onClick={logout} className="fixed right-5 top-5 z-50 rounded-lg border border-[#bdc9bf] bg-white px-3 py-2 text-sm font-semibold shadow-sm">Log out</button><WorkspacePage initialTab={workspaceTab} initialFounderId={workspaceFounderId ?? undefined} onBack={() => setView('home')} onProfile={() => setView('profile')} onDiscover={() => setView('discover')} /></>;

  return (
    <main className="min-h-screen bg-[#f4f5ef] text-[#17231e]">
      <header className="border-b border-[#dfe4dc] bg-white">
        <div className="mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
          <button className="text-xl font-bold tracking-tight" type="button" onClick={() => setView('home')}>FounderReach</button>
          {currentUser && <div className="flex items-center gap-3 text-sm"><span className="hidden text-[#647168] sm:inline">{currentUser.fullName}</span><button onClick={logout} className="rounded-lg border border-[#bdc9bf] px-3 py-2 font-semibold">Log out</button></div>}
        </div>
      </header>
      <section className="mx-auto grid max-w-6xl gap-10 px-6 py-16 md:grid-cols-[1.1fr_.9fr] md:py-24">
        <div>
          <p className="mb-4 text-sm font-semibold uppercase tracking-[.18em] text-[#46705a]">A thoughtful way to reach out</p>
          <h1 className="max-w-2xl text-4xl font-semibold leading-tight tracking-tight md:text-6xl">Find founders whose work fits your next move.</h1>
          <p className="mt-6 max-w-xl text-lg leading-8 text-[#5e6c63]">Build a clear candidate profile, discover Indian startups by sector, and review why each founder may be relevant before you reach out.</p>
          <div className="mt-8 flex flex-wrap gap-3">
            <button className="rounded-xl bg-[#245d42] px-5 py-3 font-semibold text-white" onClick={() => setView('profile')}>Build or edit my profile</button>
            <button className="rounded-xl border border-[#bdc9bf] bg-white px-5 py-3 font-semibold" onClick={() => setView('discover')}>Explore founder matches</button>
            <button className="rounded-xl border border-[#bdc9bf] bg-white px-5 py-3 font-semibold" onClick={() => openWorkspace()}>My database & outreach</button>
            <button className="rounded-xl border border-[#bdc9bf] bg-white px-5 py-3 font-semibold" onClick={() => openWorkspace('drafts')}>Prepare and send emails</button>
          </div>
        </div>
        <aside className="rounded-3xl border border-[#dce5dc] bg-white p-6 shadow-sm md:p-8">
          <p className="text-sm font-semibold text-[#627167]">HOW IT WORKS</p>
          <div className="mt-6 grid grid-cols-2 gap-3">
            {[
              ['01', 'Add your skills and goals'], ['02', 'Find startups by sector'],
              ['03', 'Review founder sources'], ['04', 'Save candidates to check'],
            ].map(([number, label]) => <div key={number} className="rounded-2xl bg-[#f4f7f2] p-4"><span className="text-xs font-bold text-[#4e7a5f]">{number}</span><p className="mt-5 font-medium">{label}</p></div>)}
          </div>
          <p className="mt-6 text-sm leading-6 text-[#78857b]">Discover recommendations from the curated founder cohort. Review each founder&apos;s saved evidence before taking action.</p>
        </aside>
      </section>
    </main>
  );
}
